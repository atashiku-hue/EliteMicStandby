package tw.vic.elitemic;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.ArrayList;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Taps the real screen and checks what reaches the (simulated) earbuds. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w411dp-h891dp")
public class ManagerTest {
    private FakeElite10 buds;
    private JabraLink link;
    private SharedPreferences prefs;
    private ActivityController<MainActivity> screen;
    @Before public void open() throws Exception {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Prefs.REQUIRED);
        prefs = Prefs.of(RuntimeEnvironment.getApplication());
        prefs.edit().clear().putBoolean("introduced", true).commit();
        JabraLink.pauseMs = 5;
        buds = new FakeElite10();
        link = new JabraLink(buds);
        JabraLink.replace(link);
        screen = Robolectric.buildActivity(MainActivity.class).setup();
        settle(() -> link.state().firmware != null && link.state().buttons.size() == 14 && link.state().spotify != null);
    }
    @After public void close() { screen.close(); link.close(); JabraLink.replace(null); }
    private void settle(java.util.function.BooleanSupplier done) throws Exception {
        for (int i = 0; i < 500 && !done.getAsBoolean(); i++) { Thread.sleep(10); shadowOf(Looper.getMainLooper()).idle(); }
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(done.getAsBoolean());
    }
    private View find(String text) {
        ArrayList<View> found = new ArrayList<>();
        screen.get().getWindow().getDecorView().findViewsWithText(found, text, View.FIND_VIEWS_WITH_TEXT);
        found.removeIf(view -> !text.contentEquals(((TextView) view).getText()) || !view.isShown());
        assertEquals(text, 1, found.size());
        return found.get(0);
    }
    private void tap(String text) {
        View view = find(text);
        while (!view.isClickable()) view = (View) view.getParent();
        assertTrue(text, view.isEnabled());
        view.performClick();
        shadowOf(Looper.getMainLooper()).idle();
    }
    private boolean wrote(String bytes) { return buds.writes.contains(bytes); }

    @Test public void tappingHearThroughSwitchesTheEarbuds() throws Exception {
        tap("通透");
        settle(() -> link.state().mode == JabraState.MODE_HEARTHROUGH && link.state().pendingMode == 0);
        assertTrue(buds.writes.toString(), wrote("13be: 01 02"));
        assertTrue(find("外面聲音放進來多少").isShown());
    }
    @Test public void aPresetIsSentAndShownAsChosen() throws Exception {
        tap("等化器");
        tap("原音");
        settle(() -> "原音".equals(link.state().eq.presetName()));
        assertTrue(find("原音").isSelected());
        assertFalse(find("低音加強").isSelected());
    }
    @Test public void aRefusedPresetGoesBackToWhatTheEarbudsHold() throws Exception {
        buds.ignoreWrites = true;
        tap("等化器");
        tap("人聲");
        settle(() -> link.state().problem != null);
        assertTrue(find("低音加強").isSelected());
    }
    @Test public void aButtonCanBeGivenAnotherAction() throws Exception {
        tap("設定");
        tap("按鍵改功能");
        View row = null;
        ArrayList<View> found = new ArrayList<>();
        screen.get().getWindow().getDecorView().findViewsWithText(found, "左耳按三下", View.FIND_VIEWS_WITH_TEXT);
        row = found.get(0);
        while (!row.isClickable()) row = (View) row.getParent();
        row.performClick();
        var dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        shadowOf(dialog).clickOnItem(0);
        settle(() -> link.state().buttons.get(JabraState.button(0, 0, 2)) == JabraState.PLAY_PAUSE);
        assertTrue(wrote("139a: 00 00 02 01"));
    }
    @Test public void switchesShowTheEarbudsAnswerAndWriteOnlyWhenTapped() throws Exception {
        assertTrue(buds.writes.toString(), buds.writes.stream().noneMatch(w -> !w.startsWith("d4c")));
        tap("設定");
        tap("拿下耳機就暫停");
        settle(() -> Boolean.FALSE.equals(link.state().autoPause));
        assertTrue(wrote("138e: 00 00"));
    }
    @Test public void anUnverifiedModelIsShownButItsSettingsStayLocked() throws Exception {
        link.close();
        buds.product = 1234;
        link.connect();
        settle(() -> link.state().ready() && link.state().product == 1234 && link.state().firmware != null);
        tap("設定");
        View row = find("按鍵改功能");
        while (!row.isClickable() && row.getParent() instanceof ViewGroup && row.isEnabled()) row = (View) row.getParent();
        assertFalse(row.isEnabled());
    }
    @Test public void leavingTheAppHangsUpSoSoundPlusCanConnect() throws Exception {
        screen.pause().stop();
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(9));
        assertTrue(buds.isClosed());
        assertEquals(JabraState.Phase.OFF, link.state().phase);
        screen.start().resume();
        settle(() -> link.state().ready());
    }
    @Test public void theDictationHintNamesTheGestureThatReallyPauses() throws Exception {
        link.setButton(JabraState.button(0, 1, 0), JabraState.VOICE_ASSISTANT);
        settle(() -> link.state().buttons.get(JabraState.button(0, 1, 0)) == JabraState.VOICE_ASSISTANT);
        link.setButton(JabraState.button(0, 0, 2), JabraState.PLAY_PAUSE);
        settle(() -> "左耳按三下".equals(link.state().pauseGesture()));
        tap("聽寫");
        assertTrue(find("音樂放著，左耳按三下，暫停音樂。").isShown());
    }
    @Test public void theHeadsetGestureAsksForTheMicrophone() {
        shadowOf(RuntimeEnvironment.getApplication()).clearStartedServices();
        prefs.edit().putBoolean("enabled", true).commit();
        ActivityController<VoiceCommand> c = Robolectric.buildActivity(VoiceCommand.class).create();
        Intent started = shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService();
        assertEquals(StandbyService.PREPARE, started.getAction());
        assertTrue(c.get().isFinishing());
    }
    @Test public void theHeadsetGestureNeverTurnsStandbyOnByItself() {
        shadowOf(RuntimeEnvironment.getApplication()).clearStartedServices();
        ActivityController<VoiceCommand> c = Robolectric.buildActivity(VoiceCommand.class).create();
        assertNull(shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService());
        assertTrue(c.get().isFinishing());
    }
    @Test public void theLocatingSoundStartsSoft() {
        short[] sound = Locator.sound();
        int early = 0, late = 0;
        for (int i = 0; i < 8000; i++) early = Math.max(early, Math.abs(sound[i]));
        for (int i = sound.length - 16000; i < sound.length; i++) late = Math.max(late, Math.abs(sound[i]));
        assertTrue(early < Short.MAX_VALUE * .1);
        assertTrue(late > Short.MAX_VALUE * .8);
    }
}
