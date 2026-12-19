package com.tgg.volumecontroller;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;

public final class Prefs {
    public static final String MODE_BUBBLE = "bubble";
    public static final String MODE_PILL = "pill";

    private static final String PREF_NAME = "volume_controller_prefs";
    private static final String KEY_MODE = "overlay_mode";
    private static final String KEY_OPACITY = "overlay_opacity"; // 30..100
    private static final String KEY_SHOW_SYSTEM_UI = "show_system_ui";
    private static final String KEY_AUTO_START = "auto_start";
    private static final String KEY_SERVICE_ENABLED = "service_enabled";
    private static final String KEY_ACTIVE_STREAM = "active_stream";
    private static final String KEY_POS_Y = "pos_y";
    private static final String KEY_ON_RIGHT = "on_right";
    private static final String KEY_HIDDEN = "is_hidden";
    private static final String KEY_MUTE_RESTORE_PREFIX = "mute_restore_";
    private static final String KEY_BOOST_PERCENT = "boost_percent"; // 100..300

    private Prefs() {}

    private static SharedPreferences sp(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public static String getMode(Context context) {
        return sp(context).getString(KEY_MODE, MODE_BUBBLE);
    }

    public static void setMode(Context context, String mode) {
        sp(context).edit().putString(KEY_MODE, mode).apply();
    }

    public static int getOpacityPercent(Context context) {
        int val = sp(context).getInt(KEY_OPACITY, 90);
        return Math.max(30, Math.min(100, val));
    }

    public static void setOpacityPercent(Context context, int percent) {
        sp(context).edit().putInt(KEY_OPACITY, Math.max(30, Math.min(100, percent))).apply();
    }

    public static boolean isShowSystemUi(Context context) {
        return sp(context).getBoolean(KEY_SHOW_SYSTEM_UI, false);
    }

    public static void setShowSystemUi(Context context, boolean show) {
        sp(context).edit().putBoolean(KEY_SHOW_SYSTEM_UI, show).apply();
    }

    public static boolean isAutoStart(Context context) {
        return sp(context).getBoolean(KEY_AUTO_START, true);
    }

    public static void setAutoStart(Context context, boolean autoStart) {
        sp(context).edit().putBoolean(KEY_AUTO_START, autoStart).apply();
    }

    public static boolean isServiceEnabled(Context context) {
        return sp(context).getBoolean(KEY_SERVICE_ENABLED, false);
    }

    public static void setServiceEnabled(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_SERVICE_ENABLED, enabled).apply();
    }

    public static int getActiveStream(Context context) {
        int stream = sp(context).getInt(KEY_ACTIVE_STREAM, AudioManager.STREAM_MUSIC);
        if (stream != AudioManager.STREAM_MUSIC
                && stream != AudioManager.STREAM_RING
                && stream != AudioManager.STREAM_ALARM) {
            return AudioManager.STREAM_MUSIC;
        }
        return stream;
    }

    public static void setActiveStream(Context context, int stream) {
        sp(context).edit().putInt(KEY_ACTIVE_STREAM, stream).apply();
    }

    public static int getPosY(Context context, int defaultY) {
        return sp(context).getInt(KEY_POS_Y, defaultY);
    }

    public static boolean isOnRight(Context context) {
        return sp(context).getBoolean(KEY_ON_RIGHT, true);
    }

    public static boolean isHidden(Context context) {
        return sp(context).getBoolean(KEY_HIDDEN, false);
    }

    public static void savePosition(Context context, int y, boolean onRight, boolean hidden) {
        sp(context).edit()
                .putInt(KEY_POS_Y, y)
                .putBoolean(KEY_ON_RIGHT, onRight)
                .putBoolean(KEY_HIDDEN, hidden)
                .apply();
    }

    public static int getMuteRestoreVolume(Context context, int stream) {
        return sp(context).getInt(KEY_MUTE_RESTORE_PREFIX + stream, -1);
    }

    public static void setMuteRestoreVolume(Context context, int stream, int vol) {
        sp(context).edit().putInt(KEY_MUTE_RESTORE_PREFIX + stream, vol).apply();
    }

    public static int getBoostPercent(Context context) {
        return BoostHelper.clampPercent(sp(context).getInt(KEY_BOOST_PERCENT, BoostHelper.MIN_BOOST));
    }

    public static void setBoostPercent(Context context, int percent) {
        sp(context).edit().putInt(KEY_BOOST_PERCENT, BoostHelper.clampPercent(percent)).apply();
    }
}
