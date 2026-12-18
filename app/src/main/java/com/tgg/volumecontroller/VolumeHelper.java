package com.tgg.volumecontroller;

import android.content.Context;
import android.media.AudioManager;
import android.os.Build;
import android.util.SparseIntArray;

public final class VolumeHelper {

    public static final class StreamState {
        public final int stream;
        public final int min;
        public final int max;
        public final int current;
        public final int percent;
        public final boolean muted;

        StreamState(int stream, int min, int max, int current) {
            this.stream = stream;
            this.min = min;
            this.max = max;
            this.current = current;
            int range = Math.max(1, max - min);
            int pct = Math.round(((current - min) * 100f) / range);
            this.percent = Math.max(0, Math.min(100, pct));
            this.muted = current <= min;
        }
    }

    private static volatile AudioManager cachedAudio;
    private static final SparseIntArray minCache = new SparseIntArray(6);
    private static final SparseIntArray maxCache = new SparseIntArray(6);

    private VolumeHelper() {}

    public static AudioManager audio(Context context) {
        AudioManager am = cachedAudio;
        if (am == null) {
            synchronized (VolumeHelper.class) {
                am = cachedAudio;
                if (am == null) {
                    am = (AudioManager) context.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
                    cachedAudio = am;
                }
            }
        }
        return am;
    }

    public static int getMin(Context context, int stream) {
        synchronized (minCache) {
            int idx = minCache.indexOfKey(stream);
            if (idx >= 0) {
                return minCache.valueAt(idx);
            }
        }
        AudioManager am = audio(context);
        int min;
        if (am == null) {
            return 0;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                min = am.getStreamMinVolume(stream);
            } catch (Exception ignored) {
                min = 0;
            }
        } else {
            min = stream == AudioManager.STREAM_VOICE_CALL ? 1 : 0;
        }
        synchronized (minCache) {
            minCache.put(stream, min);
        }
        return min;
    }

    public static int getMax(Context context, int stream) {
        synchronized (maxCache) {
            int idx = maxCache.indexOfKey(stream);
            if (idx >= 0) {
                return maxCache.valueAt(idx);
            }
        }
        AudioManager am = audio(context);
        if (am == null) {
            return 15;
        }
        int max = Math.max(1, am.getStreamMaxVolume(stream));
        synchronized (maxCache) {
            maxCache.put(stream, max);
        }
        return max;
    }

    public static int getCurrent(Context context, int stream) {
        AudioManager am = audio(context);
        if (am == null) return 0;
        return am.getStreamVolume(stream);
    }

    public static StreamState getState(Context context, int stream) {
        int min = getMin(context, stream);
        int max = getMax(context, stream);
        int cur = getCurrent(context, stream);
        return new StreamState(stream, min, max, cur);
    }

    public static int getPercent(Context context, int stream) {
        return getState(context, stream).percent;
    }

    public static int calcPercent(int min, int max, int current) {
        int range = Math.max(1, max - min);
        int pct = Math.round(((current - min) * 100f) / range);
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

    public static String getStreamLabel(Context context, int stream) {
        switch (stream) {
            case AudioManager.STREAM_MUSIC:
                return context.getString(R.string.stream_media);
            case AudioManager.STREAM_RING:
                return context.getString(R.string.stream_ring);
            case AudioManager.STREAM_ALARM:
                return context.getString(R.string.stream_alarm);
            case AudioManager.STREAM_NOTIFICATION:
                return context.getString(R.string.stream_notification);
            case AudioManager.STREAM_VOICE_CALL:
                return context.getString(R.string.stream_voice_call);
            default:
                return context.getString(R.string.stream_default);
        }
    }
}
