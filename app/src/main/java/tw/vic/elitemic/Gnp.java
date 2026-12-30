package tw.vic.elitemic;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * One frame of the control protocol spoken by Jabra Elite earbuds over Bluetooth serial.
 * Layout and command numbers follow the public notes of the Hush (MIT) and JabraLibre projects, see NOTICE.
 */
final class Gnp {
    static final int EVENT = 0, READ = 1, WRITE = 2, RESPONSE = 3;
    private static final int EARBUDS = 4, APP = 9, ACK = 0xff, NAK = 0xfe;
    static final int MAX_DATA = 57;

    final int to, from, sequence, kind, topic;
    final byte[] data;

    Gnp(int to, int from, int sequence, int kind, int topic, byte[] data) {
        if (data.length > MAX_DATA) throw new IllegalArgumentException("frame too long");
        this.to = to;
        this.from = from;
        this.sequence = sequence;
        this.kind = kind;
        this.topic = topic;
        this.data = data;
    }
    static Gnp request(int sequence, int kind, int topic, byte[] data) {
        return new Gnp(EARBUDS, APP, sequence, kind, topic, data);
    }
    static byte[] bytes(int... values) {
        byte[] result = new byte[values.length];
        for (int i = 0; i < values.length; i++) result[i] = (byte) values[i];
        return result;
    }
    static int u8(byte[] b, int at) { return b[at] & 0xff; }
    static int u16(byte[] b, int at) { return u8(b, at) << 8 | u8(b, at + 1); }

    byte[] encode() {
        byte[] out = new byte[6 + data.length];
        out[0] = (byte) to;
        out[1] = (byte) from;
        out[2] = (byte) sequence;
        out[3] = (byte) (kind << 6 | out.length);
        out[4] = (byte) (topic >> 8);
        out[5] = (byte) topic;
        System.arraycopy(data, 0, out, 6, data.length);
        return out;
    }

    /** True when this frame settles the request: the value itself, an acceptance or a refusal. */
    boolean settles(Gnp request) {
        if (kind != RESPONSE || to != request.from || from != request.to) return false;
        if (!isAck() && !isNak()) return sequence == request.sequence && topic == request.topic;
        // Both echo the first bytes of the request; an acceptance starts one byte earlier.
        byte[] sent = request.encode();
        byte[] echo = data;
        if (isAck()) {
            echo = new byte[data.length + 1];
            echo[0] = (byte) topic;
            System.arraycopy(data, 0, echo, 1, data.length);
        }
        return echo.length >= 5 && Arrays.equals(Arrays.copyOf(echo, 5), Arrays.copyOf(sent, 5));
    }
    boolean isAck() { return kind == RESPONSE && topic >> 8 == ACK; }
    boolean isNak() { return kind == RESPONSE && topic >> 8 == NAK; }
    int refusal() { return topic & 0xff; }

    /** Splits the byte stream. Bluetooth may cut a frame anywhere or join several. */
    static final class Parser {
        private byte[] rest = new byte[0];

        List<Gnp> feed(byte[] chunk, int count) {
            ByteArrayOutputStream joined = new ByteArrayOutputStream(rest.length + count);
            joined.write(rest, 0, rest.length);
            joined.write(chunk, 0, count);
            byte[] all = joined.toByteArray();
            List<Gnp> frames = new ArrayList<>();
            int at = 0;
            while (at < all.length) {
                if (u8(all, at) != APP) { at++; continue; }
                if (all.length - at < 4) break;
                int length = u8(all, at + 3) & 63;
                if (length < 6) { at++; continue; }
                if (all.length - at < length) break;
                frames.add(new Gnp(u8(all, at), u8(all, at + 1), u8(all, at + 2), u8(all, at + 3) >> 6,
                    u16(all, at + 4), Arrays.copyOfRange(all, at + 6, at + length)));
                at += length;
            }
            rest = Arrays.copyOfRange(all, at, all.length);
            return frames;
        }
    }
}
