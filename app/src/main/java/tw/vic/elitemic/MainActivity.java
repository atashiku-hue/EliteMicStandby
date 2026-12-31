package tw.vic.elitemic;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.os.*;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;

/** Three pages: the earbuds themselves, dictation, and settings. A page to talk into opens from the first two. */
public class MainActivity extends Activity implements SharedPreferences.OnSharedPreferenceChangeListener, JabraLink.Listener {
    private static final int BUDS = 0, DICTATION = 1, SETTINGS = 2, EQ = 3, BUTTONS = 4, TALK = 5;
    private static final String SOUND_PLUS = "com.jabra.moments";
    private Ui ui;
    private SharedPreferences prefs;
    private JabraLink link;
    private int page = BUDS;
    /** True while the talk page is in front. Only then may the service start the music again by itself. */
    static volatile boolean talking;
    private boolean started;
    private final ScrollView[] pages = new ScrollView[6];
    private final LinearLayout[] tabs = new LinearLayout[3];

    // Earbuds page
    private TextView name, connection, stripTitle, stripNote, modeNote, eqName, trouble, troubleTitle;
    private EarbudsView buds;
    private final TextView[] levels = new TextView[3];
    private final BatteryBar[] bars = new BatteryBar[3];
    private final Map<Integer, LinearLayout> modes = new LinkedHashMap<>();
    private LinearLayout batteries, troubleCard, modeCard, eqCard, strengthBox;
    private SeekBar strength;
    private EqView preview;
    private Button stripButton, closeSoundPlus;
    private ImageView stripIcon;

    // Dictation page
    private LinearLayout stageCard, sentenceList;
    private ImageView stageIcon;
    private TextView stageTitle, status, pauseStep;
    private Button enable, disable, prepare;
    private Ui.Line riding, gesture, always;

    // Talk page. Typeless shows its bubble only next to an open text field, so this page always has one.
    private EditText words;
    private StateBar talkBar;
    private Button talkPrepare, clear, type, copyTrace;
    // The bubble follows the text field. Keeping the field shut until the headset is ready keeps the phone's microphone out.
    private boolean boxOpen, byHand, wordsExpected;
    private long lastEdit = -10000;
    private final Handler boxTimer = new Handler(Looper.getMainLooper());
    private final Runnable shutBox = () -> { if (boxOpen && !byHand && !live()) lockWords(); };
    private LinearLayout lastSentence;
    private View tabBar;
    private int from = BUDS;
    private String cleared;
    private final Runnable keepWords = this::saveWords;

    // Settings pages
    private Ui.Line buttonsLine, autoPause, voice, sleep, ring, firmware;
    private EqView curve;
    private LinearLayout presets, buttonList;
    private String shownButtons = "", shownSentences;
    private String lastProblem;

    @Override public void onCreate(Bundle state) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(state);
        prefs = Prefs.of(this);
        link = JabraLink.get(this);
        ui = new Ui(this);
        ui.paintBars(this);
        LinearLayout root = ui.column();
        root.setBackgroundColor(ui.page);
        FrameLayout body = new FrameLayout(this);
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        for (int i = 0; i < pages.length; i++) {
            pages[i] = new ScrollView(this);
            pages[i].setClipToPadding(false);
            LinearLayout column = ui.column();
            column.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(24));
            pages[i].addView(column);
            body.addView(pages[i]);
            switch (i) {
                case BUDS: buildBuds(column); break;
                case DICTATION: buildDictation(column); break;
                case SETTINGS: buildSettings(column); break;
                case EQ: buildEq(column); break;
                case BUTTONS: buildButtons(column); break;
                default: buildTalk(column); break;
            }
        }
        tabBar = buildTabs();
        root.addView(tabBar);
        setContentView(root);
        if (state != null) from = state.getInt("from", BUDS);
        open(state == null ? BUDS : state.getInt("page", BUDS));
        if (state == null && !prefs.contains("enabled") && !prefs.getBoolean("introduced", false)) {
            prefs.edit().putBoolean("introduced", true).apply();
            begin();
        }
    }
    @Override protected void onSaveInstanceState(Bundle state) { super.onSaveInstanceState(state); state.putInt("page", page); state.putInt("from", from); }

    // ---- Frame ----
    private View buildTabs() {
        LinearLayout bar = ui.row();
        bar.setBackgroundColor(ui.card);
        bar.setPadding(ui.dp(8), ui.dp(6), ui.dp(8), ui.dp(6));
        String[] names = {"耳機", "聽寫", "設定"};
        Glyph.Kind[] icons = {Glyph.Kind.BUDS, Glyph.Kind.MIC, Glyph.Kind.SETTINGS};
        for (int i = 0; i < 3; i++) {
            int target = i;
            LinearLayout tab = ui.column();
            tab.setGravity(Gravity.CENTER);
            tab.setMinimumHeight(ui.dp(54));
            tab.addView(ui.icon(icons[i], ui.quiet), ui.size(24, 24));
            TextView label = ui.text(names[i], 12, ui.quiet);
            label.setTypeface(Ui.MEDIUM);
            tab.addView(label, Ui.wrap());
            tab.setContentDescription(names[i]);
            tab.setBackground(ui.pressable(ui.shape(0, 16)));
            tab.setOnClickListener(v -> open(target));
            bar.addView(tab, Ui.share());
            tabs[i] = tab;
        }
        return bar;
    }
    void open(int target) {
        if (target == TALK && page != TALK && page <= DICTATION) from = page;
        boolean left = page == TALK && target != TALK;
        page = target;
        talking = started && target == TALK;
        for (int i = 0; i < pages.length; i++) pages[i].setVisibility(i == target ? View.VISIBLE : View.GONE);
        int tab = target == EQ ? BUDS : target == BUTTONS ? SETTINGS : target == TALK ? from : target;
        for (int i = 0; i < tabs.length; i++) {
            int color = i == tab ? ui.mint : ui.quiet;
            tabs[i].setSelected(i == tab);
            ((Glyph) ((ImageView) tabs[i].getChildAt(0)).getDrawable()).setColor(color);
            ((TextView) tabs[i].getChildAt(1)).setTextColor(color);
        }
        pages[target].scrollTo(0, 0);
        show(tabBar, target != TALK); // The keyboard needs the room.
        if (target == TALK) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            byHand = false;
            if (live()) unlockWords(); else lockWords();
        } else if (left) {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            lockWords();
        }
    }
    private String stage() { return prefs.getBoolean("enabled", false) ? prefs.getString(StandbyService.STAGE, StandbyService.IDLE) : "off"; }
    private boolean live() { String stage = stage(); return StandbyService.READY.equals(stage) || StandbyService.WARMING.equals(stage) || StandbyService.HEADSET.equals(stage) || StandbyService.PHONE.equals(stage); }
    private void unlockWords() {
        boxTimer.removeCallbacks(shutBox);
        boolean opened = !boxOpen;
        boxOpen = true;
        words.setFocusableInTouchMode(true);
        words.setCursorVisible(true);
        if (opened || !words.hasFocus()) keyboard();
    }
    private void lockWords() {
        boxTimer.removeCallbacks(shutBox);
        boxOpen = false;
        words.clearFocus();
        words.setFocusable(false); // Also takes the bubble away.
        words.setCursorVisible(false);
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(words.getWindowToken(), 0);
    }
    private void renderBox(String stage) {
        if (page != TALK) return;
        if (StandbyService.HEADSET.equals(stage) || StandbyService.PHONE.equals(stage)) wordsExpected = true;
        if (live()) unlockWords();
        else if (boxOpen && !byHand && !boxTimer.hasCallbacks(shutBox)) shutLater();
    }
    // Typeless writes a moment after the recording ends, and a person may still be correcting a word.
    private void shutLater() {
        long wait = wordsExpected ? 8000 : 3000 - (SystemClock.elapsedRealtime() - lastEdit);
        wordsExpected = false;
        boxTimer.removeCallbacks(shutBox);
        if (wait <= 0) shutBox.run(); else boxTimer.postDelayed(shutBox, wait);
    }
    private void keyboard() {
        words.requestFocus();
        words.post(() -> {
            // Right after the page appears the phone may not accept the first request.
            if (page == TALK && !getSystemService(InputMethodManager.class).showSoftInput(words, 0))
                words.postDelayed(() -> { if (page == TALK) getSystemService(InputMethodManager.class).showSoftInput(words, 0); }, 250);
        });
    }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && page == TALK && boxOpen) keyboard();
    }
    @SuppressWarnings("deprecation") // The gesture back callback would need a newer minimum version.
    @Override public void onBackPressed() {
        if (page == EQ) open(BUDS);
        else if (page == BUTTONS) open(SETTINGS);
        else if (page == TALK) open(from);
        else if (page != BUDS) open(BUDS);
        else super.onBackPressed();
    }
    private TextView title(LinearLayout column, String text) {
        TextView view = ui.strong(text, 28);
        view.setPadding(ui.dp(4), ui.dp(8), 0, 0);
        column.addView(view);
        return view;
    }
    private void backTitle(LinearLayout column, String text, int target) {
        LinearLayout row = ui.row();
        ImageView back = ui.icon(Glyph.Kind.BACK, ui.text);
        back.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        back.setContentDescription("返回");
        back.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12));
        back.setBackground(ui.pressable(ui.shape(0, 24)));
        back.setOnClickListener(v -> open(target == TALK ? from : target));
        row.addView(back, ui.size(48, 48));
        row.addView(ui.strong(text, 24));
        column.addView(row);
    }

    // ---- Earbuds page ----
    private void buildBuds(LinearLayout column) {
        name = title(column, "藍牙耳機");
        connection = ui.text("", 15, ui.quiet);
        connection.setPadding(ui.dp(4), ui.dp(2), 0, 0);
        column.addView(connection);
        buds = new EarbudsView(this, ui);
        column.addView(buds, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(176)));

        batteries = ui.row();
        String[] parts = {"左耳", "充電盒", "右耳"};
        for (int i = 0; i < 3; i++) {
            LinearLayout part = ui.column();
            part.setGravity(Gravity.CENTER_HORIZONTAL);
            levels[i] = ui.strong("—", 20);
            part.addView(levels[i], Ui.wrap());
            bars[i] = new BatteryBar(this, ui);
            LinearLayout.LayoutParams size = ui.size(56, 6);
            size.topMargin = size.bottomMargin = ui.dp(5);
            part.addView(bars[i], size);
            part.addView(ui.text(parts[i], 13, ui.quiet), Ui.wrap());
            batteries.addView(part, Ui.share());
        }
        column.addView(batteries, ui.below(4));

        troubleCard = ui.card(column);
        troubleTitle = ui.heading(troubleCard, "還沒連上耳機的設定");
        trouble = ui.text("", 15, ui.quiet);
        troubleCard.addView(trouble, ui.below(6));
        LinearLayout actions = ui.row();
        Button again = ui.button("再試一次", true);
        again.setOnClickListener(v -> { if (Prefs.permitted(this)) link.connect(); else requestPermissions(Prefs.REQUIRED, 1); });
        Button copy = ui.button("複製紀錄", false);
        copy.setOnClickListener(v -> copyConnection());
        actions.addView(again, Ui.share());
        LinearLayout.LayoutParams gap = Ui.share();
        gap.leftMargin = ui.dp(10);
        actions.addView(copy, gap);
        troubleCard.addView(actions, ui.below(14));
        closeSoundPlus = ui.button("去把 Sound+ 強制停止", false);
        closeSoundPlus.setOnClickListener(v -> launch(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", SOUND_PLUS, null))));
        troubleCard.addView(closeSoundPlus, ui.below(10));

        LinearLayout strip = ui.card(column);
        LinearLayout stripRow = ui.row();
        stripIcon = ui.icon(Glyph.Kind.MIC, ui.mint);
        stripRow.addView(stripIcon, ui.size(28, 28));
        LinearLayout words = ui.column();
        words.setPadding(ui.dp(12), 0, ui.dp(8), 0);
        stripTitle = ui.strong("", 17);
        stripNote = ui.text("", 13, ui.quiet);
        words.addView(stripTitle);
        words.addView(stripNote);
        stripRow.addView(words, Ui.share());
        stripButton = ui.button("準備講話", true);
        stripButton.setOnClickListener(v -> prepareNow());
        stripRow.addView(stripButton);
        strip.addView(stripRow);
        strip.setOnClickListener(v -> open(DICTATION));

        modeCard = ui.card(column);
        ui.heading(modeCard, "聲音模式");
        LinearLayout choice = ui.row();
        addMode(choice, JabraState.MODE_ANC, "降噪", Glyph.Kind.CANCEL);
        addMode(choice, JabraState.MODE_HEARTHROUGH, "通透", Glyph.Kind.OPEN);
        addMode(choice, JabraState.MODE_OFF, "關閉", Glyph.Kind.OFF);
        modeCard.addView(choice, ui.below(12));
        modeNote = ui.text("", 14, ui.quiet);
        modeCard.addView(modeNote, ui.below(10));
        strengthBox = ui.column();
        strengthBox.addView(ui.text("外面聲音放進來多少", 15, ui.text));
        strength = new SeekBar(this);
        strength.setContentDescription("通透強度");
        strength.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14));
        strength.setProgressTintList(ColorStateList.valueOf(ui.mint));
        strength.setThumbTintList(ColorStateList.valueOf(ui.mint));
        strength.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromPerson) { }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { link.setHearThrough(bar.getProgress()); }
        });
        strengthBox.addView(strength, Ui.fill());
        modeCard.addView(strengthBox, ui.below(12));

        eqCard = ui.card(column);
        LinearLayout eqRow = ui.row();
        LinearLayout eqWords = ui.column();
        eqWords.addView(ui.strong("等化器", 17));
        eqName = ui.text("", 14, ui.quiet);
        eqWords.addView(eqName);
        eqRow.addView(eqWords, Ui.share());
        preview = new EqView(this, ui, null);
        eqRow.addView(preview, ui.size(110, 44));
        eqRow.addView(ui.icon(Glyph.Kind.NEXT, ui.quiet), ui.size(22, 22));
        eqCard.addView(eqRow);
        eqCard.setOnClickListener(v -> open(EQ));
    }
    private void addMode(LinearLayout row, int mode, String label, Glyph.Kind kind) {
        LinearLayout box = ui.column();
        box.setGravity(Gravity.CENTER);
        box.setMinimumHeight(ui.dp(84));
        box.addView(ui.icon(kind, ui.text), ui.size(30, 30));
        TextView text = ui.text(label, 15, ui.text);
        text.setTypeface(Ui.MEDIUM);
        text.setPadding(0, ui.dp(6), 0, 0);
        box.addView(text, Ui.wrap());
        box.setContentDescription(label);
        box.setOnClickListener(v -> link.setMode(mode));
        LinearLayout.LayoutParams params = Ui.share();
        if (row.getChildCount() > 0) params.leftMargin = ui.dp(8);
        row.addView(box, params);
        modes.put(mode, box);
    }

    // ---- Dictation page ----
    private void buildDictation(LinearLayout column) {
        title(column, "聽寫");
        stageCard = ui.card(column);
        LinearLayout head = ui.row();
        stageIcon = ui.icon(Glyph.Kind.MIC, ui.mint);
        head.addView(stageIcon, ui.size(36, 36));
        stageTitle = ui.strong("", 24);
        stageTitle.setPadding(ui.dp(12), 0, 0, 0);
        head.addView(stageTitle, Ui.share());
        stageCard.addView(head);
        status = ui.text("", 15, ui.quiet);
        stageCard.addView(status, ui.below(8));
        prepare = ui.button("準備本次聽寫", true);
        prepare.setOnClickListener(v -> prepareNow());
        stageCard.addView(prepare, ui.below(14));
        enable = ui.button("啟用自動待命", true);
        enable.setOnClickListener(v -> begin());
        stageCard.addView(enable, ui.below(14));

        LinearLayout ride = ui.card(column);
        riding = ui.line(ride, "騎車模式").note("暫停音樂，就先把耳機麥克風打開").toggle((button, on) -> {
            if (on != Prefs.riding(this)) prefs.edit().putBoolean(Prefs.RIDING, on).apply();
            wake();
        });
        riding.title.setTypeface(Ui.MEDIUM);
        riding.title.setTextSize(17);
        step(ride, "1", "出發前先打開講話頁。嗶嗶以後，Typeless 的球才會出現。");
        pauseStep = step(ride, "2", "");
        step(ride, "3", "聽到「嗶嗶」，再點 Typeless 懸浮球講話。");
        step(ride, "4", "講完 12 秒沒有下一句，音樂自己接回去。離開講話頁就不會。");
        TextView care = ui.text("聽到一聲低音，是手機在收：照常講完，等「嗶嗶」，下一句就是耳機。嗶嗶之後不要再按耳機，會變成靜音。點懸浮球要碰手機，停好車再點。收音那段時間通透可能會關掉，車聲會變小。", 14, ui.quiet);
        ride.addView(care, ui.below(12));
        Button talk = ui.button("打開講話頁", false);
        talk.setOnClickListener(v -> open(TALK));
        ride.addView(talk, ui.below(12));

        LinearLayout log = ui.card(column);
        ui.heading(log, "最近是誰在收");
        sentenceList = ui.column();
        log.addView(sentenceList, ui.below(6));

        LinearLayout more = ui.card(column);
        ui.heading(more, "進階");
        gesture = ui.line(more, "用耳機手勢開麥克風").toggle((button, on) -> { VoiceCommand.setEnabled(this, on); render(); });
        ui.line(more, "可以講的時候嗶一聲").note("點球後等嗶再講，開頭比較不會被吃掉").toggle((button, on) ->
            prefs.edit().putBoolean(Prefs.GO_BEEP, on).apply()).show(Prefs.goBeep(this));
        always = ui.line(more, "持續開啟耳麥").note("不用等，但通透和音質可能一直受影響").toggle((button, on) -> {
            prefs.edit().putBoolean(Prefs.KEEP_VOICE_READY, on).apply();
            wake();
        });
        ui.line(more, "查看系統收音紀錄").opens(this::showTrace);
        ui.line(more, "量目前輸入的音量").note("六秒，只留數字，不錄音").opens(() -> startActivity(new Intent(this, LevelActivity.class)));
        disable = ui.button("停止待命", false);
        disable.setOnClickListener(v -> {
            prefs.edit().putBoolean("enabled", false).putString("status", "已停止").apply();
            stopService(new Intent(this, StandbyService.class));
        });
        more.addView(disable, ui.below(14));
    }
    // ---- Talk page ----
    private void buildTalk(LinearLayout column) {
        backTitle(column, "講話", TALK);
        talkBar = new StateBar(ui, true);
        column.addView(talkBar, ui.below(6));
        talkPrepare = ui.button("準備講話", true);
        talkPrepare.setOnClickListener(v -> prepareNow());
        column.addView(talkPrepare, ui.below(10));

        words = new EditText(this);
        words.setTextSize(20);
        words.setTextColor(ui.text);
        words.setHintTextColor(ui.quiet);
        words.setHint("點這裡準備講話。聽到嗶嗶，Typeless 的球會自己出現");
        words.setOnClickListener(v -> { if (!boxOpen && !StandbyService.OPENING.equals(stage())) prepareNow(); });
        words.setGravity(Gravity.TOP | Gravity.START);
        words.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        words.setMinLines(5);
        words.setBackground(ui.shape(ui.card, 20));
        words.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(16));
        words.setSaveEnabled(false); // Kept in its own file below, also when Android closes the app.
        words.setText(getSharedPreferences("talk", MODE_PRIVATE).getString("words", ""));
        words.setSelection(words.length());
        words.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable text) {
                if (text.length() > 0) cleared = null;
                lastEdit = SystemClock.elapsedRealtime();
                wordsExpected = false;
                if (boxTimer.hasCallbacks(shutBox)) shutLater();
                renderTalkButtons();
                words.removeCallbacks(keepWords);
                words.postDelayed(keepWords, 400);
            }
        });
        column.addView(words, ui.below(12));

        lastSentence = ui.column();
        lastSentence.setPadding(ui.dp(4), 0, ui.dp(4), 0);
        column.addView(lastSentence, ui.below(4));

        LinearLayout actions = ui.row();
        Button copy = ui.button("複製", false);
        copy.setOnClickListener(v -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("講話", words.getText().toString()));
            Toast.makeText(this, "複製好了", Toast.LENGTH_SHORT).show();
        });
        clear = ui.button("清空", false);
        clear.setOnClickListener(v -> {
            String back = cleared;
            String now = words.getText().toString();
            if (back != null) { cleared = null; words.setText(back); words.setSelection(back.length()); }
            else if (!now.isEmpty()) { words.setText(""); cleared = now; }
            renderTalkButtons();
        });
        type = ui.button("打字", false);
        type.setOnClickListener(v -> { byHand = true; unlockWords(); render(); });
        actions.addView(copy, Ui.share());
        for (Button button : new Button[] {type, clear}) {
            LinearLayout.LayoutParams gap = Ui.share();
            gap.leftMargin = ui.dp(8);
            actions.addView(button, gap);
        }
        column.addView(actions, ui.below(10));
        copyTrace = ui.button("這句收錯了，複製紀錄", false);
        copyTrace.setOnClickListener(v -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("系統收音紀錄", SystemAudioTrace.report(prefs)));
            Toast.makeText(this, "複製好了，貼給 Claude", Toast.LENGTH_SHORT).show();
        });
        column.addView(copyTrace, ui.below(10));
        Button compare = ui.button("念稿測試：Jabra 和手機各念兩句", false);
        compare.setOnClickListener(v -> startActivity(new Intent(this, ReadingActivity.class)));
        column.addView(compare, ui.below(10));
        column.addView(ui.text("字只留在這支手機，按清空就沒了。這一頁開著，螢幕不會自己關。", 13, ui.quiet), ui.below(10));
        renderTalkButtons();
    }
    private void renderTalkButtons() { if (clear != null) clear.setText(cleared != null && words.length() == 0 ? "放回去" : "清空"); }
    private void saveWords() { getSharedPreferences("talk", MODE_PRIVATE).edit().putString("words", words.getText().toString()).apply(); }

    private TextView step(LinearLayout parent, String number, String words) {
        LinearLayout row = ui.row();
        row.setGravity(Gravity.TOP);
        TextView badge = ui.text(number, 14, ui.mint);
        badge.setTypeface(Ui.MEDIUM);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(ui.shape(ui.mintSoft, 13));
        row.addView(badge, ui.size(26, 26));
        TextView text = ui.text(words, 16, ui.text);
        text.setPadding(ui.dp(12), ui.dp(1), 0, 0);
        row.addView(text, Ui.share());
        parent.addView(row, ui.below(10));
        return text;
    }
    private void showTrace() {
        String report = SystemAudioTrace.report(prefs);
        dialog().setTitle("系統收音紀錄").setMessage(report).setNegativeButton("關閉", null)
            .setPositiveButton("複製紀錄", (dialog, which) -> getSystemService(ClipboardManager.class)
                .setPrimaryClip(ClipData.newPlainText("系統收音紀錄", report))).show();
    }

    private String connectionReport() {
        return "Sound+：" + (soundPlusInstalled() ? "有裝" : "沒裝") + "\n" + link.report();
    }
    private void copyConnection() {
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("耳機連線紀錄", connectionReport()));
        Toast.makeText(this, "已複製，貼到 Claude 對話就好", Toast.LENGTH_LONG).show();
    }
    private boolean soundPlusInstalled() {
        try { getPackageManager().getPackageInfo(SOUND_PLUS, 0); return true; }
        catch (PackageManager.NameNotFoundException absent) { return false; }
    }

    // ---- Settings page ----
    private void buildSettings(LinearLayout column) {
        title(column, "設定");
        LinearLayout ears = ui.card(column);
        ui.heading(ears, "耳機");
        buttonsLine = ui.line(ears, "按鍵改功能").note("左右耳按一下、兩下、三下").opens(() -> open(BUTTONS));
        autoPause = ui.line(ears, "拿下耳機就暫停").toggle((button, on) -> link.setAutoPause(on));
        voice = ui.line(ears, "提示聲").opens(() -> choose("提示聲", VOICES, link.state().announcements == null ? -1 : link.state().announcements, link::setAnnouncements));
        sleep = ui.line(ears, "沒用多久自動關機").opens(() -> {
            Integer now = link.state().sleepMinutes;
            int at = -1;
            for (int i = 0; i < SLEEP.length; i++) if (now != null && SLEEP[i] == now) at = i;
            choose("沒用多久自動關機", SLEEPS, at, i -> link.setSleep(SLEEP[i]));
        });
        ring = ui.line(ears, "讓耳機響").note("掉在附近時用，聲音會慢慢變大").opens(this::ringEarbuds);

        LinearLayout phone = ui.card(column);
        ui.heading(phone, "手機");
        ui.line(phone, "把開關放到下拉選單").note("降噪／通透，和「準備聽寫」").opens(this::addTiles);
        ui.line(phone, "藍牙設定").opens(() -> launch(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));

        LinearLayout sound = ui.card(column);
        ui.heading(sound, "這些還是要用 Jabra Sound+");
        sound.addView(ui.text("耳機韌體更新、空間音效、地圖上找最後位置、改耳機名稱。兩個 App 搶同一條線，所以要去 Sound+ 時從這裡開，會先讓出連線。", 15, ui.quiet), ui.below(6));
        Button go = ui.button("讓出連線，打開 Sound+", false);
        go.setOnClickListener(v -> {
            Intent there = getPackageManager().getLaunchIntentForPackage(SOUND_PLUS);
            if (there == null) { notice("這支手機沒有裝 Sound+"); return; }
            link.close();
            startActivity(there);
        });
        sound.addView(go, ui.below(14));

        LinearLayout about = ui.card(column);
        ui.heading(about, "關於");
        ui.line(about, "App 版本").value.setText(BuildConfig.VERSION_NAME);
        firmware = ui.line(about, "耳機韌體");
        ui.line(about, "耳機連線紀錄").note("連不上或設定沒反應時，看卡在哪一步").opens(() -> dialog().setTitle("耳機連線紀錄")
            .setMessage(connectionReport()).setNegativeButton("關閉", null).setPositiveButton("複製", (dialog, which) -> copyConnection()).show());
        ui.line(about, "授權和出處").opens(() -> dialog().setTitle("授權和出處").setMessage(CREDITS).setPositiveButton("關閉", null).show());
        about.addView(ui.text("不錄音、不連網路。只記錄是哪支麥克風、幾點、幾秒。", 14, ui.quiet), ui.below(8));
    }
    private static final String[] VOICES = {"嗶聲", "語音", "關掉"};
    private static final int[] SLEEP = {0, 15, 30, 60, 120};
    private static final String[] SLEEPS = {"不要自動關", "15 分鐘", "30 分鐘", "1 小時", "2 小時"};
    static final String CREDITS = "耳機控制指令的格式，來自兩個公開專案的文件和實機紀錄：\n\n"
        + "・Hush（dmitthedazed/hush，MIT 授權，Elite 10 部分由 KonradIT 實機驗證）\n"
        + "・JabraLibre（pLum0/JabraLibre，只參考文件裡的指令說明，沒有使用它的程式碼）\n\n"
        + "Jabra、Elite、Sound+ 是 GN Audio 的商標。這支 App 是個人自用，跟 GN Audio 沒有關係。";

    private interface Picked { void at(int index); }
    private void choose(String title, String[] names, int now, Picked picked) {
        dialog().setTitle(title).setSingleChoiceItems(names, now, (dialog, which) -> { dialog.dismiss(); if (which != now) picked.at(which); })
            .setNegativeButton("取消", null).show();
    }
    private void ringEarbuds() {
        if (!Locator.earbudsConnected(this)) { notice("耳機沒有連著，響不了。收進盒子或離太遠時，要用 Sound+ 看最後位置。"); return; }
        dialog().setTitle("讓耳機響").setMessage("先確定沒有人戴著。會響 15 秒，愈來愈大聲。")
            .setPositiveButton("開始響", (dialog, which) -> {
                Locator locator = new Locator(this);
                locator.start();
                dialog().setTitle("耳機正在響").setPositiveButton("停", null).setOnDismissListener(done -> locator.stop()).show();
            }).setNegativeButton("取消", null).show();
    }
    private void addTiles() {
        if (Build.VERSION.SDK_INT < 33) { notice("從螢幕上方往下拉，按鉛筆圖示，把「降噪／通透」和「準備聽寫」拖進去。"); return; }
        addTile(PrepareTile.class, "準備聽寫", Glyph.Kind.MIC, () -> addTile(ModeTile.class, "降噪／通透", Glyph.Kind.CANCEL, null));
    }
    @android.annotation.TargetApi(33)
    private void addTile(Class<?> tile, String label, Glyph.Kind kind, Runnable next) {
        getSystemService(StatusBarManager.class).requestAddTileService(new ComponentName(this, tile), label,
            Tiles.icon(kind), getMainExecutor(), result -> { if (next != null) next.run(); });
    }

    // ---- Equalizer page ----
    private void buildEq(LinearLayout column) {
        backTitle(column, "等化器", BUDS);
        LinearLayout card = ui.card(column);
        curve = new EqView(this, ui, gains -> link.setEq(gains));
        card.addView(curve, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(250)));
        card.addView(ui.text("上下拖圓點，放開才會送到耳機。單位是分貝，左邊低音、右邊高音。", 14, ui.quiet), ui.below(8));
        LinearLayout set = ui.card(column);
        ui.heading(set, "現成的");
        presets = ui.column();
        set.addView(presets, ui.below(10));
        for (int i = 0; i < JabraState.PRESETS.length; i += 2) {
            LinearLayout row = ui.row();
            for (int j = i; j < i + 2; j++) {
                int index = j;
                Button button = ui.button(JabraState.PRESETS[j], false);
                button.setOnClickListener(v -> {
                    JabraState.Equalizer eq = link.state().eq;
                    if (eq != null) link.setEq(eq.preset(JabraState.SHARES[index]));
                });
                LinearLayout.LayoutParams params = Ui.share();
                if (j > i) params.leftMargin = ui.dp(10);
                row.addView(button, params);
            }
            presets.addView(row, ui.below(i == 0 ? 0 : 10));
        }
        set.addView(ui.text("曲線照公開資料換算，跟 Sound+ 的同名選項可能差一點點。", 14, ui.quiet), ui.below(12));
    }

    // ---- Buttons page ----
    private void buildButtons(LinearLayout column) {
        backTitle(column, "按鍵改功能", SETTINGS);
        buttonList = ui.column();
        column.addView(buttonList, Ui.fill());
    }
    private void renderButtons(JabraState s) {
        String now = s.phase + " " + s.product + s.buttons + s.spotify + s.assistant;
        if (now.equals(shownButtons)) return;
        shownButtons = now;
        buttonList.removeAllViews();
        String[] when = {"聽音樂時", "電話打進來", "講電話時"};
        for (int context = 0; context < 3; context++) {
            int section = context;
            LinearLayout card = null;
            for (Map.Entry<Integer, Integer> entry : s.buttons.entrySet()) {
                int button = entry.getKey();
                if (JabraState.context(button) != context) continue;
                if (card == null) { card = ui.card(buttonList); ui.heading(card, when[context]); }
                String locked = s.buttonLock(button);
                Ui.Line line = ui.line(card, JabraState.buttonName(button)).note(locked);
                line.value.setText(JabraState.actionName(entry.getValue()));
                if (locked == null) {
                    line.value.setTextColor(ui.mint);
                    line.opens(() -> pickAction(button, entry.getValue()));
                }
            }
            if (card == null) continue;
            Button reset = ui.button("還原這一組", false);
            reset.setOnClickListener(v -> dialog().setMessage("「" + when[section] + "」的按鍵全部還原成出廠設定？")
                .setPositiveButton("還原", (dialog, which) -> link.resetButtons(section)).setNegativeButton("取消", null).show());
            card.addView(reset, ui.below(12));
        }
        if (buttonList.getChildCount() == 0) {
            LinearLayout empty = ui.card(buttonList);
            empty.addView(ui.text(s.ready() ? "正在讀耳機的按鍵。這副耳機沒有回報的話，要到 Sound+ 改。" : "連上耳機之後才看得到。", 15, ui.quiet));
        }
    }
    private void pickAction(int button, int now) {
        int[] choices = JabraState.choices(JabraState.context(button));
        String[] names = new String[choices.length];
        int at = -1;
        for (int i = 0; i < choices.length; i++) { names[i] = JabraState.actionName(choices[i]); if (choices[i] == now) at = i; }
        choose(JabraState.buttonName(button), names, at, i -> link.setButton(button, choices[i]));
    }

    // ---- Showing the current state ----
    @Override public void jabraChanged() { render(); }
    @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) { render(); }
    private void render() {
        JabraState s = link.state();
        renderBuds(s);
        renderDictation(s);
        renderSettings(s);
        renderButtons(s);
        if (s.ready() && s.problem != null && !s.problem.equals(lastProblem)) Toast.makeText(this, s.problem, Toast.LENGTH_LONG).show();
        lastProblem = s.problem;
    }
    private void renderBuds(JabraState s) {
        boolean ready = s.ready();
        int mode = s.pendingMode != 0 ? s.pendingMode : s.mode;
        name.setText(ready ? s.title() : s.name.isEmpty() ? "藍牙耳機" : s.name);
        connection.setText(ready ? s.charging ? "已連線，充電中" : "已連線" : s.phase == JabraState.Phase.CONNECTING ? "正在讀耳機設定…" + (s.problem == null ? "" : s.problem) : "還沒連上");
        connection.setTextColor(ready ? ui.mint : ui.quiet);
        buds.show(mode, ready);
        show(batteries, ready);
        Integer[] values = {s.left != null ? s.left : s.both, s.box, s.right != null ? s.right : s.both};
        for (int i = 0; i < 3; i++) {
            levels[i].setText(values[i] == null ? "—" : values[i] + "%");
            boolean low = values[i] != null && values[i] <= 20;
            levels[i].setTextColor(values[i] == null ? ui.quiet : low ? ui.orange : ui.text);
            bars[i].show(values[i], low);
        }
        show(troubleCard, s.phase == JabraState.Phase.FAILED || s.phase == JabraState.Phase.OFF);
        trouble.setText(s.problem != null ? s.problem + (s.busy ? "。只滑掉不算關，要按「強制停止」。回來這裡會自己再試。" : "。") : Prefs.permitted(this) ? "戴上耳機再按「再試一次」。" : "要先允許「附近裝置」，才找得到耳機。");
        show(closeSoundPlus, s.busy && soundPlusInstalled());
        show(modeCard, ready && s.modes != 0);
        for (Map.Entry<Integer, LinearLayout> entry : modes.entrySet()) {
            LinearLayout box = entry.getValue();
            boolean on = entry.getKey() == mode;
            show(box, (s.modes & entry.getKey()) != 0);
            box.setSelected(on);
            box.setBackground(ui.pressable(ui.shape(on ? ui.mint : ui.raised, 16)));
            box.setAlpha(s.pendingMode != 0 && on ? .65f : 1);
            int color = on ? ui.onMint : ui.text;
            ((Glyph) ((ImageView) box.getChildAt(0)).getDrawable()).setColor(color);
            ((TextView) box.getChildAt(1)).setTextColor(color);
        }
        modeNote.setText(s.pendingMode != 0 ? "正在切換…" : mode == JabraState.MODE_ANC ? "把外面的聲音壓低。騎車請用通透，聽得到喇叭。"
            : mode == JabraState.MODE_HEARTHROUGH ? "外面的聲音放進來，騎車、走路用。" : "不降噪也不通透，最省電。");
        show(strengthBox, mode == JabraState.MODE_HEARTHROUGH && s.hearThrough != null);
        if (s.hearThrough != null && !strength.isPressed()) { strength.setMax(s.hearThroughMax); strength.setProgress(s.hearThrough); }
        show(eqCard, ready && s.eq != null);
        if (s.eq != null) eqName.setText(s.eq.presetName());
        preview.show(s.eq);
        curve.show(s.eq);
        if (page == EQ && s.eq == null) open(BUDS);
        for (int row = 0; row < presets.getChildCount(); row++) for (int i = 0; i < 2; i++) {
            Button button = (Button) ((LinearLayout) presets.getChildAt(row)).getChildAt(i);
            boolean on = s.eq != null && s.eq.presetName().contentEquals(button.getText());
            button.setBackground(ui.pressable(ui.shape(on ? ui.mint : ui.raised, 16)));
            button.setTextColor(on ? ui.onMint : ui.text);
            button.setSelected(on);
        }
    }
    private void renderDictation(JabraState s) {
        boolean on = prefs.getBoolean("enabled", false);
        String stage = on ? prefs.getString(StandbyService.STAGE, StandbyService.IDLE) : "off";
        boolean phone = StandbyService.PHONE.equals(stage), warming = StandbyService.WARMING.equals(stage),
            live = warming || StandbyService.READY.equals(stage) || StandbyService.HEADSET.equals(stage);
        String headline = warming ? "先不要講，等嗶" : phone ? "這句是手機在收" : StandbyService.HEADSET.equals(stage) ? "耳機正在收" : StandbyService.READY.equals(stage) ? "可以講了"
            : StandbyService.OPENING.equals(stage) ? "正在開麥克風…" : on ? "待命中" : "沒有開啟";
        int color = phone ? ui.orange : on ? ui.mint : ui.quiet;
        stageTitle.setText(headline);
        stageTitle.setTextColor(phone || live ? color : ui.text);
        stageCard.setBackground(ui.shape(phone ? ui.orangeSoft : live ? ui.mintSoft : ui.card, 20));
        ((Glyph) stageIcon.getDrawable()).setColor(color);
        status.setText(prefs.getString("status", on ? "啟動中" : "已停止"));
        stripTitle.setText(on ? headline : "聽寫待命沒有開");
        stripNote.setText(!on ? "開了才能讓 Typeless 用耳機收音" : phone ? "點懸浮球停掉，再點一次" : live ? "點 Typeless 懸浮球講話"
            : Prefs.riding(this) ? "騎車模式開著：暫停音樂就會準備" : "按右邊，會打開輸入框讓你講");
        ((Glyph) stripIcon.getDrawable()).setColor(color);
        stripButton.setText(on ? "準備講話" : "開啟");
        show(stripButton, !live && !StandbyService.OPENING.equals(stage));
        riding.show(Prefs.riding(this));
        String pause = s.pauseGesture();
        pauseStep.setText(pause == null ? "音樂放著，用手機暫停。耳機上現在沒有按鍵設成暫停。" : "音樂放著，" + pause + "，暫停音樂。");
        show(prepare, on && !phone && !live && !StandbyService.OPENING.equals(stage));
        show(enable, !on);
        show(disable, on);
        gesture.show(VoiceCommand.enabled(this));
        String assistant = null;
        for (Map.Entry<Integer, Integer> entry : s.buttons.entrySet())
            if (JabraState.context(entry.getKey()) == JabraState.MUSIC && entry.getValue() == JabraState.VOICE_ASSISTANT) assistant = JabraState.buttonName(entry.getKey());
        gesture.note(s.googleAssistant() ? "試驗。耳機現在指定 Google 助理，要先到 Sound+ 改成手機預設助理"
            : (assistant == null ? "試驗。按耳機的語音助理鍵" : "試驗。" + assistant) + "就準備好，不用等音樂。第一次手機會問用哪個 App，選這一個");
        always.show(Prefs.keepVoiceReady(this));
        boolean opening = StandbyService.OPENING.equals(stage);
        if (warming) talkBar.show(StateBar.Kind.HOLD, "先不要講", Prefs.goBeep(this) ? "聽到「嗶」再講" : "等這裡變綠再講");
        else if (StandbyService.HEADSET.equals(stage)) talkBar.show(StateBar.Kind.HEADSET, "現在講", "Jabra 正在收。講完再點一次球");
        else if (phone) talkBar.show(StateBar.Kind.PHONE, "這句是手機在收", Prefs.riding(this) ? "照常講完。等「嗶嗶」，下一句就是 Jabra" : "照常講完就好");
        else if (live) talkBar.show(StateBar.Kind.TAP, "點 Typeless 的球", "麥克風好了，等這裡變色再講");
        else if (opening) talkBar.show(StateBar.Kind.HOLD, "等一下", "正在開 Jabra 麥克風，好了會嗶嗶");
        else if (!on) talkBar.show(StateBar.Kind.PROBLEM, "聽寫待命沒有開", "開了才能用耳機收音");
        else talkBar.show(StateBar.Kind.WAIT, "待命中", byHand ? "現在點球，會是手機收"
            : prefs.getBoolean(StandbyService.PLAYING, false) ? "影片或音樂在放。點輸入框，會先幫你暫停"
            : Prefs.riding(this) ? "點輸入框，或暫停音樂，就會準備" : "點輸入框就會準備");
        talkPrepare.setText(on ? "準備講話" : "開啟");
        show(talkPrepare, !phone && !live && !StandbyService.OPENING.equals(stage));
        if (live) byHand = false;
        renderBox(stage);
        renderSentences();
    }
    private void renderSentences() {
        String log = prefs.getString(SentenceLog.KEY, "");
        if (log.equals(shownSentences)) return;
        shownSentences = log;
        sentenceList.removeAllViews();
        lastSentence.removeAllViews();
        show(copyTrace, false);
        if (log.isEmpty()) {
            sentenceList.addView(ui.text("還沒有紀錄。講一句試試，這裡會寫是耳機還是手機收的。", 15, ui.quiet));
            return;
        }
        for (String line : log.split("\n")) {
            String[] parts = line.split("　");
            if (parts.length < 3) continue;
            LinearLayout row = ui.row();
            row.setPadding(0, ui.dp(7), 0, ui.dp(7));
            boolean phone = parts[1].contains("手機"), headset = parts[1].startsWith("耳機") && !phone;
            // "手機 → 耳機（第 3 秒換）" becomes a short tag and a sentence below the time.
            int arrow = parts[1].indexOf(" → ");
            String change = arrow < 0 ? "" : parts[1].substring(arrow + 3).replace("（", "，").replace("換）", "才換過來");
            TextView tag = ui.text(arrow < 0 ? parts[1] : parts[1].substring(0, arrow), 14, phone ? ui.orange : headset ? ui.mint : ui.quiet);
            tag.setTypeface(Ui.MEDIUM);
            tag.setBackground(ui.shape(phone ? ui.orangeSoft : headset ? ui.mintSoft : ui.raised, 10));
            tag.setPadding(ui.dp(10), ui.dp(4), ui.dp(10), ui.dp(4));
            LinearLayout words = ui.column();
            words.setPadding(0, 0, ui.dp(10), 0);
            words.addView(ui.text(parts[0] + "，" + parts[2], 15, ui.text));
            if (!change.isEmpty()) words.addView(ui.text("後來" + change, 13, ui.orange));
            if (parts.length > 3) words.addView(ui.text(parts[3], 13, ui.quiet));
            row.addView(words, Ui.share());
            row.addView(tag);
            sentenceList.addView(row, Ui.fill());
            if (lastSentence.getChildCount() == 0) { // The newest line comes first.
                lastSentence.addView(newest(parts[0], parts[1], phone, headset, parts.length > 3 && parts[3].endsWith(SentenceLog.EARLY)), Ui.fill());
                show(copyTrace, phone);
            }
        }
    }
    private TextView newest(String time, String who, boolean phone, boolean headset, boolean early) {
        TextView line = ui.text("上一句（" + time.substring(time.indexOf(' ') + 1) + "）：" + who + "收的" + (early ? "，" + SentenceLog.EARLY : ""), 15, phone ? ui.orange : headset ? ui.mint : ui.quiet);
        line.setTypeface(Ui.MEDIUM);
        return line;
    }
    private void renderSettings(JabraState s) {
        boolean ready = s.ready() && s.known();
        buttonsLine.enabled(ready);
        autoPause.enabled(ready && s.autoPause != null);
        autoPause.show(Boolean.TRUE.equals(s.autoPause));
        voice.enabled(ready && s.announcements != null);
        voice.value.setText(s.announcements == null ? "" : VOICES[s.announcements]);
        sleep.enabled(ready && s.sleepMinutes != null);
        sleep.value.setText(s.sleepMinutes == null ? "" : s.sleepMinutes == 0 ? "不關" : s.sleepMinutes + " 分鐘");
        firmware.value.setText(s.firmware == null ? "—" : s.firmware);
    }

    // ---- Actions ----
    private void prepareNow() {
        if (!prefs.getBoolean("enabled", false)) { begin(); return; }
        startForegroundService(new Intent(this, StandbyService.class).setAction(StandbyService.PREPARE));
        if (page != TALK) open(TALK); // Without a text field in front there is no bubble to tap.
    }
    private void wake() {
        if (prefs.getBoolean("enabled", false) && Prefs.permitted(this)) startForegroundService(new Intent(this, StandbyService.class));
    }
    private void begin() {
        if (!Prefs.permitted(this)) { requestPermissions(Prefs.REQUIRED, 1); return; }
        prefs.edit().putBoolean("enabled", true).putString("status", "正在尋找已連線的耳機").apply();
        startForegroundService(new Intent(this, StandbyService.class));
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
    }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != 1) return;
        if (!Prefs.permitted(this)) { notice("附近裝置用來找耳機；電話狀態用來在來電時讓路。兩項都要，不用麥克風或通話紀錄權限。"); return; }
        begin();
        link.connect();
    }
    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, ui.dark ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert);
    }
    private void notice(String text) { dialog().setMessage(text).setPositiveButton("確定", null).show(); }
    private void launch(Intent intent) {
        try { startActivity(intent); } catch (ActivityNotFoundException unavailable) { notice("手機沒有這個設定頁"); }
    }
    private static void show(View view, boolean on) { view.setVisibility(on ? View.VISIBLE : View.GONE); }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        talking = page == TALK;
        prefs.registerOnSharedPreferenceChangeListener(this);
        link.attach(this);
        render();
        wake();
    }
    @Override protected void onResume() { super.onResume(); render(); }
    @Override protected void onStop() {
        started = talking = false;
        words.removeCallbacks(keepWords);
        boxTimer.removeCallbacks(shutBox);
        saveWords();
        prefs.unregisterOnSharedPreferenceChangeListener(this);
        link.detach(this);
        super.onStop();
    }
}
