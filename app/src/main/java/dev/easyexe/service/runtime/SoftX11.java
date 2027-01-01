package dev.easyexe.service.runtime;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Small session-local X11 core for Wine GDI. No extensions, shared memory or clipboard integration. */
public final class SoftX11 {
    public static final int W = 1024, H = 720;
    private static final int ROOT = 1, VISUAL = 2, CMAP = 3;
    private final byte[] secret;
    private final AtomicInteger next = new AtomicInteger(1);
    public final AtomicInteger accepted = new AtomicInteger(), images = new AtomicInteger(),
                               errors = new AtomicInteger();
    public final AtomicInteger transportErrors = new AtomicInteger(), clicks = new AtomicInteger(),
        keyPresses = new AtomicInteger();
    public final AtomicInteger touches = new AtomicInteger(), chords = new AtomicInteger(),
        queued = new AtomicInteger(), written = new AtomicInteger(), requests = new AtomicInteger(),
        missing = new AtomicInteger(), closeRequests = new AtomicInteger();
    public volatile int fontOpens, cursorCreates, lastFont, lastGlyph = -1, lastFontPid;
    public volatile int errorCode, errorPid, errorResource, errorSequence;
    public volatile int inputWindow, editorWindow, liveEditor, lastError, editorPid, lastOp, revision;
    public volatile boolean editorMapped, editorPixels;
    private static final byte[] EDITOR_CLASS =
        "notepad2.exe".getBytes(StandardCharsets.US_ASCII);

    private static boolean editorClass(byte[] value) {
        if (value.length <= EDITOR_CLASS.length || value[EDITOR_CLASS.length] != 0) return false;
        for (int i = 0; i < EDITOR_CLASS.length; i++)
            if (Character.toLowerCase(value[i] & 255) != EDITOR_CLASS[i]) return false;
        return true;
    }

    // Latch evidence even if Wine destroys the surface before Compose polls.
    private void observe(int id, Surface s) {
        if (s.editor && s.mapped && s.parent == ROOT && s.w >= 80 && s.h >= 40) {
            editorWindow = liveEditor = id;
            editorMapped = true;
            editorPid = s.pid;
            if (s.painted) editorPixels = true;
        }
    }
    private static final class Surface {
        int x, y, w, h, parent, depth, background, pid;
        boolean mapped, editor, painted;
        int[] pixels;
        CursorFont.Cursor cursor;
        final Map<Integer, Prop> props = new HashMap<>();
        final Map<Client, Integer> listeners = new HashMap<>();
        Surface(int w, int h, int depth, int parent) {
            this.w = w;
            this.h = h;
            this.depth = depth;
            this.parent = parent;
        }
    }
    private static final class Prop {
        int type, format;
        byte[] data;
        Prop(int t, int f, byte[] d) {
            type = t;
            format = f;
            data = d;
        }
    }
    private final Map<Integer, Surface> surfaces = new LinkedHashMap<>();
    private final Set<Integer> fonts = new HashSet<>(), cursorFontGCs = new HashSet<>();
    private final Map<Integer, CursorFont.Cursor> glyphCursors = new HashMap<>();
    private final Set<Integer> colormaps = new HashSet<>(), cursors = new HashSet<>();
    // A missing clip covers the entire drawable. An empty list disables drawing.
    private final Map<Integer, int[]> clips = new HashMap<>();
    private static boolean inside(int[] boxes, int x, int y) {
        if (boxes == null)
            return true;
        for (int i = 0; i < boxes.length; i += 4)
            if (x >= boxes[i] && y >= boxes[i + 1] && x < boxes[i + 2] && y < boxes[i + 3])
                return true;
        return false;
    }
    private final Map<Integer, Integer> colors = new HashMap<>(), owners = new HashMap<>();
    private final List<String> atoms = new ArrayList<>(Arrays.asList(
        ("NONE PRIMARY SECONDARY ARC ATOM BITMAP CARDINAL COLORMAP CURSOR CUT_BUFFER0 CUT_BUFFER1 "
         + "CUT_BUFFER2 CUT_BUFFER3 CUT_BUFFER4 CUT_BUFFER5 CUT_BUFFER6 CUT_BUFFER7 DRAWABLE FONT INTEGER "
         + "PIXMAP POINT RECTANGLE RESOURCE_MANAGER RGB_COLOR_MAP RGB_BEST_MAP RGB_BLUE_MAP RGB_DEFAULT_MAP "
         + "RGB_GRAY_MAP RGB_GREEN_MAP RGB_RED_MAP STRING VISUALID WINDOW WM_COMMAND WM_HINTS "
         + "WM_CLIENT_MACHINE WM_ICON_NAME WM_ICON_SIZE WM_NAME WM_NORMAL_HINTS WM_SIZE_HINTS WM_ZOOM_HINTS "
         + "MIN_SPACE NORM_SPACE MAX_SPACE END_SPACE SUPERSCRIPT_X SUPERSCRIPT_Y SUBSCRIPT_X SUBSCRIPT_Y "
         + "UNDERLINE_POSITION UNDERLINE_THICKNESS STRIKEOUT_ASCENT STRIKEOUT_DESCENT ITALIC_ANGLE X_HEIGHT "
         + "QUAD_WIDTH WEIGHT POINT_SIZE RESOLUTION COPYRIGHT NOTICE FONT_NAME FAMILY_NAME FULL_NAME "
         + "CAP_HEIGHT WM_CLASS WM_TRANSIENT_FOR")
            .split(" ")));
    public volatile int focus = ROOT;
    private int mouseX = 100, mouseY = 100, state;
    private int grabbed = ROOT;
    private final byte[] down = new byte[32];
    private long propertyBytes;
    private static ByteBuffer buf(int n) {
        return ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN);
    }
    private static int u(ByteBuffer b, int i) {
        return Short.toUnsignedInt(b.getShort(i));
    }
    private static int pad(int n) {
        return (n + 3) & ~3;
    }
    private static int now() {
        return (int) (System.nanoTime() / 1000000);
    }
    private static ByteBuffer event(int code, int detail) {
        return buf(32).put((byte) code).put((byte) detail).putShort((short) 0);
    }
    public SoftX11(byte[] cookie) {
        secret = cookie.clone();
        Surface root = new Surface(W, H, 24, 0);
        root.mapped = true;
        surfaces.put(ROOT, root);
    }
    private int[] pixels(Surface s) {
        if (s.pixels == null) {
            long total = (long) s.w * s.h;
            for (Surface tmp : surfaces.values())
                if (tmp.pixels != null)
                    total += tmp.pixels.length;
            if (total > 6000000)
                throw new IllegalStateException();
            s.pixels = new int[s.w * s.h];
            Arrays.fill(s.pixels, s.background);
        }
        return s.pixels;
    }
    private void remove(int id) {
        Surface s = surfaces.remove(id);
        if (s != null && s.mapped) revision++;
        if (s != null)
            for (Prop p : s.props.values()) propertyBytes -= p.data.length;
        releaseWindow(id);
    }
    private void releaseWindow(int id) {
        if (focus == id) focus = ROOT;
        if (liveEditor == id) liveEditor = 0;
        if (grabbed == id) {
            grabbed = ROOT;
            state &= ~256;
        }
    }
    private boolean accepts(Surface s, int mask) {
        if (s == null || !s.mapped || s.parent != ROOT) return false;
        for (int selected : s.listeners.values())
            if ((selected & mask) != 0) return true;
        return false;
    }
    // Auxiliary windows and pointer warps must not steal the keyboard focus.
    private int keyboardTarget() {
        if (accepts(surfaces.get(focus), 1)) return focus;
        int target = ROOT;
        for (Map.Entry<Integer, Surface> entry : surfaces.entrySet()) {
            Surface s = entry.getValue();
            if (accepts(s, 1) && s.w >= 80 && s.h >= 40) target = entry.getKey();
        }
        return target;
    }
    private void notifyWindow(int id, int mask, ByteBuffer b) throws IOException {
        Surface s = surfaces.get(id);
        boolean input = b.get(0) >= 2 && b.get(0) <= 5;
        boolean sent = false;
        if (s != null) {
            var listeners = s.listeners.entrySet().iterator();
            while (listeners.hasNext()) {
                Map.Entry<Client, Integer> e = listeners.next();
                if ((e.getValue() & mask) == 0) continue;
                try {
                    e.getKey().send(b);
                    sent = true;
                    if (input) queued.incrementAndGet();
                } catch (IOException closed) {
                    // A stale recipient must not tear down the requesting connection.
                    if (!(e.getKey().out instanceof X11Output)) transportErrors.incrementAndGet();
                    listeners.remove();
                }
            }
        }
        if (input && !sent) missing.incrementAndGet();
    }
    public synchronized boolean visible() {
        return active() != ROOT;
    }
    private int active() {
        int id = ROOT;
        for (Map.Entry<Integer, Surface> e : surfaces.entrySet()) {
            Surface s = e.getValue();
            if (s.mapped && s.parent == ROOT && s.w >= 80 && s.h >= 40)
                id = e.getKey();
        }
        return id;
    }
    public synchronized boolean frame(int[] dest) {
        Arrays.fill(dest, 0xff141128);
        boolean visible = false;
        for (Surface s : surfaces.values()) {
            if (!s.mapped || s.parent != ROOT || s.w < 2 || s.h < 2)
                continue;
            if (s.w >= 80 && s.h >= 40)
                visible = true;
            if (s.pixels == null)
                continue;
            int x0 = Math.max(0, -s.x), x1 = Math.min(s.w, W - s.x);
            for (int y = Math.max(0, -s.y); y < Math.min(s.h, H - s.y); y++)
                for (int x = x0; x < x1; x++)
                    dest[(y + s.y) * W + x + s.x] = 0xff000000 | s.pixels[y * s.w + x];
        }
        return visible;
    }
    // Request the normal Wine save/close dialog rather than cancelling the session.
    public synchronized boolean closeEditor() throws IOException {
        int protocols = atoms.indexOf("WM_PROTOCOLS"), delete = atoms.indexOf("WM_DELETE_WINDOW");
        if (protocols < 0 || delete < 0) return false;
        int id = keyboardTarget();
        if (id == ROOT) id = active();
        Surface win = surfaces.get(id);
        if (win == null || !win.editor) return false;
        for (Client client : win.listeners.keySet()) {
            if (client.owns(id)) {
                client.send(event(33 | 128, 32).putInt(id).putInt(protocols).putInt(delete).putInt(now()));
                return true;
            }
        }
        return false;
    }

    public synchronized void chord(int key, int... modifiers) throws IOException {
        int count = 0;
        try {
            for (int m : modifiers) {
                input(2, m, 0, 0);
                count++;
            }
            input(2, key, 0, 0);
            input(3, key, 0, 0);
        } finally {
            while (count > 0) input(3, modifiers[--count], 0, 0);
        }
    }

    private int pointerTarget(int mask) {
        int target = ROOT;
        for (Map.Entry<Integer, Surface> entry : surfaces.entrySet()) {
            Surface s = entry.getValue();
            if (accepts(s, mask) && s.w > 1 && s.h > 1 &&
                mouseX >= s.x && mouseX < s.x + s.w && mouseY >= s.y && mouseY < s.y + s.h)
                target = entry.getKey();
        }
        return target;
    }

    public synchronized void releaseTouch() throws IOException {
        if (grabbed != ROOT) input(5, 1, mouseX, mouseY);
    }

    public synchronized void input(int type, int code, int x, int y) throws IOException {
        int id;
        if (type >= 4) {
            mouseX = Math.max(0, Math.min(W - 1, x));
            mouseY = Math.max(0, Math.min(H - 1, y));
            if (type == 4) {
                grabbed = pointerTarget(4);
                inputWindow = grabbed == ROOT ? 0 : grabbed;
                if (grabbed == ROOT) { missing.incrementAndGet(); return; }
                // Resolve once. Wine must not see motion on the previously focused window,
                // or lose the selected XID between motion and press on another thread.
                input(6, 0, mouseX, mouseY);
                clicks.incrementAndGet();
            }
            id = grabbed == ROOT ? pointerTarget(64) : grabbed;
            if (type == 5 && grabbed == ROOT) return;
            if (type == 5) grabbed = ROOT;
        } else {
            if (code < 8 || code > 255) return;
            id = keyboardTarget();
        }
        int bit = type >= 4 ? 256 : code == 37 ? 4 : code == 50 ? 1 :
            code == 64 ? 8 : code == 133 ? 64 : 0;
        int previous = state;
        if (type == 2 || type == 4) state |= bit;
        if (type == 3 || type == 5) state &= ~bit;
        if (type == 2) {
            down[code >> 3] |= 1 << (code & 7);
            keyPresses.incrementAndGet();
        }
        if (type == 3) down[code >> 3] &= ~(1 << (code & 7));
        if (id == ROOT || !surfaces.containsKey(id)) {
            if (type != 6) missing.incrementAndGet();
            return;
        }
        Surface win = surfaces.get(id);
        if (focus != id && (type == 4 || type == 2)) {
            focus = id;
            notifyWindow(id, 1 << 21, event(9, 3).putInt(id));
        }
        ByteBuffer b = event(type, code)
                           .putInt(now())
                           .putInt(ROOT)
                           .putInt(id)
                           .putInt(0)
                           .putShort((short) mouseX)
                           .putShort((short) mouseY)
                           .putShort((short) (mouseX - win.x))
                           .putShort((short) (mouseY - win.y))
                           .putShort((short) previous)
                           .put((byte) 1);
        int motionMask = (previous & 256) != 0 ? 0x2140 : 0x40;
        notifyWindow(id, type == 6 ? motionMask : 1 << (type - 2), b);
    }
    private static final String LOW = "1234567890-=  qwertyuiop[]  asdfghjkl;'\u0060 \\zxcvbnm,./";
    private static final String HIGH = "!@#$%^&*()_+  QWERTYUIOP{}  ASDFGHJKL:\"~ |ZXCVBNM<>?";
    public static int key(int c) {
        if (c == 32)
            return 65;
        int i = LOW.indexOf(c);
        if (i >= 0)
            return i + 10;
        i = HIGH.indexOf(c);
        return i >= 0 ? -(i + 10) : 0;
    }
    private static int sym(int k, boolean upper) {
        if (k >= 67 && k <= 76) return 0xffbe + k - 67;
        switch (k) {
            case 95: return 0xffc8;
            case 96: return 0xffc9;
            case 107: return 0xff61;
            case 110: return 0xff50;
            case 112: return 0xff55;
            case 115: return 0xff57;
            case 117: return 0xff56;
            case 118: return 0xff63;
            case 133: return 0xffeb;
            case 9:
                return 0xff1b;
            case 22:
                return 0xff08;
            case 23:
                return 0xff09;
            case 36:
                return 0xff0d;
            case 37:
                return 0xffe3;
            case 50:
                return 0xffe1;
            case 62:
                return 0xffe2;
            case 64:
                return 0xffe9;
            case 65:
                return 32;
            case 111:
                return 0xff52;
            case 113:
                return 0xff51;
            case 114:
                return 0xff53;
            case 116:
                return 0xff54;
            case 119:
                return 0xffff;
            default:
                return k >= 10 && k < 10 + LOW.length() ? (upper ? HIGH : LOW).charAt(k - 10) : 0;
        }
    }
    public void serve(InputStream in, OutputStream out) throws IOException {
        serve(in, out, 0);
    }
    public void serve(InputStream in, OutputStream out, int pid) throws IOException {
        Client c = new Client(out, pid);
        try {
            c.run(new DataInputStream(in));
        } finally {
            synchronized (this) {
                for (Surface s : surfaces.values()) s.listeners.remove(c);
                for (int i : new ArrayList<>(surfaces.keySet()))
                    if (c.owns(i))
                        remove(i);
                fonts.removeIf(c::owns);
                cursorFontGCs.removeIf(c::owns);
                glyphCursors.keySet().removeIf(c::owns);
                colors.keySet().removeIf(c::owns);
                clips.keySet().removeIf(c::owns);
                colormaps.removeIf(c::owns);
                cursors.removeIf(c::owns);
                owners.values().removeIf(c::owns);
            }
        }
    }
    private final class Client {
        final int base = next.getAndIncrement() << 20;
        int seq;
        final OutputStream out;
        final int pid;
        Client(OutputStream out, int pid) {
            this.pid = pid;
            this.out = out;
        }
        boolean owns(int id) {
            return (id & 0xfff00000) == base;
        }
        ByteBuffer reply(int extra, int data) {
            return buf(32 + pad(extra))
                .put((byte) 1)
                .put((byte) data)
                .putShort((short) seq)
                .putInt(pad(extra) / 4);
        }
        void send(ByteBuffer b) throws IOException {
            b.putShort(2, (short) seq);
            out.write(b.array());
            out.flush();
        }
        void run(DataInputStream in) throws IOException {
            if (base <= 0)
                return;
            byte[] setup = new byte[48];
            in.readFully(setup);
            if (setup[0] != 108 || setup[2] != 11 || setup[6] != 18 || setup[8] != 16
                || !MessageDigest.isEqual(secret, Arrays.copyOfRange(setup, 32, 48)))
                return;
            ByteBuffer b = buf(136);
            b.put((byte) 1)
                .put((byte) 0)
                .putShort((short) 11)
                .putShort((short) 0)
                .putShort((short) 32)
                .putInt(1)
                .putInt(base)
                .putInt(0xfffff)
                .putInt(0)
                .putShort((short) 8)
                .putShort((short) 65535)
                .put(new byte[] {1, 2, 0, 0, 32, 32, 8, (byte) 255})
                .putInt(0)
                .put("EasyExe ".getBytes(StandardCharsets.US_ASCII))
                .put(new byte[] {1, 1, 32, 0, 0, 0, 0, 0, 24, 32, 32, 0, 0, 0, 0, 0})
                .putInt(ROOT)
                .putInt(CMAP)
                .putInt(0xffffff)
                .putInt(0)
                .putInt(0)
                .putShort((short) W)
                .putShort((short) H)
                .putShort((short) 271)
                .putShort((short) 190)
                .putShort((short) 1)
                .putShort((short) 1)
                .putInt(VISUAL)
                .put(new byte[] {0, 0, 24, 1})
                .putInt(0x10018)
                .putInt(0)
                .putInt(VISUAL)
                .putInt(0x1000804)
                .putInt(0xff0000)
                .putInt(0xff00)
                .putInt(0xff)
                .putInt(0);
            out.write(b.array());
            out.flush();
            accepted.incrementAndGet();
            while (true) {
                int op = in.read();
                if (op < 0)
                    return;
                int detail = in.readUnsignedByte(),
                    len = Short.toUnsignedInt(Short.reverseBytes(in.readShort())) * 4;
                if (len < 4)
                    return;
                ByteBuffer req = buf(len);
                in.readFully(req.array(), 4, len - 4);
                synchronized (SoftX11.this) {
                    seq++;
                    lastOp = op;
                    requests.incrementAndGet();
                    try {
                        request(op, detail, req);
                        if (op == 7 || op == 8 || op == 10 || op == 12 || op == 61 ||
                            op == 62 || op == 70 || op == 72) revision++;
                    } catch (RuntimeException ex) {
                        error(op, 16);
                    }
                }
            }
        }
        boolean freeId(int id) {
            return owns(id) && !surfaces.containsKey(id) && !colors.containsKey(id) &&
                !fonts.contains(id) && !cursors.contains(id) && !colormaps.contains(id);
        }
        void error(int op, int code) throws IOException { error(op, code, 0); }
        void error(int op, int code, int resource) throws IOException {
            errorCode = code;
            errorResource = resource;
            errorPid = pid;
            errorSequence = seq & 65535;
            lastError = op;
            errors.incrementAndGet();
            send(event(0, code).putInt(resource).putShort((short) 0).put((byte) op));
        }
        int value(ByteBuffer b, int start, int mask, int bit) {
            return b.getInt(start + 4 * Integer.bitCount(mask & ((1 << bit) - 1)));
        }
        void attributes(Surface s, ByteBuffer b, int pos) {
            int mask = b.getInt(pos);
            if ((mask & 2) != 0)
                s.background = value(b, pos + 4, mask, 1);
            if ((mask & (1 << 14)) != 0)
                s.cursor = glyphCursors.get(value(b, pos + 4, mask, 14));
            if ((mask & 2048) != 0)
                s.listeners.put(this, value(b, pos + 4, mask, 11));
        }
        void request(int op, int d, ByteBuffer b) throws IOException {
            int n = b.capacity(), id = n >= 8 ? b.getInt(4) : 0, other = n >= 12 ? b.getInt(8) : 0;
            Surface s = surfaces.get(id);
            int w, h, x, y, mask;
            switch (op) {
                case 1:
                case 53:
                    if (!freeId(id) || surfaces.size() >= 2048) {
                        error(op, 14, id);
                        break;
                    }
                    w = u(b, op == 1 ? 16 : 12);
                    h = u(b, op == 1 ? 18 : 14);
                    if (w < 1 || h < 1 || w > 8192 || h > 8192) {
                        error(op, 2);
                        break;
                    }
                    s = new Surface(w, h, d == 0 ? 24 : d, op == 1 ? other : 0);
                    if (op == 1) {
                        s.pid = pid;
                        s.x = b.getShort(12);
                        s.y = b.getShort(14);
                        attributes(s, b, 28);
                    }
                    surfaces.put(id, s);
                    if (op == 1) SoftX11.this.notifyAll();
                    break;
                case 2:
                    // Wine can select events over a different connection from the creator.
                    if (s == null && !owns(id)) {
                        long deadline = System.nanoTime() + 200_000_000L;
                        while (s == null) {
                            long left = deadline - System.nanoTime();
                            if (left <= 0) break;
                            try {
                                SoftX11.this.wait(Math.max(1L, left / 1_000_000L));
                            } catch (InterruptedException stop) {
                                Thread.currentThread().interrupt();
                                throw new IOException(stop);
                            }
                            s = surfaces.get(id);
                        }
                    }
                    if (s == null) {
                        error(op, 3, id); // BadWindow
                        break;
                    }
                    attributes(s, b, 8);
                    break;
                case 3:
                    if (s == null) {
                        error(op, 3);
                        break;
                    }
                    int allMasks = 0;
                    for (int selected : s.listeners.values()) allMasks |= selected;
                    send(reply(12, 0)
                             .putInt(VISUAL)
                             .putShort((short) 1)
                             .put((byte) 0)
                             .put((byte) 1)
                             .putInt(-1)
                             .putInt(0)
                             .put(new byte[] {0, 1, (byte) (s.mapped ? 2 : 0), 0})
                             .putInt(CMAP)
                             .putInt(allMasks)
                             .putInt(s.listeners.getOrDefault(this, 0)));
                    break;
                case 4:
                case 54:
                    if (owns(id))
                        remove(id);
                    break;
                case 7:
                    if (s == null || !surfaces.containsKey(other)) {
                        error(op, 3, s == null ? id : other);
                        break;
                    }
                    if (s.parent != other) releaseWindow(id);
                    s.parent = other;
                    s.x = b.getShort(12);
                    s.y = b.getShort(14);
                    observe(id, s);
                    break;
                case 8:
                case 10:
                    if (s == null) {
                        error(op, 3);
                        break;
                    }
                    if (s.mapped == (op == 8)) break;
                    s.mapped = op == 8;
                    if (!s.mapped) releaseWindow(id);
                    observe(id, s);
                    notifyWindow(id, 1 << 17, event(s.mapped ? 19 : 18, 0).putInt(id).putInt(id));
                    if (s.mapped) {
                        notifyWindow(id, 1 << 15,
                            event(12, 0).putInt(id).putInt(0).putShort((short) s.w).putShort((short) s.h));
                        if (s.w >= 80 && s.h >= 40 && accepts(s, 1)) {
                            focus = id;
                            notifyWindow(id, 1 << 21, event(9, 3).putInt(id));
                        }
                    }
                    break;
                case 12:
                    mask = u(b, 8);
                    if ((mask & 1) != 0)
                        s.x = (short) value(b, 12, mask, 0);
                    if ((mask & 2) != 0)
                        s.y = (short) value(b, 12, mask, 1);
                    w = (mask & 4) == 0 ? s.w : value(b, 12, mask, 2);
                    h = (mask & 8) == 0 ? s.h : value(b, 12, mask, 3);
                    if (w < 1 || h < 1 || w > 8192 || h > 8192) {
                        error(op, 2);
                        break;
                    }
                    boolean resized = w != s.w || h != s.h;
                    if (resized) {
                        s.pixels = null;
                        s.painted = false;
                    }
                    s.w = w;
                    s.h = h;
                    observe(id, s);
                    notifyWindow(id, 1 << 17,
                        event(22, 0)
                            .putInt(id)
                            .putInt(id)
                            .putInt(0)
                            .putShort((short) s.x)
                            .putShort((short) s.y)
                            .putShort((short) w)
                            .putShort((short) h));
                    if (s.mapped && resized)
                        notifyWindow(id, 1 << 15,
                            event(12, 0).putInt(id).putInt(0).putShort((short) w).putShort((short) h));
                    break;
                case 14:
                    if (s == null) {
                        error(op, 9);
                        break;
                    }
                    send(reply(0, s.depth)
                             .putInt(ROOT)
                             .putShort((short) s.x)
                             .putShort((short) s.y)
                             .putShort((short) s.w)
                             .putShort((short) s.h));
                    break;
                case 15:
                    List<Integer> children = new ArrayList<>();
                    for (Map.Entry<Integer, Surface> e : surfaces.entrySet())
                        if (e.getValue().parent == id)
                            children.add(e.getKey());
                    ByteBuffer tree = reply(children.size() * 4, 0)
                                          .putInt(ROOT)
                                          .putInt(s.parent)
                                          .putShort((short) children.size());
                    tree.position(32);
                    for (int child : children) tree.putInt(child);
                    send(tree);
                    break;
                case 16:
                    String name = new String(b.array(), 8, u(b, 4), StandardCharsets.ISO_8859_1);
                    int atom = atoms.indexOf(name);
                    if (atom < 0 && d == 0 && atoms.size() < 4096 && name.length() < 512) {
                        atom = atoms.size();
                        atoms.add(name);
                    }
                    send(reply(0, 0).putInt(Math.max(atom, 0)));
                    break;
                case 17:
                    byte[] label = atoms.get(id).getBytes(StandardCharsets.ISO_8859_1);
                    ByteBuffer result = reply(label.length, 0).putShort((short) label.length);
                    result.position(32);
                    send(result.put(label));
                    break;
                case 18:
                case 19:
                    Prop old = s.props.get(other);
                    if (op == 18) {
                        int fmt = b.get(16) & 255, bytes = Math.multiplyExact(b.getInt(20), fmt / 8);
                        if (bytes < 0 || bytes > n - 24 || propertyBytes + bytes > 4194304) {
                            error(op, 11);
                            break;
                        }
                        byte[] data = Arrays.copyOfRange(b.array(), 24, 24 + bytes);
                        s.props.put(other, new Prop(b.getInt(12), fmt, data));
                        propertyBytes += bytes;
                    } else
                        s.props.remove(other);
                    if (other == 67) { // WM_CLASS, never record the title or document name.
                        s.editor = op == 18 && editorClass(s.props.get(other).data);
                        observe(id, s);
                    }
                    if (old != null)
                        propertyBytes -= old.data.length;
                    if (op == 18 || old != null)
                        notifyWindow(id, 1 << 22,
                            event(28, 0).putInt(id).putInt(other).putInt(now()).put((byte) (op - 18)));
                    break;
                case 20:
                    if (s == null) {
                        error(op, 3);
                        break;
                    }
                    Prop p = s.props.get(other);
                    if (p == null) {
                        send(reply(0, 0));
                        break;
                    }
                    int off = Math.multiplyExact(b.getInt(16), 4);
                    int size = (b.getInt(12) == 0 || b.getInt(12) == p.type)
                        ? (int) Math.min(p.data.length - off, 4L * b.getInt(20))
                        : 0;
                    if (off < 0 || size < 0) {
                        error(op, 2);
                        break;
                    }
                    ByteBuffer res = reply(size, p.format)
                                         .putInt(p.type)
                                         .putInt(p.data.length - off - size)
                                         .putInt(size / (p.format / 8));
                    res.position(32);
                    send(res.put(p.data, off, size));
                    break;
                case 21:
                    ByteBuffer list = reply(s.props.size() * 4, 0).putShort((short) s.props.size());
                    list.position(32);
                    for (int prop : s.props.keySet()) list.putInt(prop);
                    send(list);
                    break;
                case 22:
                    if (owners.size() < 256)
                        owners.put(other, id);
                    break;
                case 23:
                    send(reply(0, 0).putInt(owners.getOrDefault(id, 0)));
                    break;
                case 26:
                case 31:
                    send(reply(0, 0));
                    break;
                case 38:
                    send(reply(0, 1)
                             .putInt(ROOT)
                             .putInt(0)
                             .putShort((short) mouseX)
                             .putShort((short) mouseY)
                             .putShort((short) (mouseX - s.x))
                             .putShort((short) (mouseY - s.y))
                             .putShort((short) state));
                    break;
                case 40:
                    Surface dest = surfaces.get(other);
                    send(reply(0, 1)
                             .putInt(0)
                             .putShort((short) (s.x - dest.x + b.getShort(12)))
                             .putShort((short) (s.y - dest.y + b.getShort(14))));
                    break;
                case 41: // WarpPointer only moves the session's virtual pointer.
                    Surface destination = surfaces.get(other);
                    if ((other != 0 && destination == null) || (id != 0 && s == null)) {
                        error(op, 3);
                        break;
                    }
                    if (s != null) {
                        int left = s.x + b.getShort(12), top = s.y + b.getShort(14);
                        int right = u(b, 16) == 0 ? s.x + s.w : left + u(b, 16);
                        int bottom = u(b, 18) == 0 ? s.y + s.h : top + u(b, 18);
                        if (mouseX < left || mouseY < top || mouseX >= right || mouseY >= bottom)
                            break;
                    }
                    int ox = destination == null ? mouseX : destination.x;
                    int oy = destination == null ? mouseY : destination.y;
                    input(6, 0, Math.max(0, Math.min(W - 1, ox + b.getShort(20))),
                        Math.max(0, Math.min(H - 1, oy + b.getShort(22))));
                    break;
                case 42:
                    if (id != 0 && id != ROOT && (s == null || s.parent == 0)) error(op, 3, id);
                    else if (id != 0 && id != ROOT && !s.mapped) error(op, 8);
                    else focus = id;
                    break;
                case 43:
                    send(reply(0, 0).putInt(focus));
                    break;
                case 44:
                    send(reply(8, 0).put(down));
                    break;
                case 45: // OpenFont is a void request. A reply would desynchronize Xlib.
                    if (n < 12 || n != 12 + pad(u(b, 8))) { error(op, 16); break; }
                    if (!freeId(id)) { error(op, 14, id); break; }
                    if (CursorFont.INSTANCE == null || !CursorFont.matches(b, 12, u(b, 8))) {
                        error(op, 15); // BadName
                        break;
                    }
                    if (fonts.size() >= 256) { error(op, 11); break; }
                    fonts.add(id);
                    lastFont = id;
                    lastFontPid = pid;
                    fontOpens++;
                    break;
                case 46:
                    if (n != 8) error(op, 16);
                    else if (!fonts.remove(id)) error(op, 7, id);
                    break;
                case 47:
                    if (n != 8) error(op, 16);
                    else if (!fonts.contains(id) && !cursorFontGCs.contains(id)) error(op, 7, id);
                    else send(CursorFont.INSTANCE.info(reply(28 + 12 * CursorFont.COUNT, 0), false));
                    break;
                case 49:
                case 50:
                    if (n < 8 || n != 8 + pad(u(b, 6))) { error(op, 16); break; }
                    boolean found = u(b, 4) > 0 && CursorFont.INSTANCE != null &&
                        CursorFont.matches(b, 8, u(b, 6));
                    int len = CursorFont.NAME.length;
                    if (op == 49) {
                        ByteBuffer names = reply(found ? len + 1 : 0, 0).putShort((short)(found ? 1 : 0));
                        if (found) {
                            names.position(32);
                            names.put((byte)len).put(CursorFont.NAME);
                        }
                        send(names);
                    } else {
                        if (found) send(CursorFont.INSTANCE.info(reply(28 + len, len), true));
                        send(reply(28, 0)); // terminator, including for an empty match
                    }
                    break;
                case 52:
                case 98:
                case 99:
                case 106:
                case 108:
                case 110:
                    send(reply(0, 0));
                    break;
                case 55:
                case 56:
                    if (op == 55 && !freeId(id)) { error(op, 14, id); break; }
                    if (op == 55 && colors.size() >= 4096) { error(op, 11); break; }
                    if (op == 56 && !colors.containsKey(id)) { error(op, 13, id); break; }
                    mask = b.getInt(op == 55 ? 12 : 8);
                    if ((mask & (1 << 14)) != 0) {
                        int fid = value(b, op == 55 ? 16 : 12, mask, 14);
                        if (!fonts.contains(fid)) { error(op, 7, fid); break; }
                        cursorFontGCs.add(id);
                    }
                    if ((mask & (1 << 19)) != 0)
                        clips.remove(id);
                    if ((mask & 4) != 0 || op == 55)
                        colors.put(id, (mask & 4) == 0 ? 0 : value(b, op == 55 ? 16 : 12, mask, 2));
                    break;
                case 59: // SetClipRectangles
                    if (!colors.containsKey(id) || !owns(id)) {
                        error(op, 13);
                        break;
                    }
                    if (n < 12 || (n - 12) % 8 != 0 || n > 12 + 8 * 128) {
                        error(op, 16);
                        break;
                    }
                    int[] boxes = new int[(n - 12) / 2];
                    for (int i = 0; i < boxes.length; i += 4) {
                        int offsetRect = 12 + 2 * i;
                        boxes[i] = b.getShort(8) + b.getShort(offsetRect);
                        boxes[i + 1] = b.getShort(10) + b.getShort(offsetRect + 2);
                        boxes[i + 2] = boxes[i] + u(b, offsetRect + 4);
                        boxes[i + 3] = boxes[i + 1] + u(b, offsetRect + 6);
                    }
                    clips.put(id, boxes);
                    break;
                case 60:
                    cursorFontGCs.remove(id);
                    colors.remove(id);
                    clips.remove(id);
                    break;
                case 61:
                case 70:
                    int color = op == 61 ? s.background : colors.getOrDefault(other, 0);
                    int[] raster = pixels(s), clip = op == 61 ? null : clips.get(other);
                    for (int pos = op == 61 ? 8 : 12; pos + 8 <= n; pos += 8) {
                        x = b.getShort(pos);
                        y = b.getShort(pos + 2);
                        w = u(b, pos + 4);
                        h = u(b, pos + 6);
                        int left = Math.max(0, x), right = op == 61 && w == 0 ? s.w : Math.min(s.w, x + w);
                        for (int j = Math.max(0, y);
                             left < right && j < Math.min(s.h, op == 61 && h == 0 ? s.h : y + h); j++)
                            if (clip == null)
                                Arrays.fill(raster, j * s.w + left, j * s.w + right, color);
                            else
                                for (int i = left; i < right; i++)
                                    if (inside(clip, i, j))
                                        raster[j * s.w + i] = color;
                    }
                    break;
                case 62:
                    Surface to = surfaces.get(other);
                    int[] from = pixels(s), into = pixels(to), copyClip = clips.get(b.getInt(12));
                    w = u(b, 24);
                    h = u(b, 26);
                    x = b.getShort(16);
                    y = b.getShort(18);
                    int dx = b.getShort(20), dy = b.getShort(22);
                    int start = Math.max(0, Math.max(-x, -dx)),
                        end = Math.min(w, Math.min(s.w - x, to.w - dx));
                    for (int j = 0; end > start && j < h; j++) {
                        int row = dy > y ? h - j - 1 : j;
                        if (y + row >= 0 && y + row < s.h && dy + row >= 0 && dy + row < to.h) {
                            int src = (y + row) * s.w + x, dst = (dy + row) * to.w + dx;
                            if (copyClip == null)
                                System.arraycopy(from, src + start, into, dst + start, end - start);
                            else
                                for (int k = start; k < end; k++) {
                                    int i = dx > x ? end - 1 - k + start : k;
                                    if (inside(copyClip, dx + i, dy + row))
                                        into[dst + i] = from[src + i];
                                }
                        }
                    }
                    break;
                case 72:
                case 73:
                    boolean put = op == 72;
                    int pos = 12;
                    w = u(b, pos);
                    h = u(b, pos + 2);
                    x = b.getShort(put ? 16 : 8);
                    y = b.getShort(put ? 18 : 10);
                    boolean mono = s.depth == 1;
                    int stride = mono ? pad((w + 7) / 8) : w * 4;
                    if (w == 0 || h == 0 || (long) stride * h > (put ? n - 24 : 4194304)) {
                        error(op, 2);
                        break;
                    }
                    int[] image = pixels(s), imageClip = put ? clips.get(other) : null;
                    ByteBuffer io = put ? b : reply(stride * h, s.depth).putInt(s.parent == 0 ? 0 : VISUAL);
                    for (int j = Math.max(0, -y); j < Math.min(h, s.h - y); j++)
                        for (int i = Math.max(0, -x); i < Math.min(w, s.w - x); i++) {
                            if (!inside(imageClip, x + i, y + j))
                                continue;
                            int index = (j + y) * s.w + x + i,
                                offset = (put ? 24 : 32) + j * stride + (mono ? i / 8 : i * 4);
                            if (put) {
                                image[index] = mono ? (io.get(offset) >> (i % 8)) & 1 : io.getInt(offset);
                                s.painted = true;
                            } else if (mono)
                                io.put(offset, (byte) (io.get(offset) | ((image[index] & 1) << (i % 8))));
                            else
                                io.putInt(offset, image[index]);
                        }
                    if (put) {
                        observe(id, s);
                        images.incrementAndGet();
                    } else
                        send(io);
                    break;
                case 78:
                    // TrueColor uses fixed RGB masks and no mutable color cells.
                    if (!freeId(id)) { error(op, 14, id); break; }
                    if (b.getInt(12) != VISUAL || colormaps.size() >= 256) {
                        error(op, 8);
                        break;
                    }
                    colormaps.add(id);
                    break;
                case 79:
                    colormaps.remove(id);
                    break;
                case 81:
                case 82:
                    break; // always installed, direct color
                case 91:
                    int nc = (n - 8) / 4;
                    ByteBuffer rgb = reply(8 * nc, 0).putShort((short) nc);
                    rgb.position(32);
                    for (int i = 0; i < nc; i++) {
                        int c = b.getInt(8 + 4 * i);
                        for (int shift = 16; shift >= 0; shift -= 8)
                            rgb.putShort((short) (((c >> shift) & 255) * 257));
                        rgb.putShort((short) 0);
                    }
                    send(rgb);
                    break;
                case 93:
                case 94: // CreateGlyphCursor: keep source/mask alive independently of the FIDs.
                    if (n != 32) { error(op, 16); break; }
                    if (!freeId(id)) { error(op, 14, id); break; }
                    if (cursors.size() >= 512) { error(op, 11); break; }
                    if (op == 94) {
                        int maskFont = b.getInt(12), glyph = u(b, 16), maskGlyph = u(b, 18);
                        if (!fonts.contains(other)) { error(op, 7, other); break; }
                        if (maskFont != 0 && !fonts.contains(maskFont)) { error(op, 7, maskFont); break; }
                        if (glyph >= CursorFont.COUNT) { error(op, 2, glyph); break; }
                        if (maskFont != 0 && maskGlyph >= CursorFont.COUNT) { error(op, 2, maskGlyph); break; }
                        CursorFont.Glyph[] glyphs = CursorFont.INSTANCE.glyphs;
                        glyphCursors.put(id, new CursorFont.Cursor(glyphs[glyph],
                            maskFont == 0 ? null : glyphs[maskGlyph], b));
                        lastGlyph = glyph;
                        cursorCreates++;
                    }
                    cursors.add(id);
                    break;
                case 95:
                    if (n != 8) error(op, 16);
                    else if (!cursors.remove(id)) error(op, 6, id);
                    else glyphCursors.remove(id);
                    break;
                case 96:
                    break; // Android supplies the pointer.
                case 25:
                    int target = id == 1 ? focus : id;
                    ByteBuffer forwarded = buf(32).put(b.array(), 12, 32);
                    forwarded.put(0, (byte) (forwarded.get(0) | 128));
                    if (other != 0)
                        notifyWindow(target, other, forwarded);
                    else {
                        Surface t = surfaces.get(target);
                        if (t != null)
                            for (Client c : t.listeners.keySet())
                                if (c.owns(target))
                                    c.send(forwarded);
                    }
                    break;
                case 24:
                    // No host clipboard. Notify the requestor that conversion was unavailable.
                    send(event(31, 0)
                             .putInt(b.getInt(20))
                             .putInt(id)
                             .putInt(other)
                             .putInt(b.getInt(12))
                             .putInt(0));
                    break;
                case 83:
                    send(reply(4, 0).putShort((short) 1).putInt(32, CMAP));
                    break;
                case 84:
                    send(reply(0, 0)
                             .putLong(b.getLong(8))
                             .putInt((b.get(9) & 255) << 16 | (b.get(11) & 255) << 8 | (b.get(13) & 255)));
                    break;
                case 97:
                    send(reply(0, 0).putInt(other));
                    break;
                case 101:
                    int keys = b.get(5) & 255;
                    ByteBuffer keyboard = reply(keys * 8, 2);
                    keyboard.position(32);
                    for (int k = 0; k < keys; k++)
                        keyboard.putInt(sym(k + (b.get(4) & 255), false))
                            .putInt(sym(k + (b.get(4) & 255), true));
                    send(keyboard);
                    break;
                case 103:
                    send(reply(20, 1));
                    break;
                case 117:
                    send(reply(8, 5).putInt(32, 0x04030201).put(36, (byte) 5));
                    break;
                case 119:
                    send(reply(8, 1).put(32, (byte) 50).put(34, (byte) 37).put(35, (byte) 64).put(38, (byte) 133));
                    break;
                case 27:
                case 32:
                case 35:
                case 36:
                case 37:
                case 127:
                    break;
                default:
                    error(op, 1);
            }
        }
    }
}
