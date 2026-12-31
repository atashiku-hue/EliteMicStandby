package tw.vic.elitemic;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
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

/** The same sentence three times: the headset opened the way 0.7.6 does, the way 0.7.5 did, and the phone. */
public class SoundCheckActivity extends Activity {
    static final String SENTENCE = "今天是十二月三十一日，我測試四十四隻石獅子，七點七分寄出十四封信。";
    static final String[] WAYS = {"Jabra（現在的方式）", "Jabra（以前的方式）", "手機麥克風"};
    static final int SECONDS = 10;
    /** The standby service lets go of the headset while this is set. */
    static volatile long busyUntil;
    static boolean busy() { return SystemClock.elapsedRealtime() < busyUntil; }

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean stopped;
    private volatile BluetoothHeadset profile;
    private AudioManager audio;
    private Ui ui;
    private TextView step, sentence;
    private Button start, send, copy;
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
        box.addView(ui.strong("收音比較", 24));
        step = ui.text("同一句話念三次，大約 1 分鐘。每次聽到「嗶」再念，念完等它自己換下一次。手機拿在平常的位置，不要移動。", 16, ui.text);
        box.addView(step, ui.below(8));
        LinearLayout card = ui.card(box);
        sentence = ui.strong(SENTENCE, 22);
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
        send = ui.button("把三段錄音和數字傳給 Claude", true);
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
        BluetoothManager bluetooth = getSystemService(BluetoothManager.class);
        if (bluetooth != null && bluetooth.getAdapter() != null) bluetooth.getAdapter().getProfileProxy(this, new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int id, BluetoothProfile proxy) {
                if (stopped) bluetooth.getAdapter().closeProfileProxy(id, proxy); else profile = (BluetoothHeadset) proxy;
            }
            @Override public void onServiceDisconnected(int id) { profile = null; }
        }, BluetoothProfile.HEADSET);
    }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) begin();
        else step.setText("沒有麥克風權限，不能比較。");
    }
    private void finished(boolean done) {
        send.setVisibility(done ? android.view.View.VISIBLE : android.view.View.GONE);
        copy.setVisibility(done ? android.view.View.VISIBLE : android.view.View.GONE);
    }
    private void begin() {
        if (audio.getMode() != AudioManager.MODE_NORMAL) { step.setText("正在通話，等一下再試。"); return; }
        if (!audio.getActiveRecordingConfigurations().isEmpty()) { step.setText("有別的 App 在錄音。先把 Typeless 停掉再按開始。"); return; }
        if (headsetOut() == null) { step.setText("手機沒看到 Jabra。戴好、連上再按開始。"); return; }
        start.setEnabled(false);
        finished(false);
        results.removeAllViews();
        quietPlayer();
        busyUntil = SystemClock.elapsedRealtime() + 120000;
        wakeStandby();
        worker.execute(this::compare);
    }
    private void wakeStandby() {
        if (Prefs.of(this).getBoolean("enabled", false) && Prefs.permitted(this))
            try { startForegroundService(new Intent(this, StandbyService.class)); } catch (RuntimeException unavailable) { /* It re-checks by itself. */ }
    }
    private void tell(String words) { main.post(() -> { if (!stopped) step.setText(words); }); }

    private void compare() {
        StringBuilder all = new StringBuilder("收音比較 ").append(android.text.format.DateFormat.format("MM-dd HH:mm", System.currentTimeMillis()))
            .append("｜App ").append(BuildConfig.VERSION_NAME).append("｜").append(Build.MODEL).append(" Android ").append(Build.VERSION.RELEASE);
        File folder = ClipProvider.folder(this);
        folder.mkdirs();
        for (String old : ClipProvider.NAMES) new File(folder, old).delete();
        SystemClock.sleep(1200); // The standby service lets go first.
        for (int way = 0; way < 3 && !stopped; way++) {
            String line;
            try { line = once(way, folder); }
            catch (Exception problem) { line = "沒錄成：" + (problem.getMessage() == null ? problem.getClass().getSimpleName() : problem.getMessage()); }
            String shown = WAYS[way] + "：" + line;
            all.append('\n').append(shown);
            int index = way;
            main.post(() -> { if (!stopped) addResult(index, shown); });
            if (way < 2) SystemClock.sleep(1800);
        }
        report = all.toString();
        busyUntil = 0;
        main.post(() -> {
            if (stopped) return;
            step.setText("比好了。可以先各聽一次，再傳給 Claude。");
            start.setText("再比一次");
            start.setEnabled(true);
            finished(true);
            wakeStandby();
        });
    }
    private AudioDeviceInfo headsetOut() {
        for (AudioDeviceInfo port : audio.getAvailableCommunicationDevices()) if (port.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return port;
        return null;
    }
    private AudioDeviceInfo phoneMic() {
        for (AudioDeviceInfo port : audio.getDevices(AudioManager.GET_DEVICES_INPUTS)) if (port.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC) return port;
        return null;
    }
    @android.annotation.SuppressLint("MissingPermission") // Android 16 asks for BLUETOOTH_CONNECT only. Checked before the call.
    private BluetoothDevice openAsAssistant() {
        BluetoothHeadset headset = profile;
        if (Build.VERSION.SDK_INT < 36 || headset == null) throw new IllegalStateException("這支手機不能用以前的方式");
        for (BluetoothDevice device : headset.getConnectedDevices()) {
            if (!headset.startVoiceRecognition(device)) continue;
            for (int i = 0; i < 50 && !stopped; i++) { if (headset.isAudioConnected(device)) return device; SystemClock.sleep(100); }
            headset.stopVoiceRecognition(device);
        }
        throw new IllegalStateException("耳機沒有接通");
    }
    @android.annotation.SuppressLint("MissingPermission")
    private String once(int way, File folder) throws Exception {
        tell("第 " + (way + 1) + " 次，" + WAYS[way] + "。等「嗶」…");
        BluetoothDevice assistant = null;
        AudioRecord record = null;
        long asked = SystemClock.elapsedRealtime();
        try {
            if (way == 1) assistant = openAsAssistant();
            if (way < 2) {
                AudioDeviceInfo out = headsetOut();
                if (out == null || !audio.setCommunicationDevice(out)) throw new IllegalStateException("手機沒看到 Jabra");
            }
            record = new AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.MIC)
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(SoundCheck.RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()).setBufferSizeInBytes(SoundCheck.RATE).build();
            if (way == 2 && phoneMic() != null) record.setPreferredDevice(phoneMic());
            record.startRecording();
            int wanted = way < 2 ? AudioDeviceInfo.TYPE_BLUETOOTH_SCO : AudioDeviceInfo.TYPE_BUILTIN_MIC;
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
            beep(way < 2);
            tell("第 " + (way + 1) + " 次，" + WAYS[way] + "。現在念：");
            short[] pcm = new short[SoundCheck.RATE * SECONDS];
            int length = 0;
            // The beep itself is dropped.
            long from = SystemClock.elapsedRealtime() + 350;
            while (length < pcm.length && !stopped) {
                int got = record.read(part, 0, Math.min(part.length, pcm.length - length));
                if (got < 0) throw new IllegalStateException("讀不到聲音（" + got + "）");
                if (SystemClock.elapsedRealtime() < from) continue;
                System.arraycopy(part, 0, pcm, length, got);
                length += got;
            }
            AudioDeviceInfo end = record.getRoutedDevice();
            String moved = end != null && end.getType() == wanted ? "" : "；中途換了麥克風";
            try (FileOutputStream out = new FileOutputStream(new File(folder, ClipProvider.NAMES[way]))) { out.write(SoundCheck.wav(pcm, length)); }
            return format + new SoundCheck(pcm, length) + String.format(Locale.ROOT, "；%.2f 秒打開", opened / 1000.0) + moved;
        } finally {
            if (record != null) { try { record.stop(); } catch (IllegalStateException unavailable) { } record.release(); }
            if (way < 2) audio.clearCommunicationDevice();
            BluetoothHeadset headset = profile;
            if (assistant != null && headset != null) headset.stopVoiceRecognition(assistant);
        }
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
        if (busyUntil != 0) { busyUntil = 0; wakeStandby(); }
        worker.shutdown();
        BluetoothManager bluetooth = getSystemService(BluetoothManager.class);
        if (profile != null && bluetooth != null && bluetooth.getAdapter() != null) bluetooth.getAdapter().closeProfileProxy(BluetoothProfile.HEADSET, profile);
        profile = null;
        super.onDestroy();
    }
}
