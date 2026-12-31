package tw.vic.elitemic;

import android.bluetooth.*;
import android.content.Context;
import android.media.*;
import android.os.Looper;
import android.view.KeyEvent;
import java.time.Duration;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.AudioDeviceInfoBuilder;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** The rider pauses music from the earbud, hears two beeps, then taps the dictation bubble. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, shadows=SystemAudioTraceTest.Recording.class)
public class RidingModeTest {
    public static class Riding extends HeadsetVoiceTest.NativeModeService {
        final java.util.ArrayList<Boolean> cues = new java.util.ArrayList<>();
        @Override void cue(boolean good) { cues.add(good); super.cue(good); }
        int beeps;
        @Override void go() { beeps++; super.go(); }
        /** The system opens the headset link when it is asked for as the communication device. */
        BluetoothHeadset link;
        BluetoothDevice earbuds;
        boolean answers = true;
        @Override boolean callDoorFirst() { return true; }
        @Override boolean routeTo(AudioDeviceInfo target) {
            boolean ok = super.routeTo(target);
            if (answers) new android.os.Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (ReflectionHelpers.<Boolean>getField(this,"requested")) link.startVoiceRecognition(earbuds);
            },90);
            return ok;
        }
        @Override void unroute() { super.unroute(); if (answers) link.stopVoiceRecognition(earbuds); }
    }
    private Context app;
    private BluetoothDevice jabra;
    private BluetoothHeadset profile;
    private ServiceController<Riding> ctl;
    private Riding service;
    private AudioManager audio;

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Prefs.REQUIRED);
        Prefs.of(app).edit().clear().putBoolean("enabled",true).putBoolean(Prefs.RIDING,true).commit();
        BluetoothAdapter adapter = app.getSystemService(BluetoothManager.class).getAdapter();
        jabra = adapter.getRemoteDevice("12:34:56:78:90:AB");
        profile = Shadow.newInstanceOf(BluetoothHeadset.class);
        shadowOf(profile).addConnectedDevice(jabra);
        shadowOf(profile).setVoiceRecognitionSupported(true);
        shadowOf(adapter).setProfileProxy(BluetoothProfile.HEADSET,profile);
        SystemAudioTraceTest.Recording.input = null;
        SystemAudioTraceTest.Recording.silenced = false;
        MainActivity.talking = true;
        ctl = Robolectric.buildService(Riding.class).create();
        service = ctl.get();
        service.link = profile;
        service.earbuds = jabra;
        audio = service.getSystemService(AudioManager.class);
        shadowOf(audio).setAvailableCommunicationDevices(List.of(port(AudioDeviceInfo.TYPE_BLUETOOTH_SCO,29)));
        shadowOf(audio).addInputDevice(port(AudioDeviceInfo.TYPE_BLUETOOTH_SCO,37),true);
        service.onStartCommand(null,0,1);
        wait(3200);
        assertFalse(voice());
    }
    @After public void stop() { ctl.destroy(); }

    private static AudioDeviceInfo port(int type, int id) {
        AudioDeviceInfo info = AudioDeviceInfoBuilder.newBuilder().setType(type).build();
        Object handle = ReflectionHelpers.getField(ReflectionHelpers.getField(info,"mPort"),"mHandle");
        ReflectionHelpers.setField(handle,"mId",id);
        return info;
    }
    private static AudioDeviceInfo phoneMic() {
        AudioDeviceInfo mic = port(AudioDeviceInfo.TYPE_BUILTIN_MIC,5);
        ReflectionHelpers.setField(ReflectionHelpers.getField(mic,"mPort"),"mType",
            (int) ReflectionHelpers.getStaticField(ReflectionHelpers.loadClass(RidingModeTest.class.getClassLoader(),
                "android.media.AudioSystem"),"DEVICE_IN_BUILTIN_MIC"));
        return mic;
    }
    private static void wait(int ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }
    private boolean voice() { return profile.isAudioConnected(jabra); }
    private void music(boolean on) {
        shadowOf(audio).setIsMusicActive(on);
        ((AudioManager.AudioPlaybackCallback) ReflectionHelpers.getField(service,"mediaChanges")).onPlaybackConfigChanged(List.of());
        shadowOf(Looper.getMainLooper()).idle();
    }
    private void record(AudioDeviceInfo input) {
        service.recording = input != null;
        SystemAudioTraceTest.Recording.input = input;
        List<AudioRecordingConfiguration> now = input == null ? List.of()
            : List.of(shadowOf(audio).createActiveRecordingConfiguration(37,MediaRecorder.AudioSource.MIC,"private.app"));
        ((AudioManager.AudioRecordingCallback) ReflectionHelpers.getField(service,"recordings")).onRecordingConfigChanged(now);
        shadowOf(Looper.getMainLooper()).idle();
    }
    private AudioDeviceInfo headsetMic() { return port(AudioDeviceInfo.TYPE_BLUETOOTH_SCO,37); }
    private long playKeys() {
        return shadowOf(audio).getDispatchedMediaKeyEvents().stream()
            .filter(e -> e.getKeyCode() == KeyEvent.KEYCODE_MEDIA_PLAY && e.getAction() == KeyEvent.ACTION_DOWN).count();
    }
    private String sentences() { return Prefs.of(app).getString(SentenceLog.KEY,""); }

    @Test public void pausingMusicOpensHeadsetBeepsAndMusicReturnsAfterThePhrase() {
        music(true); wait(5000);
        music(false);
        wait(1000);
        assertTrue("The microphone must be open before the bubble is tapped",voice());
        assertEquals(List.of(true),service.cues);
        record(headsetMic()); wait(6000); record(null);
        wait(7000);
        assertTrue("Still open for the next phrase",voice());
        record(headsetMic()); wait(3000); record(null);
        assertEquals(0,playKeys());
        wait(14000);
        assertFalse(voice());
        assertEquals("Paused music continues once",1,playKeys());
        assertEquals("Only one ready signal",List.of(true),service.cues);
        String[] log = sentences().split("\n");
        assertEquals(2,log.length);
        assertTrue(log[0],log[0].contains("耳機　3 秒　按耳機暫停音樂"));
        assertTrue(log[1],log[1].contains("耳機　6 秒"));
    }
    private String stage() { return Prefs.of(app).getString(StandbyService.STAGE,""); }
    @Test public void aBeepTellsWhenToSpeakAfterTheTap() {
        Prefs.of(app).edit().putBoolean(Prefs.RIDING,false).commit();
        assertTrue(service.prepareOnce());
        wait(3000);
        assertEquals(StandbyService.READY,stage());
        for (int phrase = 1; phrase <= 2; phrase++) {
            record(headsetMic()); wait(500);
            assertEquals(StandbyService.WARMING,stage());
            assertEquals(phrase-1,service.beeps);
            wait(500);
            assertEquals(StandbyService.HEADSET,stage());
            wait(4000);
            assertEquals("Once for each phrase",phrase,service.beeps);
            record(null); wait(3000);
        }
    }
    @Test public void aHeadsetThatIsNamedButNotOpenYetIsNotReady() {
        service.answers = false;
        assertTrue(service.prepareOnce());
        record(headsetMic()); wait(700);
        assertFalse(voice());
        assertEquals(StandbyService.WARMING,stage());
        profile.startVoiceRecognition(jabra);
        wait(500);
        assertEquals("Open, but not settled",StandbyService.WARMING,stage());
        wait(700);
        assertEquals(StandbyService.HEADSET,stage());
        assertEquals(1,service.beeps);
    }
    @Test public void theBeepCanBeTurnedOffAndThePhoneNeverGetsIt() {
        Prefs.of(app).edit().putBoolean(Prefs.GO_BEEP,false).commit();
        assertTrue(service.prepareOnce()); wait(1000);
        record(headsetMic()); wait(3000);
        assertEquals(StandbyService.HEADSET,stage());
        assertEquals(0,service.beeps);
        record(null); wait(14000);
        Prefs.of(app).edit().putBoolean(Prefs.GO_BEEP,true).commit();
        record(phoneMic()); wait(3000);
        assertEquals(StandbyService.PHONE,stage());
        assertEquals(0,service.beeps);
        record(null);
    }
    @Test public void aPhraseStartedBeforeTheBeepsIsLeftToThePhone() {
        service.answers = false;
        assertTrue(service.prepareOnce());
        wait(100);
        assertNotNull(audio.getCommunicationDevice());
        record(phoneMic()); wait(300);
        assertNull("Opening goes no further once the phone is recording",audio.getCommunicationDevice());
        service.answers = true;
        wait(4000);
        assertFalse(voice());
        record(null);
        assertTrue(sentences(),sentences().contains("手機　4 秒　按準備，"+SentenceLog.EARLY));
        wait(2000);
        assertTrue(voice());
        record(headsetMic()); wait(3000); record(null);
        assertFalse(sentences(),sentences().split("\n")[0].contains(SentenceLog.EARLY));
    }
    /** Reported by Vincent on 12/31: he left YouTube, dictated in LINE, and the video started again by itself. */
    @Test public void outsideTheTalkPageNothingIsStartedAgain() {
        MainActivity.talking = false;
        music(true); wait(5000); music(false); wait(1000);
        assertTrue(voice());
        record(headsetMic()); wait(4000); record(null);
        wait(20000);
        assertFalse(voice());
        assertEquals(0,playKeys());
    }
    @Test public void aTapWhileAVideoPlaysMakesTheNextPhraseReady() {
        MainActivity.talking = false;
        music(true); wait(8000);
        record(phoneMic()); wait(500); // The player notices the dictation a moment later, without telling us.
        shadowOf(audio).setIsMusicActive(false);
        wait(4500);
        assertFalse("The phone is recording, so the headset stays closed",voice());
        record(null);
        wait(1000);
        assertTrue(voice());
        assertEquals("Low for the phone, then two beeps for the headset",List.of(false,true),service.cues);
        assertNotNull("The video may not cut in between two phrases",shadowOf(audio).getLastAudioFocusRequest());
        wait(5000);
        assertTrue(voice());
        record(headsetMic()); wait(3000); record(null);
        assertTrue(sentences(),sentences().split("\n")[0].contains("耳機　3 秒"));
        wait(14000);
        assertFalse(voice());
        assertNotNull(shadowOf(audio).getLastAbandonedAudioFocusRequest());
        assertEquals("The player decides by itself",0,playKeys());
    }
    /** Reported by Vincent on 12/31: a video in a floating window sends the next phrase to the phone. */
    @Test public void aFloatingVideoIsPausedBeforeTheHeadsetIsOffered() {
        music(true); wait(8000);
        assertEquals("No text field, so no bubble, while the video plays",StandbyService.IDLE,Prefs.of(app).getString(StandbyService.STAGE,StandbyService.IDLE));
        assertTrue(Prefs.of(app).getBoolean(StandbyService.PLAYING,false));
        assertTrue(service.prepareOnce());
        wait(300);
        assertNotEquals(StandbyService.READY,Prefs.of(app).getString(StandbyService.STAGE,""));
        music(false); wait(1000);
        assertFalse(Prefs.of(app).getBoolean(StandbyService.PLAYING,true));
        assertEquals(StandbyService.READY,Prefs.of(app).getString(StandbyService.STAGE,""));
        record(headsetMic()); wait(4000); record(null);
        assertTrue(sentences(),sentences().contains("耳機　4 秒"));
        wait(14000);
        assertEquals(StandbyService.IDLE,Prefs.of(app).getString(StandbyService.STAGE,""));
        assertNotNull("The video gets the sound back",shadowOf(audio).getLastAbandonedAudioFocusRequest());
    }
    @Test public void pausingWithoutSpeakingLeavesMusicPaused() {
        music(true); wait(2000); music(false); wait(1000);
        assertTrue(voice());
        wait(22000);
        assertFalse(voice());
        assertEquals(0,playKeys());
    }
    @Test public void outsideRidingModePauseDoesNothing() {
        Prefs.of(app).edit().putBoolean(Prefs.RIDING,false).commit();
        music(true); wait(2000); music(false); wait(5000);
        assertFalse(voice());
        assertTrue(service.cues.isEmpty());
    }
    @Test public void gapBetweenTracksIsNotAPause() {
        for (int i=0;i<4;i++) {
            music(true); wait(3000);
            music(false); wait(600);
            assertFalse(voice());
        }
        music(true); wait(3000);
        assertFalse(voice());
        assertTrue(service.cues.isEmpty());
    }
    @Test public void navigationPromptIsNotAPause() {
        music(true); wait(2000);
        shadowOf(audio).setActivePlaybackConfigurationsFor(List.of(new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).build()));
        music(false); wait(3000);
        shadowOf(audio).setActivePlaybackConfigurationsFor(List.of());
        music(false); wait(900);
        assertFalse(voice());
        music(true); wait(1000);
        assertTrue(service.cues.isEmpty());
    }
    @Test public void musicStartingAgainWinsImmediately() {
        music(true); wait(2000); music(false); wait(1000);
        assertTrue(voice());
        music(true);
        assertFalse(voice());
        wait(30000);
        assertEquals(0,playKeys());
    }
    @Test public void callDuringPreparationDoesNotRestartMusic() {
        music(true); wait(2000); music(false); wait(1000);
        record(headsetMic()); wait(2000); record(null);
        audio.setMode(AudioManager.MODE_IN_CALL); wait(3000);
        assertFalse(voice());
        audio.setMode(AudioManager.MODE_NORMAL); wait(30000);
        assertEquals(0,playKeys());
    }
    @Test public void prepareButtonPausesMusicThenGivesItBack() {
        Prefs.of(app).edit().putBoolean(Prefs.RIDING,false).commit();
        music(true);
        assertTrue(service.prepareOnce());
        assertNotNull(shadowOf(audio).getLastAudioFocusRequest());
        assertFalse(voice());
        wait(300); music(false); wait(500);
        assertTrue(voice());
        assertEquals(List.of(true),service.cues);
        assertNull(shadowOf(audio).getLastAbandonedAudioFocusRequest());
        record(headsetMic()); wait(4000); record(null); wait(13000);
        assertFalse(voice());
        assertNotNull(shadowOf(audio).getLastAbandonedAudioFocusRequest());
        assertEquals("The player continues by itself",0,playKeys());
    }
    @Test public void playerThatIgnoresTheRequestIsLeftAlone() {
        music(true);
        assertTrue(service.prepareOnce());
        wait(5000);
        assertFalse(voice());
        assertNotNull(shadowOf(audio).getLastAbandonedAudioFocusRequest());
        assertTrue(service.cues.isEmpty());
    }
    @Test public void tappingTheBubbleDirectlyWarnsAndTheNextPhraseUsesTheHeadset() {
        music(true); wait(5000);
        // The dictation app starts recording and the player stops at the same moment.
        shadowOf(audio).setIsMusicActive(false);
        record(phoneMic());
        wait(2000);
        assertFalse(voice());
        assertNull("The route is not touched either",audio.getCommunicationDevice());
        assertEquals("One low tone: the phone is recording",List.of(false),service.cues);
        assertEquals(StandbyService.PHONE,stage());
        assertTrue(Prefs.of(app).getString("status","").contains("手機在收"));
        record(null);
        music(true);  // The player resumes when dictation ends...
        assertNotNull("...and is asked to pause again",shadowOf(audio).getLastAudioFocusRequest());
        wait(200); music(false); wait(4000);
        assertTrue("Ready for the retry",voice());
        assertEquals(List.of(false,true),service.cues);
        record(headsetMic()); wait(5000); record(null);
        wait(14000);
        assertFalse(voice());
        assertNotNull(shadowOf(audio).getLastAbandonedAudioFocusRequest());
        String[] log = sentences().split("\n");
        assertTrue(log[0],log[0].contains("耳機　5 秒"));
        assertTrue(log[1],log[1].contains("手機　2 秒　直接點懸浮球"));
    }
    @Test public void withoutANextPhraseTheHeadsetIsGivenBackSoon() {
        record(phoneMic()); wait(3000); record(null);
        wait(5000);
        assertTrue(voice());
        wait(9000);
        assertFalse(voice());
        assertEquals(0,playKeys());
    }
    /** 13:08 on 12/31: the headset made 30 mistakes where the phone made 2. */
    @Test public void onOrdinaryDaysEveryDirectTapStaysOnThePhone() {
        Prefs.of(app).edit().putBoolean(Prefs.RIDING,false).commit();
        for (int phrase = 0; phrase < 3; phrase++) {
            record(phoneMic()); wait(3000); record(null);
            for (int i = 0; i < 20; i++) { wait(200); assertFalse(voice()); assertNull(audio.getCommunicationDevice()); }
        }
        assertTrue(service.cues.isEmpty());
        assertEquals(0,service.beeps);
        assertEquals(StandbyService.IDLE,stage());
        assertTrue("Asked for, it still opens",service.prepareOnce());
        wait(1000);
        assertTrue(voice());
    }
    /** The ZenFone log of 12/31 12:39: the headset was let go 2 s before the tap, then asked for again during the phrase. */
    @Test public void aPhraseSoonAfterLettingGoIsNotTouched() {
        assertTrue(service.prepareOnce()); wait(1000);
        SoundCheckActivity.busyUntil = android.os.SystemClock.elapsedRealtime() + 10000;
        service.onStartCommand(null,0,2); wait(1500);
        assertFalse(voice());
        SoundCheckActivity.busyUntil = 0;
        service.onStartCommand(null,0,3); wait(1000);
        record(phoneMic());
        for (int i = 0; i < 50; i++) { wait(100); assertNull(audio.getCommunicationDevice()); }
        record(null);
    }
    @Test public void switchingMicrophoneInsideOnePhraseIsWrittenDown() {
        record(phoneMic()); wait(2000);
        record(headsetMic()); wait(3000);
        record(null);
        assertTrue(sentences(),sentences().contains("手機 → 耳機（第 2 秒換）　5 秒　直接點懸浮球"));
        assertFalse(sentences().contains("private.app"));
    }
    @Test public void notificationTogglesRidingMode() {
        var toggle = new android.content.Intent(StandbyService.TOGGLE_RIDING);
        service.onStartCommand(toggle,0,2); wait(100);
        assertFalse(Prefs.riding(app));
        service.onStartCommand(toggle,0,3); wait(100);
        assertTrue(Prefs.riding(app));
        assertTrue(Prefs.of(app).getString("status","").startsWith("騎車模式"));
    }
    @Test public void musicThatDoesNotComeBackAfterADirectTapIsContinued() {
        music(true); wait(5000);
        shadowOf(audio).setIsMusicActive(false);
        record(phoneMic()); wait(4000); record(null);
        assertEquals(0,playKeys());
        wait(14000);
        assertEquals(1,playKeys());
    }
    @Test public void headsetPortRenumberedWhileOpeningStillBecomesReady() {
        music(true); wait(3000); music(false); wait(690);
        shadowOf(profile).setVoiceRecognitionSupported(true);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5)); // Not opened yet.
        assertFalse(voice());
        shadowOf(audio).removeInputDevice(headsetMic(),false);
        shadowOf(audio).setInputDevices(List.of());
        wait(100);
        assertTrue(service.cues.isEmpty());
        shadowOf(audio).setAvailableCommunicationDevices(List.of());
        ReflectionHelpers.callInstanceMethod(StandbyService.class,service,"evaluate");
        shadowOf(audio).setAvailableCommunicationDevices(List.of(port(AudioDeviceInfo.TYPE_BLUETOOTH_SCO,47)));
        shadowOf(audio).addInputDevice(port(AudioDeviceInfo.TYPE_BLUETOOTH_SCO,55),true);
        wait(1500);
        assertTrue(voice());
        assertEquals(List.of(true),service.cues);
        assertEquals(47,audio.getCommunicationDevice().getId());
    }
    @Test public void theHeadsetIsNeverOpenedDuringAPhonePhrase() {
        for (boolean riding : new boolean[]{true,false}) {
            Prefs.of(app).edit().putBoolean(Prefs.RIDING,riding).commit();
            music(true); wait(8000);
            Object before = shadowOf(audio).getLastAudioFocusRequest();
            record(phoneMic()); wait(1400);
            music(false);
            for (int i = 0; i < 40; i++) { wait(200); assertFalse(voice()); }
            assertSame("Taking the focus away could end the dictation",before,shadowOf(audio).getLastAudioFocusRequest());
            record(null); wait(1500);
            assertEquals(riding,voice());
            wait(15000);
            assertFalse(voice());
        }
    }
    @Test public void aVideoThatKeepsPlayingKeepsTheHeadset() {
        music(true); wait(8000);
        record(phoneMic()); wait(5000);
        assertFalse(voice());
        record(null); wait(5000);
        assertFalse("It did not pause when asked",voice());
        wait(20000);
        assertFalse(voice());
        assertNotNull(shadowOf(audio).getLastAbandonedAudioFocusRequest());
    }
    @Test public void theAssistantCommandIsOnlyTheSecondWayIn() {
        service.answers = false; // The plain request selects the port, but the link never opens.
        assertTrue(service.prepareOnce());
        wait(1400);
        assertFalse(voice());
        wait(1200);
        assertTrue("Opened the way 0.7.5 did it",voice());
        wait(500);
        assertEquals(List.of(true),service.cues);
        assertTrue(ReflectionHelpers.<HeadsetVoiceSession>getField(service,"voice").ownsSession());
    }
    @Test public void thePlainRequestAloneIsEnough() {
        assertTrue(service.prepareOnce());
        wait(300);
        assertEquals("Beeps within a third of a second",List.of(true),service.cues);
        assertFalse(ReflectionHelpers.<HeadsetVoiceSession>getField(service,"voice").ownsSession());
        wait(25000);
        assertFalse(voice());
    }
    @Test public void anLeAudioHeadsetIsOpenedForDictationToo() {
        shadowOf(profile).removeDevice(jabra); // LE Audio takes the place of the hands-free profile.
        service.answers = false;
        shadowOf(audio).removeInputDevice(port(AudioDeviceInfo.TYPE_BLUETOOTH_SCO,37),true);
        shadowOf(audio).setAvailableCommunicationDevices(List.of(port(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,3),port(AudioDeviceInfo.TYPE_BLE_HEADSET,61)));
        shadowOf(audio).addInputDevice(port(AudioDeviceInfo.TYPE_BLE_HEADSET,62),true);
        assertTrue(service.prepareOnce());
        wait(1200);
        assertEquals(61, audio.getCommunicationDevice().getId());
        assertFalse(profile.isAudioConnected(jabra));
        record(port(AudioDeviceInfo.TYPE_BLE_HEADSET,62));
        wait(2000);
        assertEquals(StandbyService.HEADSET, Prefs.of(app).getString(StandbyService.STAGE,""));
        record(null);
        wait(14000);
        AudioDeviceInfo left = audio.getCommunicationDevice();
        assertTrue(left == null || left.getId() != 61);
    }
}
