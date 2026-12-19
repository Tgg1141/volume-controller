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
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Icon;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Collections;

public class FloatingVolumeService extends Service {

    public static final String ACTION_START = "com.tgg.volumecontroller.ACTION_START";
    public static final String ACTION_STOP = "com.tgg.volumecontroller.ACTION_STOP";
    public static final String ACTION_UPDATE_SETTINGS = "com.tgg.volumecontroller.ACTION_UPDATE_SETTINGS";
    public static final String ACTION_VOL_UP = "com.tgg.volumecontroller.ACTION_VOL_UP";
    public static final String ACTION_VOL_DOWN = "com.tgg.volumecontroller.ACTION_VOL_DOWN";
    public static final String ACTION_STATE_CHANGED = "com.tgg.volumecontroller.ACTION_STATE_CHANGED";

    private static final String CHANNEL_ID = "floating_volume_channel";
    private static final int NOTIFICATION_ID = 1001;
    private static final long AUTO_COLLAPSE_MS = 8000L;
    private static final long HOLD_INITIAL_DELAY_MS = 350L;
    private static final long HOLD_REPEAT_INTERVAL_MS = 110L;

    public static volatile boolean isRunning = false;

    private WindowManager windowManager;
    private Handler handler;
    private int touchSlop;
    private float density = 1f;
    private int screenWidth;
    private int screenHeight;

    private View anchorView; // Either bubble or quick pill
    private WindowManager.LayoutParams anchorParams;
    private View panelView;
    private WindowManager.LayoutParams panelParams;
    private ValueAnimator snapAnimator;
    private boolean isPanelOpen = false;
    private boolean isAnchorOnRight = true;
    private boolean isAnchorHidden = false;
    private boolean isPillMode = false;
    private int currentModeHash = 0;

    // Cached preferences to avoid repeated SharedPreferences lookups during touch/repeat
    private int activeStream = AudioManager.STREAM_MUSIC;
    private boolean showSystemUi = false;
    private int opacityPercent = 90;
    private int boostPercent = BoostHelper.MIN_BOOST;

    // Anchor references & last rendered state to skip redundant redraws
    private TextView pillPct;
    private ImageView bubbleIcon;
    private int lastAnchorPct = -1;
    private int lastAnchorMuted = -1; // -1 unset, 0 false, 1 true

    // Panel references & last rendered state
    private ImageView panelIcon;
    private TextView panelTitle;
    private TextView panelPercent;
    private TextView chipMedia;
    private TextView chipRing;
    private TextView chipAlarm;
    private SeekBar panelSeekBar;
    private SeekBar panelBoostSeekBar;
    private TextView panelBoostVal;
    private TextView panelBtnMute;
    private boolean isUserSeeking = false;
    private boolean isUserSeekingBoost = false;
    private int lastPanelStream = -1;
    private int lastPanelPct = -1;
    private int lastPanelMuted = -1;
    private int lastPanelRange = -1;
    private int lastPanelProgress = -1;
    private int lastPanelBoost = -1;

    private final Runnable autoCollapseRunnable = this::hidePanel;

    private final BroadcastReceiver volumeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent != null && "android.media.VOLUME_CHANGED_ACTION".equals(intent.getAction())) {
                int changedStream = intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1);
                if (changedStream != -1 && changedStream != activeStream) {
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
        if (!isRunning) return;
        Intent intent = new Intent(context, FloatingVolumeService.class);
        intent.setAction(ACTION_UPDATE_SETTINGS);
        context.startService(intent);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        isRunning = true;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        handler = new Handler(Looper.getMainLooper());
        touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        refreshScreenMetrics();
        refreshCachedPrefs();
        if (boostPercent > BoostHelper.MIN_BOOST) {
            BoostHelper.apply(this, boostPercent);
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
            Prefs.setServiceEnabled(this, false);
            stopSelf();
            return;
        }

        Prefs.setServiceEnabled(this, true);
        broadcastStateChanged();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            String action = intent.getAction();
            if (ACTION_STOP.equals(action)) {
                Prefs.setServiceEnabled(this, false);
                stopSelf();
                return START_NOT_STICKY;
            } else if (ACTION_VOL_UP.equals(action)) {
                VolumeHelper.adjust(this, activeStream, 1, showSystemUi);
                updateAllDisplays();
            } else if (ACTION_VOL_DOWN.equals(action)) {
                VolumeHelper.adjust(this, activeStream, -1, showSystemUi);
                updateAllDisplays();
            } else if (ACTION_UPDATE_SETTINGS.equals(action)) {
                if (!Settings.canDrawOverlays(this)) {
                    Prefs.setServiceEnabled(this, false);
                    stopSelf();
                    return START_NOT_STICKY;
                }
                refreshCachedPrefs();
                BoostHelper.apply(this, boostPercent);
                int modeHash = Prefs.getMode(this).hashCode();
                if (anchorView == null || modeHash != currentModeHash) {
                    hidePanel();
                    setupAnchorView();
                } else {
                    applyOpacity();
                    updateAllDisplays();
                }
            }
        }
        return START_STICKY;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        refreshScreenMetrics();
        if (anchorView != null && anchorParams != null) {
            cancelSnapAnimator();
            int viewW = anchorView.getWidth() > 0 ? anchorView.getWidth() : dp(54);
            int viewH = anchorView.getHeight() > 0 ? anchorView.getHeight() : dp(54);
            int maxY = Math.max(dp(24), screenHeight - viewH - dp(24));
            anchorParams.y = Math.max(dp(24), Math.min(maxY, anchorParams.y));
            anchorParams.x = getAnchorTargetX(viewW, isAnchorOnRight, isAnchorHidden);
            updateViewSafe(anchorView, anchorParams);
            if (isPanelOpen) {
                positionPanelNextToAnchor();
            }
        }
    }

    @Override
    public void onDestroy() {
        isRunning = false;
        cancelSnapAnimator();
        handler.removeCallbacksAndMessages(null);
        hidePanel();
        removeViewSafe(anchorView);
        anchorView = null;
        try {
            unregisterReceiver(volumeReceiver);
        } catch (Exception ignored) {
        }
        if (!MainActivity.isVisible) {
            BoostHelper.release();
        }
        broadcastStateChanged();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void broadcastStateChanged() {
        Intent stateIntent = new Intent(ACTION_STATE_CHANGED);
        stateIntent.setPackage(getPackageName());
        sendBroadcast(stateIntent);
        VolumeTileService.requestUpdate(this);
    }

    private void startForegroundCompat(Notification notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void createNotificationChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
        );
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

        Notification.Action downAction = new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_remove), getString(R.string.notif_action_down), downPi).build();
        Notification.Action upAction = new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_add), getString(R.string.notif_action_up), upPi).build();
        Notification.Action stopAction = new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_close), getString(R.string.notif_action_stop), stopPi).build();

        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_volume_up)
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
        removeViewSafe(anchorView);
        anchorView = null;
        pillPct = null;
        bubbleIcon = null;
        lastAnchorPct = -1;
        lastAnchorMuted = -1;

        String mode = Prefs.getMode(this);
        currentModeHash = mode.hashCode();
        LayoutInflater inflater = LayoutInflater.from(this);
        isPillMode = Prefs.MODE_PILL.equals(mode);

        anchorView = inflater.inflate(isPillMode ? R.layout.overlay_pill : R.layout.overlay_bubble, null);
        anchorView.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int estW = anchorView.getMeasuredWidth() > 0 ? anchorView.getMeasuredWidth() : dp(54);
        int estH = anchorView.getMeasuredHeight() > 0 ? anchorView.getMeasuredHeight() : dp(54);

        refreshScreenMetrics();
        isAnchorOnRight = Prefs.isOnRight(this);
        isAnchorHidden = Prefs.isHidden(this);
        int defaultY = Math.max(dp(80), (screenHeight - estH) / 2);
        int savedY = Prefs.getPosY(this, defaultY);
        int maxY = Math.max(dp(24), screenHeight - estH - dp(24));

        anchorParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
        );
        // Use LEFT (not START) so rawX matches x even in RTL Arabic locales.
        anchorParams.gravity = Gravity.TOP | Gravity.LEFT;
        anchorParams.x = getAnchorTargetX(estW, isAnchorOnRight, isAnchorHidden);
        anchorParams.y = Math.max(dp(24), Math.min(maxY, savedY));

        if (isPillMode) {
            pillPct = anchorView.findViewById(R.id.pill_pct);
            ImageButton btnUp = anchorView.findViewById(R.id.pill_btn_up);
            ImageButton btnDown = anchorView.findViewById(R.id.pill_btn_down);
            ImageButton btnExpand = anchorView.findViewById(R.id.pill_btn_expand);

            attachRepeatButton(btnUp, 1, true);
            attachRepeatButton(btnDown, -1, true);
            attachDragListener(btnExpand, this::togglePanel);
            attachDragListener(pillPct, this::togglePanel);
            attachDragListener(anchorView, null);
        } else {
            bubbleIcon = anchorView.findViewById(R.id.bubble_icon);
            attachDragListener(anchorView, this::togglePanel);
        }

        applyOpacity();
        applyGestureExclusion();
        updateAllDisplays();
        addViewSafe(anchorView, anchorParams);
    }

    private void applyGestureExclusion() {
        if (anchorView == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;
        anchorView.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int w = right - left;
            int h = bottom - top;
            if (w > 0 && h > 0) {
                v.setSystemGestureExclusionRects(Collections.singletonList(new Rect(0, 0, w, h)));
            }
        });
    }

    private int getPeekPx() {
        return dp(isPillMode ? 14 : 16);
    }

    private int getAnchorTargetX(int viewW, boolean onRight, boolean hidden) {
        if (hidden) {
            int peek = getPeekPx();
            return onRight ? (screenWidth - peek) : -(viewW - peek);
        }
        return onRight ? Math.max(0, screenWidth - viewW - dp(4)) : dp(4);
    }

    private void applyOpacity() {
        float baseAlpha = opacityPercent / 100f;
        float alpha = isAnchorHidden ? Math.max(0.35f, baseAlpha * 0.55f) : baseAlpha;
        if (anchorView != null && anchorView.getAlpha() != alpha) {
            anchorView.setAlpha(alpha);
        }
    }

    private void refreshCachedPrefs() {
        activeStream = Prefs.getActiveStream(this);
        showSystemUi = Prefs.isShowSystemUi(this);
        opacityPercent = Prefs.getOpacityPercent(this);
        boostPercent = Prefs.getBoostPercent(this);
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
            private int startX, startY;
            private float touchX, touchY;
            private boolean dragged;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (anchorView == null || anchorParams == null) return false;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        cancelSnapAnimator();
                        startX = anchorParams.x;
                        startY = anchorParams.y;
                        touchX = event.getRawX();
                        touchY = event.getRawY();
                        dragged = false;
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        int dx = Math.round(event.getRawX() - touchX);
                        int dy = Math.round(event.getRawY() - touchY);
                        if (!dragged && (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop)) {
                            dragged = true;
                            if (isPanelOpen) {
                                hidePanel();
                            }
                        }
                        if (dragged) {
                            int w = anchorView.getWidth() > 0 ? anchorView.getWidth() : dp(54);
                            int h = anchorView.getHeight() > 0 ? anchorView.getHeight() : dp(54);
                            int peek = getPeekPx();
                            int minX = -(w - peek);
                            int maxX = screenWidth - peek;
                            int newX = Math.max(minX, Math.min(maxX, startX + dx));
                            int newY = Math.max(dp(24), Math.min(screenHeight - h - dp(24), startY + dy));
                            if (newX != anchorParams.x || newY != anchorParams.y) {
                                anchorParams.x = newX;
                                anchorParams.y = newY;
                                updateViewSafe(anchorView, anchorParams);
                            }
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (dragged) {
                            snapAnchorToEdge(event.getRawX());
                        } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                            if (isAnchorHidden) {
                                revealAnchor();
                            } else if (onClick != null) {
                                onClick.run();
                            }
                        }
                        return true;
                }
                return false;
            }
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void attachRepeatButton(View button, int delta, boolean isAnchorButton) {
        button.setOnTouchListener(new View.OnTouchListener() {
            private boolean pressed = false;
            private final Runnable repeatRunnable = new Runnable() {
                @Override
                public void run() {
                    if (!pressed) return;
                    stepActiveStream(delta);
                    handler.postDelayed(this, HOLD_REPEAT_INTERVAL_MS);
                }
            };

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (isAnchorButton && isAnchorHidden) {
                    if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                        revealAnchor();
                    }
                    return true;
                }
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        pressed = true;
                        v.setPressed(true);
                        stepActiveStream(delta);
                        handler.removeCallbacks(repeatRunnable);
                        handler.postDelayed(repeatRunnable, HOLD_INITIAL_DELAY_MS);
                        resetAutoCollapse();
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        pressed = false;
                        v.setPressed(false);
                        handler.removeCallbacks(repeatRunnable);
                        return true;
                }
                return false;
            }
        });
    }

    private void stepActiveStream(int delta) {
        VolumeHelper.adjust(this, activeStream, delta, showSystemUi);
        updateAllDisplays();
        resetAutoCollapse();
    }

    private void revealAnchor() {
        if (anchorView == null || anchorParams == null) return;
        cancelSnapAnimator();
        int w = anchorView.getWidth() > 0 ? anchorView.getWidth() : dp(54);
        isAnchorHidden = false;
        int targetX = getAnchorTargetX(w, isAnchorOnRight, false);
        Prefs.savePosition(this, anchorParams.y, isAnchorOnRight, false);
        applyOpacity();
        animateAnchorX(anchorParams.x, targetX);
    }

    private void snapAnchorToEdge(float releaseRawX) {
        if (anchorView == null || anchorParams == null) return;
        cancelSnapAnimator();
        int w = anchorView.getWidth() > 0 ? anchorView.getWidth() : dp(54);
        int fromX = anchorParams.x;
        int hideThreshold = dp(8);
        int edgeTouchZone = dp(20);

        boolean hideLeft = (fromX <= -hideThreshold) || (releaseRawX <= edgeTouchZone);
        boolean hideRight = (fromX + w >= screenWidth + hideThreshold) || (releaseRawX >= screenWidth - edgeTouchZone);

        if (hideLeft) {
            isAnchorOnRight = false;
            isAnchorHidden = true;
        } else if (hideRight) {
            isAnchorOnRight = true;
            isAnchorHidden = true;
        } else {
            isAnchorOnRight = (fromX + w / 2) >= (screenWidth / 2);
            isAnchorHidden = false;
        }

        int targetX = getAnchorTargetX(w, isAnchorOnRight, isAnchorHidden);
        Prefs.savePosition(this, anchorParams.y, isAnchorOnRight, isAnchorHidden);
        applyOpacity();
        animateAnchorX(fromX, targetX);
    }

    private void animateAnchorX(int fromX, int targetX) {
        if (fromX == targetX) return;
        snapAnimator = ValueAnimator.ofInt(fromX, targetX);
        snapAnimator.setDuration(160);
        snapAnimator.setInterpolator(new DecelerateInterpolator());
        snapAnimator.addUpdateListener(anim -> {
            if (anchorView == null || anchorParams == null) return;
            int nextX = (int) anim.getAnimatedValue();
            if (nextX != anchorParams.x) {
                anchorParams.x = nextX;
                updateViewSafe(anchorView, anchorParams);
            }
        });
        snapAnimator.start();
    }

    private void togglePanel() {
        if (isAnchorHidden) {
            revealAnchor();
            return;
        }
        if (isPanelOpen) {
            hidePanel();
        } else {
            showPanel();
        }
    }

    @SuppressLint("InflateParams")
    private void showPanel() {
        if (isPanelOpen || anchorView == null || anchorParams == null) return;

        LayoutInflater inflater = LayoutInflater.from(this);
        panelView = inflater.inflate(R.layout.overlay_panel, null);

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

        ImageButton btnUp = panelView.findViewById(R.id.panel_btn_up);
        ImageButton btnDown = panelView.findViewById(R.id.panel_btn_down);
        ImageButton btnSettings = panelView.findViewById(R.id.panel_btn_settings);
        ImageButton btnClose = panelView.findViewById(R.id.panel_btn_close);

        chipMedia.setOnClickListener(v -> selectStream(AudioManager.STREAM_MUSIC));
        chipRing.setOnClickListener(v -> selectStream(AudioManager.STREAM_RING));
        chipAlarm.setOnClickListener(v -> selectStream(AudioManager.STREAM_ALARM));

        attachRepeatButton(btnUp, 1, false);
        attachRepeatButton(btnDown, -1, false);

        panelSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                int min = VolumeHelper.getMin(FloatingVolumeService.this, activeStream);
                VolumeHelper.setVolume(FloatingVolumeService.this, activeStream, min + progress, false);
                updateAllDisplays();
                resetAutoCollapse();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                isUserSeeking = true;
                handler.removeCallbacks(autoCollapseRunnable);
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                isUserSeeking = false;
                resetAutoCollapse();
            }
        });

        panelBoostSeekBar.setMax(BoostHelper.MAX_BOOST - BoostHelper.MIN_BOOST);
        panelBoostSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                boostPercent = BoostHelper.MIN_BOOST + progress;
                boolean ok = BoostHelper.apply(FloatingVolumeService.this, boostPercent);
                updatePanelBoostLabel(ok);
                resetAutoCollapse();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                isUserSeekingBoost = true;
                handler.removeCallbacks(autoCollapseRunnable);
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                isUserSeekingBoost = false;
                Prefs.setBoostPercent(FloatingVolumeService.this, boostPercent);
                resetAutoCollapse();
            }
        });

        panelBtnMute.setOnClickListener(v -> {
            VolumeHelper.toggleMute(this, activeStream, showSystemUi);
            updateAllDisplays();
            resetAutoCollapse();
        });

        btnSettings.setOnClickListener(v -> {
            hidePanel();
            Intent openIntent = new Intent(this, MainActivity.class);
            openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(openIntent);
        });

        btnClose.setOnClickListener(v -> hidePanel());

        panelParams = new WindowManager.LayoutParams(
                dp(250),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        panelParams.gravity = Gravity.TOP | Gravity.LEFT;

        isPanelOpen = true;
        resetPanelRenderCache();
        updateAllDisplays();
        positionPanelNextToAnchor();
        addViewSafe(panelView, panelParams);
        resetAutoCollapse();
    }

    private void positionPanelNextToAnchor() {
        if (panelView == null || panelParams == null || anchorView == null || anchorParams == null) return;
        int panelW = dp(250);
        panelView.measure(
                View.MeasureSpec.makeMeasureSpec(panelW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.UNSPECIFIED
        );
        int panelH = panelView.getMeasuredHeight() > 0 ? panelView.getMeasuredHeight() : dp(210);
        int anchorW = anchorView.getWidth() > 0 ? anchorView.getWidth() : dp(54);
        int anchorH = anchorView.getHeight() > 0 ? anchorView.getHeight() : dp(54);

        if (isAnchorOnRight) {
            panelParams.x = Math.max(dp(8), anchorParams.x - panelW - dp(8));
        } else {
            panelParams.x = Math.min(screenWidth - panelW - dp(8), anchorParams.x + anchorW + dp(8));
        }

        int centeredY = anchorParams.y + (anchorH / 2) - (panelH / 2);
        panelParams.y = Math.max(dp(32), Math.min(screenHeight - panelH - dp(32), centeredY));

        if (panelView.isAttachedToWindow()) {
            updateViewSafe(panelView, panelParams);
        }
    }

    private void resetPanelRenderCache() {
        lastPanelStream = -1;
        lastPanelPct = -1;
        lastPanelMuted = -1;
        lastPanelRange = -1;
        lastPanelProgress = -1;
        lastPanelBoost = -1;
    }

    private void updatePanelBoostLabel(boolean ok) {
        if (panelBoostVal == null) return;
        panelBoostVal.setText(ok ? (boostPercent + "%") : "N/A");
        int colorRes = !ok ? R.color.text_secondary
                : boostPercent > 250 ? R.color.accent_red
                : boostPercent > BoostHelper.MIN_BOOST ? R.color.accent_amber
                : R.color.accent;
        panelBoostVal.setTextColor(getColor(colorRes));
        lastPanelBoost = boostPercent;
    }

    private void hidePanel() {
        handler.removeCallbacks(autoCollapseRunnable);
        if (panelView != null) {
            removeViewSafe(panelView);
            panelView = null;
        }
        panelParams = null;
        panelIcon = null;
        panelTitle = null;
        panelPercent = null;
        chipMedia = null;
        chipRing = null;
        chipAlarm = null;
        panelSeekBar = null;
        panelBoostSeekBar = null;
        panelBoostVal = null;
        panelBtnMute = null;
        isUserSeekingBoost = false;
        resetPanelRenderCache();
        isPanelOpen = false;
    }

    private void resetAutoCollapse() {
        if (!isPanelOpen) return;
        handler.removeCallbacks(autoCollapseRunnable);
        handler.postDelayed(autoCollapseRunnable, AUTO_COLLAPSE_MS);
    }

    private void selectStream(int stream) {
        if (stream == activeStream) {
            resetAutoCollapse();
            return;
        }
        activeStream = stream;
        Prefs.setActiveStream(this, stream);
        updateAllDisplays();
        resetAutoCollapse();
    }

    private void updateAllDisplays() {
        VolumeHelper.StreamState state = VolumeHelper.getState(this, activeStream);
        int mutedFlag = state.muted ? 1 : 0;

        if (pillPct != null && state.percent != lastAnchorPct) {
            pillPct.setText(state.percent + "%");
            lastAnchorPct = state.percent;
        }
        if (bubbleIcon != null && mutedFlag != lastAnchorMuted) {
            bubbleIcon.setImageResource(state.muted ? R.drawable.ic_volume_off : R.drawable.ic_volume_up);
            lastAnchorMuted = mutedFlag;
        }

        if (isPanelOpen && panelView != null) {
            if (mutedFlag != lastPanelMuted) {
                panelIcon.setImageResource(state.muted ? R.drawable.ic_volume_off : R.drawable.ic_volume_up);
                panelBtnMute.setText(getString(state.muted ? R.string.action_unmute : R.string.action_mute));
                lastPanelMuted = mutedFlag;
            }
            if (state.stream != lastPanelStream) {
                panelTitle.setText(VolumeHelper.getStreamLabel(this, state.stream));
                chipMedia.setBackgroundResource(state.stream == AudioManager.STREAM_MUSIC
                        ? R.drawable.bg_chip_active : R.drawable.bg_chip_idle);
                chipRing.setBackgroundResource(state.stream == AudioManager.STREAM_RING
                        ? R.drawable.bg_chip_active : R.drawable.bg_chip_idle);
                chipAlarm.setBackgroundResource(state.stream == AudioManager.STREAM_ALARM
                        ? R.drawable.bg_chip_active : R.drawable.bg_chip_idle);
                lastPanelStream = state.stream;
            }
            if (state.percent != lastPanelPct) {
                panelPercent.setText(state.percent + "%");
                lastPanelPct = state.percent;
            }
            if (!isUserSeeking) {
                int range = Math.max(1, state.max - state.min);
                int progress = Math.max(0, state.current - state.min);
                if (range != lastPanelRange) {
                    panelSeekBar.setMax(range);
                    lastPanelRange = range;
                }
                if (progress != lastPanelProgress) {
                    panelSeekBar.setProgress(progress);
                    lastPanelProgress = progress;
                }
            }
            if (!isUserSeekingBoost && boostPercent != lastPanelBoost) {
                panelBoostSeekBar.setProgress(boostPercent - BoostHelper.MIN_BOOST);
                updatePanelBoostLabel(BoostHelper.isSupported());
            }
        }
    }

    private void addViewSafe(View view, WindowManager.LayoutParams params) {
        if (view == null || params == null || windowManager == null) return;
        try {
            windowManager.addView(view, params);
        } catch (Exception ignored) {
        }
    }

    private void updateViewSafe(View view, WindowManager.LayoutParams params) {
        if (view == null || params == null || windowManager == null) return;
        try {
            if (view.isAttachedToWindow()) {
                windowManager.updateViewLayout(view, params);
            }
        } catch (Exception ignored) {
        }
    }

    private void removeViewSafe(View view) {
        if (view == null || windowManager == null) return;
        try {
            if (view.isAttachedToWindow()) {
                windowManager.removeView(view);
            }
        } catch (Exception ignored) {
        }
    }

    private int dp(int dp) {
        return Math.round(dp * density);
    }
}
