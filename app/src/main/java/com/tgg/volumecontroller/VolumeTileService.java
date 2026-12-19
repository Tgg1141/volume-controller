package com.tgg.volumecontroller;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

public class VolumeTileService extends TileService {
  @Override
  public void onCreate() {
    super.onCreate();
    NativeBridge.init(this);
  }

  public static void requestUpdate(Context context) {
    try {
      requestListeningState(context, new ComponentName(context, VolumeTileService.class));
    } catch (Exception ignored) {
    }
  }

  @Override
  public void onStartListening() {
    super.onStartListening();
    syncTile();
  }

  @Override
  public void onClick() {
    super.onClick();
    if (!Settings.canDrawOverlays(this)) {
      Intent intent = new Intent(this, MainActivity.class);
      intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      startActivityAndCollapse(intent);
      return;
    }
    if (NativeBridge.nativeIsServiceRunning()) {
      NativeBridge.nativeSetServiceEnabled(false);
      FloatingVolumeService.stop(this);
    } else {
      NativeBridge.nativeSetServiceEnabled(true);
      FloatingVolumeService.start(this);
    }
    syncTile();
  }

  private void syncTile() {
    Tile tile = getQsTile();
    if (tile == null)
      return;
    NativeBridge.init(this);
    boolean active = NativeBridge.nativeIsServiceRunning();
    tile.setState(active ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
    tile.setLabel(getString(R.string.tile_label));
    tile.updateTile();
  }
}
