package tw.vic.elitemic;

import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.AudioDeviceInfoBuilder;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class ReadingTest {
    /** The dictation app and the headset, played by the test. */
    public static class Page extends ReadingActivity {
        boolean recording;
        String stage = StandbyService.IDLE;
        @Override boolean recording() { return recording; }
        @Override String stage() { return stage; }
    }
    static StateBar bar(ReadingActivity page) { return ReflectionHelpers.getField(page, "bar"); }
    private static void wait(int ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }
    private static void press(ReadingActivity page, String words) {
        ArrayList<View> found = new ArrayList<>();
        page.getWindow().getDecorView().findViewsWithText(found, words, View.FIND_VIEWS_WITH_TEXT);
        for (View view : found) if (view instanceof android.widget.Button && view.isShown()) { view.performClick(); return; }
        fail("No button " + words);
    }
    private static void say(Page page, String text) {
        EditText words = ReflectionHelpers.getField(page, "words");
        words.append(text);
        wait(1800);
    }
    static void ready() {
        var app = RuntimeEnvironment.getApplication();
        shadowOf(app).grantPermissions(Prefs.REQUIRED);
        Prefs.of(app).edit().clear().putBoolean("enabled", true).commit();
        shadowOf(app.getSystemService(AudioManager.class)).setAvailableCommunicationDevices(
            List.of(AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_SCO).build()));
    }
    static void walk(Page page, boolean hum, Consumer<String> look) {
        ready();
        look.accept("0-start");
        press(page, hum ? "開始" : "改比 Jabra 和手機");
        for (int round = 0; round < ReadingActivity.ROUNDS; round++) {
            assertEquals(StateBar.Kind.WAIT, bar(page).kind());
            if (round == 0) look.accept("1-wait");
            assertEquals("Every sentence starts with the headset closed", true, SoundCheckActivity.busy());
            wait(1700);
            assertEquals("The headset is given back before the tap", !page.headset(round), SoundCheckActivity.busy());
            wait(1000);
            assertEquals(StateBar.Kind.TAP, bar(page).kind());
            if (round == 0) look.accept("2-tap");
            page.recording = true;
            wait(200);
            assertTrue(bar(page).words(), bar(page).words().startsWith("先不要念"));
            if (round == 0) look.accept("3-opening");
            if (page.headset(round)) {
                assertEquals(hum && round >= 2, StandbyService.noLead);
                page.stage = StandbyService.WARMING;
                StandbyService.linkOpenedAt = android.os.SystemClock.elapsedRealtime();
                wait(400);
                if (round < 2) assertEquals("Not yet", StateBar.Kind.HOLD, bar(page).kind());
                page.stage = StandbyService.HEADSET;
            }
            wait(800);
            assertEquals(page.headset(round) ? StateBar.Kind.HEADSET : StateBar.Kind.PHONE, bar(page).kind());
            assertTrue(bar(page).words().startsWith(hum && round >= 2 ? "先「嗯」再念" : "現在念"));
            if (round == 0 || round == 2) look.accept("4-speak-" + round);
            wait(6000);
            page.recording = false;
            page.stage = StandbyService.IDLE;
            wait(200);
            assertTrue(bar(page).words().startsWith("收到"));
            if (round == 0) look.accept("5-typing");
            String line = ReadingActivity.SENTENCES[round % 2];
            say(page, round == 1 ? line.substring(5).replace("水溫", "溫度") + "謝謝大家收看。" : hum && round >= 2 ? "嗯，" + line : line);
            if (round < 2) look.accept("6-result-" + round);
            wait(3200);
        }
        assertEquals(ReadingActivity.Step.DONE, page.step);
        assertFalse(SoundCheckActivity.busy());
        look.accept("7-done");
    }
    @Test public void everyStepHasItsOwnStateAndTheReportSaysWhatWentMissing() {
        try (var ctl = Robolectric.buildActivity(Page.class).setup()) {
            walk(ctl.get(), true, name -> { });
            String report = ctl.get().report();
            assertTrue(report, report.contains("1 等嗶：全對，Jabra 0.") && report.contains(" 秒才接通，") && report.contains(" 秒叫你念"));
            assertTrue(report, report.contains("2 等嗶：少 ") && report.contains("開頭就少 ") && report.contains("謝謝大家收看"));
            assertTrue("The hum itself is no mistake\n" + report, report.contains("3 先嗯：全對，") && report.contains("4 先嗯：全對，"));
            assertTrue(report, report.contains("合計：等嗶差 ") && report.contains("，先嗯差 0 字"));
            assertFalse(StandbyService.noLead);
        }
    }
    @Test public void theHeadsetCanStillBeComparedWithThePhone() {
        try (var ctl = Robolectric.buildActivity(Page.class).setup()) {
            walk(ctl.get(), false, name -> { });
            String report = ctl.get().report();
            assertTrue(report, report.contains("1 Jabra：全對，") && report.contains("3 手機：全對\n") && report.contains("4 手機：全對\n"));
        }
    }
    @Test public void aHeadsetThatNeverOpensIsSaid() {
        try (var ctl = Robolectric.buildActivity(Page.class).setup()) {
            ready();
            Page page = ctl.get();
            press(page, "開始");
            wait(2700);
            page.recording = true;
            wait(4300);
            assertEquals(StateBar.Kind.PHONE, bar(page).kind());
            assertTrue(bar(page).words().contains("Jabra 沒接上"));
            page.recording = false;
            wait(16000);
            assertTrue(page.report().contains("沒有出字，Jabra 沒接上"));
        }
    }
    @Test public void aTapTooEarlyAsksToStopFirstAndLeavingCancels() {
        try (var ctl = Robolectric.buildActivity(Page.class).setup()) {
            ready();
            Page page = ctl.get();
            press(page, "開始");
            page.recording = true;
            wait(2700);
            assertTrue(bar(page).words().startsWith("再點一次球"));
            page.recording = false;
            wait(200);
            assertTrue(bar(page).words().startsWith("點 Typeless 的球"));
            ctl.pause().stop();
            assertEquals(ReadingActivity.Step.IDLE, page.step);
            assertEquals(StateBar.Kind.PROBLEM, bar(page).kind());
        }
    }
    @Test public void withoutStandbyOrHeadsetTheReasonIsShown() {
        try (var ctl = Robolectric.buildActivity(Page.class).setup()) {
            press(ctl.get(), "開始");
            assertTrue(bar(ctl.get()).words().contains("聽寫待命沒有開"));
            ready();
            shadowOf(RuntimeEnvironment.getApplication().getSystemService(AudioManager.class)).setAvailableCommunicationDevices(List.of());
            press(ctl.get(), "開始");
            assertTrue(bar(ctl.get()).words().contains("沒看到 Jabra"));
        }
    }
    @Test public void scoreCountsLettersOnly() {
        assertEquals("全對", new ReadingScore("今天，去台北。", "今天去 臺北").toString());
        ReadingScore cut = new ReadingScore("下午我要去新竹找客戶", "去新竹找客護啊");
        assertEquals(4, cut.lostStart);
        assertEquals("少 4 字（開頭就少 4 字）、錯 1 字、多 1 字", cut.toString());
        assertEquals("沒有出字", new ReadingScore("今天", " ").toString());
        assertEquals(0, new ReadingScore("今天去", "今去").lostStart);
        ReadingScore made = new ReadingScore("今天去", "感謝您的觀看");
        assertEquals(6, made.mistakes());
    }
}
