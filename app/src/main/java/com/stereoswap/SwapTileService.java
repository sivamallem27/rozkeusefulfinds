package com.stereoswap;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** The "Swap L/R" button in the quick settings panel. */
public class SwapTileService extends TileService {

    public static void requestUpdate(Context ctx) {
        try {
            TileService.requestListeningState(ctx, new ComponentName(ctx, SwapTileService.class));
        } catch (Exception ignored) { }
    }

    @Override
    public void onStartListening() {
        update();
    }

    @Override
    public void onClick() {
        if (SwapService.running) {
            startService(new Intent(this, SwapService.class).setAction(SwapService.ACTION_STOP));
            Tile t = getQsTile();
            if (t != null) { t.setState(Tile.STATE_INACTIVE); t.updateTile(); }
            return;
        }
        // Turning on needs Android's capture-permission dialog, which must come from an activity.
        Intent i = new Intent(this, MainActivity.class)
            .putExtra(MainActivity.EXTRA_AUTOSTART, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            PendingIntent pi = PendingIntent.getActivity(this, 0, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            startActivityAndCollapse(pi);
        } else {
            startActivityAndCollapse(i);
        }
    }

    private void update() {
        Tile t = getQsTile();
        if (t == null) return;
        t.setState(SwapService.running ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setLabel("Swap L/R");
        if (Build.VERSION.SDK_INT >= 29) t.setSubtitle(SwapService.running ? "On" : "Off");
        t.updateTile();
    }
}
