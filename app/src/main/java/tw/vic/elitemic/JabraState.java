package tw.vic.elitemic;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** What the earbuds themselves reported. Null or zero means "not reported"; nothing here is assumed. */
final class JabraState implements Cloneable {
    enum Phase { OFF, CONNECTING, READY, FAILED }
    static final int ELITE_10 = 11846, ELITE_85T = 9421;
    static final int MODE_OFF = 1, MODE_HEARTHROUGH = 2, MODE_ANC = 4;

    Phase phase = Phase.OFF;
    String problem;
    String name = "";
    int product;
    String firmware;
    Integer left, right, both, box;
    boolean charging, busy;
    int mode, pendingMode, modes;
    int hearThroughMax;
    Integer hearThrough;
    Equalizer eq;
    Boolean autoPause;
    Integer sleepMinutes, announcements;
    /** Key: context, side and gesture packed by {@link #button}. Value: action number. */
    Map<Integer, Integer> buttons = new LinkedHashMap<>();
    Integer spotify, assistant;

    JabraState copy() {
        try {
            JabraState next = (JabraState) clone();
            next.buttons = new LinkedHashMap<>(buttons);
            return next;
        } catch (CloneNotSupportedException impossible) { throw new AssertionError(impossible); }
    }
    boolean ready() { return phase == Phase.READY; }
    /** Settings are written only on models whose replies have been checked on real hardware. */
    boolean known() { return product == ELITE_10 || product == ELITE_85T; }
    String title() {
        if (product == ELITE_10) return "Jabra Elite 10";
        if (product == ELITE_85T) return "Jabra Elite 85t";
        return name.isEmpty() ? "藍牙耳機" : name;
    }

    static String text(byte[] data) {
        if (data.length < 2) return null;
        int length = Gnp.u8(data, 0);
        if (length == 0 || length > data.length - 1) return null;
        String value = new String(data, 1, length, java.nio.charset.StandardCharsets.UTF_8).replace("\0", "").trim();
        return value.isEmpty() ? null : value;
    }
    /** Some firmware repeats the selector in front of the value. */
    static Integer selected(byte[] data, int selector) {
        if (data.length == 1) return Gnp.u8(data, 0);
        return data.length == 2 && Gnp.u8(data, 0) == selector ? Gnp.u8(data, 1) : null;
    }

    boolean readBattery(byte[] data) {
        if (data.length < 2) return false;
        int flags = Gnp.u8(data, 0), extra = 0;
        if ((flags & 0x80) != 0) {
            if (data.length < 5) return false;
            extra = Gnp.u8(data, 4);
            if (data.length != 5 + extra * 3) return false;
        }
        Integer own = percent(data, 1), other = null, caseLevel = null;
        int otherId = 0;
        for (int i = 0; i < extra; i++) {
            int id = Gnp.u8(data, 5 + i * 3);
            Integer level = percent(data, 7 + i * 3);
            if (id == 0x15) caseLevel = level;
            else if (id == 4 || id == 5) { otherId = id; other = level; }
        }
        charging = (flags & 1) != 0;
        left = right = both = null;
        // Component 4 is the left bud and 5 the right one, so the unnamed reading belongs to the other side.
        if (otherId == 5) { left = own; right = other; }
        else if (otherId == 4) { right = own; left = other; }
        else both = own;
        if (caseLevel != null) box = caseLevel; // A closed case stops reporting. Keep the last value of this session.
        return true;
    }
    private static Integer percent(byte[] data, int at) {
        int value = Gnp.u8(data, at);
        return value <= 100 ? value : null;
    }

    /** Gains are in 1/60 dB. Frequency and width are returned to the earbuds exactly as they came. */
    static final class Equalizer {
        final int master;
        final int[] max, frequency, gain, width;
        private Equalizer(int master, int[] max, int[] frequency, int[] gain, int[] width) {
            this.master = master;
            this.max = max;
            this.frequency = frequency;
            this.gain = gain;
            this.width = width;
        }
        static Equalizer parse(byte[] data) {
            if (data.length < 3) return null;
            int count = Gnp.u8(data, 0);
            if (count < 1 || count > 5 || data.length != 3 + 7 * count) return null;
            int[] max = new int[count], frequency = new int[count], gain = new int[count], width = new int[count];
            for (int i = 0, at = 3; i < count; i++, at += 7) {
                max[i] = Gnp.u8(data, at) * 15;
                frequency[i] = Gnp.u16(data, at + 1);
                gain[i] = (short) Gnp.u16(data, at + 3);
                width[i] = Gnp.u16(data, at + 5);
                if (max[i] == 0 || frequency[i] < 60 || frequency[i] > 60000 || Math.abs(gain[i]) > max[i]) return null;
            }
            return new Equalizer((short) Gnp.u16(data, 1), max, frequency, gain, width);
        }
        byte[] write(int[] gains) {
            if (gains.length != gain.length) throw new IllegalArgumentException("wrong number of bands");
            byte[] out = new byte[4 + 6 * gains.length];
            out[0] = (byte) gains.length;
            put(out, 2, master);
            for (int i = 0, at = 4; i < gains.length; i++, at += 6) {
                if (Math.abs(gains[i]) > max[i]) throw new IllegalArgumentException("gain outside the earbuds' range");
                put(out, at, frequency[i]);
                put(out, at + 2, gains[i]);
                put(out, at + 4, width[i]);
            }
            return out;
        }
        private static void put(byte[] out, int at, int value) { out[at] = (byte) (value >> 8); out[at + 1] = (byte) value; }
        String label(int band) {
            double hz = frequency[band] / 3.0;
            return hz >= 1000 ? String.format(Locale.ROOT, hz % 1000 == 0 ? "%.0fk" : "%.1fk", hz / 1000) : String.format(Locale.ROOT, "%.0f", hz);
        }
        int[] preset(double[] share) {
            int[] result = new int[gain.length];
            for (int i = 0; i < result.length && i < share.length; i++) result[i] = (int) (share[i] * max[i]);
            return result;
        }
        String presetName() {
            for (int i = 0; i < PRESETS.length; i++) if (java.util.Arrays.equals(gain, preset(SHARES[i]))) return PRESETS[i];
            return "自訂";
        }
    }
    static final String[] PRESETS = {"原音", "人聲", "低音加強", "高音加強", "柔和", "有力"};
    // Shares of each band's range. "低音加強" reproduces a curve captured from an Elite 10 (270, -118);
    // the others scale the values published for the Elite 3 in the same way.
    static final double[][] SHARES = {{0,0,0,0,0}, {-.6,0,0,.17,-.2}, {.6,-.33,0,0,0}, {-.2,-.33,0,.33,.4}, {0,.33,0,-.33,0}, {.4,0,-.33,-.17,.3}};

    static final int MUSIC = 0, INCOMING = 1, ONGOING = 2;
    static final int PLAY_PAUSE = 1, VOICE_ASSISTANT = 4;
    static int button(int context, int side, int gesture) { return context << 8 | side << 4 | gesture; }
    static int context(int button) { return button >> 8; }
    static int side(int button) { return button >> 4 & 15; }
    static int gesture(int button) { return button & 15; }
    static String buttonName(int button) {
        return (side(button) == 0 ? "左耳" : "右耳") + new String[]{"按一下", "按兩下", "按三下"}[gesture(button)];
    }
    static String actionName(int action) {
        String[] names = {"沒有動作", "播放／暫停", "下一首", "上一首", "語音助理", "切換降噪和通透", "拒接", "接聽／掛斷",
            "接聽並保留目前通話", "掛斷並接回保留的通話", "保留／接回通話", "麥克風靜音", "聽見自己的聲音", "語音助理專用", "Spotify 專用"};
        return action < names.length ? names[action] : "耳機保留的功能";
    }
    static int[] choices(int context) {
        switch (context) {
            case MUSIC: return new int[]{1, 2, 3, 4, 5, 0};
            case INCOMING: return new int[]{7, 6, 8, 11, 12, 0};
            default: return new int[]{9, 10, 11, 12, 0};
        }
    }
    /** Null when the button may be changed, otherwise the reason in plain words. */
    String buttonLock(int button) {
        Integer action = buttons.get(button);
        if (action == null || !known()) return "這副耳機沒有提供";
        if (action == 13) return "給語音助理專用，要到 Sound+ 改";
        if (action == 14) return "給 Spotify 專用，要到 Sound+ 改";
        boolean offered = false;
        for (int choice : choices(context(button))) offered |= choice == action;
        if (!offered) return "耳機保留，不能改";
        if (product == ELITE_10 && (spotify == null || assistant == null)) return "讀不到語音助理的設定，先不能改";
        if (Integer.valueOf(1).equals(spotify) && side(button) == 0) return "Spotify Tap 開著，要先到 Sound+ 關掉";
        if (googleAssistant() && button == button(MUSIC, 1, 0)) return "給 Google 助理專用，要到 Sound+ 改";
        return null;
    }
    boolean googleAssistant() { return Integer.valueOf(0).equals(spotify) && Integer.valueOf(0x11).equals(assistant); }
    /** The gesture that pauses music now, for the dictation instructions. */
    String pauseGesture() {
        for (Map.Entry<Integer, Integer> entry : buttons.entrySet())
            if (context(entry.getKey()) == MUSIC && entry.getValue() == PLAY_PAUSE) return buttonName(entry.getKey());
        return buttons.isEmpty() ? "右耳按一下" : null;
    }
}
