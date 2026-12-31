package tw.vic.elitemic;

import android.os.Looper;
import java.io.IOException;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class JabraLinkTest {
    private final FakeElite10 buds = new FakeElite10();
    private final JabraLink link = new JabraLink(buds);
    private int notices;
    private final JabraLink.Listener screen = () -> notices++;

    static void until(String what, BooleanSupplier done) throws InterruptedException {
        for (int i=0;i<600;i++) {
            shadowOf(Looper.getMainLooper()).idle();
            if (done.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Timed out: "+what);
    }
    private JabraState s() { return link.state(); }
    private void connect() throws InterruptedException {
        link.attach(screen);
        until("connected with all settings",() -> s().ready() && !s().buttons.isEmpty() && buds.writes.contains("d4c: 00 00 02 96"));
    }
    @Before public void hurry() { JabraLink.pauseMs = 5; }
    @After public void hangUp() { link.close(); JabraLink.pauseMs = 1500; }

    @Test public void aLineThatOpensButStaysSilentIsNotTheEnd() throws Exception {
        buds.deadWays = 1;
        connect();
        assertEquals("Jabra Elite 10", s().title());
        assertTrue(link.report(), link.report().contains("第一條：接上了，但耳機沒回話"));
        assertTrue(link.report(), link.report().contains("第二條：通了"));
    }
    @Test public void aMissingBatteryIsExplained() throws Exception {
        buds.silent.add(0x1202);
        connect();
        assertNull(s().left);
        assertTrue(link.report(), link.report().contains("讀不到 1202"));
    }
    @Test public void aBusyLineIsTriedAgain() throws Exception {
        buds.busyTimes = 3;
        connect();
        assertEquals(4, buds.opened);
        assertTrue(link.report(), link.report().contains("接不上"));
    }
    @Test public void whenNothingAnswersTheReportSaysWhereItStopped() throws Exception {
        buds.unreachable = new IOException("refused by AA:BB:CC:11:22:33");
        link.attach(screen);
        until("gave up", () -> s().phase == JabraState.Phase.FAILED);
        assertTrue(s().busy);
        assertEquals(6, buds.opened);
        assertTrue(link.report(), link.report().contains("refused by"));
        assertFalse(link.report(), link.report().contains("22:33"));
    }

    private static String log() {
        StringBuilder all = new StringBuilder();
        for (org.robolectric.shadows.ShadowLog.LogItem item : org.robolectric.shadows.ShadowLog.getLogsForTag(JabraLink.TAG)) all.append(item.msg).append('\n');
        return all.toString();
    }
    @Test public void theUsbCheckSwitchesEveryModeAndPutsTheFirstBack() throws Exception {
        connect();
        until("said ready", () -> log().contains("RESULT ready"));
        int first = s().mode;
        link.checkModes();
        until("checked", () -> log().contains("RESULT modes-done"));
        assertTrue(log(), log().contains("RESULT modes-ok"));
        for (int mode : new int[] {1, 2, 4}) assertTrue(log(), log().contains("試模式 " + mode + "，耳機回 " + mode));
        assertEquals(first, s().mode);
    }
    @Test public void theUsbCheckSaysWhyItCouldNotRun() throws Exception {
        link.checkModes();
        assertTrue(log(), log().contains("RESULT modes-skipped"));
        buds.unreachable = new IOException("refused by AA:BB:CC:11:22:33");
        link.attach(screen);
        until("gave up", () -> log().contains("RESULT no-answer"));
        assertFalse(log(), log().contains("22:33"));
    }

    @Test public void framesMatchThePublishedBytes() {
        assertArrayEquals(Gnp.bytes(4,9,7,0x88,0x13,0xbe,1,4),Gnp.request(7,Gnp.WRITE,0x13be,Gnp.bytes(1,4)).encode());
        assertEquals(0x47,Gnp.u8(Gnp.request(1,Gnp.READ,0x1202,Gnp.bytes(1)).encode(),3));
    }
    @Test public void parserSurvivesNoiseAndCutsAnywhere() {
        byte[] one = new Gnp(9,4,5,Gnp.RESPONSE,0x13be,Gnp.bytes(1,2)).encode();
        byte[] all = new byte[one.length*2+2];
        all[0]=(byte)0xaa; all[1]=(byte)0x55;
        System.arraycopy(one,0,all,2,one.length); System.arraycopy(one,0,all,2+one.length,one.length);
        for (int cut=0;cut<=all.length;cut++) {
            var parser=new Gnp.Parser();
            var frames=new java.util.ArrayList<>(parser.feed(java.util.Arrays.copyOf(all,cut),cut));
            byte[] tail=java.util.Arrays.copyOfRange(all,cut,all.length);
            frames.addAll(parser.feed(tail,tail.length));
            assertEquals("cut at "+cut,2,frames.size());
            assertEquals(0x13be,frames.get(1).topic);
        }
    }
    @Test public void batteryNamesTheSidesFromTheComponentNumbers() {
        var s=new JabraState();
        assertTrue(s.readBattery(Gnp.bytes(0x80,90,0,0,2,0x15,0,80,5,0,85)));
        assertEquals(List.of(90,85,80),List.of(s.left,s.right,s.box));
        assertTrue(s.readBattery(Gnp.bytes(0x80,60,0,0,1,4,0,70)));
        assertEquals(List.of(70,60,80),List.of(s.left,s.right,s.box));
        assertTrue(s.readBattery(Gnp.bytes(1,55)));
        assertEquals(Integer.valueOf(55),s.both); assertNull(s.left); assertTrue(s.charging);
        assertFalse(s.readBattery(Gnp.bytes(0x80,90,0,0,2,0x15,0)));
    }
    @Test public void capturedEqualizerSurvivesARoundTrip() {
        var eq=JabraState.Equalizer.parse(Gnp.bytes(FakeElite10.CAPTURED_EQ));
        assertArrayEquals(new int[]{270,-118,0,0,0},eq.gain);
        assertArrayEquals(new int[]{450,360,360,360,600},eq.max);
        assertArrayEquals(Gnp.bytes(5,0,0,0, 0,0xb4,1,0x0e,6,0xc2, 2,0xee,0xff,0x8a,6,0x76, 0x0b,0xb8,0,0,6,0x29,
            0x2e,0xe0,0,0,6,0x3d, 0x59,0x10,0,0,8,0x28),eq.write(eq.gain));
        assertEquals("低音加強",eq.presetName());
        assertEquals("60 250 1k 4k 7.6k",String.join(" ",eq.label(0),eq.label(1),eq.label(2),eq.label(3),eq.label(4)));
        for (double[] share:JabraState.SHARES) eq.write(eq.preset(share)); // All presets stay inside the range.
        assertThrows(IllegalArgumentException.class,() -> eq.write(new int[]{451,0,0,0,0}));
    }
    @Test public void readsEverythingTheScreenShows() throws Exception {
        buds.splitReplies=true;
        connect();
        assertEquals("Jabra Elite 10",s().title());
        assertEquals("4.6.0",s().firmware);
        assertEquals(JabraState.MODE_ANC,s().mode);
        assertEquals(Integer.valueOf(3),s().hearThrough);
        assertEquals(Integer.valueOf(15),s().sleepMinutes);
        assertEquals(Boolean.TRUE,s().autoPause);
        assertEquals("右耳按一下",s().pauseGesture());
        assertNull(s().buttonLock(JabraState.button(0,1,0)));
        assertTrue(notices>0);
    }
    @Test public void changesAreConfirmedByReadingBack() throws Exception {
        connect();
        link.setMode(JabraState.MODE_HEARTHROUGH);
        assertEquals("Shown at once as pending",JabraState.MODE_HEARTHROUGH,s().pendingMode);
        until("mode",() -> s().mode==JabraState.MODE_HEARTHROUGH && s().pendingMode==0);
        link.setHearThrough(0); until("strength",() -> Integer.valueOf(0).equals(s().hearThrough));
        assertEquals(4,buds.strengthRaw);
        link.setEq(new int[]{0,30,-60,90,600}); until("eq",() -> s().eq.gain[4]==600);
        assertArrayEquals(new int[]{0,30,-60,90,600},s().eq.gain);
        link.setAutoPause(false); until("pause",() -> Boolean.FALSE.equals(s().autoPause));
        link.setSleep(60); until("sleep",() -> Integer.valueOf(60).equals(s().sleepMinutes));
        link.setAnnouncements(0); until("voice",() -> Integer.valueOf(0).equals(s().announcements));
        int leftTwice=JabraState.button(0,0,1);
        link.setButton(leftTwice,JabraState.PLAY_PAUSE); until("button",() -> s().buttons.get(leftTwice)==JabraState.PLAY_PAUSE);
        assertNull(s().problem);
        assertTrue(buds.writes.contains("139a: 00 00 01 01"));
    }
    @Test public void aSettingTheEarbudsIgnoreIsNotShownAsDone() throws Exception {
        connect();
        buds.ignoreWrites=true;
        link.setMode(JabraState.MODE_OFF);
        until("reported",() -> s().problem!=null);
        assertEquals(JabraState.MODE_ANC,s().mode);
        assertEquals(0,s().pendingMode);
    }
    @Test public void pressingTheEarbudUpdatesTheScreen() throws Exception {
        connect();
        buds.press(JabraState.MODE_HEARTHROUGH);
        until("mode follows",() -> s().mode==JabraState.MODE_HEARTHROUGH);
    }
    @Test public void missingAnswersOnlyHideThatSetting() throws Exception {
        buds.silent.add(0x1390);
        buds.silent.add(0x133a);
        connect();
        assertNull(s().sleepMinutes);
        assertEquals(Boolean.TRUE,s().autoPause);
    }
    @Test public void reservedButtonsAndUnknownModelsAreNotWritten() throws Exception {
        buds.buttons.put(JabraState.button(0,0,1),13);
        connect();
        int before=buds.writes.size();
        link.setButton(JabraState.button(0,0,1),1);
        until("explained",() -> s().problem!=null);
        assertTrue(s().problem.contains("Sound+"));
        assertEquals(before,buds.writes.size());
        link.close();
        FakeElite10 other=new FakeElite10(); other.product=1234;
        JabraLink second=new JabraLink(other);
        second.attach(() -> { });
        until("other model",() -> second.state().ready());
        second.setMode(JabraState.MODE_OFF);
        until("refused",() -> second.state().problem!=null);
        assertTrue(other.writes.stream().noneMatch(w -> w.startsWith("13be")));
        second.close();
    }
    @Test public void failureIsExplainedAndCanBeRetried() throws Exception {
        buds.unreachable=new JabraLink.Problem("耳機沒有連上手機");
        link.attach(screen);
        until("failed",() -> s().phase==JabraState.Phase.FAILED);
        assertEquals("耳機沒有連上手機",s().problem);
        buds.unreachable=null;
        link.connect();
        until("second try",() -> s().ready());
        buds.close(); // Put back into the case.
        until("lost",() -> s().phase==JabraState.Phase.FAILED);
        assertTrue(s().problem.contains("斷線"));
    }
    @Test public void lineIsReleasedForSoundPlusAfterLeaving() throws Exception {
        connect();
        link.detach(screen);
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(7));
        assertFalse(buds.isClosed());
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));
        assertTrue(buds.isClosed());
        assertEquals(JabraState.Phase.OFF,s().phase);
    }
    @Test public void settingsAreLeftAloneWhileTheEarbudsUseLeAudio() throws Exception {
        var app = org.robolectric.RuntimeEnvironment.getApplication();
        org.robolectric.Shadows.shadowOf(app).grantPermissions(Prefs.REQUIRED);
        var audio = app.getSystemService(android.media.AudioManager.class);
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.bluetooth.BluetoothManager.class).getAdapter()).setEnabled(true);
        assertFalse(JabraLink.BluetoothSource.modern(app));
        org.robolectric.Shadows.shadowOf(audio).setOutputDevices(java.util.List.of(
            org.robolectric.shadows.AudioDeviceInfoBuilder.newBuilder().setType(android.media.AudioDeviceInfo.TYPE_BLE_HEADSET).build()));
        assertTrue(JabraLink.BluetoothSource.modern(app));
        JabraLink real = new JabraLink(new JabraLink.BluetoothSource(app));
        real.attach(() -> { });
        until("explained", () -> real.state().phase == JabraState.Phase.FAILED);
        assertEquals(JabraLink.BluetoothSource.MODERN, real.state().problem);
    }
}
