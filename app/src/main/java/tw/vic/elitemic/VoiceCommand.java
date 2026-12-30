package tw.vic.elitemic;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Has no screen. Android opens it when the headset's assistant gesture is used and this app was chosen for it,
 * or when the pull-down tile is tapped. It only asks the service to open the headset microphone.
 */
public final class VoiceCommand extends Activity {
    private static ComponentName entry(Context context) {
        return new ComponentName(context.getPackageName(), "tw.vic.elitemic.HeadsetGesture"); // Alias, off until chosen.
    }
    static boolean enabled(Context context) {
        return context.getPackageManager().getComponentEnabledSetting(entry(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }
    static void setEnabled(Context context, boolean on) {
        context.getPackageManager().setComponentEnabledSetting(entry(context),
            on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
    }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (Prefs.of(this).getBoolean("enabled", false) && Prefs.permitted(this))
            startForegroundService(new Intent(this, StandbyService.class).setAction(StandbyService.PREPARE));
        else Toast.makeText(this, "先打開「耳機聽寫待命」，啟用自動待命", Toast.LENGTH_LONG).show();
        finish();
    }
}
