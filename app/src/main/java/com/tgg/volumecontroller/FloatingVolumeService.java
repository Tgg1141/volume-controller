package com.tgg.volumecontroller;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Icon;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Consumer;

public class FloatingVolumeService extends Service {
  public static final String ACTION_START = "com.tgg.volumecontroller.ACTION_START";
  public static final String ACTION_STOP = "com.tgg.volumecontroller.ACTION_STOP";
  public static final String ACTION_UPDATE_SETTINGS =
      "com.tgg.volumecontroller.ACTION_UPDATE_SETTINGS";
  public static final String ACTION_VOL_UP = "com.tgg.volumecontroller.ACTION_VOL_UP";
  public static final String ACTION_VOL_DOWN = "com.tgg.volumecontroller.ACTION_VOL_DOWN";
  public static final String ACTION_STATE_CHANGED = "com.tgg.volumecontroller.ACTION_STATE_CHANGED";

  private static final String CHANNEL_ID = "floating_volume_channel";
  private static final int NOTIFICATION_ID = 1001;
  private int autoCollapseMs;
  private int snapAnimationMs;
  private int holdInitialDelayMs;
  private int holdRepeatIntervalMs;

  private WindowManager windowManager;
  private Handler handler;
  private int touchSlop;
  private float density = 1f;
  private int screenWidth;
  private int screenHeight;
  private int topSliderWidth;
  private int topSliderDimDelaySeconds = 2;
  private boolean topSliderDimmed;

  // Live glass theme state
  private GlassTheme activeTheme;
  private int frostPercent = GlassPreferences.DEFAULT_FROST_PERCENT;
  private boolean panelBlurEnabled = GlassPreferences.DEFAULT_PANEL_BLUR;
  private boolean hapticsEnabled = true;
  private boolean bubbleRingEnabled = true;
  private boolean systemBlurAvailable = false;
  private Consumer<Boolean> crossWindowBlurListener;
  private String lastNotifThemeId;
  private String lastAnchorThemeId;
  private int lastAnchorFrost = -1;
  private String lastPanelThemeId;
  private int lastPanelFrost = -1;
  private boolean panelStyleDirty = true;
  private boolean panelBlurApplied = false;
  private int panelBlurAppliedRadius = 0;
  private int cachedPanelWidth = -1;
  private int cachedPanelHeight = -1;

  private View anchorView; // Bubble, quick pill, or top slider
  private GlassSurfaceDrawable anchorGlass;
  private WindowManager.LayoutParams anchorParams;
  private View panelView;
  private View closingPanelView;
  private GlassSurfaceDrawable panelGlass;
  private WindowManager.LayoutParams panelParams;
  private boolean panelOpenVisible = false;
  private ValueAnimator snapAnimator;
  private boolean isPillMode = false;
  private boolean topSliderMode = false;
  private boolean topSeeking = false;
  private Runnable pendingAnchorTap;
  private long pendingAnchorTapTime;
  private float pendingAnchorTapX;
  private float pendingAnchorTapY;
  private boolean secondTapCandidate;

  // Platform view references; Rust owns render caches.
  private TextView pillPct;
  private ImageButton pillBtnUp;
  private ImageButton pillBtnDown;
  private ImageButton pillBtnExpand;
  private ImageView bubbleIcon;
  private ImageView topSliderIcon;
  private TextView topSliderTitle;
  private TextView topSliderPercent;
  private SeekBar topSliderSeekBar;

  // Platform panel view references.
  private ImageView panelIcon;
  private TextView panelTitle;
  private TextView panelPercent;
  private TextView chipMedia;
  private TextView chipRing;
  private TextView chipAlarm;
  private SeekBar panelSeekBar;
  private ImageButton panelBtnUp;
  private ImageButton panelBtnDown;
  private SeekBar panelBoostSeekBar;
  private TextView panelBoostLabel;
  private TextView panelBoostVal;
  private TextView panelBtnMute;
  private ImageButton panelBtnSettings;
  private ImageButton panelBtnClose;
  private int lastSelectedStream = AudioManager.STREAM_MUSIC;
  private int lastBoostColorCode = 0;
  private int cachedBoostPercent = 100;
  private int lastTopSliderTint = 0;
  private int lastPanelIconTint = 0;
  private int lastBubbleIconTint = 0;
  private final Map<View, GlassSurfaceDrawable> viewGlassMap = new IdentityHashMap<>();
  private final Map<View, RippleDrawable> viewRippleMap = new IdentityHashMap<>();
  private final PathInterpolator fluidInterpolator = new PathInterpolator(0.2f, 0f, 0f, 1f);
  private final DecelerateInterpolator pressInterpolator = new DecelerateInterpolator();
  private long lastOutsideCloseTime;
  private boolean suppressAnchorTap;

  private final Runnable autoCollapseRunnable = this::hidePanel;
  private final Runnable topSliderDimRunnable = () -> {
    if (topSliderMode && !topSeeking && isLandscape() && anchorView != null) {
      topSliderDimmed = true;
      applyOpacity();
    }
  };

  private final BroadcastReceiver volumeReceiver = new BroadcastReceiver() {
    @Override
    public void onReceive(Context context, Intent intent) {
      if (intent != null && "android.media.VOLUME_CHANGED_ACTION".equals(intent.getAction())) {
        int changedStream = intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1);
        if (changedStream != -1 && changedStream != NativeBridge.nativeFloatingCurrentStream()) {
          return;
        }
      }
      updateAllDisplays();
    }
  };

  public static void start(Context context) {
    Intent intent = new Intent(context, FloatingVolumeService.class);
    intent.setAction(ACTION_START);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      context.startForegroundService(intent);
    } else {
      context.startService(intent);
    }
  }

  public static void stop(Context context) {
    Intent intent = new Intent(context, FloatingVolumeService.class);
    context.stopService(intent);
  }

  public static void notifySettingsUpdated(Context context) {
    NativeBridge.init(context);
    if (!NativeBridge.nativeIsServiceRunning())
      return;
    Intent intent = new Intent(context, FloatingVolumeService.class);
    intent.setAction(ACTION_UPDATE_SETTINGS);
    context.startService(intent);
  }

  @Override
  public void onCreate() {
    super.onCreate();
    NativeBridge.init(this);
    NativeBridge.nativeFloatingOnCreate();
    autoCollapseMs = NativeBridge.nativeFloatingAutoCollapseMs();
    snapAnimationMs = NativeBridge.nativeFloatingSnapAnimationMs();
    holdInitialDelayMs = NativeBridge.nativeFloatingHoldInitialDelayMs();
    holdRepeatIntervalMs = NativeBridge.nativeFloatingHoldRepeatIntervalMs();
    loadGlassPreferences();

    windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
    handler = new Handler(Looper.getMainLooper());
    touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
    refreshScreenMetrics();

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && windowManager != null) {
      systemBlurAvailable = windowManager.isCrossWindowBlurEnabled();
      crossWindowBlurListener = enabled -> {
        systemBlurAvailable = Boolean.TRUE.equals(enabled);
        handler.post(this::applyPanelWindowBlur);
      };
      windowManager.addCrossWindowBlurEnabledListener(getMainExecutor(), crossWindowBlurListener);
    }

    createNotificationChannel();
    startForegroundCompat(buildNotification());

    IntentFilter filter = new IntentFilter("android.media.VOLUME_CHANGED_ACTION");
    filter.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      registerReceiver(volumeReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
    } else {
      registerReceiver(volumeReceiver, filter);
    }

    if (Settings.canDrawOverlays(this)) {
      setupAnchorView();
    } else {
      NativeBridge.nativeSetServiceEnabled(false);
      stopSelf();
      return;
    }

    NativeBridge.nativeSetServiceEnabled(true);
    broadcastStateChanged();
  }

  private void loadGlassPreferences() {
    topSliderDimDelaySeconds = OverlayPreferences.getTopSliderDimDelaySeconds(this);
    activeTheme = GlassPreferences.getTheme(this);
    frostPercent = GlassPreferences.getFrostPercent(this);
    panelBlurEnabled = GlassPreferences.isPanelBlurEnabled(this);
    hapticsEnabled = GlassPreferences.isHapticsEnabled(this);
    bubbleRingEnabled = GlassPreferences.isBubbleRingEnabled(this);
    cachedBoostPercent = NativeBridge.nativeGetBoostPercent();
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int startId) {
    if (intent != null && intent.getAction() != null) {
      String action = intent.getAction();
      if (ACTION_STOP.equals(action)) {
        NativeBridge.nativeSetServiceEnabled(false);
        stopSelf();
        return START_NOT_STICKY;
      } else if (ACTION_VOL_UP.equals(action)) {
        NativeBridge.nativeFloatingStepActiveStream(1);
        updateAllDisplays();
      } else if (ACTION_VOL_DOWN.equals(action)) {
        NativeBridge.nativeFloatingStepActiveStream(-1);
        updateAllDisplays();
      } else if (ACTION_UPDATE_SETTINGS.equals(action)) {
        if (!Settings.canDrawOverlays(this)) {
          NativeBridge.nativeSetServiceEnabled(false);
          stopSelf();
          return START_NOT_STICKY;
        }
        String prevThemeId = activeTheme != null ? activeTheme.id : null;
        int prevFrost = frostPercent;
        boolean prevBlur = panelBlurEnabled;
        boolean prevRing = bubbleRingEnabled;
        loadGlassPreferences();
        String nextThemeId = activeTheme != null ? activeTheme.id : null;
        boolean themeChanged = prevThemeId == null || !prevThemeId.equals(nextThemeId);
        boolean styleChanged = themeChanged || prevFrost != frostPercent;
        boolean blurChanged = prevBlur != panelBlurEnabled || styleChanged;
        int[] reload = NativeBridge.nativeFloatingReloadSettings();
        if (anchorView == null || reload[0] != 0) {
          hidePanelImmediate();
          setupAnchorView();
        } else {
          if (styleChanged) {
            applyGlassToAnchor();
            if (panelOpenVisible) {
              applyGlassToPanel();
              panelStyleDirty = false;
            } else {
              panelStyleDirty = true;
            }
          }
          if (blurChanged && panelOpenVisible) {
            applyPanelWindowBlur();
          }
          resetTopSliderDimTimer();
          applyOpacity();
          if (prevRing != bubbleRingEnabled || styleChanged) {
            refreshBubbleMeter();
          }
          updateAllDisplays();
          if (themeChanged) {
            refreshNotificationColor();
          }
        }
      }
    }
    return START_STICKY;
  }

  @Override
  public void onConfigurationChanged(Configuration newConfig) {
    super.onConfigurationChanged(newConfig);
    refreshScreenMetrics();
    cachedPanelHeight = -1;
    if (anchorView != null && anchorParams != null) {
      cancelSnapAnimator();
      int viewW = topSliderMode ? topSliderWidth
          : (anchorView.getWidth() > 0 ? anchorView.getWidth()
                                      : NativeBridge.nativeFloatingFallbackAnchorSize());
      int viewH = anchorView.getHeight() > 0 ? anchorView.getHeight()
                                             : NativeBridge.nativeFloatingFallbackAnchorSize();
      if (topSliderMode) {
        anchorParams.width = topSliderWidth;
        updateViewSafe(anchorView, anchorParams);
      }
      int[] position =
          NativeBridge.nativeFloatingOnConfigChanged(screenWidth, screenHeight, viewW, viewH);
      anchorParams.x = position[NativeBridge.COORD_X];
      anchorParams.y = position[NativeBridge.COORD_Y];
      updateViewSafe(anchorView, anchorParams);
      if (NativeBridge.nativeFloatingIsPanelOpen()) {
        positionPanelNextToAnchor();
      }
      resetTopSliderDimTimer();
    }
  }

  @Override
  public void onDestroy() {
    NativeBridge.nativeFloatingOnDestroy();
    cancelSnapAnimator();
    if (handler != null) {
      handler.removeCallbacksAndMessages(null);
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        && windowManager != null
        && crossWindowBlurListener != null) {
      windowManager.removeCrossWindowBlurEnabledListener(crossWindowBlurListener);
      crossWindowBlurListener = null;
    }
    hidePanelImmediate();
    discardCachedPanel();
    removeViewSafe(anchorView);
    viewGlassMap.clear();
    viewRippleMap.clear();
    anchorView = null;
    anchorGlass = null;
    topSliderSeekBar = null;
    topSliderPercent = null;
    topSliderTitle = null;
    topSliderIcon = null;
    pillPct = null;
    pillBtnUp = null;
    pillBtnDown = null;
    pillBtnExpand = null;
    bubbleIcon = null;
    try {
      unregisterReceiver(volumeReceiver);
    } catch (Exception ignored) {
    }
    broadcastStateChanged();
    super.onDestroy();
  }

  @Override
  public IBinder onBind(Intent intent) {
    return null;
  }

  private void refreshNotificationColor() {
    String themeId = activeTheme != null ? activeTheme.id : null;
    if (themeId != null && themeId.equals(lastNotifThemeId)) {
      return;
    }
    lastNotifThemeId = themeId;
    try {
      NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
      if (nm != null) {
        nm.notify(NOTIFICATION_ID, buildNotification());
      }
    } catch (Exception ignored) {
    }
  }

  private void broadcastStateChanged() {
    Intent stateIntent = new Intent(ACTION_STATE_CHANGED);
    stateIntent.setPackage(getPackageName());
    sendBroadcast(stateIntent);
    VolumeTileService.requestUpdate(this);
  }

  private void startForegroundCompat(Notification notification) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      startForeground(
          NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
    } else {
      startForeground(NOTIFICATION_ID, notification);
    }
  }

  private void createNotificationChannel() {
    NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
    if (nm == null)
      return;
    NotificationChannel channel = new NotificationChannel(
        CHANNEL_ID, getString(R.string.notif_channel_name), NotificationManager.IMPORTANCE_LOW);
    channel.setDescription(getString(R.string.notif_channel_desc));
    channel.setShowBadge(false);
    nm.createNotificationChannel(channel);
  }

  private Notification buildNotification() {
    int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;

    Intent openIntent = new Intent(this, MainActivity.class);
    openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    PendingIntent openPi = PendingIntent.getActivity(this, 0, openIntent, piFlags);

    Intent downIntent = new Intent(this, FloatingVolumeService.class).setAction(ACTION_VOL_DOWN);
    PendingIntent downPi = PendingIntent.getService(this, 1, downIntent, piFlags);

    Intent upIntent = new Intent(this, FloatingVolumeService.class).setAction(ACTION_VOL_UP);
    PendingIntent upPi = PendingIntent.getService(this, 2, upIntent, piFlags);

    Intent stopIntent = new Intent(this, FloatingVolumeService.class).setAction(ACTION_STOP);
    PendingIntent stopPi = PendingIntent.getService(this, 3, stopIntent, piFlags);

    Notification.Action downAction =
        new Notification.Action
            .Builder(Icon.createWithResource(this, R.drawable.ic_remove),
                getString(R.string.notif_action_down), downPi)
            .build();
    Notification.Action upAction = new Notification.Action
                                       .Builder(Icon.createWithResource(this, R.drawable.ic_add),
                                           getString(R.string.notif_action_up), upPi)
                                       .build();
    Notification.Action stopAction =
        new Notification.Action
            .Builder(Icon.createWithResource(this, R.drawable.ic_close),
                getString(R.string.notif_action_stop), stopPi)
            .build();

    return new Notification.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_volume_up)
        .setColor(activeTheme != null ? activeTheme.accent : 0xFF7CE2FF)
        .setContentTitle(getString(R.string.notif_title))
        .setContentText(getString(R.string.notif_text))
        .setContentIntent(openPi)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .addAction(downAction)
        .addAction(upAction)
        .addAction(stopAction)
        .build();
  }

  @SuppressLint("InflateParams")
  private void setupAnchorView() {
    cancelSnapAnimator();
    if (handler != null) {
      handler.removeCallbacks(topSliderDimRunnable);
    }
    topSliderDimmed = false;
    loadGlassPreferences();
    if (pendingAnchorTap != null) {
      handler.removeCallbacks(pendingAnchorTap);
      pendingAnchorTap = null;
    }
    secondTapCandidate = false;
    topSeeking = false;
    removeViewSafe(anchorView);
    if (pillBtnUp != null) {
      viewGlassMap.remove(pillBtnUp);
      viewRippleMap.remove(pillBtnUp);
    }
    if (pillBtnDown != null) {
      viewGlassMap.remove(pillBtnDown);
      viewRippleMap.remove(pillBtnDown);
    }
    anchorView = null;
    anchorGlass = null;
    lastAnchorThemeId = null;
    lastAnchorFrost = -1;
    lastTopSliderTint = 0;
    lastBubbleIconTint = 0;
    pillPct = null;
    pillBtnUp = null;
    pillBtnDown = null;
    pillBtnExpand = null;
    bubbleIcon = null;
    topSliderSeekBar = null;
    topSliderPercent = null;
    topSliderTitle = null;
    topSliderIcon = null;
    String mode = NativeBridge.nativeGetMode();
    LayoutInflater inflater = LayoutInflater.from(this);
    isPillMode = "pill".equals(mode);
    topSliderMode = NativeBridge.nativeFloatingIsTopSlider();

    refreshScreenMetrics();
    int layout = topSliderMode ? R.layout.overlay_top_slider
        : (isPillMode ? R.layout.overlay_pill : R.layout.overlay_bubble);
    anchorView = inflater.inflate(layout, null);
    if (topSliderMode) {
      topSliderWidth = calculateTopSliderWidth();
      anchorView.measure(View.MeasureSpec.makeMeasureSpec(topSliderWidth, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.UNSPECIFIED);
    } else {
      anchorView.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
    }
    int estW = anchorView.getMeasuredWidth() > 0 ? anchorView.getMeasuredWidth()
                                                 : NativeBridge.nativeFloatingFallbackAnchorSize();
    int estH = anchorView.getMeasuredHeight() > 0 ? anchorView.getMeasuredHeight()
                                                  : NativeBridge.nativeFloatingFallbackAnchorSize();

    int[] init = NativeBridge.nativeFloatingInit(screenWidth, screenHeight, density, estW, estH);

    anchorParams = new WindowManager.LayoutParams(
        topSliderMode ? topSliderWidth : WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT);
    // Use LEFT (not START) so rawX matches x even in RTL Arabic locales.
    anchorParams.gravity = Gravity.TOP | Gravity.LEFT;
    anchorParams.x = init[NativeBridge.COORD_X];
    anchorParams.y = init[NativeBridge.COORD_Y];

    if (topSliderMode) {
      topSliderIcon = anchorView.findViewById(R.id.top_slider_icon);
      topSliderTitle = anchorView.findViewById(R.id.top_slider_title);
      topSliderPercent = anchorView.findViewById(R.id.top_slider_percent);
      topSliderSeekBar = anchorView.findViewById(R.id.top_slider_seekbar);
      topSliderSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
        @Override
        public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
          if (!fromUser)
            return;
          resetTopSliderDimTimer();
          NativeBridge.nativeFloatingPanelSeekChanged(progress);
          updateAllDisplays();
        }

        @Override
        public void onStartTrackingTouch(SeekBar seekBar) {
          topSeeking = true;
          resetTopSliderDimTimer();
          NativeBridge.nativeFloatingSeekTracking(true);
        }

        @Override
        public void onStopTrackingTouch(SeekBar seekBar) {
          topSeeking = false;
          NativeBridge.nativeFloatingSeekTracking(false);
          resetTopSliderDimTimer();
          updateAllDisplays();
        }
      });
      attachDragListener(anchorView, this::togglePanel);
    } else if (isPillMode) {
      pillPct = anchorView.findViewById(R.id.pill_pct);
      pillBtnUp = anchorView.findViewById(R.id.pill_btn_up);
      pillBtnDown = anchorView.findViewById(R.id.pill_btn_down);
      pillBtnExpand = anchorView.findViewById(R.id.pill_btn_expand);

      attachRepeatButton(pillBtnUp, 1, true);
      attachRepeatButton(pillBtnDown, -1, true);
      attachDragListener(pillBtnExpand, this::togglePanel);
      attachDragListener(pillPct, this::togglePanel);
      attachDragListener(anchorView, null);
    } else {
      bubbleIcon = anchorView.findViewById(R.id.bubble_icon);
      attachDragListener(anchorView, this::togglePanel);
    }

    applyGlassToAnchor();
    applyOpacity();
    applyGestureExclusion();
    updateAllDisplays();
    addViewSafe(anchorView, anchorParams);
    resetTopSliderDimTimer();
  }

  private void applyGlassToAnchor() {
    if (anchorView == null || activeTheme == null) {
      return;
    }
    boolean sameStyle = activeTheme.id.equals(lastAnchorThemeId)
        && lastAnchorFrost == frostPercent
        && anchorGlass != null;
    if (sameStyle) {
      return;
    }
    lastAnchorThemeId = activeTheme.id;
    lastAnchorFrost = frostPercent;
    if (topSliderMode) {
      if (anchorGlass == null) {
        anchorGlass = new GlassSurfaceDrawable(
            activeTheme, frostPercent, GlassSurfaceDrawable.SHAPE_RECT,
            GlassSurfaceDrawable.STYLE_OVERLAY, 26f, density);
      } else {
        anchorGlass.updateTheme(activeTheme, frostPercent);
      }
      anchorView.setBackground(anchorGlass);
      if (topSliderIcon != null)
        topSliderIcon.setImageTintList(ColorStateList.valueOf(activeTheme.accent));
      if (topSliderTitle != null)
        topSliderTitle.setTextColor(activeTheme.textSecondary);
      if (topSliderPercent != null)
        topSliderPercent.setTextColor(activeTheme.accent);
      if (topSliderSeekBar != null)
        styleSeekBar(topSliderSeekBar, activeTheme.accent, activeTheme.trackBg);
    } else if (isPillMode) {
      if (anchorGlass == null) {
        anchorGlass = new GlassSurfaceDrawable(
            activeTheme, frostPercent, GlassSurfaceDrawable.SHAPE_RECT,
            GlassSurfaceDrawable.STYLE_OVERLAY, 26f, density);
      } else {
        anchorGlass.updateTheme(activeTheme, frostPercent);
      }
      anchorView.setBackground(anchorGlass);
      if (pillPct != null)
        pillPct.setTextColor(activeTheme.textPrimary);
      if (pillBtnUp != null)
        styleCircleBtn(pillBtnUp, activeTheme.accent);
      if (pillBtnDown != null)
        styleCircleBtn(pillBtnDown, activeTheme.textPrimary);
      if (pillBtnExpand != null)
        pillBtnExpand.setImageTintList(ColorStateList.valueOf(activeTheme.textSecondary));
    } else {
      if (anchorGlass == null) {
        anchorGlass = new GlassSurfaceDrawable(
            activeTheme, frostPercent, GlassSurfaceDrawable.SHAPE_OVAL,
            GlassSurfaceDrawable.STYLE_BUBBLE, 27f, density);
      } else {
        anchorGlass.updateTheme(activeTheme, frostPercent);
      }
      anchorView.setBackground(anchorGlass);
      if (bubbleIcon != null) {
        boolean muted = NativeBridge.nativeFloatingCurrentMuted();
        int tint = muted ? activeTheme.accentRed : activeTheme.accent;
        if (lastBubbleIconTint != tint) {
          lastBubbleIconTint = tint;
          bubbleIcon.setImageTintList(ColorStateList.valueOf(tint));
        }
      }
      refreshBubbleMeter();
    }
  }

  private void applyGlassToPanel() {
    if (panelView == null || activeTheme == null) {
      return;
    }
    boolean sameStyle = !panelStyleDirty
        && activeTheme.id.equals(lastPanelThemeId)
        && lastPanelFrost == frostPercent
        && panelGlass != null;
    if (sameStyle) {
      return;
    }
    lastPanelThemeId = activeTheme.id;
    lastPanelFrost = frostPercent;
    panelStyleDirty = false;
    if (panelGlass == null) {
      panelGlass = new GlassSurfaceDrawable(
          activeTheme, frostPercent, GlassSurfaceDrawable.SHAPE_RECT,
          GlassSurfaceDrawable.STYLE_OVERLAY, 26f, density);
    } else {
      panelGlass.updateTheme(activeTheme, frostPercent);
    }
    panelView.setBackground(panelGlass);

    if (panelIcon != null)
      panelIcon.setImageTintList(ColorStateList.valueOf(activeTheme.accent));
    if (panelTitle != null)
      panelTitle.setTextColor(activeTheme.textPrimary);
    if (panelPercent != null)
      panelPercent.setTextColor(activeTheme.accent);
    if (panelSeekBar != null)
      styleSeekBar(panelSeekBar, activeTheme.accent, activeTheme.trackBg);
    if (panelBoostSeekBar != null)
      styleSeekBar(panelBoostSeekBar, activeTheme.accentAmber, activeTheme.trackBg);
    if (panelBoostLabel != null)
      panelBoostLabel.setTextColor(activeTheme.textSecondary);
    if (panelBtnUp != null)
      styleCircleBtn(panelBtnUp, activeTheme.accent);
    if (panelBtnDown != null)
      styleCircleBtn(panelBtnDown, activeTheme.textPrimary);
    if (panelBtnMute != null)
      styleChip(panelBtnMute, false);
    if (panelBtnSettings != null)
      styleActionIconBtn(panelBtnSettings);
    if (panelBtnClose != null)
      styleActionIconBtn(panelBtnClose);
    refreshPanelStreamChips(lastSelectedStream);
    if (panelBoostVal != null) {
      panelBoostVal.setTextColor(boostColor(lastBoostColorCode));
    }
  }

  private void refreshPanelStreamChips(int stream) {
    lastSelectedStream = stream;
    if (chipMedia != null)
      styleChip(chipMedia, stream == AudioManager.STREAM_MUSIC);
    if (chipRing != null)
      styleChip(chipRing, stream == AudioManager.STREAM_RING);
    if (chipAlarm != null)
      styleChip(chipAlarm, stream == AudioManager.STREAM_ALARM);
  }

  private void refreshBubbleMeter() {
    if (anchorGlass == null || topSliderMode || isPillMode || activeTheme == null) {
      return;
    }
    boolean muted = NativeBridge.nativeFloatingCurrentMuted();
    int pct = NativeBridge.nativeFloatingCurrentPct();
    int ringColor = muted ? activeTheme.accentRed : activeTheme.accent;
    anchorGlass.setProgressRing(bubbleRingEnabled, muted ? 1f : pct / 100f, ringColor);

    if (bubbleIcon != null && lastBubbleIconTint != ringColor) {
      lastBubbleIconTint = ringColor;
      bubbleIcon.setImageTintList(ColorStateList.valueOf(ringColor));
    }

    int boost = cachedBoostPercent;
    if (boost > 100) {
      float frac = Math.min(1f, (boost - 100) / 200f);
      int glowColor = boost > 250 ? activeTheme.accentRed : activeTheme.accentAmber;
      anchorGlass.setBoostGlow(frac, glowColor);
    } else {
      anchorGlass.setBoostGlow(0f, activeTheme.accent);
    }
  }

  private void styleChip(TextView chip, boolean active) {
    int style = active ? GlassSurfaceDrawable.STYLE_ACTIVE : GlassSurfaceDrawable.STYLE_IDLE;
    GlassSurfaceDrawable bg = viewGlassMap.get(chip);
    if (bg == null) {
      bg = new GlassSurfaceDrawable(
          activeTheme, frostPercent, GlassSurfaceDrawable.SHAPE_RECT, style, 13f, density);
      RippleDrawable ripple =
          (RippleDrawable) GlassSurfaceDrawable.wrapRipple(bg, activeTheme.rippleColor);
      viewGlassMap.put(chip, bg);
      viewRippleMap.put(chip, ripple);
      chip.setBackground(ripple);
    } else {
      bg.setStyle(style);
      bg.updateTheme(activeTheme, frostPercent);
      RippleDrawable ripple = viewRippleMap.get(chip);
      if (ripple != null) {
        ripple.setColor(ColorStateList.valueOf(activeTheme.rippleColor));
      }
    }
    chip.setTextColor(active ? activeTheme.onAccentText : activeTheme.textPrimary);
  }

  private void styleCircleBtn(ImageButton btn, int iconTint) {
    GlassSurfaceDrawable bg = viewGlassMap.get(btn);
    if (bg == null) {
      bg = new GlassSurfaceDrawable(
          activeTheme, frostPercent, GlassSurfaceDrawable.SHAPE_OVAL, GlassSurfaceDrawable.STYLE_IDLE,
          20f, density);
      RippleDrawable ripple =
          (RippleDrawable) GlassSurfaceDrawable.wrapRipple(bg, activeTheme.rippleColor);
      viewGlassMap.put(btn, bg);
      viewRippleMap.put(btn, ripple);
      btn.setBackground(ripple);
    } else {
      bg.updateTheme(activeTheme, frostPercent);
      RippleDrawable ripple = viewRippleMap.get(btn);
      if (ripple != null) {
        ripple.setColor(ColorStateList.valueOf(activeTheme.rippleColor));
      }
    }
    btn.setImageTintList(ColorStateList.valueOf(iconTint));
  }

  private void styleActionIconBtn(ImageButton btn) {
    GlassSurfaceDrawable bg = viewGlassMap.get(btn);
    if (bg == null) {
      bg = new GlassSurfaceDrawable(
          activeTheme, frostPercent, GlassSurfaceDrawable.SHAPE_RECT, GlassSurfaceDrawable.STYLE_IDLE,
          13f, density);
      RippleDrawable ripple =
          (RippleDrawable) GlassSurfaceDrawable.wrapRipple(bg, activeTheme.rippleColor);
      viewGlassMap.put(btn, bg);
      viewRippleMap.put(btn, ripple);
      btn.setBackground(ripple);
    } else {
      bg.updateTheme(activeTheme, frostPercent);
      RippleDrawable ripple = viewRippleMap.get(btn);
      if (ripple != null) {
        ripple.setColor(ColorStateList.valueOf(activeTheme.rippleColor));
      }
    }
    btn.setImageTintList(ColorStateList.valueOf(activeTheme.textSecondary));
  }

  private void styleSeekBar(SeekBar bar, int activeColor, int trackColor) {
    ColorStateList active = ColorStateList.valueOf(activeColor);
    bar.setProgressTintList(active);
    bar.setThumbTintList(active);
    bar.setProgressBackgroundTintList(ColorStateList.valueOf(trackColor));
  }

  private int boostColor(int code) {
    return code == 3 ? activeTheme.textSecondary
        : code == 2 ? activeTheme.accentRed
        : code == 1 ? activeTheme.accentAmber
                    : activeTheme.accent;
  }

  private void performHaptic(View v) {
    if (hapticsEnabled && v != null) {
      v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }
  }

  private void animatePress(View v, boolean pressed) {
    if (v == null) {
      return;
    }
    float target = pressed ? 0.92f : 1f;
    v.animate().scaleX(target).scaleY(target).setDuration(pressed ? 60 : 120)
        .setInterpolator(pressInterpolator).start();
  }

  private void applyPanelWindowBlur() {
    if (panelView == null || panelParams == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
      return;
    }
    boolean wantBlur = panelOpenVisible && panelBlurEnabled && systemBlurAvailable;
    int radius = wantBlur
        ? Math.max(10, Math.round((14 + frostPercent * 0.20f) * density * 0.5f))
        : 0;
    if (panelBlurApplied == wantBlur && panelBlurAppliedRadius == radius) {
      return;
    }
    panelBlurApplied = wantBlur;
    panelBlurAppliedRadius = radius;
    if (wantBlur) {
      panelParams.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
      panelParams.setBlurBehindRadius(radius);
    } else {
      panelParams.flags &= ~WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
      panelParams.setBlurBehindRadius(0);
    }
    updateViewSafe(panelView, panelParams);
  }

  private void applyGestureExclusion() {
    if (anchorView == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
      return;
    anchorView.addOnLayoutChangeListener(
        (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
          int w = right - left;
          int h = bottom - top;
          if (w > 0 && h > 0) {
            v.setSystemGestureExclusionRects(Collections.singletonList(new Rect(0, 0, w, h)));
          }
        });
  }

  private void applyOpacity() {
    float alpha = NativeBridge.nativeFloatingAlpha();
    if (topSliderMode && topSliderDimmed && isLandscape()) {
      alpha *= 0.22f;
    }
    if (anchorView != null && anchorView.getAlpha() != alpha) {
      anchorView.setAlpha(alpha);
    }
  }

  private boolean isLandscape() {
    return screenWidth > screenHeight;
  }

  private void resetTopSliderDimTimer() {
    if (handler == null) {
      topSliderDimmed = false;
      return;
    }
    handler.removeCallbacks(topSliderDimRunnable);
    topSliderDimmed = false;
    applyOpacity();
    if (topSliderMode && isLandscape() && anchorView != null) {
      topSliderDimDelaySeconds = OverlayPreferences.getTopSliderDimDelaySeconds(this);
      handler.postDelayed(topSliderDimRunnable, topSliderDimDelaySeconds * 1_000L);
    }
  }

  private void refreshScreenMetrics() {
    DisplayMetrics dm = new DisplayMetrics();
    if (windowManager != null) {
      windowManager.getDefaultDisplay().getMetrics(dm);
    } else {
      dm = getResources().getDisplayMetrics();
    }
    screenWidth = dm.widthPixels;
    screenHeight = dm.heightPixels;
    density = dm.density > 0f ? dm.density : 1f;
    topSliderWidth = calculateTopSliderWidth();
  }

  private int calculateTopSliderWidth() {
    int margin = Math.round(24 * density);
    int maxWidth = Math.round(520 * density);
    return Math.max(1, Math.min(Math.max(1, screenWidth - margin), maxWidth));
  }

  private void cancelSnapAnimator() {
    if (snapAnimator != null) {
      snapAnimator.cancel();
      snapAnimator = null;
    }
  }

  @SuppressLint("ClickableViewAccessibility")
  private void attachDragListener(View target, Runnable onClick) {
    target.setOnTouchListener(new View.OnTouchListener() {
      @Override
      public boolean onTouch(View v, MotionEvent event) {
        if (anchorView == null || anchorParams == null)
          return false;
        if (topSliderMode && event.getActionMasked() != MotionEvent.ACTION_CANCEL) {
          resetTopSliderDimTimer();
        }
        switch (event.getActionMasked()) {
          case MotionEvent.ACTION_DOWN: {
            long eventTime = event.getEventTime();
            float tapDx = event.getRawX() - pendingAnchorTapX;
            float tapDy = event.getRawY() - pendingAnchorTapY;
            boolean isDoubleTap = pendingAnchorTap != null
                && eventTime - pendingAnchorTapTime <= ViewConfiguration.getDoubleTapTimeout()
                && tapDx * tapDx + tapDy * tapDy <= touchSlop * touchSlop * 16f;
            if (isDoubleTap) {
              handler.removeCallbacks(pendingAnchorTap);
              pendingAnchorTap = null;
              secondTapCandidate = true;
            } else {
              if (pendingAnchorTap != null) {
                handler.removeCallbacks(pendingAnchorTap);
                Runnable priorTap = pendingAnchorTap;
                pendingAnchorTap = null;
                priorTap.run();
              }
              secondTapCandidate = false;
            }
            cancelSnapAnimator();
            suppressAnchorTap =
                (SystemClock.uptimeMillis() - lastOutsideCloseTime) < 180L;
            if (!topSliderMode && !isPillMode) {
              animatePress(anchorView, true);
            }
            NativeBridge.nativeFloatingTouchDown(
                event.getRawX(), event.getRawY(), anchorParams.x, anchorParams.y);
            return true;
          }

          case MotionEvent.ACTION_MOVE: {
            int w = anchorView.getWidth() > 0 ? anchorView.getWidth()
                                              : NativeBridge.nativeFloatingFallbackAnchorSize();
            int h = anchorView.getHeight() > 0 ? anchorView.getHeight()
                                               : NativeBridge.nativeFloatingFallbackAnchorSize();
            int[] move = NativeBridge.nativeFloatingTouchMove(
                event.getRawX(), event.getRawY(), w, h, touchSlop);
            if (move[NativeBridge.TOUCH_DRAG_STARTED] != 0
                && NativeBridge.nativeFloatingIsPanelOpen())
              hidePanel();
            if (move[NativeBridge.TOUCH_MOVED] != 0) {
              int nextX = move[NativeBridge.TOUCH_X];
              int nextY = move[NativeBridge.TOUCH_Y];
              if (nextX != anchorParams.x || nextY != anchorParams.y) {
                anchorParams.x = nextX;
                anchorParams.y = nextY;
                updateViewSafe(anchorView, anchorParams);
                if (anchorGlass != null && screenWidth > 0 && screenHeight > 0) {
                  float nx = ((event.getRawX() / screenWidth) - 0.5f) * 1.4f;
                  float ny = ((event.getRawY() / screenHeight) - 0.5f) * 1.4f;
                  anchorGlass.setSpecularShift(nx, ny);
                }
              }
            }
            return true;
          }

          case MotionEvent.ACTION_UP:
          case MotionEvent.ACTION_CANCEL: {
            if (!topSliderMode && !isPillMode) {
              animatePress(anchorView, false);
            }
            if (anchorGlass != null) {
              anchorGlass.setSpecularShift(0f, 0f);
            }
            int width = anchorView.getWidth() > 0 ? anchorView.getWidth()
                                                  : NativeBridge.nativeFloatingFallbackAnchorSize();
            int height = anchorView.getHeight() > 0
                ? anchorView.getHeight()
                : NativeBridge.nativeFloatingFallbackAnchorSize();
            int[] end = NativeBridge.nativeFloatingTouchEnd(event.getRawX(), width, height,
                event.getActionMasked() == MotionEvent.ACTION_UP, true);
            boolean finishedDoubleTap = secondTapCandidate;
            secondTapCandidate = false;
            if (end[NativeBridge.END_CLICK] != 0) {
              if (suppressAnchorTap) {
                suppressAnchorTap = false;
              } else {
                performHaptic(anchorView);
                if (finishedDoubleTap) {
                  hideAnchor();
                } else if (NativeBridge.nativeFloatingIsPanelOpen()) {
                  // Close immediately without waiting for double-tap timeout
                  if (onClick != null) {
                    onClick.run();
                  }
                } else {
                  scheduleAnchorTap(onClick, event.getEventTime(), event.getRawX(), event.getRawY());
                }
              }
            } else if (end[NativeBridge.END_ANIMATE] != 0) {
              suppressAnchorTap = false;
              performHaptic(anchorView);
            } else {
              suppressAnchorTap = false;
            }
            if (end.length > NativeBridge.END_TOP_SLIDER
                && (end[NativeBridge.END_TOP_SLIDER] != 0) != topSliderMode) {
              setupAnchorView();
              return true;
            }
            applyOpacity();
            if (end[NativeBridge.END_ANIMATE] != 0)
              animateAnchorX(end[NativeBridge.END_FROM], end[NativeBridge.END_TO]);
            return true;
          }
        }
        return false;
      }
    });
  }

  private void scheduleAnchorTap(Runnable onClick, long eventTime, float rawX, float rawY) {
    pendingAnchorTapTime = eventTime;
    pendingAnchorTapX = rawX;
    pendingAnchorTapY = rawY;
    Runnable tap = new Runnable() {
      @Override
      public void run() {
        if (pendingAnchorTap == this)
          pendingAnchorTap = null;
        if (onClick != null)
          onClick.run();
      }
    };
    pendingAnchorTap = tap;
    long delay = Math.min(180L, ViewConfiguration.getDoubleTapTimeout());
    handler.postDelayed(tap, delay);
  }

  private void hideAnchor() {
    if (NativeBridge.nativeFloatingIsPanelOpen())
      hidePanel();
    int[] result = NativeBridge.nativeFloatingHide();
    applyOpacity();
    if (result[0] != 0)
      animateAnchorX(result[1], result[2]);
  }

  @SuppressLint("ClickableViewAccessibility")
  private void attachRepeatButton(View button, int delta, boolean isAnchorButton) {
    button.setOnTouchListener(new View.OnTouchListener() {
      private boolean pressed = false;
      private final Runnable repeatRunnable = new Runnable() {
        @Override
        public void run() {
          if (!pressed)
            return;
          stepActiveStream(delta);
          handler.postDelayed(this, holdRepeatIntervalMs);
        }
      };

      @Override
      public boolean onTouch(View v, MotionEvent event) {
        if (isAnchorButton) {
          int action = event.getActionMasked();
          int[] result =
              NativeBridge.nativeFloatingAnchorButtonTouch(action == MotionEvent.ACTION_UP);
          if (result[NativeBridge.BTN_CONSUMED] != 0) {
            if (action == MotionEvent.ACTION_UP) {
              performHaptic(v);
              applyOpacity();
            }
            if (result[NativeBridge.BTN_ANIMATE] != 0)
              animateAnchorX(result[NativeBridge.BTN_FROM], result[NativeBridge.BTN_TO]);
            return true;
          }
        }
        switch (event.getActionMasked()) {
          case MotionEvent.ACTION_DOWN:
            pressed = true;
            v.setPressed(true);
            animatePress(v, true);
            performHaptic(v);
            stepActiveStream(delta);
            handler.removeCallbacks(repeatRunnable);
            handler.postDelayed(repeatRunnable, holdInitialDelayMs);
            resetAutoCollapse();
            return true;
          case MotionEvent.ACTION_UP:
          case MotionEvent.ACTION_CANCEL:
            pressed = false;
            v.setPressed(false);
            animatePress(v, false);
            handler.removeCallbacks(repeatRunnable);
            return true;
        }
        return false;
      }
    });
  }

  private void stepActiveStream(int delta) {
    NativeBridge.nativeFloatingStepActiveStream(delta);
    updateAllDisplays();
    resetAutoCollapse();
  }

  private void animateAnchorX(int fromX, int targetX) {
    if (fromX == targetX)
      return;
    snapAnimator = ValueAnimator.ofInt(fromX, targetX);
    snapAnimator.setDuration(snapAnimationMs);
    snapAnimator.setInterpolator(fluidInterpolator);
    snapAnimator.addUpdateListener(anim -> {
      if (anchorView == null || anchorParams == null)
        return;
      int nextX = (int) anim.getAnimatedValue();
      if (nextX != anchorParams.x) {
        anchorParams.x = nextX;
        updateViewSafe(anchorView, anchorParams);
      }
    });
    snapAnimator.start();
  }

  private void togglePanel() {
    int[] result = NativeBridge.nativeFloatingToggle();
    switch (result[NativeBridge.TOGGLE_ACTION]) {
      case NativeBridge.TOGGLE_REVEAL:
        applyOpacity();
        if (result[NativeBridge.TOGGLE_FROM] != result[NativeBridge.TOGGLE_TO])
          animateAnchorX(result[NativeBridge.TOGGLE_FROM], result[NativeBridge.TOGGLE_TO]);
        break;
      case NativeBridge.TOGGLE_OPEN:
        showPanel();
        break;
      case NativeBridge.TOGGLE_CLOSE:
        hidePanel();
        break;
      default:
        break;
    }
  }

  @SuppressLint("InflateParams")
  private void ensurePanelView() {
    if (panelView != null && panelParams != null) {
      return;
    }
    LayoutInflater inflater = LayoutInflater.from(this);
    panelView = inflater.inflate(R.layout.overlay_panel, null);
    panelGlass = null;
    panelStyleDirty = true;
    cachedPanelWidth = -1;
    cachedPanelHeight = -1;

    panelIcon = panelView.findViewById(R.id.panel_stream_icon);
    panelTitle = panelView.findViewById(R.id.panel_title);
    panelPercent = panelView.findViewById(R.id.panel_percent);
    chipMedia = panelView.findViewById(R.id.chip_media);
    chipRing = panelView.findViewById(R.id.chip_ring);
    chipAlarm = panelView.findViewById(R.id.chip_alarm);
    panelSeekBar = panelView.findViewById(R.id.panel_seekbar);
    panelBoostSeekBar = panelView.findViewById(R.id.panel_boost_seekbar);
    panelBoostVal = panelView.findViewById(R.id.panel_boost_val);
    panelBtnMute = panelView.findViewById(R.id.panel_btn_mute);

    if (panelBoostSeekBar != null && panelBoostSeekBar.getParent() instanceof android.view.ViewGroup) {
      android.view.ViewGroup row = (android.view.ViewGroup) panelBoostSeekBar.getParent();
      if (row.getChildCount() > 0 && row.getChildAt(0) instanceof TextView) {
        panelBoostLabel = (TextView) row.getChildAt(0);
      }
    }

    panelBtnUp = panelView.findViewById(R.id.panel_btn_up);
    panelBtnDown = panelView.findViewById(R.id.panel_btn_down);
    panelBtnSettings = panelView.findViewById(R.id.panel_btn_settings);
    panelBtnClose = panelView.findViewById(R.id.panel_btn_close);

    chipMedia.setOnClickListener(v -> {
      performHaptic(v);
      selectStream(AudioManager.STREAM_MUSIC);
    });
    chipRing.setOnClickListener(v -> {
      performHaptic(v);
      selectStream(AudioManager.STREAM_RING);
    });
    chipAlarm.setOnClickListener(v -> {
      performHaptic(v);
      selectStream(AudioManager.STREAM_ALARM);
    });

    attachRepeatButton(panelBtnUp, 1, false);
    attachRepeatButton(panelBtnDown, -1, false);

    panelSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      @Override
      public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
        if (!fromUser)
          return;
        NativeBridge.nativeFloatingPanelSeekChanged(progress);
        updateAllDisplays();
        resetAutoCollapse();
      }

      @Override
      public void onStartTrackingTouch(SeekBar seekBar) {
        NativeBridge.nativeFloatingSeekTracking(true);
        handler.removeCallbacks(autoCollapseRunnable);
      }

      @Override
      public void onStopTrackingTouch(SeekBar seekBar) {
        NativeBridge.nativeFloatingSeekTracking(false);
        resetAutoCollapse();
      }
    });

    panelBoostSeekBar.setMax(NativeBridge.nativeFloatingBoostSeekMax());
    panelBoostSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      @Override
      public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
        if (!fromUser)
          return;
        updatePanelBoostLabel(NativeBridge.nativeFloatingPanelBoostChanged(progress));
        refreshBubbleMeter();
        resetAutoCollapse();
      }

      @Override
      public void onStartTrackingTouch(SeekBar seekBar) {
        NativeBridge.nativeFloatingBoostTrackStart();
        handler.removeCallbacks(autoCollapseRunnable);
      }

      @Override
      public void onStopTrackingTouch(SeekBar seekBar) {
        NativeBridge.nativeFloatingBoostTrackStopAndSave();
        refreshBubbleMeter();
        resetAutoCollapse();
      }
    });

    panelBtnMute.setOnClickListener(v -> {
      performHaptic(v);
      NativeBridge.nativeFloatingToggleMute();
      updateAllDisplays();
      resetAutoCollapse();
    });

    panelBtnSettings.setOnClickListener(v -> {
      performHaptic(v);
      hidePanelImmediate();
      Intent openIntent = new Intent(this, MainActivity.class);
      openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
      startActivity(openIntent);
    });

    panelBtnClose.setOnClickListener(v -> {
      performHaptic(v);
      hidePanel();
    });

    panelView.setOnTouchListener((v, event) -> {
      if (event.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
        lastOutsideCloseTime = SystemClock.uptimeMillis();
        hidePanel();
        return true;
      }
      return false;
    });

    int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
    panelParams = new WindowManager.LayoutParams(NativeBridge.nativeFloatingPanelWidth(),
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        flags,
        PixelFormat.TRANSLUCENT);
    panelParams.gravity = Gravity.TOP | Gravity.LEFT;
    panelBlurApplied = false;
    panelBlurAppliedRadius = 0;
  }

  private void showPanel() {
    if (NativeBridge.nativeFloatingIsPanelOpen() || anchorView == null || anchorParams == null)
      return;

    ensurePanelView();
    if (closingPanelView != null) {
      closingPanelView.animate().cancel();
      closingPanelView = null;
    }

    panelOpenVisible = true;
    lastSelectedStream = NativeBridge.nativeFloatingCurrentStream();
    applyGlassToPanel();

    NativeBridge.nativeFloatingMarkPanelOpening();
    updateAllDisplays();
    positionPanelNextToAnchor();

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      boolean wantBlur = panelBlurEnabled && systemBlurAvailable;
      int radius = wantBlur
          ? Math.max(10, Math.round((14 + frostPercent * 0.20f) * density * 0.5f))
          : 0;
      panelBlurApplied = wantBlur;
      panelBlurAppliedRadius = radius;
      if (wantBlur) {
        panelParams.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
        panelParams.setBlurBehindRadius(radius);
      } else {
        panelParams.flags &= ~WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
        panelParams.setBlurBehindRadius(0);
      }
    }

    // Crisp hardware-accelerated entrance animation
    panelView.animate().cancel();
    panelView.setAlpha(0f);
    panelView.setScaleX(0.92f);
    panelView.setScaleY(0.92f);
    if (panelView.isAttachedToWindow()) {
      updateViewSafe(panelView, panelParams);
    } else {
      addViewSafe(panelView, panelParams);
    }
    panelView.animate()
        .alpha(1f)
        .scaleX(1f)
        .scaleY(1f)
        .setDuration(140)
        .setInterpolator(fluidInterpolator)
        .withLayer()
        .start();
    resetAutoCollapse();
  }

  private void positionPanelNextToAnchor() {
    if (panelView == null || panelParams == null || anchorView == null || anchorParams == null)
      return;
    int panelW = NativeBridge.nativeFloatingPanelWidth();
    panelParams.width = panelW;
    if (cachedPanelWidth != panelW || cachedPanelHeight <= 0) {
      panelView.measure(View.MeasureSpec.makeMeasureSpec(panelW, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.UNSPECIFIED);
      cachedPanelWidth = panelW;
      cachedPanelHeight = panelView.getMeasuredHeight();
    }
    int panelH = cachedPanelHeight > 0
        ? cachedPanelHeight
        : NativeBridge.nativeFloatingFallbackPanelHeight();
    int anchorW = anchorView.getWidth() > 0 ? anchorView.getWidth()
                                            : NativeBridge.nativeFloatingFallbackAnchorSize();
    int anchorH = anchorView.getHeight() > 0 ? anchorView.getHeight()
                                             : NativeBridge.nativeFloatingFallbackAnchorSize();

    int[] pos = NativeBridge.nativeFloatingPanelPosition(panelW, panelH, anchorW, anchorH);
    panelParams.x = pos[0];
    panelParams.y = pos[1];

    if (panelView.isAttachedToWindow()) {
      updateViewSafe(panelView, panelParams);
    }
  }

  private void updatePanelBoostLabel(int[] state) {
    if (panelBoostVal == null)
      return;
    lastBoostColorCode = state[NativeBridge.PANEL_BOOST_COLOR];
    cachedBoostPercent = state[NativeBridge.PANEL_BOOST_PERCENT];
    panelBoostVal.setText(NativeBridge.nativeFormatPanelBoostLabel(
        state[NativeBridge.PANEL_BOOST_OK] != 0, cachedBoostPercent));
    panelBoostVal.setTextColor(boostColor(lastBoostColorCode));
  }

  private void hidePanel() {
    handler.removeCallbacks(autoCollapseRunnable);
    final View closing = panelView;
    if (closing == null || !panelOpenVisible) {
      NativeBridge.nativeFloatingPanelClosed();
      return;
    }
    panelOpenVisible = false;
    NativeBridge.nativeFloatingPanelClosed();
    // Immediately turn off full-screen blur before closing animation runs.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && panelBlurApplied && panelParams != null) {
      panelBlurApplied = false;
      panelBlurAppliedRadius = 0;
      panelParams.flags &= ~WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
      panelParams.setBlurBehindRadius(0);
      updateViewSafe(closing, panelParams);
    }
    closingPanelView = closing;
    closing.animate().cancel();
    closing.animate()
        .alpha(0f)
        .scaleX(0.93f)
        .scaleY(0.93f)
        .setDuration(95)
        .setInterpolator(fluidInterpolator)
        .withLayer()
        .withEndAction(() -> {
          if (closingPanelView == closing && !panelOpenVisible) {
            removeViewSafe(closing);
            closingPanelView = null;
          }
        })
        .start();
  }

  private void hidePanelImmediate() {
    if (handler != null) {
      handler.removeCallbacks(autoCollapseRunnable);
    }
    panelOpenVisible = false;
    closingPanelView = null;
    if (panelView != null) {
      panelView.animate().cancel();
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && panelBlurApplied && panelParams != null) {
        panelBlurApplied = false;
        panelBlurAppliedRadius = 0;
        panelParams.flags &= ~WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
        panelParams.setBlurBehindRadius(0);
      }
      removeViewSafe(panelView);
    }
    NativeBridge.nativeFloatingPanelClosed();
  }

  private void discardCachedPanel() {
    if (panelView != null) {
      panelView.animate().cancel();
      removeViewSafe(panelView);
      viewGlassMap.remove(chipMedia);
      viewRippleMap.remove(chipMedia);
      viewGlassMap.remove(chipRing);
      viewRippleMap.remove(chipRing);
      viewGlassMap.remove(chipAlarm);
      viewRippleMap.remove(chipAlarm);
      viewGlassMap.remove(panelBtnUp);
      viewRippleMap.remove(panelBtnUp);
      viewGlassMap.remove(panelBtnDown);
      viewRippleMap.remove(panelBtnDown);
      viewGlassMap.remove(panelBtnMute);
      viewRippleMap.remove(panelBtnMute);
      viewGlassMap.remove(panelBtnSettings);
      viewRippleMap.remove(panelBtnSettings);
      viewGlassMap.remove(panelBtnClose);
      viewRippleMap.remove(panelBtnClose);
    }
    panelView = null;
    closingPanelView = null;
    panelOpenVisible = false;
    panelGlass = null;
    panelParams = null;
    panelIcon = null;
    panelTitle = null;
    panelPercent = null;
    chipMedia = null;
    chipRing = null;
    chipAlarm = null;
    panelSeekBar = null;
    panelBtnUp = null;
    panelBtnDown = null;
    panelBoostSeekBar = null;
    panelBoostLabel = null;
    panelBoostVal = null;
    panelBtnMute = null;
    panelBtnSettings = null;
    panelBtnClose = null;
    lastPanelIconTint = 0;
    lastPanelThemeId = null;
    lastPanelFrost = -1;
    panelStyleDirty = true;
    panelBlurApplied = false;
    panelBlurAppliedRadius = 0;
    cachedPanelWidth = -1;
    cachedPanelHeight = -1;
  }

  private void resetAutoCollapse() {
    if (!NativeBridge.nativeFloatingIsPanelOpen())
      return;
    handler.removeCallbacks(autoCollapseRunnable);
    handler.postDelayed(autoCollapseRunnable, autoCollapseMs);
  }

  private void selectStream(int stream) {
    if (NativeBridge.nativeFloatingSelectStream(stream))
      updateAllDisplays();
    resetAutoCollapse();
  }

  private void updateAllDisplays() {
    int updates = NativeBridge.nativeFloatingUpdateAllDisplays();
    if (pillPct != null && (updates & NativeBridge.UPDATE_ANCHOR_PCT) != 0)
      pillPct.setText(NativeBridge.nativeFormatPercent(NativeBridge.nativeFloatingCurrentPct()));
    if (bubbleIcon != null && (updates & NativeBridge.UPDATE_ANCHOR_MUTED) != 0)
      bubbleIcon.setImageResource(NativeBridge.nativeFloatingCurrentMuted()
              ? R.drawable.ic_volume_off
              : R.drawable.ic_volume_up);
    if ((updates & (NativeBridge.UPDATE_ANCHOR_PCT | NativeBridge.UPDATE_ANCHOR_MUTED)) != 0) {
      refreshBubbleMeter();
    }
    if (topSliderSeekBar != null) {
      boolean muted = NativeBridge.nativeFloatingCurrentMuted();
      topSliderIcon.setImageResource(muted ? R.drawable.ic_volume_off : R.drawable.ic_volume_up);
      if (activeTheme != null) {
        int tint = muted ? activeTheme.accentRed : activeTheme.accent;
        if (lastTopSliderTint != tint) {
          lastTopSliderTint = tint;
          topSliderIcon.setImageTintList(ColorStateList.valueOf(tint));
        }
      }
      topSliderTitle.setText(UiRes.streamLabelRes(
          NativeBridge.nativeStreamLabelCode(NativeBridge.nativeFloatingCurrentStream())));
      topSliderPercent.setText(
          NativeBridge.nativeFormatPercent(NativeBridge.nativeFloatingCurrentPct()));
      topSliderSeekBar.setMax(NativeBridge.nativeFloatingCurrentRange());
      if (!topSeeking)
        topSliderSeekBar.setProgress(NativeBridge.nativeFloatingCurrentProgress());
    }
    if (panelView == null || !NativeBridge.nativeFloatingIsPanelOpen())
      return;
    if ((updates & NativeBridge.UPDATE_PANEL_MUTED) != 0) {
      boolean muted = NativeBridge.nativeFloatingCurrentMuted();
      panelIcon.setImageResource(muted ? R.drawable.ic_volume_off : R.drawable.ic_volume_up);
      if (activeTheme != null) {
        int tint = muted ? activeTheme.accentRed : activeTheme.accent;
        if (lastPanelIconTint != tint) {
          lastPanelIconTint = tint;
          panelIcon.setImageTintList(ColorStateList.valueOf(tint));
        }
      }
      panelBtnMute.setText(getString(muted ? R.string.action_unmute : R.string.action_mute));
    }
    if ((updates & NativeBridge.UPDATE_PANEL_STREAM) != 0) {
      int stream = NativeBridge.nativeFloatingCurrentStream();
      panelTitle.setText(UiRes.streamLabelRes(NativeBridge.nativeStreamLabelCode(stream)));
      if (stream != lastSelectedStream) {
        refreshPanelStreamChips(stream);
      }
    }
    if ((updates & NativeBridge.UPDATE_PANEL_PCT) != 0)
      panelPercent.setText(
          NativeBridge.nativeFormatPercent(NativeBridge.nativeFloatingCurrentPct()));
    if ((updates & NativeBridge.UPDATE_PANEL_RANGE) != 0)
      panelSeekBar.setMax(NativeBridge.nativeFloatingCurrentRange());
    if ((updates & NativeBridge.UPDATE_PANEL_PROGRESS) != 0)
      panelSeekBar.setProgress(NativeBridge.nativeFloatingCurrentProgress());
    if ((updates & NativeBridge.UPDATE_PANEL_BOOST) != 0) {
      int[] boost = NativeBridge.nativeFloatingPanelBoostSnapshot();
      panelBoostSeekBar.setProgress(NativeBridge.nativeFloatingBoostSliderProgress());
      updatePanelBoostLabel(boost);
    }
  }

  private void addViewSafe(View view, WindowManager.LayoutParams params) {
    if (view == null || params == null || windowManager == null)
      return;
    try {
      windowManager.addView(view, params);
    } catch (Exception ignored) {
    }
  }

  private void updateViewSafe(View view, WindowManager.LayoutParams params) {
    if (view == null || params == null || windowManager == null)
      return;
    try {
      if (view.isAttachedToWindow()) {
        windowManager.updateViewLayout(view, params);
      }
    } catch (Exception ignored) {
    }
  }

  private void removeViewSafe(View view) {
    if (view == null || windowManager == null)
      return;
    try {
      if (view.isAttachedToWindow()) {
        windowManager.removeView(view);
      }
    } catch (Exception ignored) {
    }
  }
}
