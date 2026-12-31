package tw.vic.elitemic;

import android.annotation.SuppressLint;
import android.bluetooth.*;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * Talks to the earbuds while a screen or tile is showing, and hangs up shortly afterwards.
 * Every change is read back from the earbuds before it is shown as done.
 */
final class JabraLink {
    interface Listener { void jabraChanged(); }
    interface Pipe extends Closeable { InputStream in() throws IOException; OutputStream out() throws IOException; }
    /** One way to reach the earbuds. A line may open and still lead to something that does not answer. */
    interface Way { String name(); Pipe open() throws IOException; }
    interface Source {
        /** Names the headset in the state and lists the ways to reach it, best first. */
        List<Way> ways(JabraState state, Trace trace) throws IOException;
    }
    /** What happened while connecting, in plain lines. No address, serial number or sound. */
    static final class Trace {
        private final StringBuilder lines = new StringBuilder();
        private final long start = android.os.SystemClock.elapsedRealtime();
        synchronized void add(String line) {
            android.util.Log.i(TAG, line);
            if (lines.length() > 6000) return;
            lines.append(String.format(Locale.ROOT, "%6.1f 秒  ", (android.os.SystemClock.elapsedRealtime() - start) / 1000.0)).append(line).append('\n');
        }
        @Override public synchronized String toString() { return lines.toString(); }
    }
    static final String TAG = "EliteMic";
    private volatile Trace trace = new Trace();
    /** A fixed word for a test run over USB, next to the sentences above. */
    private static void result(String word) { android.util.Log.i(TAG, "RESULT " + word); }
    String report() { String text = trace.toString(); return text.isEmpty() ? "還沒有連過" : text; }
    static final class Refused extends IOException {
        final int code;
        Refused(int code) { super("耳機不接受這個設定"); this.code = code; }
    }
    /** A sentence written for the person, shown as it is. */
    static final class Problem extends IOException { Problem(String text) { super(text); } }

    private static final int PRODUCT = 0x0211, FIRMWARE = 0x0203, BATTERY = 0x1202, SOUND_MODE = 0x13be, EQ = 0x137d,
        SLEEP = 0x1390, ANNOUNCEMENTS = 0x133a, PAUSE_10 = 0x138e, PAUSE_85T = 0x1383, EVENTS = 0x0d4c,
        BUTTONS = 0x139a, BUTTON_DEFAULTS = 0x139b, BUTTON_CONTEXTS = 0x13ad, SPOTIFY = 0x13e5, ASSISTANT = 0x0d4d;
    private static final long REPLY_MS = 1800, WRITE_MS = 350, SETTLE_MS = 600, HANG_UP_MS = 8000;
    // The earbuds accept one line at a time and may need a moment to give the last one up.
    private static final int ROUNDS = 3;
    static long pauseMs = 1500;

    @SuppressLint("StaticFieldLeak") private static JabraLink shared; // Holds the application context only.
    static synchronized JabraLink get(Context context) {
        if (shared == null) shared = new JabraLink(new BluetoothSource(context.getApplicationContext()));
        return shared;
    }
    static synchronized void replace(JabraLink link) { shared = link; } // Tests and previews.

    private final Source source;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "jabra-link");
        thread.setDaemon(true);
        return thread;
    });
    private final Set<Listener> listeners = new LinkedHashSet<>();
    private volatile JabraState state = new JabraState();
    private volatile Pipe pipe;
    private final Object lock = new Object();
    private Gnp waiting;
    private BlockingQueue<Gnp> answer;
    private int sequence;
    private volatile boolean refreshQueued;
    private final Runnable hangUp = this::close;

    JabraLink(Source source) { this.source = source; }
    JabraState state() { return state; }

    void attach(Listener listener) {
        listeners.add(listener);
        main.removeCallbacks(hangUp);
        if (state.phase == JabraState.Phase.OFF || state.phase == JabraState.Phase.FAILED) connect();
    }
    void detach(Listener listener) {
        listeners.remove(listener);
        // Sound+ needs the same line, so do not keep it longer than necessary.
        if (listeners.isEmpty()) main.postDelayed(hangUp, HANG_UP_MS);
    }
    void connect() {
        if (state.phase == JabraState.Phase.CONNECTING || state.ready()) return;
        JabraState start = new JabraState();
        start.phase = JabraState.Phase.CONNECTING;
        publish(start);
        worker.execute(this::open);
    }
    void close() {
        drop(pipe);
        publish(new JabraState());
    }
    private void drop(Pipe old) {
        pipe = null;
        if (old != null) try { old.close(); } catch (IOException ignored) { }
    }
    private void publish(JabraState next) {
        state = next;
        main.post(() -> { for (Listener listener : new ArrayList<>(listeners)) listener.jabraChanged(); });
    }
    private interface Change { void apply(JabraState next); }
    private void update(Change change) {
        JabraState next = state.copy();
        change.apply(next);
        publish(next);
    }

    private void open() {
        Trace log = trace = new Trace();
        log.add("App " + BuildConfig.VERSION_NAME + "，" + android.os.Build.MODEL + "，Android " + android.os.Build.VERSION.RELEASE);
        JabraState found = state.copy();
        String problem = "耳機有連上手機，但設定那條線沒有回應。多半是 Jabra Sound+ 還在背景佔著";
        boolean tried = false;
        try {
            List<Way> ways = source.ways(found, log);
            tried = true;
            for (int round = 1; round <= ROUNDS; round++) {
                for (Way way : ways) {
                    if (state.phase != JabraState.Phase.CONNECTING) return; // Closed on purpose meanwhile.
                    if (answers(way, found, log)) {
                        if (state.phase != JabraState.Phase.CONNECTING) { drop(pipe); return; }
                        found.phase = JabraState.Phase.READY;
                        found.problem = null;
                        publish(found);
                        loadRest();
                        log.add("設定讀完：等化器" + (state.eq == null ? "沒有" : "有") + "，按鍵 " + state.buttons.size() + " 個，韌體 " + state.firmware);
                        result("ready");
                        return;
                    }
                    Thread.sleep(pauseMs);
                }
                int next = round + 1;
                if (round < ROUNDS) update(s -> s.problem = "第 " + next + " 次試");
            }
        } catch (InterruptedException stopped) { Thread.currentThread().interrupt(); return;
        } catch (IOException | RuntimeException failed) {
            log.add("停在這裡：" + reason(failed));
            problem = failed instanceof Problem ? failed.getMessage()
                : failed instanceof SecurityException ? "還沒允許「附近裝置」權限" : problem;
        }
        if (state.phase == JabraState.Phase.OFF) return;
        JabraState next = new JabraState();
        next.phase = JabraState.Phase.FAILED;
        next.name = found.name;
        next.problem = problem;
        next.busy = !found.name.isEmpty(); // The headset is there; its control line did not answer.
        publish(next);
        result(tried ? "no-answer" : "not-ready");
    }
    private boolean answers(Way way, JabraState found, Trace log) {
        Pipe opened;
        try { opened = way.open(); }
        catch (IOException | RuntimeException failed) { log.add(way.name() + "：接不上，" + reason(failed)); return false; }
        pipe = opened;
        Thread reader = new Thread(() -> listen(opened), "jabra-read");
        reader.setDaemon(true);
        reader.start();
        try {
            greet(found);
            log.add(way.name() + "：通了，型號 " + found.product + "，模式 " + found.mode + "，可切 " + found.modes
                + "，電量 " + found.left + "／" + found.right + "／" + found.both + "，盒 " + found.box);
            return true;
        } catch (IOException | RuntimeException silent) {
            log.add(way.name() + "：接上了，但耳機沒回話，" + reason(silent));
            drop(opened);
            return false;
        }
    }
    private static String reason(Throwable failed) {
        String text = failed.getMessage();
        return failed.getClass().getSimpleName() + (text == null ? "" : "（" + text.replaceAll("(?i)([0-9a-f]{2}:){3,5}[0-9a-f]{2}", "＊") + "）");
    }
    private void greet(JabraState s) throws IOException {
        byte[] id = read(PRODUCT);
        if (id.length != 2) throw new IOException("unexpected identity");
        s.product = Gnp.u8(id, 0) | Gnp.u8(id, 1) << 8;
        s.mode = readMode();
        byte[] can = optional(SOUND_MODE, 0);
        if (can != null) {
            int at = can.length >= 4 && can[0] == 0 ? 1 : 0;
            if (can.length - at >= 3) { s.modes = Gnp.u8(can, at); s.hearThroughMax = Gnp.u8(can, at + 1); }
        }
        if (s.modes == 0) s.modes = s.mode;
        readStrength(s);
        byte[] battery = optional(BATTERY, 1);
        if (battery != null) s.readBattery(battery);
    }
    // The first screen is already usable; these arrive one after another.
    private void loadRest() {
        step(s -> { byte[] v = optional(FIRMWARE); if (v != null) s.firmware = JabraState.text(v); });
        step(this::readEq);
        step(this::readSettings);
        step(this::readButtons);
        byte[] events = optional(EVENTS);
        if (events != null && events.length >= 4 && events.length <= 56 && events.length % 4 == 0) {
            byte[] wanted = new byte[events.length];
            wanted[2] = (byte) (events[2] & 0x02);
            wanted[3] = (byte) (events[3] & 0x96);
            try { write(EVENTS, wanted); }
            catch (IOException refused) { trace.add("耳機不主動通知，按耳機切換時畫面不會跟著變：" + reason(refused)); }
        }
    }
    private interface Load { void into(JabraState s) throws IOException; }
    private void step(Load load) {
        if (!state.ready()) return;
        JabraState next = state.copy();
        try { load.into(next); }
        catch (IOException | RuntimeException missing) { trace.add("這一項沒讀成：" + reason(missing)); return; }
        if (state.ready()) publish(next);
    }
    private int readMode() throws IOException {
        Integer mode = JabraState.selected(read(SOUND_MODE, 1), 1);
        if (mode == null || mode != 1 && mode != 2 && mode != 4) throw new IOException("unexpected sound mode");
        return mode;
    }
    private void readStrength(JabraState s) {
        s.hearThrough = null;
        if (s.hearThroughMax == 0) return;
        byte[] data = optional(SOUND_MODE, 2);
        Integer raw = data == null ? null : JabraState.selected(data, 2);
        if (raw != null && raw <= s.hearThroughMax) s.hearThrough = s.hearThroughMax - raw; // Zero is the strongest.
    }
    private void readEq(JabraState s) {
        byte[] data = optional(EQ, 0);
        s.eq = data == null ? null : JabraState.Equalizer.parse(data);
    }
    private void readSettings(JabraState s) {
        byte[] sleep = optional(SLEEP), voice = optional(ANNOUNCEMENTS);
        s.sleepMinutes = sleep != null && sleep.length == 1 ? Integer.valueOf(Gnp.u8(sleep, 0) * 5) : null;
        s.announcements = voice != null && voice.length == 1 && voice[0] >= 0 && voice[0] <= 2 ? Integer.valueOf(voice[0]) : null;
        s.autoPause = null;
        if (s.product == JabraState.ELITE_10) {
            byte[] v = optional(PAUSE_10, 0);
            if (v != null && v.length == 2 && v[0] == 0) s.autoPause = v[1] == 1;
        } else if (s.product == JabraState.ELITE_85T) {
            byte[] v = optional(PAUSE_85T);
            if (v != null && v.length == 1) s.autoPause = v[0] == 0; // Reversed on this model.
        }
    }
    private void readButtons(JabraState s) throws IOException {
        Map<Integer, Integer> found = new LinkedHashMap<>();
        for (byte context : read(BUTTON_CONTEXTS)) {
            if (context < 0 || context > 2) continue;
            byte[] records = read(BUTTONS, context);
            if (records.length % 4 != 0) throw new IOException("unexpected buttons");
            for (int i = 0; i < records.length; i += 4) {
                int side = Gnp.u8(records, i + 1), gesture = Gnp.u8(records, i + 2);
                if (records[i] != context || side > 1 || gesture > 2) throw new IOException("unexpected buttons");
                found.put(JabraState.button(context, side, gesture), Gnp.u8(records, i + 3));
            }
        }
        s.buttons = new TreeMap<>(found);
        if (s.product != JabraState.ELITE_10) return;
        byte[] spotify = optional(SPOTIFY), assistant = optional(ASSISTANT, 3);
        s.spotify = spotify != null && spotify.length == 1 ? Integer.valueOf(Gnp.u8(spotify, 0)) : null;
        s.assistant = assistant != null && assistant.length == 1 ? Integer.valueOf(Gnp.u8(assistant, 0)) : null;
    }

    // ---- Changes. Each one writes, reads back and shows what the earbuds really hold. ----
    private interface Edit { boolean run(JabraState s) throws IOException, InterruptedException; }
    private void edit(Edit edit) {
        if (!state.ready()) return;
        worker.execute(() -> {
            if (!state.ready()) return;
            JabraState next = state.copy();
            String problem = null;
            try {
                if (!next.known()) throw new Problem("這個型號還沒驗證過，先不改它的設定");
                if (!edit.run(next)) problem = "耳機沒有套用，畫面已改回它現在的設定";
            } catch (InterruptedException stopped) { Thread.currentThread().interrupt(); return;
            } catch (IOException | RuntimeException failed) {
                problem = failed instanceof Problem || failed instanceof Refused ? failed.getMessage() : "沒有收到耳機確認，請再試一次";
            }
            trace.add("改設定：" + (problem == null ? "耳機確認了" : problem) + "，模式 " + next.mode);
            if (!state.ready()) return;
            next.pendingMode = 0;
            next.problem = problem;
            publish(next);
        });
    }
    void setMode(int mode) {
        if (!state.ready() || state.mode == mode && state.pendingMode == 0) return;
        update(s -> { s.pendingMode = mode; s.problem = null; });
        edit(s -> {
            write(SOUND_MODE, 1, mode);
            Thread.sleep(SETTLE_MS); // The earbuds first answer with the old mode.
            s.mode = readMode();
            readStrength(s);
            return s.mode == mode;
        });
    }
    void nextMode() {
        JabraState s = state;
        int[] order = {JabraState.MODE_ANC, JabraState.MODE_HEARTHROUGH, JabraState.MODE_OFF};
        int now = s.pendingMode != 0 ? s.pendingMode : s.mode, at = 0;
        for (int i = 0; i < order.length; i++) if (order[i] == now) at = i;
        for (int i = 1; i <= order.length; i++) {
            int candidate = order[(at + i) % order.length];
            if ((s.modes & candidate) != 0) { setMode(candidate); return; }
        }
    }
    /** Goes through the sound modes once and puts the first one back. Only used by PhoneCheck. */
    void checkModes() {
        if (!state.ready()) { result("modes-skipped"); return; }
        edit(s -> {
            int first = s.mode;
            boolean right = true;
            try {
                for (int mode : new int[] {JabraState.MODE_HEARTHROUGH, JabraState.MODE_ANC, JabraState.MODE_OFF}) {
                    if ((s.modes & mode) != 0) right &= switched(s, mode);
                }
            } finally { right &= switched(s, first); }
            readStrength(s);
            result(right ? "modes-ok" : "modes-wrong");
            return right;
        });
        worker.execute(() -> result("modes-done"));
    }
    private boolean switched(JabraState s, int mode) throws IOException, InterruptedException {
        write(SOUND_MODE, 1, mode);
        Thread.sleep(SETTLE_MS);
        s.mode = readMode();
        trace.add("試模式 " + mode + "，耳機回 " + s.mode);
        Thread.sleep(pauseMs); // Long enough to hear it.
        return s.mode == mode;
    }
    void setHearThrough(int level) {
        edit(s -> {
            write(SOUND_MODE, 2, s.hearThroughMax - level);
            readStrength(s);
            return s.hearThrough != null && s.hearThrough == level;
        });
    }
    void setEq(int[] gains) {
        int[] wanted = gains.clone();
        edit(s -> {
            if (s.eq == null) throw new Problem("這副耳機沒有回報等化器");
            write(EQ, s.eq.write(wanted));
            readEq(s);
            return s.eq != null && Arrays.equals(s.eq.gain, wanted);
        });
    }
    void setAutoPause(boolean on) {
        edit(s -> {
            if (s.product == JabraState.ELITE_10) write(PAUSE_10, 0, on ? 1 : 0); else write(PAUSE_85T, on ? 0 : 1);
            readSettings(s);
            return s.autoPause != null && s.autoPause == on;
        });
    }
    void setSleep(int minutes) {
        edit(s -> { write(SLEEP, minutes / 5); readSettings(s); return s.sleepMinutes != null && s.sleepMinutes == minutes; });
    }
    void setAnnouncements(int kind) {
        edit(s -> { write(ANNOUNCEMENTS, kind); readSettings(s); return s.announcements != null && s.announcements == kind; });
    }
    void setButton(int button, int action) {
        edit(s -> {
            readButtons(s);
            String locked = s.buttonLock(button);
            if (locked != null) throw new Problem(locked);
            write(BUTTONS, JabraState.context(button), JabraState.side(button), JabraState.gesture(button), action);
            readButtons(s);
            return Integer.valueOf(action).equals(s.buttons.get(button));
        });
    }
    void resetButtons(int context) {
        edit(s -> {
            readButtons(s);
            for (int button : s.buttons.keySet())
                if (JabraState.context(button) == context && s.buttonLock(button) != null) throw new Problem("有按鍵被保留，要到 Sound+ 還原");
            write(BUTTON_DEFAULTS, context);
            readButtons(s);
            return true;
        });
    }

    // ---- Wire ----
    private byte[] optional(int topic, int... selector) {
        try { return read(topic, selector); }
        catch (IOException missing) { trace.add("讀不到 " + Integer.toHexString(topic) + "：" + reason(missing)); return null; }
    }
    private byte[] read(int topic, int... selector) throws IOException {
        Gnp reply = exchange(Gnp.READ, topic, Gnp.bytes(selector), REPLY_MS);
        if (reply == null) throw new IOException("no reply to " + Integer.toHexString(topic));
        return reply.data;
    }
    private void write(int topic, int... values) throws IOException { write(topic, Gnp.bytes(values)); }
    // Some writes are never acknowledged. The caller reads the value back in any case.
    private void write(int topic, byte[] values) throws IOException { exchange(Gnp.WRITE, topic, values, WRITE_MS); }

    private Gnp exchange(int kind, int topic, byte[] data, long timeout) throws IOException {
        Pipe line = pipe;
        if (line == null) throw new IOException("closed");
        BlockingQueue<Gnp> mine = new ArrayBlockingQueue<>(1);
        Gnp request;
        synchronized (lock) {
            sequence = sequence % 255 + 1;
            request = Gnp.request(sequence, kind, topic, data);
            waiting = request;
            answer = mine;
        }
        try {
            line.out().write(request.encode());
            line.out().flush();
            Gnp reply = mine.poll(timeout, TimeUnit.MILLISECONDS);
            if (reply != null && reply.isNak()) throw new Refused(reply.refusal());
            return reply;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new IOException(stopped);
        } finally {
            synchronized (lock) { if (waiting == request) { waiting = null; answer = null; } }
        }
    }
    private void listen(Pipe line) {
        Gnp.Parser parser = new Gnp.Parser();
        byte[] buffer = new byte[1024];
        try {
            InputStream in = line.in();
            for (int count; (count = in.read(buffer)) >= 0; )
                for (Gnp frame : parser.feed(buffer, count)) received(frame);
        } catch (IOException ended) { /* Handled below, together with a normal end. */ }
        if (pipe != line) return; // We hung up ourselves.
        drop(line);
        if (!state.ready()) return; // answers() reports the failure.
        trace.add("線斷了");
        JabraState next = new JabraState();
        next.phase = JabraState.Phase.FAILED;
        next.problem = "耳機斷線了，或收進盒子";
        publish(next);
    }
    private void received(Gnp frame) {
        synchronized (lock) {
            if (waiting != null && frame.settles(waiting) && !(frame.isAck() && waiting.kind == Gnp.READ)) answer.offer(frame);
        }
        if (frame.kind != Gnp.EVENT) return;
        if (frame.topic == BATTERY) { worker.execute(() -> step(s -> { if (!s.readBattery(frame.data)) throw new IOException(); })); return; }
        if (frame.topic != EVENTS && frame.topic != SOUND_MODE || refreshQueued) return;
        // Pressed on the earbud, or changed elsewhere. Read the settled value, not the transition.
        refreshQueued = true;
        worker.schedule(() -> {
            refreshQueued = false;
            step(s -> { s.mode = readMode(); readStrength(s); });
        }, SETTLE_MS, TimeUnit.MILLISECONDS);
    }

    /** Finds the connected headset and opens its serial port. */
    @SuppressLint("MissingPermission") // Checked before the link is used; revocation is reported as a sentence.
    static final class BluetoothSource implements Source {
        private static final UUID SERIAL_PORT = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");
        private static final long CONNECT_MS = 6000;
        private final Context context;
        BluetoothSource(Context context) { this.context = context; }

        @Override public List<Way> ways(JabraState state, Trace trace) throws IOException {
            if (!Prefs.permitted(context)) throw new Problem("還沒允許「附近裝置」權限");
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null || !adapter.isEnabled()) throw new Problem("手機藍牙沒有開");
            // Settings travel over classic Bluetooth. Asking for it while the earbuds use LE Audio pulls them off that link.
            if (modern(context)) throw new Problem(MODERN);
            BluetoothDevice device = connected(adapter, trace);
            String name = device.getName();
            state.name = name == null ? "" : name;
            android.os.ParcelUuid[] services = device.getUuids();
            StringBuilder known = new StringBuilder();
            if (services != null) for (android.os.ParcelUuid service : services) known.append(service.getUuid().toString(), 4, 8).append(' ');
            trace.add("耳機「" + state.name + "」，服務 " + (known.length() == 0 ? "沒列出" : known.toString().trim()));
            return List.of(
                way(context, "標準序列埠", () -> device.createInsecureRfcommSocketToServiceRecord(SERIAL_PORT)),
                way(context, "29 號線", () -> numbered(device, 29)),
                way(context, "標準序列埠（加密）", () -> device.createRfcommSocketToServiceRecord(SERIAL_PORT)),
                way(context, "3 號線", () -> numbered(device, 3)));
        }
        private BluetoothDevice connected(BluetoothAdapter adapter, Trace trace) throws IOException {
            // A phone may use the earbuds for music or LE Audio without listing them as a call headset.
            Map<String, Integer> profiles = new LinkedHashMap<>();
            profiles.put("通話", BluetoothProfile.HEADSET);
            profiles.put("音樂", BluetoothProfile.A2DP);
            if (android.os.Build.VERSION.SDK_INT >= 33) profiles.put("LE Audio", BluetoothProfile.LE_AUDIO);
            List<BluetoothDevice> devices = new ArrayList<>();
            for (Map.Entry<String, Integer> profile : profiles.entrySet()) {
                List<BluetoothDevice> listed = listed(adapter, profile.getValue());
                trace.add(profile.getKey() + "連著 " + listed.size() + " 副");
                for (BluetoothDevice device : listed) if (!devices.contains(device)) devices.add(device);
            }
            if (devices.isEmpty()) throw new Problem("耳機沒有連上手機");
            for (BluetoothDevice device : devices) {
                String name = device.getName();
                if (name != null && (name.toLowerCase(Locale.ROOT).contains("jabra") || name.toLowerCase(Locale.ROOT).contains("elite"))) return device;
            }
            if (devices.size() == 1) return devices.get(0); // It may have been renamed.
            throw new Problem("連著的耳機裡沒有 Jabra");
        }
        private List<BluetoothDevice> listed(BluetoothAdapter adapter, int profile) {
            BlockingQueue<List<BluetoothDevice>> found = new ArrayBlockingQueue<>(1);
            boolean asked = adapter.getProfileProxy(context, new BluetoothProfile.ServiceListener() {
                @Override public void onServiceConnected(int id, BluetoothProfile proxy) {
                    List<BluetoothDevice> devices = new ArrayList<>();
                    try { devices.addAll(proxy.getConnectedDevices()); } catch (SecurityException revoked) { /* Empty list. */ }
                    adapter.closeProfileProxy(id, proxy);
                    found.offer(devices);
                }
                @Override public void onServiceDisconnected(int id) { }
            }, profile);
            List<BluetoothDevice> devices = null;
            try { if (asked) devices = found.poll(3, TimeUnit.SECONDS); }
            catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
            return devices == null ? List.of() : devices;
        }
        private interface Factory { BluetoothSocket create() throws Exception; }
        // Fixed channels have no public method. They are only tried after the standard way failed.
        private static BluetoothSocket numbered(BluetoothDevice device, int channel) throws Exception {
            return (BluetoothSocket) device.getClass().getMethod("createInsecureRfcommSocket", int.class).invoke(device, channel);
        }
        private static Way way(Context context, String name, Factory factory) {
            return new Way() {
                @Override public String name() { return name; }
                @Override public Pipe open() throws IOException {
                    if (modern(context)) throw new IOException(MODERN); // Switched over between two tries.
                    return line(factory);
                }
            };
        }
        static final String MODERN = "耳機現在走 LE Audio，設定頁先不連，免得耳機一直斷線";
        static boolean modern(Context context) {
            for (android.media.AudioDeviceInfo port : context.getSystemService(android.media.AudioManager.class).getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS))
                if (port.getType() == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET) return true;
            return false;
        }
        private static Pipe line(Factory factory) throws IOException {
            BluetoothSocket socket;
            try { socket = factory.create(); }
            catch (java.lang.reflect.InvocationTargetException inside) { throw new IOException("手機不給用：" + inside.getCause(), inside); }
            catch (Exception unavailable) { throw new IOException("手機不給用：" + unavailable.getClass().getSimpleName(), unavailable); }
            CountDownLatch done = new CountDownLatch(1);
            Throwable[] refused = new Throwable[1];
            Thread connecting = new Thread(() -> {
                try { socket.connect(); } catch (IOException | RuntimeException failed) { refused[0] = failed; }
                done.countDown();
            }, "jabra-connect");
            connecting.setDaemon(true);
            connecting.start();
            boolean finished = false;
            try { finished = done.await(CONNECT_MS, TimeUnit.MILLISECONDS); }
            catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
            if (!finished || refused[0] != null) {
                try { socket.close(); } catch (IOException ignored) { }
                throw !finished ? new IOException("等 " + CONNECT_MS / 1000 + " 秒沒有回應") : new IOException(refused[0].getMessage(), refused[0]);
            }
            return new Pipe() {
                @Override public InputStream in() throws IOException { return socket.getInputStream(); }
                @Override public OutputStream out() throws IOException { return socket.getOutputStream(); }
                @Override public void close() throws IOException { socket.close(); }
            };
        }
    }
}
