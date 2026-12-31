package tw.vic.elitemic;

import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioRecordingConfiguration;
import android.os.SystemClock;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** One plain line per visible recording: which microphone was used. No sound, text or app name is kept. */
final class SentenceLog {
    enum Source {
        HEADSET("耳機"), PHONE("手機"), OTHER("外接麥克風"), UNKNOWN("系統沒說");
        final String label;
        Source(String label) { this.label = label; }
    }
    static final String KEY = "sentences";
    static final int LIMIT = 10;
    static final String EARLY = "還沒嗶嗶就開始了";
    private final SharedPreferences prefs;
    private Source first, last = Source.UNKNOWN;
    static final String DIRECT = "直接點懸浮球";
    private String startedAt, trigger = "", how = "";
    private boolean opening, early;
    private long started, switched;

    SentenceLog(SharedPreferences prefs) { this.prefs = prefs; }

    static Source of(List<AudioRecordingConfiguration> configs) {
        Source found = null;
        for (AudioRecordingConfiguration config : configs) {
            if (LevelActivity.isMeterSession(config.getClientAudioSessionId())) continue;
            AudioDeviceInfo device = null;
            try { device = config.getAudioDevice(); } catch (RuntimeException hidden) { /* Reported as unknown. */ }
            Source source = device == null ? Source.UNKNOWN : of(device.getType());
            // With two recorders open, name the one that needs attention.
            if (found == null || source == Source.PHONE || found == Source.UNKNOWN) found = source;
        }
        return found;
    }
    private static Source of(int type) {
        switch (type) {
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
            case AudioDeviceInfo.TYPE_BLE_HEADSET: return Source.HEADSET;
            case AudioDeviceInfo.TYPE_BUILTIN_MIC: return Source.PHONE;
            default: return Source.OTHER;
        }
    }
    void trigger(String value) { trigger = value; opening = false; }
    /** True from "prepare" until the headset is confirmed. A phrase that starts in between begins on the phone. */
    void opening(boolean value) { opening = value; }
    Source current() { return first == null ? Source.UNKNOWN : last; }

    void changed(Source source) {
        long now = SystemClock.elapsedRealtime();
        if (source == null) { finish(now); return; }
        if (first == null) {
            first = source;
            started = now;
            early = opening;
            how = trigger.isEmpty() && source == Source.PHONE ? DIRECT : trigger;
            startedAt = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT).format(new Date());
        } else if (source != last) switched = now;
        last = source;
    }
    private void finish(long now) {
        if (first == null) return;
        String who = first == last ? first.label
            : first.label + " → " + last.label + "（第 " + (switched - started < 1000 ? "0." + (switched - started) / 100 : String.valueOf((switched - started) / 1000)) + " 秒換）";
        String line = startedAt + "　" + who + "　" + (now - started) / 1000 + " 秒" + (how.isEmpty() ? "" : "　" + how + (early ? "，" + EARLY : ""));
        first = null;
        last = Source.UNKNOWN;
        String[] old = prefs.getString(KEY, "").split("\n");
        StringBuilder log = new StringBuilder(line);
        for (int i = 0; i < Math.min(old.length, LIMIT - 1); i++) if (!old[i].isEmpty()) log.append('\n').append(old[i]);
        prefs.edit().putString(KEY, log.toString()).apply();
    }
    static String report(SharedPreferences prefs) {
        return prefs.getString(KEY, "還沒有紀錄");
    }
}
