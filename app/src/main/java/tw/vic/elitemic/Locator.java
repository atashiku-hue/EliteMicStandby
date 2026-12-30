package tw.vic.elitemic;

import android.content.Context;
import android.media.*;
import android.os.*;

/** Beeps through the connected earbuds, slowly getting louder. The phone's volume setting is not changed. */
final class Locator {
    private static final int RATE = 16000, SECONDS = 15;
    private AudioTrack track;

    Locator(Context context) { }
    static boolean earbudsConnected(Context context) { return earbuds(context) != null; }
    private static AudioDeviceInfo earbuds(Context context) {
        for (AudioDeviceInfo device : context.getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_OUTPUTS))
            if (device.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || device.getType() == AudioDeviceInfo.TYPE_BLE_HEADSET) return device;
        return null;
    }
    static short[] sound() {
        short[] wave = new short[RATE * SECONDS];
        for (int i = 0; i < wave.length; i++) {
            int inside = i % (RATE / 2);
            if (inside > RATE / 5) continue; // Two beeps a second.
            double edge = Math.min(1, Math.min(inside, RATE / 5 - inside) / 80.0);
            double loud = .04 + .86 * Math.min(1, i / (RATE * 12.0));
            wave[i] = (short) (Math.sin(2 * Math.PI * 2400 * i / RATE) * edge * loud * Short.MAX_VALUE);
        }
        return wave;
    }
    void start() {
        StandbyService.ignoreMediaUntil = SystemClock.elapsedRealtime() + (SECONDS + 3) * 1000L;
        short[] wave = sound();
        track = new AudioTrack.Builder()
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(wave.length * 2).build();
        track.write(wave, 0, wave.length);
        track.play();
    }
    void stop() {
        if (track == null) return;
        track.release();
        track = null;
        StandbyService.ignoreMediaUntil = SystemClock.elapsedRealtime() + 3000;
    }
}
