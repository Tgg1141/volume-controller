package com.tgg.volumecontroller;

import android.content.Context;

public final class NativeBridge {
  static {
    System.loadLibrary("volume_controller_core");
  }

  private NativeBridge() {}
  public static void init(Context context) {
    nativeInit(context.getApplicationContext());
  }

  public static final int BOOST_PERCENT = 0, BOOST_OK = 1, BOOST_LABEL_COLOR = 2,
                          BOOST_ACTIVE_CHIP = 3, BOOST_HINT_CODE = 4, BOOST_HINT_COLOR = 5;
  public static final int ROW_MIN = 0, ROW_MAX = 1, ROW_CURRENT = 2, ROW_PERCENT = 3,
                          ROW_PROGRESS = 4, ROW_SEEK_MAX = 5, ROW_UPDATE_PROGRESS = 6,
                          ROW_UPDATE_PERCENT = 7;
  public static final int STATUS_RUNNING = 0, STATUS_HINT_CODE = 1, STATUS_BUTTON_CODE = 2,
                          STATUS_DANGER = 3;
  public static final int SEEK_PERCENT = 0, SEEK_UPDATE = 1;

  public static native void nativeInit(Context context);
  public static native String nativeGetMode();
  public static native void nativeSetMode(String mode);
  public static native int nativeGetOpacityPercent();
  public static native void nativeSetOpacityPercent(int percent);
  public static native boolean nativeIsShowSystemUi();
  public static native void nativeSetShowSystemUi(boolean show);
  public static native boolean nativeIsAutoStart();
  public static native void nativeSetAutoStart(boolean value);
  public static native boolean nativeIsServiceEnabled();
  public static native void nativeSetServiceEnabled(boolean value);
  public static native boolean nativeIsServiceRunning();
  public static native void nativeSetActivityVisible(boolean visible);
  public static native int nativeGetBoostPercent();
  public static native void nativeSetBoostPercent(int percent);
  public static native boolean nativeApplyBoost(int percent);
  public static native void nativeResetBoostSupport();
  public static native void nativeReleaseBoost();
  public static native boolean nativeIsBoostSupported();
  public static native String nativeFormatBoostLabel(int percent);
  public static native String nativeFormatPercent(int percent);
  public static native String nativeFormatPanelBoostLabel(boolean ok, int percent);
  public static native int nativeStreamLabelCode(int stream);
  public static native int[] nativeGetMainStreams();
  public static native void nativeMainInit();
  public static native int[] nativeMainStatus(boolean hasOverlayPermission);
  public static native int[] nativeMainRowState(int stream, boolean seeking);
  public static native int[] nativeMainSeek(int stream, int progress);
  public static native int[] nativeMainAdjustRow(int stream, int delta);
  public static native int[] nativeMainSyncBoost();
  public static native int[] nativeMainBoostSliderChanged(int progress);
  public static native void nativeMainBoostSliderStopped();
  public static native int[] nativeMainBoostPreset(int percent);
  public static native int[] nativeMainBoostSnapshot();
  public static native int nativeMainOpacityProgress();
  public static native int nativeMainOpacitySeekMax();
  public static native int nativeMainBoostSeekMax();
  public static native int nativeMainBoostSliderProgress();
  public static native int[] nativeMainOpacityChanged(int progress);
  public static native void nativeMainOnDestroy();

  public static native int[] nativeFloatingInit(
      int screenW, int screenH, float density, int viewW, int viewH);
  public static native int[] nativeFloatingReloadSettings();
  public static native float nativeFloatingAlpha();
  public static native int[] nativeFloatingOnConfigChanged(
      int screenW, int screenH, int viewW, int viewH);
  public static native void nativeFloatingTouchDown(
      float rawX, float rawY, int currentX, int currentY);
  public static native int[] nativeFloatingTouchMove(
      float rawX, float rawY, int viewW, int viewH, float touchSlop);
  public static native int[] nativeFloatingTouchEnd(
      float rawX, int viewW, int viewH, boolean isUp, boolean hasClickListener);
  public static native boolean nativeFloatingIsTopSlider();
  public static native int[] nativeFloatingHide();
  public static native int[] nativeFloatingToggle();
  public static native int[] nativeFloatingAnchorButtonTouch(boolean isUp);
  public static native void nativeFloatingStepActiveStream(int delta);
  public static native void nativeFloatingMarkPanelOpening();
  public static native void nativeFloatingPanelClosed();
  public static native boolean nativeFloatingIsPanelOpen();
  public static native int nativeFloatingUpdateAllDisplays();
  public static native int nativeFloatingCurrentPct();
  public static native boolean nativeFloatingCurrentMuted();
  public static native int nativeFloatingCurrentStream();
  public static native int nativeFloatingCurrentRange();
  public static native int nativeFloatingCurrentProgress();
  public static native int[] nativeFloatingPanelBoostChanged(int progress);
  public static native int[] nativeFloatingPanelBoostSnapshot();
  public static native void nativeFloatingPanelSeekChanged(int progress);
  public static native void nativeFloatingSeekTracking(boolean seeking);
  public static native void nativeFloatingBoostTrackStart();
  public static native void nativeFloatingBoostTrackStopAndSave();
  public static native boolean nativeFloatingSelectStream(int stream);
  public static native void nativeFloatingToggleMute();
  public static native int[] nativeFloatingPanelPosition(
      int panelWidth, int panelHeight, int anchorW, int anchorH);
  public static native int nativeFloatingPanelWidth();
  public static native int nativeFloatingBoostSeekMax();
  public static native int nativeFloatingBoostSliderProgress();
  public static native int nativeFloatingFallbackAnchorSize();
  public static native int nativeFloatingFallbackPanelHeight();
  public static native int nativeFloatingAutoCollapseMs();
  public static native int nativeFloatingSnapAnimationMs();
  public static native int nativeFloatingHoldInitialDelayMs();
  public static native int nativeFloatingHoldRepeatIntervalMs();
  public static native void nativeFloatingOnCreate();
  public static native void nativeFloatingOnDestroy();

  public static final int UPDATE_ANCHOR_PCT = 1, UPDATE_ANCHOR_MUTED = 2, UPDATE_PANEL_MUTED = 4,
                          UPDATE_PANEL_STREAM = 8, UPDATE_PANEL_PCT = 16, UPDATE_PANEL_RANGE = 32,
                          UPDATE_PANEL_PROGRESS = 64, UPDATE_PANEL_BOOST = 128;
  public static final int PANEL_BOOST_PERCENT = 0, PANEL_BOOST_OK = 1, PANEL_BOOST_COLOR = 2;
  public static final int COORD_X = 0, COORD_Y = 1, COORD_HIDDEN = 2, COORD_ON_RIGHT = 3;
  public static final int TOUCH_DRAGGED = 0, TOUCH_DRAG_STARTED = 1, TOUCH_X = 2, TOUCH_Y = 3,
                          TOUCH_MOVED = 4;
  public static final int END_ANIMATE = 0, END_FROM = 1, END_TO = 2, END_CLICK = 3;
  public static final int END_TOP_SLIDER = 4;
  public static final int TOGGLE_ACTION = 0, TOGGLE_FROM = 1, TOGGLE_TO = 2;
  public static final int TOGGLE_NONE = 0, TOGGLE_REVEAL = 1, TOGGLE_OPEN = 2, TOGGLE_CLOSE = 3;
  public static final int BTN_CONSUMED = 0, BTN_ANIMATE = 1, BTN_FROM = 2, BTN_TO = 3;
}
