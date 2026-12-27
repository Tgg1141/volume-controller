package com.tgg.volumecontroller;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

/**
 * Switches the app's launcher icon to match the selected glass theme using manifest
 * activity aliases. Always enables the target alias before disabling others so the
 * launcher never sees zero active icons.
 */
final class AppIconManager {
  private static final class Entry {
    final String themeId;
    final String aliasName;
    final boolean defaultEnabled;

    Entry(String themeId, String aliasName, boolean defaultEnabled) {
      this.themeId = themeId;
      this.aliasName = aliasName;
      this.defaultEnabled = defaultEnabled;
    }
  }

  private static final Entry[] ENTRIES = {
      new Entry(GlassTheme.ID_CRYSTAL, "com.tgg.volumecontroller.LauncherCrystal", true),
      new Entry(GlassTheme.ID_AURORA, "com.tgg.volumecontroller.LauncherAurora", false),
      new Entry(GlassTheme.ID_SUNSET, "com.tgg.volumecontroller.LauncherSunset", false),
      new Entry(GlassTheme.ID_AMETHYST, "com.tgg.volumecontroller.LauncherAmethyst", false),
      new Entry(GlassTheme.ID_OBSIDIAN, "com.tgg.volumecontroller.LauncherObsidian", false),
      new Entry(GlassTheme.ID_EMERALD, "com.tgg.volumecontroller.LauncherEmerald", false),
      new Entry(GlassTheme.ID_PEARL, "com.tgg.volumecontroller.LauncherPearl", false),
  };

  private AppIconManager() {}

  static void applyIconForTheme(Context context, String themeId) {
    if (context == null) {
      return;
    }
    String targetId = GlassTheme.byId(themeId).id;
    PackageManager pm = context.getPackageManager();
    String pkg = context.getPackageName();

    Entry target = ENTRIES[0];
    for (Entry entry : ENTRIES) {
      if (entry.themeId.equals(targetId)) {
        target = entry;
        break;
      }
    }

    try {
      // 1. Enable the desired launcher alias first so an icon is always active.
      ComponentName targetComp = new ComponentName(pkg, target.aliasName);
      int targetState = pm.getComponentEnabledSetting(targetComp);
      boolean targetAlreadyOn = targetState == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
          || (targetState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
              && target.defaultEnabled);
      if (!targetAlreadyOn) {
        pm.setComponentEnabledSetting(
            targetComp,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP);
      }

      // 2. Disable all other aliases.
      for (Entry entry : ENTRIES) {
        if (entry == target) {
          continue;
        }
        ComponentName comp = new ComponentName(pkg, entry.aliasName);
        int state = pm.getComponentEnabledSetting(comp);
        boolean alreadyOff = state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            || (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                && !entry.defaultEnabled);
        if (!alreadyOff) {
          pm.setComponentEnabledSetting(
              comp,
              PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
              PackageManager.DONT_KILL_APP);
        }
      }
    } catch (Exception ignored) {
      // Keep the app resilient on restricted launcher/enterprise profiles.
    }
  }
}
