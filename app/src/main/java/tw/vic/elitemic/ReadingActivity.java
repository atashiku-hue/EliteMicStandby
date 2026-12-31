package tw.vic.elitemic;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.*;
import android.text.*;
import android.text.style.*;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

/**
 * The person reads two sentences to the dictation app, twice. Either to compare two ways to begin on the headset,
 * or the headset with the phone. This page marks the text that comes back.
 */
public class ReadingActivity extends Activity {
    static final String[] SENTENCES = {
        "下午我要去新竹找客戶，先確認樣品有沒有寄出，再回公司整理報價單。",
        "金魚的水溫不要一次降太多，換水之前先量溫度，再慢慢把水加進去。"};
    static final int ROUNDS = 4;
    /** WAIT: speak after the beep. HUM: speak at once, but say "um" first. PLAIN: the headset as it is every day. PHONE: the phone microphone. */
    enum Way { WAIT, HUM, PLAIN, PHONE }
    static final Way[] BEGINNINGS = {Way.WAIT, Way.WAIT, Way.HUM, Way.HUM}, MICROPHONES = {Way.PLAIN, Way.PLAIN, Way.PHONE, Way.PHONE};
    private Way[] plan = BEGINNINGS;
    enum Step { IDLE, SWITCHING, TAP, OPENING, SPEAK, TYPING, SHOWN, DONE }
    private static final long TICK_MS = 100, SWITCH_MS = 2500, REST_MS = 1500, LATE_MS = 4000, QUIET_MS = 1500, NO_TEXT_MS = 15000, SHOW_MS = 3000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable ticker = this::tick;
    private Ui ui;
    private AudioManager audio;
    private StateBar bar;
    private TextView sentence;
    private final TextView[] marks = new TextView[ROUNDS];
    private EditText words;
    private Button start, other, again, copy;
    private LinearLayout results;
    private ScrollView scroll;
    private final String[] lines = new String[ROUNDS];
    private final int[] mistakes = new int[ROUNDS];
    Step step = Step.IDLE;
    private int round;
    private long since, opened, heard, lastEdit, spoken;
    private boolean late;

    boolean headset(int round) { return plan[round] != Way.PHONE; }
    private String name(int round) {
        switch (plan[round]) {
            case WAIT: return "等嗶";
            case HUM: return "先嗯";
            case PHONE: return "手機";
            default: return "Jabra";
        }
    }

    @Override public void onCreate(Bundle saved) {
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        super.onCreate(saved);
        audio = getSystemService(AudioManager.class);
        ui = new Ui(this);
        ui.paintBars(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout box = ui.column();
        box.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(28));
        box.addView(ui.strong("念稿測試", 22));
        LinearLayout row = ui.row();
        for (int i = 0; i < ROUNDS; i++) {
            marks[i] = ui.text((i + 1) + " " + name(i), 14, ui.quiet);
            marks[i].setGravity(Gravity.CENTER);
            marks[i].setPadding(0, ui.dp(6), 0, ui.dp(6));
            LinearLayout.LayoutParams place = Ui.share();
            if (i > 0) place.leftMargin = ui.dp(6);
            row.addView(marks[i], place);
        }
        box.addView(row, ui.below(8));
        bar = new StateBar(ui, false);
        box.addView(bar, ui.below(10));
        LinearLayout card = ui.card(box);
        sentence = ui.strong(SENTENCES[0], 21);
        card.addView(sentence, Ui.fill());
        words = new EditText(this);
        words.setTextSize(16);
        words.setTextColor(ui.text);
        words.setHintTextColor(ui.quiet);
        words.setHint("Typeless 的字會出現在這裡");
        words.setGravity(Gravity.TOP | Gravity.START);
        words.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        words.setMinLines(2);
        words.setBackground(ui.shape(ui.card, 16));
        words.setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10));
        words.setSaveEnabled(false);
        words.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int from, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int from, int before, int count) { }
            @Override public void afterTextChanged(Editable text) { lastEdit = SystemClock.elapsedRealtime(); }
        });
        box.addView(words, ui.below(10));
        again = ui.button("這句重念", false);
        again.setOnClickListener(v -> enter(Step.SWITCHING));
        box.addView(again, ui.below(10));
        copy = ui.button("複製結果給 Claude", true);
        copy.setOnClickListener(v -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("念稿測試", report()));
            Toast.makeText(this, "複製好了，貼給 Claude", Toast.LENGTH_SHORT).show();
        });
        box.addView(copy, ui.below(10));
        start = ui.button("開始", true);
        start.setOnClickListener(v -> begin(plan));
        box.addView(start, ui.below(10));
        other = ui.button("改比 Jabra 和手機", false);
        other.setOnClickListener(v -> begin(plan == BEGINNINGS ? MICROPHONES : BEGINNINGS));
        box.addView(other, ui.below(10));
        results = ui.column();
        box.addView(results, Ui.fill());
        Button deeper = ui.button("進階：錄音比較（不經過 Typeless）", false);
        deeper.setOnClickListener(v -> startActivity(new Intent(this, SoundCheckActivity.class)));
        box.addView(deeper, ui.below(16));
        box.addView(ui.text("字只留在這一頁，離開就沒了。按「複製結果」才會帶走。", 13, ui.quiet), ui.below(10));
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.page);
        scroll.setFillViewport(true);
        scroll.addView(box);
        setContentView(scroll);
        bar.show(StateBar.Kind.WAIT, "還沒開始", "比兩種開頭：等「嗶」再念，和先說「嗯」再念。都用 Jabra，共 4 句，大約 1 分半");
        render();
    }
    boolean recording() { return !audio.getActiveRecordingConfigurations().isEmpty(); }
    String stage() { return Prefs.of(this).getString(StandbyService.STAGE, StandbyService.IDLE); }
    private boolean connected() {
        for (AudioDeviceInfo port : audio.getAvailableCommunicationDevices())
            if (port.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || port.getType() == AudioDeviceInfo.TYPE_BLE_HEADSET) return true;
        return false;
    }
    private void begin(Way[] chosen) {
        plan = chosen;
        if (!Prefs.of(this).getBoolean("enabled", false) || !Prefs.permitted(this)) { bar.show(StateBar.Kind.PROBLEM, "聽寫待命沒有開", "回上一頁按「開啟」，再來一次"); return; }
        if (!connected()) { bar.show(StateBar.Kind.PROBLEM, "手機沒看到 Jabra", "戴好、連上手機，再按開始"); return; }
        if (recording()) { bar.show(StateBar.Kind.PROBLEM, "有 App 正在錄音", "先把 Typeless 停掉，再按開始"); return; }
        java.util.Arrays.fill(lines, null);
        results.removeAllViews();
        round = 0;
        enter(Step.SWITCHING);
        tick();
    }
    private void enter(Step next) {
        step = next;
        since = SystemClock.elapsedRealtime();
        switch (next) {
            case SWITCHING:
                late = false; opened = heard = spoken = 0;
                sentence.setText(SENTENCES[round % SENTENCES.length]);
                words.setText("");
                hold(); // Every sentence starts with the headset closed, like the first one of the day.
                StandbyService.noLead = plan[round] == Way.HUM;
                bar.show(StateBar.Kind.WAIT, "等一下", "第 " + (round + 1) + " 句，" + (plan[round] == Way.WAIT ? "聽到「嗶」才念" : plan[round] == Way.HUM ? "先說「嗯」再念" : "用 " + name(round) + " 收音") + "。先看一眼稿");
                scroll.scrollTo(0, 0);
                break;
            case TAP:
                words.requestFocus();
                getSystemService(InputMethodManager.class).showSoftInput(words, 0);
                bar.show(StateBar.Kind.TAP, "點 Typeless 的球", "點了先不要念，等這裡變色");
                break;
            case OPENING:
                opened = since;
                bar.show(StateBar.Kind.HOLD, "先不要念", plan[round] == Way.HUM || !headset(round) ? "等這裡變色" : "等「嗶」一聲");
                break;
            case SPEAK:
                spoken = since;
                break;
            case TYPING:
                bar.show(StateBar.Kind.WAIT, "收到，等字出來", "Typeless 正在打字");
                break;
            case SHOWN:
                judge();
                break;
            case DONE:
                giveBack();
                StandbyService.noLead = false;
                words.clearFocus();
                getSystemService(InputMethodManager.class).hideSoftInputFromWindow(words.getWindowToken(), 0);
                bar.show(StateBar.Kind.DONE, "測完了", total(0) + "，" + total(ROUNDS / 2) + "。按「複製結果給 Claude」");
                break;
            default:
        }
        render();
    }
    private void tick() {
        main.removeCallbacks(ticker);
        if (step == Step.IDLE || step == Step.DONE) return;
        long now = SystemClock.elapsedRealtime(), passed = now - since;
        boolean on = recording();
        if (!headset(round) || step == Step.SWITCHING && passed < REST_MS) hold(); else giveBack();
        switch (step) {
            case SWITCHING:
                if (passed < SWITCH_MS) break;
                if (on) bar.show(StateBar.Kind.TAP, "再點一次球", "先把現在這段錄音停掉"); else enter(Step.TAP);
                break;
            case TAP:
                if (on) enter(Step.OPENING);
                break;
            case OPENING:
                if (!on) { enter(Step.TYPING); break; }
                if (!headset(round)) { if (passed >= 500) enter(Step.SPEAK); break; }
                if (heard == 0 && (StandbyService.HEADSET.equals(stage()) || StandbyService.WARMING.equals(stage()))) heard = now;
                if (StandbyService.HEADSET.equals(stage())) { if (plan[round] != Way.HUM || now - heard >= 300) enter(Step.SPEAK); }
                else if (heard == 0 && passed >= LATE_MS) { late = true; enter(Step.SPEAK); }
                break;
            case SPEAK:
                if (!on) enter(Step.TYPING);
                break;
            case TYPING:
                if (on && words.length() == 0) enter(Step.OPENING); // Tapped once more.
                else if (words.length() > 0 ? now - lastEdit >= QUIET_MS : passed >= NO_TEXT_MS) enter(Step.SHOWN);
                break;
            case SHOWN:
                if (passed < SHOW_MS) break;
                if (++round < ROUNDS) enter(Step.SWITCHING); else { round = ROUNDS - 1; enter(Step.DONE); }
                break;
            default:
        }
        if (step == Step.SPEAK) {
            boolean phone = !headset(round) || late;
            bar.show(phone ? StateBar.Kind.PHONE : StateBar.Kind.HEADSET, plan[round] == Way.HUM ? "先「嗯」再念" : "現在念", (late ? "Jabra 沒接上，這句是手機在收。" : (headset(round) ? "Jabra " : "手機") + "正在收。")
                + "念完再點一次球（" + (now - spoken) / 1000 + " 秒）");
        }
        if (step != Step.DONE) main.postDelayed(ticker, TICK_MS);
    }
    private void judge() {
        ReadingScore score = new ReadingScore(SENTENCES[round % SENTENCES.length], plan[round] == Way.HUM ? withoutHum(words.getText().toString()) : words.getText().toString());
        mistakes[round] = score.empty ? score.total : score.mistakes();
        long link = StandbyService.linkOpenedAt;
        String wait = !headset(round) ? "" : late ? "，Jabra 沒接上，手機收的" : link < opened ? "，沒看到 Jabra 接通"
            : String.format(java.util.Locale.ROOT, "，Jabra %.1f 秒才接通", (link - opened) / 1000.0);
        if (headset(round) && spoken > 0) wait += String.format(java.util.Locale.ROOT, "，%.1f 秒叫你念", (spoken - opened) / 1000.0);
        String title = (round + 1) + " " + name(round) + "：" + score;
        lines[round] = title + wait + "\n出來的字：" + (words.length() == 0 ? "（空白）" : words.getText().toString().replace('\n', ' '));
        LinearLayout card = ui.card(results);
        card.addView(ui.strong(title, 16));
        card.addView(ui.text(marked(score), 16, ui.text), ui.below(4));
        bar.show(score.mistakes() == 0 ? StateBar.Kind.DONE : StateBar.Kind.PROBLEM,
            score.empty || score.mistakes() == 0 ? score.toString() : "這句差 " + score.mistakes() + " 字",
            (score.empty || score.mistakes() == 0 ? "" : score + "。") + (round + 1 < ROUNDS ? "馬上換下一句" : "這是最後一句"));
    }
    static String withoutHum(String text) { return text.replaceFirst("^[\\s，。、…]*[嗯恩呃唔]+", ""); }
    private String total(int first) { return name(first) + "差 " + (mistakes[first] + mistakes[first + 1]) + " 字"; }
    private CharSequence marked(ReadingScore score) {
        SpannableStringBuilder text = new SpannableStringBuilder();
        for (ReadingScore.Part part : score.parts) {
            int from = text.length();
            text.append(part.mark == ReadingScore.Mark.EXTRA ? "［" + part.text + "］" : part.text);
            if (part.mark == ReadingScore.Mark.SAME) continue;
            text.setSpan(new ForegroundColorSpan(ui.orange), from, text.length(), 0);
            if (part.mark == ReadingScore.Mark.MISSING) text.setSpan(new StrikethroughSpan(), from, text.length(), 0);
            if (part.mark == ReadingScore.Mark.WRONG) text.setSpan(new UnderlineSpan(), from, text.length(), 0);
        }
        if (score.mistakes() > 0) text.append("\n槓掉＝沒出來，底線＝錯字，［］＝多出來的");
        return text;
    }
    String report() {
        StringBuilder all = new StringBuilder("念稿測試 ").append(android.text.format.DateFormat.format("MM-dd HH:mm", System.currentTimeMillis()))
            .append("｜App ").append(BuildConfig.VERSION_NAME).append("｜").append(Build.MODEL).append(" Android ").append(Build.VERSION.RELEASE);
        for (int i = 0; i < SENTENCES.length; i++) all.append("\n稿").append(i + 1).append("：").append(SENTENCES[i]);
        for (String line : lines) if (line != null) all.append('\n').append(line);
        if (step == Step.DONE) all.append("\n合計：").append(total(0)).append("，").append(total(ROUNDS / 2));
        return all.toString();
    }
    private void render() {
        boolean running = step != Step.IDLE && step != Step.DONE;
        for (int i = 0; i < ROUNDS; i++) {
            boolean here = running && i == round, over = lines[i] != null;
            marks[i].setText((i + 1) + " " + name(i));
            marks[i].setBackground(ui.shape(here ? ui.text : over ? ui.mintSoft : ui.raised, 10));
            marks[i].setTextColor(here ? ui.page : over ? ui.mint : ui.quiet);
        }
        start.setText(step == Step.DONE ? "再測一次" : "開始");
        start.setTextColor(step == Step.DONE ? ui.text : ui.onMint);
        start.setBackground(ui.pressable(ui.shape(step == Step.DONE ? ui.raised : ui.mint, 16)));
        start.setVisibility(running ? android.view.View.GONE : android.view.View.VISIBLE);
        other.setText(plan == BEGINNINGS ? "改比 Jabra 和手機" : "改比兩種開頭");
        other.setVisibility(running ? android.view.View.GONE : android.view.View.VISIBLE);
        again.setVisibility(running && step != Step.SHOWN ? android.view.View.VISIBLE : android.view.View.GONE);
        copy.setVisibility(step == Step.DONE ? android.view.View.VISIBLE : android.view.View.GONE);
    }
    /** The phone's own turn: the standby service keeps its hands off the headset. */
    private void hold() {
        boolean first = !SoundCheckActivity.busy();
        SoundCheckActivity.busyUntil = SystemClock.elapsedRealtime() + 10000;
        if (first) wake();
    }
    private void giveBack() { if (SoundCheckActivity.busy()) { SoundCheckActivity.busyUntil = 0; wake(); } }
    private void wake() {
        if (Prefs.of(this).getBoolean("enabled", false) && Prefs.permitted(this))
            try { startForegroundService(new Intent(this, StandbyService.class)); } catch (RuntimeException unavailable) { /* It re-checks by itself. */ }
    }
    @Override protected void onStop() {
        super.onStop();
        if (step == Step.IDLE || step == Step.DONE) return;
        giveBack();
        StandbyService.noLead = false;
        main.removeCallbacks(ticker);
        step = Step.IDLE;
        bar.show(StateBar.Kind.PROBLEM, "測到一半離開了", "按「開始」重新來");
        render();
    }
}
