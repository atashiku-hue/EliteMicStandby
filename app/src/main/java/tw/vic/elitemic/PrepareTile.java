package tw.vic.elitemic;

import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Opens the headset microphone from the pull-down menu, over whichever app is in front. */
public final class PrepareTile extends TileService implements SharedPreferences.OnSharedPreferenceChangeListener {
    @Override public void onStartListening() { Prefs.of(this).registerOnSharedPreferenceChangeListener(this); show(); }
    @Override public void onStopListening() { Prefs.of(this).unregisterOnSharedPreferenceChangeListener(this); }
    @Override public void onSharedPreferenceChanged(SharedPreferences prefs, String key) { show(); }

    // A foreground service may only be started from something visible, so an invisible activity does it.
    @SuppressWarnings("deprecation") @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @Override public void onClick() {
        Intent go = new Intent(this, VoiceCommand.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 5, go, PendingIntent.FLAG_IMMUTABLE));
        else startActivityAndCollapse(go);
    }
    private void show() {
        Tile tile = getQsTile();
        if (tile == null) return;
        String stage = Prefs.of(this).getString(StandbyService.STAGE, StandbyService.IDLE);
        boolean open = !StandbyService.IDLE.equals(stage) && Prefs.of(this).getBoolean("enabled", false);
        tile.setState(open ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel("準備聽寫");
        tile.setSubtitle(StandbyService.PHONE.equals(stage) ? "手機在收" : StandbyService.WARMING.equals(stage) ? "等嗶再講" : StandbyService.HEADSET.equals(stage) ? "耳機在收"
            : StandbyService.READY.equals(stage) ? "可以講了" : StandbyService.OPENING.equals(stage) ? "正在開" : null);
        tile.setIcon(Tiles.icon(Glyph.Kind.MIC));
        tile.updateTile();
    }
}
