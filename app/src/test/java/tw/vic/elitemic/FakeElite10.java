package tw.vic.elitemic;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Answers like an Elite 10 with firmware 4.6.0. The equalizer reply is a published hardware capture. */
final class FakeElite10 implements JabraLink.Source {
    static final int[] CAPTURED_EQ = {5,0,0, 0x1e,0,0xb4,1,0x0e,6,0xc2, 0x18,2,0xee,0xff,0x8a,6,0x76, 0x18,0x0b,0xb8,0,0,6,0x29,
        0x18,0x2e,0xe0,0,0,6,0x3d, 0x28,0x59,0x10,0,0,8,0x28};
    int product = JabraState.ELITE_10, mode = 4, strengthRaw = 1, sleep = 3, voice = 1, pause = 1;
    int[] battery = {0x80,90,0,0,2, 0x15,0,80, 5,0,85};
    byte[] eq = Gnp.bytes(CAPTURED_EQ);
    final Map<Integer,Integer> buttons = new TreeMap<>();
    final List<String> writes = Collections.synchronizedList(new ArrayList<>());
    final Set<Integer> silent = new HashSet<>();
    boolean ignoreWrites, splitReplies;
    IOException unreachable;
    private volatile Line line = new Line();

    FakeElite10() {
        int[][] music = {{0,0,5},{0,1,4},{0,2,0},{1,0,1},{1,1,2},{1,2,3}};
        for (int[] b : music) buttons.put(JabraState.button(0,b[0],b[1]),b[2]);
        for (int side=0;side<2;side++) {
            buttons.put(JabraState.button(1,side,0),7); buttons.put(JabraState.button(1,side,1),6);
            buttons.put(JabraState.button(2,side,0),11); buttons.put(JabraState.button(2,side,1),9);
        }
    }
    int deadWays, busyTimes, opened; // Lines that open without answering; refusals before one opens.
    @Override public List<JabraLink.Way> ways(JabraState state, JabraLink.Trace trace) throws IOException {
        if (unreachable instanceof JabraLink.Problem) throw unreachable;
        state.name = "Jabra Elite 10";
        return List.of(way("第一條"), way("第二條"));
    }
    private JabraLink.Way way(String name) {
        return new JabraLink.Way() {
            @Override public String name() { return name; }
            @Override public JabraLink.Pipe open() throws IOException {
                opened++;
                if (unreachable != null) throw unreachable;
                if (busyTimes > 0) { busyTimes--; throw new IOException("read failed, socket might closed or timeout, read ret: -1"); }
                line = new Line(); // Every connection is a new socket, as on a phone.
                line.dead = deadWays > 0;
                if (line.dead) deadWays--;
                return line;
            }
        };
    }
    boolean isClosed() { return line.closed; }
    void close() { line.close(); }

    private final class Line implements JabraLink.Pipe {
        final BlockingQueue<Integer> toPhone = new LinkedBlockingQueue<>();
        final Gnp.Parser parser = new Gnp.Parser();
        volatile boolean closed, dead;
        @Override public InputStream in() {
            return new InputStream() {
                @Override public int read() throws IOException {
                    try { return toPhone.take(); } catch (InterruptedException e) { throw new IOException(e); }
                }
                @Override public int read(byte[] b, int off, int len) throws IOException {
                    int first = read();
                    if (first < 0) return -1;
                    b[off] = (byte) first;
                    int n = 1;
                    for (Integer next; !splitReplies && n < len && (next = toPhone.poll()) != null; ) {
                        if (next < 0) { toPhone.offer(-1); break; }
                        b[off + n++] = (byte) (int) next;
                    }
                    return n;
                }
            };
        }
        @Override public OutputStream out() {
            return new OutputStream() {
                @Override public void write(int b) { write(new byte[]{(byte) b},0,1); }
                @Override public void write(byte[] b, int off, int len) {
                    if (dead) return;
                    for (Gnp request : phoneFrames(parser,Arrays.copyOfRange(b,off,off+len))) answer(request);
                }
            };
        }
        @Override public void close() { if (!closed) { closed = true; toPhone.offer(-1); } }
    }

    // The phone's frames are addressed to 4. Swap the address so that the same parser accepts them.
    private static List<Gnp> phoneFrames(Gnp.Parser parser, byte[] bytes) {
        byte[] swapped = bytes.clone();
        swapped[0] = 9;
        return parser.feed(swapped, swapped.length);
    }
    private void send(int sequence, int kind, int topic, byte[] data) {
        for (byte b : new Gnp(9,4,sequence,kind,topic,data).encode()) line.toPhone.offer(b & 0xff);
    }
    void press(int newMode) { mode = newMode; send(0,Gnp.EVENT,0x0d4c,Gnp.bytes(9,1,newMode)); }
    private static byte[] text(String s) {
        byte[] raw = s.getBytes(java.nio.charset.StandardCharsets.UTF_8), out = new byte[raw.length + 1];
        out[0] = (byte) raw.length;
        System.arraycopy(raw,0,out,1,raw.length);
        return out;
    }
    private void answer(Gnp q) {
        if (silent.contains(q.topic)) return;
        if (q.kind == Gnp.READ) {
            byte[] value = value(q);
            if (value != null) send(q.sequence,Gnp.RESPONSE,q.topic,value);
            else { // A refusal echoes the request header.
                byte[] sent = q.encode();
                send(0x40,Gnp.RESPONSE,0xfefa,Gnp.bytes(4,9,q.sequence,sent[3],q.topic >> 8));
            }
            return;
        }
        StringBuilder log = new StringBuilder(Integer.toHexString(q.topic)).append(':');
        for (byte b : q.data) log.append(String.format(" %02x",b));
        writes.add(log.toString());
        if (!ignoreWrites) apply(q);
        byte[] sent = q.encode();
        send(0x41,Gnp.RESPONSE,0xff04,Gnp.bytes(9,q.sequence,sent[3],q.topic >> 8));
    }
    private byte[] value(Gnp q) {
        int selector = q.data.length == 0 ? -1 : Gnp.u8(q.data,0);
        switch (q.topic) {
            case 0x0211: return Gnp.bytes(product & 255, product >> 8);
            case 0x0203: return text("4.6.0");
            case 0x1202: return Gnp.bytes(battery);
            case 0x13be: return selector == 0 ? Gnp.bytes(7,4,0) : selector == 1 ? Gnp.bytes(1,mode) : selector == 2 ? Gnp.bytes(2,strengthRaw) : null;
            case 0x137d: return eq;
            case 0x1390: return Gnp.bytes(sleep);
            case 0x133a: return Gnp.bytes(voice);
            case 0x138e: return Gnp.bytes(0,pause);
            case 0x0d4c: return Gnp.bytes(0,0,3,0xd6);
            case 0x13ad: return Gnp.bytes(0,1,2);
            case 0x139a: {
                List<Integer> out = new ArrayList<>();
                for (Map.Entry<Integer,Integer> b : buttons.entrySet()) if (JabraState.context(b.getKey()) == selector)
                    out.addAll(List.of(selector,JabraState.side(b.getKey()),JabraState.gesture(b.getKey()),b.getValue()));
                int[] flat = new int[out.size()];
                for (int i=0;i<flat.length;i++) flat[i]=out.get(i);
                return Gnp.bytes(flat);
            }
            case 0x13e5: return Gnp.bytes(0);
            case 0x0d4d: return Gnp.bytes(0x10);
            default: return null;
        }
    }
    private void apply(Gnp q) {
        byte[] d = q.data;
        switch (q.topic) {
            case 0x13be: if (d[0] == 1) mode = d[1]; else if (d[0] == 2) strengthRaw = d[1]; break;
            case 0x1390: sleep = d[0]; break;
            case 0x133a: voice = d[0]; break;
            case 0x138e: pause = d[1]; break;
            case 0x139a: buttons.put(JabraState.button(d[0],d[1],d[2]),(int) d[3]); break;
            case 0x137d: for (int i=0;i<5;i++) { eq[3+7*i+3] = d[4+6*i+2]; eq[3+7*i+4] = d[4+6*i+3]; } break;
            default: break;
        }
    }
}
