package tw.vic.elitemic;

import android.content.Intent;
import android.net.Uri;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Random;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class SoundCheckTest {
    /** Syllables of a buzz with overtones up to a limit, over faint noise. One second of quiet at both ends. */
    private static short[] voice(int limitHz) {
        Random random = new Random(7);
        short[] pcm = new short[SoundCheck.RATE * 10];
        for (int i = 0; i < pcm.length; i++) {
            double t = i / (double) SoundCheck.RATE, v = random.nextGaussian() * 8;
            boolean speaking = t > 1 && t < 9;
            double shape = speaking ? .35 + .65 * Math.abs(Math.sin(Math.PI * 2 * t)) : 0;
            for (int f = 150; f < limitHz; f += 150) v += shape * 1500 / Math.sqrt(f / 150.0) * Math.sin(2 * Math.PI * f * t + f);
            pcm[i] = (short) Math.max(-32768, Math.min(32767, v));
        }
        return pcm;
    }
    @Test public void telephoneSoundIsToldFromWideSound() {
        SoundCheck wide = new SoundCheck(voice(7000), 160000), narrow = new SoundCheck(voice(3700), 160000);
        assertTrue(wide.toString(), wide.highKhz >= 6.5);
        assertTrue(narrow.toString(), narrow.highKhz <= 4.25);
        assertTrue(wide.highShare > narrow.highShare + 20);
        assertEquals(0, wide.zeroRuns); assertEquals(0, wide.drops);
        assertEquals(8, wide.speechMs / 1000.0, .3);
    }
    @Test public void lostPacketsAndAGatedVoiceAreCounted() {
        short[] pcm = voice(7000);
        for (int k = 0; k < 6; k++) java.util.Arrays.fill(pcm, 40000 + k * 12000, 40000 + k * 12000 + 960, (short) 0); // 60 ms each
        SoundCheck broken = new SoundCheck(pcm, pcm.length);
        assertEquals(6, broken.zeroRuns);
        assertEquals(360, broken.zeroMs, 5);
        assertTrue(broken.toString(), broken.drops >= 3);
    }
    @Test public void aVoiceThatClearsUpLaterIsSeenInTheParts() {
        short[] pcm = java.util.Arrays.copyOf(voice(3700), SoundCheck.RATE * 25);
        System.arraycopy(voice(3700), 0, pcm, SoundCheck.RATE * 10, SoundCheck.RATE * 10);
        for (int i = 0; i < SoundCheck.RATE * 10; i++) pcm[i] = (short) (pcm[i] / 10);
        String[] parts = SoundCheckActivity.byTime(pcm, pcm.length).trim().split("\n");
        assertEquals("Only whole parts", 2, parts.length);
        assertTrue(parts[0] + parts[1], parts[0].contains("第 0-10 秒") && parts[1].contains("第 10-20 秒"));
        assertNotEquals(parts[0].substring(parts[0].indexOf("講話")), parts[1].substring(parts[1].indexOf("講話")));
    }
    @Test public void silenceIsNotCalledSpeech() {
        assertFalse(new SoundCheck(new short[160000], 160000).heard());
        assertTrue(new SoundCheck(new short[160000], 160000).toString().startsWith("沒收到講話"));
        assertFalse(new SoundCheck(new short[0], 0).heard());
    }
    @Test public void wavHeaderMatchesTheSamples() {
        byte[] wav = SoundCheck.wav(new short[] {1, -2, 3}, 3);
        assertEquals(50, wav.length);
        assertEquals("RIFF", new String(wav, 0, 4));
        assertEquals(6, wav[40]);
        assertEquals(-2, (short) ((wav[46] & 255) | wav[47] << 8));
    }
    @Test public void theShippedListIsReadBySectionAndKind() {
        String text = "[INTEROP_DISABLE_ROLE_SWITCH]\n50:c2:75 = Address_Based\n\n[INTEROP_DISABLE_CODEC_NEGOTIATION]\n00:08:8a = Address_Based\n"
            + "JABRA EASYGO = Name_Based\n# 50:c2:75 = Address_Based\n10:00:00:00:00:00-10:00:00:0f:ff:ff = Address_Range_Based\n[NEXT]\n";
        java.util.List<VoiceList.Headset> elite = java.util.List.of(new VoiceList.Headset("50:C2:75:AA:BB:CC", "Jabra Elite 10"));
        assertFalse(VoiceList.listed(text, elite));
        assertTrue(VoiceList.listed(text.replace("# 50", "50"), elite));
        assertTrue(VoiceList.listed(text.replace("EASYGO", "ELITE"), elite));
        assertTrue(VoiceList.listed(text, java.util.List.of(new VoiceList.Headset("10:00:00:0A:00:00", "x"))));
        assertFalse(VoiceList.listed(text, java.util.List.of(new VoiceList.Headset("", ""))));
        assertTrue(VoiceList.describe(java.util.List.of()).contains("不知道"));
        assertTrue(VoiceList.describe(elite).startsWith("手機內建名單："));
    }
    private static void available(int... types) {
        java.util.List<android.media.AudioDeviceInfo> ports = new ArrayList<>();
        for (int type : types) ports.add(org.robolectric.shadows.AudioDeviceInfoBuilder.newBuilder().setType(type).build());
        org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication().getSystemService(android.media.AudioManager.class)).setAvailableCommunicationDevices(ports);
    }
    private static boolean shows(android.app.Activity page, String words) {
        ArrayList<View> found = new ArrayList<>();
        page.getWindow().getDecorView().findViewsWithText(found, words, View.FIND_VIEWS_WITH_TEXT);
        return !found.isEmpty();
    }
    @Test public void thePageTellsWhichChannelTheHeadsetUses() {
        available(android.media.AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO);
        try (var ctl = Robolectric.buildActivity(SoundCheckActivity.class).setup()) {
            assertTrue(shows(ctl.get(), "Jabra 現在走傳統藍牙"));
            ctl.pause();
            available(android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO, android.media.AudioDeviceInfo.TYPE_BLE_HEADSET);
            ctl.resume();
            assertTrue(shows(ctl.get(), "Jabra 現在走 LE Audio"));
        }
    }
    @Test public void withoutHeadsetNothingStarts() {
        var app = RuntimeEnvironment.getApplication();
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO);
        try (var ctl = Robolectric.buildActivity(SoundCheckActivity.class).setup()) {
            ArrayList<View> found = new ArrayList<>();
            ctl.get().getWindow().getDecorView().findViewsWithText(found, "開始", View.FIND_VIEWS_WITH_TEXT);
            for (View view : found) if (view instanceof android.widget.Button) view.performClick();
            assertFalse(SoundCheckActivity.busy());
            found.clear();
            ctl.get().getWindow().getDecorView().findViewsWithText(found, "戴好、連上，再按開始", View.FIND_VIEWS_WITH_TEXT);
            assertEquals(1, found.size());
        }
    }
    @Test public void onlyTheTwoClipsCanBeLent() throws Exception {
        var app = RuntimeEnvironment.getApplication();
        File folder = ClipProvider.folder(app);
        folder.mkdirs();
        try (var out = new FileOutputStream(new File(folder, ClipProvider.NAMES[0]))) { out.write(SoundCheck.wav(voice(7000), 1000)); }
        try (var out = new FileOutputStream(new File(folder, "other.txt"))) { out.write(1); }
        ClipProvider provider = Robolectric.buildContentProvider(ClipProvider.class).create("tw.vic.elitemic.clips").get();
        assertNotNull(provider.openFile(ClipProvider.uri(ClipProvider.NAMES[0]), "r"));
        for (String bad : new String[] {"other.txt", ClipProvider.NAMES[1], "..%2Fshared_prefs%2Fstandby.xml"})
            assertThrows(java.io.FileNotFoundException.class, () -> provider.openFile(ClipProvider.uri(bad), "r"));
        assertThrows(SecurityException.class, () -> provider.openFile(ClipProvider.uri(ClipProvider.NAMES[0]), "rw"));
        try (var ctl = Robolectric.buildActivity(SoundCheckActivity.class).setup()) {
            Intent intent = ctl.get().sharing();
            assertEquals(1, intent.<Uri>getParcelableArrayListExtra(Intent.EXTRA_STREAM).size());
            assertTrue((intent.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
        }
    }
}
