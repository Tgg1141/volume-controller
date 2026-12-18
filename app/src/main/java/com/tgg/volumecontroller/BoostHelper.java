package com.tgg.volumecontroller;

import android.content.Context;
import android.media.audiofx.LoudnessEnhancer;

import java.util.Locale;

public final class BoostHelper {

    public static final int MIN_BOOST = 100;
    public static final int MAX_BOOST = 300;
    // Linear perceptual mapping: 100% -> 0 mB (off), 300% -> +1500 mB (+15.0 dB).
    public static final int MAX_GAIN_MB = 1500;

    private static LoudnessEnhancer enhancer;
    private static int lastAppliedGainMb = -1;
    private static boolean supported = true;

    private BoostHelper() {}

    public static int clampPercent(int percent) {
        return Math.max(MIN_BOOST, Math.min(MAX_BOOST, percent));
    }

    public static int toGainMb(int boostPercent) {
        int clamped = clampPercent(boostPercent);
        if (clamped <= MIN_BOOST) return 0;
        return Math.round(((clamped - MIN_BOOST) * (float) MAX_GAIN_MB) / (MAX_BOOST - MIN_BOOST));
    }

    public static String formatLabel(int boostPercent) {
        int clamped = clampPercent(boostPercent);
        if (clamped <= MIN_BOOST) {
            return "100%";
        }
        float db = toGainMb(clamped) / 100f;
        return String.format(Locale.US, "%d%% (+%.1f dB)", clamped, db);
    }

    public static synchronized boolean isSupported() {
        return supported;
    }

    /**
     * Applies global loudness boost on audio session 0.
     * Releases the underlying AudioEffect completely when boost is 100% (off)
     * so idle overhead stays at zero.
     *
     * @return true if boost is applied or disabled cleanly; false if the device rejects session 0.
     */
    public static synchronized boolean apply(Context context, int boostPercent) {
        int clamped = clampPercent(boostPercent);
        if (clamped <= MIN_BOOST) {
            supported = true;
            releaseLocked();
            return true;
        }

        if (!supported) {
            return false;
        }

        int gainMb = toGainMb(clamped);
        if (enhancer != null && lastAppliedGainMb == gainMb) {
            return true;
        }

        try {
            if (enhancer == null) {
                enhancer = new LoudnessEnhancer(0);
            }
            enhancer.setTargetGain(gainMb);
            if (!enhancer.getEnabled()) {
                enhancer.setEnabled(true);
            }
            lastAppliedGainMb = gainMb;
            supported = true;
            return true;
        } catch (Throwable t) {
            releaseLocked();
            supported = false;
            return false;
        }
    }

    public static synchronized void resetSupportCheck() {
        supported = true;
    }

    public static synchronized void release() {
        releaseLocked();
        supported = true;
    }

    private static void releaseLocked() {
        if (enhancer != null) {
            try {
                enhancer.setEnabled(false);
            } catch (Throwable ignored) {
            }
            try {
                enhancer.release();
            } catch (Throwable ignored) {
            }
            enhancer = null;
        }
        lastAppliedGainMb = -1;
    }
}
