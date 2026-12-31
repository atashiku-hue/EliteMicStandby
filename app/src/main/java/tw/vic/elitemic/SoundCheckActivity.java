package tw.vic.elitemic;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.view.WindowManager;
import android.widget.*;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The same sentences through the headset and through the phone. The headset is recorded from the moment its link opens
 * and for longer, because its voice may only become clear after a while.
 */
public class SoundCheckActivity extends Activity {
    static final String SENTENCE = String.join("\n", ReadingActivity.SENTENCES);
    static final String[] WAYS = {"Jabra", "手機麥克風"};
    static final int[] SECONDS = {30, 12};
    private static final int PART = 10;
    /** The standby service lets go of the headset while this is set. */
    static volatile long busyUntil;
    /** Our own recording is running. It is no phrase, so it is not written down. */
    static volatile boolean measuring;
    static boolean busy() { return SystemClock.elapsedRealtime() < busyUntil; }

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean stopped;
    private AudioManager audio;
    private Ui ui;
    private StateBar step;
    private TextView sentence, channel, how;
    private Button start, send, copy, settings;
    private LinearLayout results;
    private String report = "";
    private MediaPlayer player;

    @Override public void onCreate(Bundle saved) {
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        super.onCreate(saved);
        audio = getSystemService(AudioManager.class);
        ui = new Ui(this);
        ui.paintBars(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout box = ui.column();
        box.setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(28));
        box.addView(ui.strong("錄音比較", 22));
        step = new StateBar(ui, false);
        step.show(StateBar.Kind.WAIT, "還沒開始", "這兩句，先對 Jabra 一直重念 30 秒，再對手機念一次。大約 1 分鐘");
        box.addView(step, ui.below(8));
        LinearLayout road = ui.card(box);
        channel = ui.strong("", 17);
        road.addView(channel, Ui.fill());
        how = ui.text("", 15, ui.quiet);
        road.addView(how, ui.below(6));
        settings = ui.button("打開手機的藍牙設定", false);
        settings.setOnClickListener(v -> {
            try { startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)); }
            catch (android.content.ActivityNotFoundException missing) { Toast.makeText(this, "打不開，請自己到設定的藍牙", Toast.LENGTH_SHORT).show(); }
        });
        road.addView(settings, ui.below(10));
        LinearLayout card = ui.card(box);
        sentence = ui.strong(SENTENCE, 20);
        card.addView(sentence, Ui.fill());
        start = ui.button("開始", true);
        start.setOnClickListener(v -> {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 1);
            else begin();
        });
        box.addView(start, ui.below(12));
        results = ui.column();
        box.addView(results, ui.below(4));
        send = ui.button("把兩段錄音和數字傳給 Claude", true);
        send.setOnClickListener(v -> share());
        copy = ui.button("只複製數字", false);
        copy.setOnClickListener(v -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("收音比較", report));
            Toast.makeText(this, "複製好了，貼給 Claude", Toast.LENGTH_SHORT).show();
        });
        box.addView(send, ui.below(12));
        box.addView(copy, ui.below(8));
        box.addView(ui.text("錄音只留在這支手機，下次比較就蓋掉。按「傳給 Claude」才會送出去。", 13, ui.quiet), ui.below(10));
        finished(false);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.page);
        scroll.setFillViewport(true);
        scroll.addView(box);
        setContentView(scroll);
    }
    @Override protected void onResume() {
        super.onResume();
        showChannel();
        audio.registerAudioDeviceCallback(ports, main);
    }
    @Override protected void onPause() {
        audio.unregisterAudioDeviceCallback(ports);
        super.onPause();
    }
    private final AudioDeviceCallback ports = new AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) { showChannel(); }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) { showChannel(); }
    };
    private void showChannel() {
        AudioDeviceInfo headset = headsetOut();
        boolean modern = headset != null && headset.getType() == AudioDeviceInfo.TYPE_BLE_HEADSET;
        channel.setText(headset == null ? "手機沒看到 Jabra" : "Jabra 現在走" + road(headset));
        how.setText(headset == null ? "戴好、連上手機，這裡會自己更新。"
            : modern ? "在這支手機上，LE Audio 會讓 Jabra 一直斷線。按下面的按鈕，點 Jabra 右邊的齒輪，把它關掉。"
            : "LE Audio 請保持關著，打開會一直斷線。");
        settings.setVisibility(modern ? android.view.View.VISIBLE : android.view.View.GONE);
    }
    private static String road(AudioDeviceInfo headset) {
        return headset.getType() == AudioDeviceInfo.TYPE_BLE_HEADSET ? " LE Audio" : "傳統藍牙";
    }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) begin();
        else step.show(StateBar.Kind.PROBLEM, "沒有麥克風權限", "不能比較");
    }
    private void finished(boolean done) {
        send.setVisibility(done ? android.view.View.VISIBLE : android.view.View.GONE);
        copy.setVisibility(done ? android.view.View.VISIBLE : android.view.View.GONE);
    }
    private void begin() {
        if (audio.getMode() != AudioManager.MODE_NORMAL) { step.show(StateBar.Kind.PROBLEM, "正在通話", "講完再試"); return; }
        if (!audio.getActiveRecordingConfigurations().isEmpty()) { step.show(StateBar.Kind.PROBLEM, "有別的 App 在錄音", "先把 Typeless 停掉，再按開始"); return; }
        if (headsetOut() == null) { step.show(StateBar.Kind.PROBLEM, "手機沒看到 Jabra", "戴好、連上，再按開始"); return; }
        start.setEnabled(false);
        finished(false);
        results.removeAllViews();
        quietPlayer();
        busyUntil = SystemClock.elapsedRealtime() + 120000;
        measuring = true;
        wakeStandby();
        worker.execute(this::compare);
    }
    private void wakeStandby() {
        if (Prefs.of(this).getBoolean("enabled", false) && Prefs.permitted(this))
            try { startForegroundService(new Intent(this, StandbyService.class)); } catch (RuntimeException unavailable) { /* It re-checks by itself. */ }
    }
    private void tell(StateBar.Kind kind, String big, String small, double part) {
        main.post(() -> { if (stopped) return; step.show(kind, big, small); if (part >= 0) step.progress(part); });
    }

    private void compare() {
        StringBuilder all = new StringBuilder("收音比較 ").append(android.text.format.DateFormat.format("MM-dd HH:mm", System.currentTimeMillis()))
            .append("｜App ").append(BuildConfig.VERSION_NAME).append("｜").append(Build.MODEL).append(" Android ").append(Build.VERSION.RELEASE);
        File folder = ClipProvider.folder(this);
        folder.mkdirs();
        File[] before = folder.listFiles();
        if (before != null) for (File old : before) old.delete();
        AudioDeviceInfo used = headsetOut();
        all.append("\nJabra 走").append(used == null ? "：沒看到" : road(used)).append("｜").append(VoiceList.describe(headsets()));
        SystemClock.sleep(1200); // The standby service lets go first.
        for (int way = 0; way < 2 && !stopped; way++) {
            String line;
            try { line = once(way, folder); }
            catch (Exception problem) { line = "沒錄成：" + (problem.getMessage() == null ? problem.getClass().getSimpleName() : problem.getMessage()); }
            String shown = WAYS[way] + "：" + line;
            all.append('\n').append(shown);
            int index = way;
            main.post(() -> { if (!stopped) addResult(index, shown); });
            if (way == 0) SystemClock.sleep(1800);
        }
        report = all.toString();
        busyUntil = 0;
        measuring = false;
        main.post(() -> {
            if (stopped) return;
            step.show(StateBar.Kind.DONE, "比好了", "可以先各聽一次，再傳給 Claude");
            start.setText("再比一次");
            start.setEnabled(true);
            finished(true);
            wakeStandby();
        });
    }
    private AudioDeviceInfo headsetOut() {
        AudioDeviceInfo classic = null;
        for (AudioDeviceInfo port : audio.getAvailableCommunicationDevices()) {
            if (port.getType() == AudioDeviceInfo.TYPE_BLE_HEADSET) return port;
            if (port.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) classic = port;
        }
        return classic;
    }
    private AudioDeviceInfo phoneMic() {
        for (AudioDeviceInfo port : audio.getDevices(AudioManager.GET_DEVICES_INPUTS)) if (port.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC) return port;
        return null;
    }
    @android.annotation.SuppressLint("MissingPermission") // Checked in the first line.
    private List<VoiceList.Headset> headsets() {
        List<VoiceList.Headset> found = new ArrayList<>();
        BluetoothManager bluetooth = getSystemService(BluetoothManager.class);
        if (!Prefs.permitted(this) || bluetooth == null || bluetooth.getAdapter() == null) return found;
        for (BluetoothDevice device : bluetooth.getAdapter().getBondedDevices()) {
            String name = String.valueOf(device.getName());
            if (name.toLowerCase(Locale.ROOT).contains("elite 10")) found.add(new VoiceList.Headset(device.getAddress(), name));
        }
        return found;
    }
    @android.annotation.SuppressLint("MissingPermission") // begin() asks for the microphone first.
    private String once(int way, File folder) throws Exception {
        for (int left = 3; left > 0 && !stopped; left--) {
            tell(StateBar.Kind.HOLD, "準備 " + left, way == 0 ? "1／2　Jabra。等一下兩句一直重念，念到停" : "2／2　手機。兩句念一次就好", -1);
            SystemClock.sleep(1000);
        }
        AudioRecord record = null;
        long asked = SystemClock.elapsedRealtime();
        try {
            int wanted = AudioDeviceInfo.TYPE_BUILTIN_MIC;
            if (way == 0) {
                AudioDeviceInfo out = headsetOut();
                if (out != null) wanted = out.getType();
                if (out == null || !audio.setCommunicationDevice(out)) throw new IllegalStateException("手機沒看到 Jabra");
            }
            record = new AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.MIC)
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(SoundCheck.RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()).setBufferSizeInBytes(SoundCheck.RATE).build();
            if (way == 1 && phoneMic() != null) record.setPreferredDevice(phoneMic());
            record.startRecording();
            short[] part = new short[320];
            long opened = -1, limit = SystemClock.elapsedRealtime() + 6000;
            while (opened < 0 && !stopped && SystemClock.elapsedRealtime() < limit) {
                int got = record.read(part, 0, part.length);
                if (got < 0) throw new IllegalStateException("讀不到聲音（" + got + "）");
                AudioDeviceInfo from = record.getRoutedDevice();
                if (from == null || from.getType() != wanted) continue;
                for (int i = 0; i < got; i++) if (part[i] != 0) { opened = SystemClock.elapsedRealtime() - asked; break; }
            }
            if (opened < 0) throw new IllegalStateException("6 秒都沒有聲音，或收音的不是這支");
            String format = "";
            AudioRecordingConfiguration config = record.getActiveRecordingConfiguration();
            if (config != null) format = "系統給 " + config.getFormat().getSampleRate() + " Hz；";
            beep(way == 0);
            StateBar.Kind now = way == 0 ? StateBar.Kind.HEADSET : StateBar.Kind.PHONE;
            String task = way == 0 ? "兩句一直重念" : "兩句念一次";
            tell(now, "現在念", task + "，還有 " + SECONDS[way] + " 秒", 0);
            short[] pcm = new short[SoundCheck.RATE * SECONDS[way]];
            int length = 0, shown = -1;
            double loudest = -100;
            while (length < pcm.length && !stopped) {
                int got = record.read(part, 0, Math.min(part.length, pcm.length - length));
                if (got < 0) throw new IllegalStateException("讀不到聲音（" + got + "）");
                System.arraycopy(part, 0, pcm, length, got);
                length += got;
                loudest = Math.max(loudest, level(part, got));
                if (length * 5 / SoundCheck.RATE == shown) continue;
                shown = length * 5 / SoundCheck.RATE; // Five times a second.
                int left = SECONDS[way] - length / SoundCheck.RATE;
                tell(now, "現在念", task + "。" + (loudest > -45 ? "有聽到聲音" : "還沒聽到聲音") + "，還有 " + left + " 秒", length / (double) pcm.length);
                if (shown % 5 == 0) loudest = -100;
            }
            tell(StateBar.Kind.WAIT, "可以停了", way == 0 ? "等一下換手機" : "正在算", -1);
            AudioDeviceInfo end = record.getRoutedDevice();
            String moved = end != null && end.getType() == wanted ? "" : "；中途換了麥克風";
            try (FileOutputStream out = new FileOutputStream(new File(folder, ClipProvider.NAMES[way]))) { out.write(SoundCheck.wav(pcm, length)); }
            return format + new SoundCheck(pcm, length) + String.format(Locale.ROOT, "；%.2f 秒打開", opened / 1000.0) + moved + (way == 0 ? byTime(pcm, length) : "");
        } finally {
            if (record != null) { try { record.stop(); } catch (IllegalStateException unavailable) { } record.release(); }
            if (way == 0) audio.clearCommunicationDevice();
        }
    }
    /** Voice and noise for each ten seconds since the link opened. */
    static String byTime(short[] pcm, int length) {
        StringBuilder all = new StringBuilder();
        for (int from = 0; from + SoundCheck.RATE * PART <= length; from += SoundCheck.RATE * PART) {
            SoundCheck part = new SoundCheck(java.util.Arrays.copyOfRange(pcm, from, from + SoundCheck.RATE * PART), SoundCheck.RATE * PART);
            all.append(String.format(Locale.ROOT, "\n　第 %d-%d 秒：講話 %.0f dB，底噪 %.0f dB", from / SoundCheck.RATE, from / SoundCheck.RATE + PART, part.speechDb, part.noiseDb));
        }
        return all.toString();
    }
    private static double level(short[] pcm, int count) {
        double sum = 1;
        for (int i = 0; i < count; i++) sum += (double) pcm[i] * pcm[i];
        return 10 * Math.log10(sum / Math.max(1, count) / (32768.0 * 32768.0));
    }
    private void beep(boolean headset) {
        try {
            ToneGenerator tone = new ToneGenerator(headset ? AudioManager.STREAM_VOICE_CALL : AudioManager.STREAM_MUSIC, 80);
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 150);
            main.postDelayed(tone::release, 600);
        } catch (RuntimeException unavailable) { /* The words on the screen change too. */ }
    }
    private void addResult(int way, String words) {
        LinearLayout card = ui.card(results);
        card.addView(ui.text(words, 15, ui.text), Ui.fill());
        File clip = new File(ClipProvider.folder(this), ClipProvider.NAMES[way]);
        if (!clip.isFile()) return;
        Button listen = ui.button("聽這一段", false);
        listen.setOnClickListener(v -> {
            quietPlayer();
            try { player = MediaPlayer.create(this, Uri.fromFile(clip)); if (player != null) player.start(); }
            catch (RuntimeException unavailable) { Toast.makeText(this, "放不出來", Toast.LENGTH_SHORT).show(); }
        });
        card.addView(listen, ui.below(8));
    }
    private void quietPlayer() { if (player != null) { player.release(); player = null; } }
    Intent sharing() {
        ArrayList<Uri> clips = new ArrayList<>();
        ClipData data = null;
        for (String name : ClipProvider.NAMES) if (new File(ClipProvider.folder(this), name).isFile()) {
            Uri uri = ClipProvider.uri(name);
            clips.add(uri);
            if (data == null) data = ClipData.newUri(getContentResolver(), name, uri); else data.addItem(new ClipData.Item(uri));
        }
        Intent intent = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("audio/wav").putExtra(Intent.EXTRA_TEXT, report)
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, clips).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(data);
        return intent;
    }
    private void share() {
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("收音比較", report)); // In case the app takes only the files.
        startActivity(Intent.createChooser(sharing(), "傳給 Claude"));
    }
    @Override protected void onStop() {
        super.onStop();
        quietPlayer();
        if (!start.isEnabled()) { finish(); }
    }
    @Override protected void onDestroy() {
        stopped = true;
        measuring = false;
        if (busyUntil != 0) { busyUntil = 0; wakeStandby(); }
        worker.shutdown();
        super.onDestroy();
    }
}
