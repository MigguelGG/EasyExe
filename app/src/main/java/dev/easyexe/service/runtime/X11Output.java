package dev.easyexe.service.runtime;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

/** Per-peer ordered writes. No socket operation may block the shared X11 state lock. */
public final class X11Output extends OutputStream {
    private final ArrayBlockingQueue<byte[]> packets = new ArrayBlockingQueue<>(256);
    private final AtomicInteger pending = new AtomicInteger();
    private final Thread writer;
    private volatile boolean closed;

    public X11Output(OutputStream target, Runnable onFailure) {
        writer = new Thread(() -> {
            try {
                while (!closed) {
                    byte[] data = packets.take();
                    // Android LocalSocket.flush() may wait for the peer to consume all bytes.
                    target.write(data);
                    pending.addAndGet(-data.length);
                }
            } catch (InterruptedException done) {
                Thread.currentThread().interrupt();
            } catch (IOException failure) {
                if (!closed) onFailure.run();
            } finally {
                closed = true;
            }
        }, "X11-output");
        writer.setDaemon(true);
        writer.start();
    }

    @Override public void write(int value) throws IOException { write(new byte[]{(byte)value}); }

    @Override public void write(byte[] bytes, int offset, int length) throws IOException {
        if (closed) throw new IOException("X11 encerrado");
        // Events can be reused with a different sequence number for another listener.
        if (pending.addAndGet(length) > 1024 * 1024 ||
                !packets.offer(Arrays.copyOfRange(bytes, offset, offset + length))) {
            pending.addAndGet(-length);
            throw new IOException("Fila X11 cheia");
        }
    }

    @Override public void close() {
        closed = true;
        writer.interrupt();
        packets.clear();
    }
}
