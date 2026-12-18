package com.tgg.volumecontroller;

import android.content.Context;
import android.media.AudioManager;
import android.os.Build;

public final class VolumeHelper {

    private VolumeHelper() {}

    public static AudioManager audio(Context context) {
        return (AudioManager) context.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
    }

    public static int getMin(Context context, int stream) {
        AudioManager am = audio(context);
        if (am == null) return 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                return am.getStreamMinVolume(stream);
            } catch (Exception ignored) {
                return 0;
            }
        }
        return stream == AudioManager.STREAM_VOICE_CALL ? 1 : 0;
    }

    public static int getMax(Context context, int stream) {
        AudioManager am = audio(context);
        if (am == null) return 15;
        return Math.max(1, am.getStreamMaxVolume(stream));
    }

    public static int getCurrent(Context context, int stream) {
        AudioManager am = audio(context);
        if (am == null) return 0;
        return am.getStreamVolume(stream);
    }

    public static int getPercent(Context context, int stream) {
        int min = getMin(context, stream);
        int max = getMax(context, stream);
        int cur = getCurrent(context, stream);
        int range = Math.max(1, max - min);
        int pct = Math.round(((cur - min) * 100f) / range);
        return Math.max(0, Math.min(100, pct));
    }

    public static boolean isMuted(Context context, int stream) {
        return getCurrent(context, stream) <= getMin(context, stream);
    }

    public static void setVolume(Context context, int stream, int target, boolean showSystemUi) {
        AudioManager am = audio(context);
        if (am == null) return;
        int min = getMin(context, stream);
        int max = getMax(context, stream);
        int clamped = Math.max(min, Math.min(max, target));
        int flags = showSystemUi ? AudioManager.FLAG_SHOW_UI : 0;
        try {
            am.setStreamVolume(stream, clamped, flags);
        } catch (SecurityException ignored) {
            // Device is in Do Not Disturb mode; cannot change ring/notification mute without DND policy access.
        }
    }

    public static void adjust(Context context, int stream, int delta, boolean showSystemUi) {
        int cur = getCurrent(context, stream);
        setVolume(context, stream, cur + delta, showSystemUi);
    }

    public static boolean toggleMute(Context context, int stream, boolean showSystemUi) {
        int min = getMin(context, stream);
        int max = getMax(context, stream);
        int cur = getCurrent(context, stream);
        if (cur > min) {
            Prefs.setMuteRestoreVolume(context, stream, cur);
            setVolume(context, stream, min, showSystemUi);
            return true;
        } else {
            int saved = Prefs.getMuteRestoreVolume(context, stream);
            int restore = (saved > min && saved <= max) ? saved : Math.max(min + 1, Math.round(max * 0.5f));
            setVolume(context, stream, restore, showSystemUi);
            return false;
        }
    }

    public static String getStreamLabel(int stream) {
        switch (stream) {
            case AudioManager.STREAM_MUSIC:
                return "صوت الوسائط";
            case AudioManager.STREAM_RING:
                return "صوت الرنين";
            case AudioManager.STREAM_ALARM:
                return "صوت المنبه";
            case AudioManager.STREAM_NOTIFICATION:
                return "صوت الإشعارات";
            case AudioManager.STREAM_VOICE_CALL:
                return "صوت المكالمات";
            default:
                return "الصوت";
        }
    }
}
