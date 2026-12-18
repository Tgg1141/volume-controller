package com.tgg.volumecontroller;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            if (Prefs.isAutoStart(context)
                    && Prefs.isServiceEnabled(context)
                    && Settings.canDrawOverlays(context)) {
                FloatingVolumeService.start(context);
            }
        }
    }
}
