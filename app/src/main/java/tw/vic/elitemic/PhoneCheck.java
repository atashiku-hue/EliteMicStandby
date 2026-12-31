package tw.vic.elitemic;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Lets a computer repeat the earbud test over USB. The manifest limits it to callers with the DUMP
 * permission, which the adb shell has and ordinary apps cannot get.
 */
public final class PhoneCheck extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        JabraLink link = JabraLink.get(context);
        String step = intent.getStringExtra("step");
        if ("connect".equals(step)) link.connect();
        else if ("modes".equals(step)) link.checkModes();
    }
}
