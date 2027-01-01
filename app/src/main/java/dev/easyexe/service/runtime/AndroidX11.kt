package dev.easyexe.service.runtime

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Build
import android.os.Process
import android.system.Os
import android.system.OsConstants
import android.system.StructTimeval
import java.io.Closeable
import java.io.IOException
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** One abstract Unix display, available only to clients running as this application UID. */
internal class AndroidX11 : Closeable {
    private val random = SecureRandom()
    val display = random.nextInt(48000) + 1000
    val cookie = ByteArray(16).also(random::nextBytes)
    val screen = SoftX11(cookie)
    private val server = LocalServerSocket("/tmp/.X11-unix/X$display")
    private val peers = ConcurrentHashMap.newKeySet<LocalSocket>()
    private val attempts = AtomicInteger()
    val connections get() = attempts.get()
    val accepted get() = screen.accepted.get()
    @Volatile private var closed = false

    init {
        thread(isDaemon = true, name = "EasyExe-X11") {
            try {
                while (!closed) {
                    val client = server.accept()
                    val peer = runCatching { client.peerCredentials }.getOrNull()
                    if (closed || peers.size >= 24 || peer == null || peer.uid != Process.myUid()) {
                        client.close()
                        continue
                    }
                    attempts.incrementAndGet()
                    peers.add(client)
                    if (closed) {
                        disconnect(client)
                        break
                    }
                    thread(isDaemon = true, name = "Wine-X11") {
                        try {
                            if (!closed) {
                                // LocalSocket.flush waits for the peer to consume queued bytes.
                                // Xlib can be waiting for another event on a second socket.
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    Os.setsockoptTimeval(client.fileDescriptor, OsConstants.SOL_SOCKET,
                                        OsConstants.SO_SNDTIMEO, StructTimeval.fromMillis(3000))
                                }
                                X11Output(client.outputStream, screen.written) {
                                    screen.transportErrors.incrementAndGet()
                                    disconnect(client)
                                }.use { screen.serve(client.inputStream, it, peer.pid) }
                            }
                        } catch (_: android.system.ErrnoException) {
                            screen.transportErrors.incrementAndGet()
                        } catch (_: IOException) {
                            // Wine closed a connection or the session was stopped.
                        } finally {
                            disconnect(client)
                        }
                    }
                }
            } catch (_: IOException) {
                close()
            }
        }
    }

    private fun disconnect(client: LocalSocket) {
        if (!peers.remove(client)) return
        runCatching { client.shutdownInput() }
        runCatching { client.shutdownOutput() }
        runCatching { client.close() }
    }

    override fun close() {
        closed = true
        runCatching { Os.shutdown(server.fileDescriptor, OsConstants.SHUT_RDWR) }
        runCatching { server.close() }
        peers.toList().forEach(::disconnect)
        cookie.fill(0)
    }
}
