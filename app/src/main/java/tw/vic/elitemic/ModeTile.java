package tw.vic.elitemic;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Cycles noise cancelling, hear-through and off from the pull-down menu. */
public final class ModeTile extends TileService implements JabraLink.Listener {
    private boolean wanted;

    @Override public void onStartListening() { JabraLink.get(this).attach(this); jabraChanged(); }
    @Override public void onStopListening() { JabraLink.get(this).detach(this); wanted = false; }
    @Override public void onClick() {
        JabraLink link = JabraLink.get(this);
        if (link.state().ready()) link.nextMode();
        else { wanted = true; link.connect(); } // Switch as soon as the earbuds answer.
        jabraChanged();
    }
    @Override public void jabraChanged() {
        JabraLink link = JabraLink.get(this);
        JabraState s = link.state();
        if (s.ready() && wanted) { wanted = false; link.nextMode(); return; }
        if (s.phase == JabraState.Phase.FAILED) wanted = false;
        Tile tile = getQsTile();
        if (tile == null) return;
        int mode = s.pendingMode != 0 ? s.pendingMode : s.mode;
        tile.setState(s.ready() && mode != JabraState.MODE_OFF ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel(!s.ready() ? "降噪／通透" : mode == JabraState.MODE_ANC ? "降噪" : mode == JabraState.MODE_HEARTHROUGH ? "通透" : "降噪關閉");
        tile.setSubtitle(s.phase == JabraState.Phase.CONNECTING ? "正在連" : s.phase == JabraState.Phase.FAILED ? "連不上耳機" : s.ready() ? lowest(s) : null);
        tile.setIcon(Tiles.icon(!s.ready() || mode == JabraState.MODE_ANC ? Glyph.Kind.CANCEL : mode == JabraState.MODE_HEARTHROUGH ? Glyph.Kind.OPEN : Glyph.Kind.OFF));
        tile.updateTile();
    }
    private static String lowest(JabraState s) {
        Integer low = s.both;
        for (Integer side : new Integer[]{s.left, s.right}) if (side != null && (low == null || side < low)) low = side;
        return low == null ? null : "電量 " + low + "%";
    }
}
