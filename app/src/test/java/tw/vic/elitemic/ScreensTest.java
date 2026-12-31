package tw.vic.elitemic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Opens every page against the simulated earbuds. With SCREENS=folder the pages are also saved as pictures. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ScreensTest {
    private FakeElite10 buds;
    private JabraLink link;
    @Before public void connect() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Prefs.REQUIRED);
        Prefs.of(RuntimeEnvironment.getApplication()).edit().clear().putBoolean("introduced", true).commit();
        JabraLink.pauseMs = 5;
        buds = new FakeElite10();
        link = new JabraLink(buds);
        JabraLink.replace(link);
    }
    @After public void hangUp() { link.close(); JabraLink.replace(null); }

    private void settle(java.util.function.BooleanSupplier done) throws Exception {
        for (int i = 0; i < 400 && !done.getAsBoolean(); i++) { Thread.sleep(10); shadowOf(Looper.getMainLooper()).idle(); }
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(done.getAsBoolean());
    }
    private ActivityController<MainActivity> open() throws Exception {
        ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class).setup();
        settle(() -> link.state().firmware != null && link.state().buttons.size() == 14);
        Thread.sleep(100);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
        return c;
    }
    private void picture(android.app.Activity activity, String name) throws Exception {
        String folder = System.getenv("SCREENS");
        View root = activity.getWindow().getDecorView();
        shadowOf(Looper.getMainLooper()).idle();
        if (folder == null) return;
        Bitmap bitmap = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bitmap));
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, out); }
    }
    private void tour(String theme) throws Exception {
        try (ActivityController<MainActivity> c = open()) {
            MainActivity a = c.get();
            Prefs.of(a).edit().putBoolean("enabled", true).putString("status", "等候耳機")
                .putString(StandbyService.STAGE, StandbyService.IDLE).putBoolean(Prefs.RIDING, true)
                .putString(SentenceLog.KEY, "12-30 18:42:10　耳機　9 秒　按耳機暫停音樂\n12-30 18:40:02　手機 → 耳機（第 3 秒換）　14 秒　直接點懸浮球\n12-30 18:31:55　手機　6 秒　直接點懸浮球").commit();
            picture(a, theme + "-1-buds");
            link.setMode(JabraState.MODE_HEARTHROUGH);
            settle(() -> link.state().mode == JabraState.MODE_HEARTHROUGH && link.state().pendingMode == 0);
            Prefs.of(a).edit().putString(StandbyService.STAGE, StandbyService.READY).commit();
            picture(a, theme + "-2-buds-through");
            a.open(1);
            picture(a, theme + "-3-dictation");
            Prefs.of(a).edit().putString(StandbyService.STAGE, StandbyService.PHONE).putString("status", "這句是手機在收。點懸浮球停掉，再點一次就換耳機收").commit();
            picture(a, theme + "-4-dictation-phone");
            a.open(2);
            picture(a, theme + "-5-settings");
            a.open(3);
            picture(a, theme + "-6-eq");
            a.open(4);
            picture(a, theme + "-7-buttons");
            Prefs.of(a).edit().putString(StandbyService.STAGE, StandbyService.IDLE).putBoolean(StandbyService.PLAYING, true).commit();
            a.open(5);
            picture(a, theme + "-8-talk");
            Prefs.of(a).edit().putString(StandbyService.STAGE, StandbyService.READY).commit();
            picture(a, theme + "-9-talk-ready");
            Prefs.of(a).edit().putString(StandbyService.STAGE, StandbyService.HEADSET).commit();
            picture(a, theme + "-10-talk-speak");
        }
    }
    @Test @Config(qualifiers = "w411dp-h1500dp-night-xhdpi") public void comparisonPageShowsBothResults() throws Exception {
        File folder = ClipProvider.folder(RuntimeEnvironment.getApplication());
        folder.mkdirs();
        for (String name : ClipProvider.NAMES) try (FileOutputStream out = new FileOutputStream(new File(folder, name))) { out.write(1); }
        try (ActivityController<SoundCheckActivity> c = Robolectric.buildActivity(SoundCheckActivity.class).setup()) {
            picture(c.get(), "compare-1");
            for (int way = 0; way < 2; way++) org.robolectric.util.ReflectionHelpers.callInstanceMethod(c.get(), "addResult",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(int.class, way),
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(String.class, SoundCheckActivity.WAYS[way]
                    + "：系統給 16000 Hz；講話 -24 dB，底噪 -61 dB；高音到 7.0 kHz（-18 dB）；斷音 3 次共 45 毫秒；突然變小 2 次；爆音 0；講了 6.8 秒；0.12 秒打開"));
            org.robolectric.util.ReflectionHelpers.callInstanceMethod(c.get(), "finished", org.robolectric.util.ReflectionHelpers.ClassParameter.from(boolean.class, true));
            picture(c.get(), "compare-2");
            assertNotNull(find(c.get().getWindow().getDecorView(), android.widget.Button.class, "把兩段錄音和數字傳給 Claude"));
        }
    }
    @Test @Config(qualifiers = "w411dp-h1100dp-night-xhdpi") public void readingPageShowsEveryStep() throws Exception {
        try (ActivityController<ReadingTest.Page> c = Robolectric.buildActivity(ReadingTest.Page.class).setup()) {
            ReadingTest.walk(c.get(), true, name -> { try { picture(c.get(), "read-" + name); } catch (Exception problem) { throw new AssertionError(problem); } });
        }
    }
    private static <T extends View> T find(View root, Class<T> kind, String text) {
        if (kind.isInstance(root) && root.isShown() && (text == null || text.contentEquals(((android.widget.TextView) root).getText()))) return kind.cast(root);
        if (root instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) root).getChildCount(); i++) {
            T found = find(((android.view.ViewGroup) root).getChildAt(i), kind, text);
            if (found != null) return found;
        }
        return null;
    }
    @Test public void preparingOpensATextFieldForTheBubble() throws Exception {
        try (ActivityController<MainActivity> c = open()) {
            MainActivity a = c.get();
            View root = a.getWindow().getDecorView();
            Prefs.of(a).edit().putBoolean("enabled", true).putString(StandbyService.STAGE, StandbyService.IDLE).commit();
            shadowOf(Looper.getMainLooper()).idle();
            assertNull(find(root, android.widget.EditText.class, null));
            find(root, android.widget.Button.class, "準備講話").performClick();
            shadowOf(Looper.getMainLooper()).idle();
            android.widget.EditText words = find(root, android.widget.EditText.class, null);
            assertNotNull(words);
            assertTrue("The headset microphone is being prepared", started(StandbyService.PREPARE));
            org.robolectric.shadows.ShadowInputMethodManager keyboard = shadowOf(a.getSystemService(android.view.inputmethod.InputMethodManager.class));
            stage(a, StandbyService.OPENING);
            assertFalse("No bubble before the headset is ready", words.isFocusable() || keyboard.isSoftInputVisible());
            stage(a, StandbyService.READY);
            assertTrue(words.hasFocus());
            assertTrue(keyboard.isSoftInputVisible());
            stage(a, StandbyService.HEADSET);
            stage(a, StandbyService.READY);
            stage(a, StandbyService.IDLE);
            assertTrue("Typeless may still be writing", words.hasFocus());
            words.append("耳機收的。");
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2000));
            assertTrue("Still correcting", words.hasFocus());
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1500));
            assertFalse("The bubble leaves with the headset", words.isFocusable() || keyboard.isSoftInputVisible());
            find(root, android.widget.Button.class, "打字").performClick();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(60));
            assertTrue("Typing by hand is not interrupted", words.hasFocus());
            words.setText("第一句。");
            find(root, android.widget.Button.class, "清空").performClick();
            assertEquals(0, words.length());
            find(root, android.widget.Button.class, "放回去").performClick();
            assertEquals("第一句。", words.getText().toString());
            a.onBackPressed();
            assertNull(find(root, android.widget.EditText.class, null));
        }
        try (ActivityController<MainActivity> again = open()) {
            again.get().open(5);
            assertEquals("第一句。", find(again.get().getWindow().getDecorView(), android.widget.EditText.class, null).getText().toString());
        }
    }
    private static void stage(MainActivity activity, String stage) {
        Prefs.of(activity).edit().putString(StandbyService.STAGE, stage).commit();
        shadowOf(Looper.getMainLooper()).idle();
    }
    private static boolean started(String action) {
        for (android.content.Intent next; (next = shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService()) != null; )
            if (action.equals(next.getAction())) return true;
        return false;
    }
    @Test public void everyPageOpensInDaylight() throws Exception { tour("light"); }
    @Test @Config(qualifiers = "w411dp-h891dp-night-xhdpi") public void everyPageOpensAtNight() throws Exception { tour("dark"); }
    @Test @Config(qualifiers = "w360dp-h1900dp-night-xhdpi") public void longPagesFitANarrowPhone() throws Exception { tour("tall"); }
    @Test public void withoutEarbudsTheReasonIsShown() throws Exception {
        buds.unreachable = new java.io.IOException("off");
        try (ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class).setup()) {
            settle(() -> link.state().phase == JabraState.Phase.FAILED);
            picture(c.get(), "light-8-trouble");
            java.util.ArrayList<View> found = new java.util.ArrayList<>();
            c.get().getWindow().getDecorView().findViewsWithText(found, "強制停止", View.FIND_VIEWS_WITH_TEXT);
            assertEquals(1, found.size());
        }
    }
}
