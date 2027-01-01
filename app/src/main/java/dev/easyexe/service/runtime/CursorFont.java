package dev.easyexe.service.runtime;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** The X11 core cursor font is separate from Wine's TrueType text fonts. */
final class CursorFont {
    static final byte[] NAME = "cursor".getBytes(StandardCharsets.US_ASCII);
    static final int COUNT = 154;
    static final CursorFont INSTANCE = load();

    static final class Glyph {
        final short[] metrics;
        final short[] bitmap;
        Glyph(int advance, String[] box, BufferedReader input) throws IOException {
            int w = Integer.parseInt(box[1]), h = Integer.parseInt(box[2]);
            int x = Integer.parseInt(box[3]), y = Integer.parseInt(box[4]);
            if (w < 1 || w > 16 || h < 1 || h > 16 || !"BITMAP".equals(input.readLine()))
                throw new IOException("cursor.bdf");
            metrics = new short[]{(short)x, (short)(x + w), (short)advance, (short)(y + h), (short)-y, 0};
            bitmap = new short[h];
            for (int i = 0; i < h; i++) {
                int bits = Integer.parseInt(input.readLine(), 16);
                bitmap[i] = (short)(w <= 8 ? bits << 8 : bits);
            }
        }
    }

    // A cursor retains the glyphs after CloseFont. The pointer itself is drawn by Android.
    static final class Cursor {
        final Glyph source, mask;
        final byte[] colors = new byte[12];
        Cursor(Glyph source, Glyph mask, ByteBuffer request) {
            this.source = source;
            this.mask = mask;
            System.arraycopy(request.array(), 20, colors, 0, colors.length);
        }
    }

    final Glyph[] glyphs = new Glyph[COUNT];
    private final short[] min = new short[6], max = new short[6];
    private short ascent, descent;

    private static CursorFont load() {
        InputStream stream = CursorFont.class.getResourceAsStream("/dev/easyexe/x11/cursor.bdf");
        if (stream == null) return null;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(stream, StandardCharsets.US_ASCII))) {
            return new CursorFont(in);
        } catch (IOException | NumberFormatException invalid) {
            return null;
        }
    }

    // Only the pinned BDF in the APK is parsed. No paths or bytes supplied by X clients.
    private CursorFont(BufferedReader in) throws IOException {
        Arrays.fill(min, Short.MAX_VALUE);
        Arrays.fill(max, Short.MIN_VALUE);
        int index = 0, advance = 0, code = -1;
        for (String line; (line = in.readLine()) != null;) {
            if (line.startsWith("FONT_ASCENT ")) ascent = Short.parseShort(line.substring(12));
            if (line.startsWith("FONT_DESCENT ")) descent = Short.parseShort(line.substring(13));
            if (line.startsWith("ENCODING ")) code = Integer.parseInt(line.substring(line.lastIndexOf(' ') + 1));
            if (line.startsWith("DWIDTH ")) advance = Integer.parseInt(line.split(" ")[1]);
            if (!line.startsWith("BBX ")) continue;
            if (code != index || index >= COUNT) throw new IOException("cursor.bdf");
            Glyph glyph = new Glyph(advance, line.split(" "), in);
            glyphs[index++] = glyph;
            for (int i = 0; i < min.length; i++) {
                min[i] = (short)Math.min(min[i], glyph.metrics[i]);
                max[i] = (short)Math.max(max[i], glyph.metrics[i]);
            }
        }
        if (index != COUNT) throw new IOException("cursor.bdf");
    }

    // The only candidate has six characters. Bound the work even for a 64 KiB pattern.
    static boolean matches(ByteBuffer b, int offset, int count) {
        int matched = 1;
        for (int i = offset; i < offset + count && matched != 0; i++) {
            int c = b.get(i) & 255;
            if (c == '*') {
                matched = 127 & -Integer.lowestOneBit(matched);
            } else {
                int next = 0;
                for (int j = 0; j < NAME.length; j++)
                    if ((matched & (1 << j)) != 0 && (c == '?' || (c | 32) == NAME[j]))
                        next |= 1 << (j + 1);
                matched = next;
            }
        }
        return (matched & (1 << NAME.length)) != 0;
    }

    ByteBuffer info(ByteBuffer reply, boolean list) {
        for (short n : min) reply.putShort(n);
        reply.putInt(0);
        for (short n : max) reply.putShort(n);
        reply.putInt(0).putShort((short)0).putShort((short)(COUNT - 1)).putInt(0);
        reply.putInt(0x01000000).putShort(ascent).putShort(descent).putInt(list ? 0 : COUNT);
        if (list) return reply.put(NAME);
        for (Glyph glyph : glyphs)
            for (short n : glyph.metrics) reply.putShort(n);
        return reply;
    }
}
