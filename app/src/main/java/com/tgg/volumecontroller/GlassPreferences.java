package com.tgg.volumecontroller;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Preferences for liquid glass theming, frost clarity, Android 12+ panel blur,
 * bubble volume ring, and subtle haptic feedback.
 */
final class GlassPreferences {
  private static final String PREFERENCES_NAME = "volume_controller_prefs";
  private static final String KEY_THEME_ID = "glass_theme_id";
  private static final String KEY_FROST_PERCENT = "glass_frost_percent";
  private static final String KEY_PANEL_BLUR = "glass_panel_blur_v2";
  private static final String KEY_HAPTICS = "glass_haptics";
  private static final String KEY_BUBBLE_RING = "glass_bubble_ring";

  static final int DEFAULT_FROST_PERCENT = 55;
  static final boolean DEFAULT_PANEL_BLUR = false;

  private GlassPreferences() {}

  private static SharedPreferences prefs(Context context) {
    return context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
  }

  static String getThemeId(Context context) {
    return prefs(context).getString(KEY_THEME_ID, GlassTheme.ID_CRYSTAL);
  }

  static GlassTheme getTheme(Context context) {
    return GlassTheme.byId(getThemeId(context));
  }

  static void setThemeId(Context context, String themeId) {
    prefs(context).edit().putString(KEY_THEME_ID, GlassTheme.byId(themeId).id).apply();
  }

  static int getFrostPercent(Context context) {
    int saved = prefs(context).getInt(KEY_FROST_PERCENT, DEFAULT_FROST_PERCENT);
    return Math.max(0, Math.min(100, saved));
  }

  static void setFrostPercent(Context context, int percent) {
    int clamped = Math.max(0, Math.min(100, percent));
    prefs(context).edit().putInt(KEY_FROST_PERCENT, clamped).apply();
  }

  static boolean isPanelBlurEnabled(Context context) {
    return prefs(context).getBoolean(KEY_PANEL_BLUR, DEFAULT_PANEL_BLUR);
  }

  static void setPanelBlurEnabled(Context context, boolean enabled) {
    prefs(context).edit().putBoolean(KEY_PANEL_BLUR, enabled).apply();
  }

  static boolean isHapticsEnabled(Context context) {
    return prefs(context).getBoolean(KEY_HAPTICS, true);
  }

  static void setHapticsEnabled(Context context, boolean enabled) {
    prefs(context).edit().putBoolean(KEY_HAPTICS, enabled).apply();
  }

  static boolean isBubbleRingEnabled(Context context) {
    return prefs(context).getBoolean(KEY_BUBBLE_RING, true);
  }

  static void setBubbleRingEnabled(Context context, boolean enabled) {
    prefs(context).edit().putBoolean(KEY_BUBBLE_RING, enabled).apply();
  }
}
