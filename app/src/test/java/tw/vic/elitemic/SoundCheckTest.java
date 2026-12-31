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
    @Test public void withoutHeadsetNothingStarts() {
        var app = RuntimeEnvironment.getApplication();
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO);
        try (var ctl = Robolectric.buildActivity(SoundCheckActivity.class).setup()) {
            ArrayList<View> found = new ArrayList<>();
            ctl.get().getWindow().getDecorView().findViewsWithText(found, "開始", View.FIND_VIEWS_WITH_TEXT);
            for (View view : found) if (view instanceof android.widget.Button) view.performClick();
            assertFalse(SoundCheckActivity.busy());
            found.clear();
            ctl.get().getWindow().getDecorView().findViewsWithText(found, "手機沒看到 Jabra", View.FIND_VIEWS_WITH_TEXT);
            assertEquals(1, found.size());
        }
    }
    @Test public void onlyTheThreeClipsCanBeLent() throws Exception {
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
