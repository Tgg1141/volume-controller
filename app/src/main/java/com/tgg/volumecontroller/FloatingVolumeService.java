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

    private View anchorView; // Either bubble or quick pill
    private WindowManager.LayoutParams anchorParams;
    private View panelView;
    private WindowManager.LayoutParams panelParams;
    private boolean isPanelOpen = false;
    private boolean isAnchorOnRight = true;
    private int currentModeHash = 0;

    // Anchor references (pill mode)
    private TextView pillPct;
    // Anchor references (bubble mode)
    private ImageView bubbleIcon;

    // Panel references
    private ImageView panelIcon;
    private TextView panelTitle;
    private TextView panelPercent;
    private TextView chipMedia;
    private TextView chipRing;
    private TextView chipAlarm;
    private SeekBar panelSeekBar;
    private TextView panelBtnMute;
    private boolean isUserSeeking = false;

    private final Runnable autoCollapseRunnable = this::hidePanel;

    private final BroadcastReceiver volumeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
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
                int stream = Prefs.getActiveStream(this);
                VolumeHelper.adjust(this, stream, 1, Prefs.isShowSystemUi(this));
                updateAllDisplays();
            } else if (ACTION_VOL_DOWN.equals(action)) {
                int stream = Prefs.getActiveStream(this);
                VolumeHelper.adjust(this, stream, -1, Prefs.isShowSystemUi(this));
                updateAllDisplays();
            } else if (ACTION_UPDATE_SETTINGS.equals(action)) {
                if (!Settings.canDrawOverlays(this)) {
                    Prefs.setServiceEnabled(this, false);
                    stopSelf();
                    return START_NOT_STICKY;
                }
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
        if (anchorView != null && anchorParams != null) {
            DisplayMetrics dm = getScreenMetrics();
            anchorView.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            int viewW = anchorView.getMeasuredWidth();
            int viewH = anchorView.getMeasuredHeight();
            int maxY = Math.max(dp(24), dm.heightPixels - viewH - dp(24));
            anchorParams.y = Math.max(dp(24), Math.min(maxY, anchorParams.y));
            anchorParams.x = isAnchorOnRight ? Math.max(0, dm.widthPixels - viewW - dp(4)) : dp(4);
            updateViewSafe(anchorView, anchorParams);
            if (isPanelOpen) {
                positionPanelNextToAnchor();
            }
        }
    }

    @Override
    public void onDestroy() {
        isRunning = false;
        handler.removeCallbacksAndMessages(null);
        hidePanel();
        removeViewSafe(anchorView);
        anchorView = null;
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
                Icon.createWithResource(this, R.drawable.ic_remove), "خفض -", downPi).build();
        Notification.Action upAction = new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_add), "رفع +", upPi).build();
        Notification.Action stopAction = new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_close), "إيقاف", stopPi).build();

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
        removeViewSafe(anchorView);
        anchorView = null;
        pillPct = null;
        bubbleIcon = null;

        String mode = Prefs.getMode(this);
        currentModeHash = mode.hashCode();
        LayoutInflater inflater = LayoutInflater.from(this);
        boolean isPill = Prefs.MODE_PILL.equals(mode);

        anchorView = inflater.inflate(isPill ? R.layout.overlay_pill : R.layout.overlay_bubble, null);
        anchorView.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int estW = anchorView.getMeasuredWidth() > 0 ? anchorView.getMeasuredWidth() : dp(54);
        int estH = anchorView.getMeasuredHeight() > 0 ? anchorView.getMeasuredHeight() : dp(54);

        DisplayMetrics dm = getScreenMetrics();
        isAnchorOnRight = Prefs.isOnRight(this);
        int defaultY = Math.max(dp(80), (dm.heightPixels - estH) / 2);
        int savedY = Prefs.getPosY(this, defaultY);
        int maxY = Math.max(dp(24), dm.heightPixels - estH - dp(24));

        anchorParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        // Use LEFT (not START) so rawX matches x even in RTL Arabic locales.
        anchorParams.gravity = Gravity.TOP | Gravity.LEFT;
        anchorParams.x = isAnchorOnRight ? Math.max(0, dm.widthPixels - estW - dp(4)) : dp(4);
        anchorParams.y = Math.max(dp(24), Math.min(maxY, savedY));

        if (isPill) {
            pillPct = anchorView.findViewById(R.id.pill_pct);
            ImageButton btnUp = anchorView.findViewById(R.id.pill_btn_up);
            ImageButton btnDown = anchorView.findViewById(R.id.pill_btn_down);
            ImageButton btnExpand = anchorView.findViewById(R.id.pill_btn_expand);

            attachRepeatButton(btnUp, 1);
            attachRepeatButton(btnDown, -1);
            attachDragListener(btnExpand, this::togglePanel);
            attachDragListener(pillPct, this::togglePanel);
            attachDragListener(anchorView, null);
        } else {
            bubbleIcon = anchorView.findViewById(R.id.bubble_icon);
            attachDragListener(anchorView, this::togglePanel);
        }

        applyOpacity();
        updateAllDisplays();
        addViewSafe(anchorView, anchorParams);
    }

    private void applyOpacity() {
        float alpha = Prefs.getOpacityPercent(this) / 100f;
        if (anchorView != null) {
            anchorView.setAlpha(alpha);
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
                            DisplayMetrics dm = getScreenMetrics();
                            int w = anchorView.getWidth() > 0 ? anchorView.getWidth() : dp(54);
                            int h = anchorView.getHeight() > 0 ? anchorView.getHeight() : dp(54);
                            anchorParams.x = Math.max(0, Math.min(dm.widthPixels - w, startX + dx));
                            anchorParams.y = Math.max(dp(24), Math.min(dm.heightPixels - h - dp(24), startY + dy));
                            updateViewSafe(anchorView, anchorParams);
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (dragged) {
                            snapAnchorToEdge();
                        } else if (event.getActionMasked() == MotionEvent.ACTION_UP && onClick != null) {
                            onClick.run();
                        }
                        return true;
                }
                return false;
            }
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void attachRepeatButton(View button, int delta) {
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
        int stream = Prefs.getActiveStream(this);
        VolumeHelper.adjust(this, stream, delta, Prefs.isShowSystemUi(this));
        updateAllDisplays();
        resetAutoCollapse();
    }

    private void snapAnchorToEdge() {
        if (anchorView == null || anchorParams == null) return;
        DisplayMetrics dm = getScreenMetrics();
        int w = anchorView.getWidth() > 0 ? anchorView.getWidth() : dp(54);
        int fromX = anchorParams.x;
        boolean toRight = (fromX + w / 2) >= (dm.widthPixels / 2);
        isAnchorOnRight = toRight;
        int targetX = toRight ? Math.max(0, dm.widthPixels - w - dp(4)) : dp(4);
        Prefs.savePosition(this, anchorParams.y, isAnchorOnRight);

        ValueAnimator animator = ValueAnimator.ofInt(fromX, targetX);
        animator.setDuration(180);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(anim -> {
            if (anchorView == null || anchorParams == null) return;
            anchorParams.x = (int) anim.getAnimatedValue();
            updateViewSafe(anchorView, anchorParams);
        });
        animator.start();
    }

    private void togglePanel() {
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
        panelBtnMute = panelView.findViewById(R.id.panel_btn_mute);

        ImageButton btnUp = panelView.findViewById(R.id.panel_btn_up);
        ImageButton btnDown = panelView.findViewById(R.id.panel_btn_down);
        ImageButton btnSettings = panelView.findViewById(R.id.panel_btn_settings);
        ImageButton btnClose = panelView.findViewById(R.id.panel_btn_close);

        chipMedia.setOnClickListener(v -> selectStream(AudioManager.STREAM_MUSIC));
        chipRing.setOnClickListener(v -> selectStream(AudioManager.STREAM_RING));
        chipAlarm.setOnClickListener(v -> selectStream(AudioManager.STREAM_ALARM));

        attachRepeatButton(btnUp, 1);
        attachRepeatButton(btnDown, -1);

        panelSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                int stream = Prefs.getActiveStream(FloatingVolumeService.this);
                int min = VolumeHelper.getMin(FloatingVolumeService.this, stream);
                VolumeHelper.setVolume(FloatingVolumeService.this, stream, min + progress, false);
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

        panelBtnMute.setOnClickListener(v -> {
            int stream = Prefs.getActiveStream(this);
            VolumeHelper.toggleMute(this, stream, Prefs.isShowSystemUi(this));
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
        updateAllDisplays();
        positionPanelNextToAnchor();
        addViewSafe(panelView, panelParams);
        resetAutoCollapse();
    }

    private void positionPanelNextToAnchor() {
        if (panelView == null || panelParams == null || anchorView == null || anchorParams == null) return;
        DisplayMetrics dm = getScreenMetrics();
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
            panelParams.x = Math.min(dm.widthPixels - panelW - dp(8), anchorParams.x + anchorW + dp(8));
        }

        int centeredY = anchorParams.y + (anchorH / 2) - (panelH / 2);
        panelParams.y = Math.max(dp(32), Math.min(dm.heightPixels - panelH - dp(32), centeredY));

        if (panelView.isAttachedToWindow()) {
            updateViewSafe(panelView, panelParams);
        }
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
        panelBtnMute = null;
        isPanelOpen = false;
    }

    private void resetAutoCollapse() {
        if (!isPanelOpen) return;
        handler.removeCallbacks(autoCollapseRunnable);
        handler.postDelayed(autoCollapseRunnable, AUTO_COLLAPSE_MS);
    }

    private void selectStream(int stream) {
        Prefs.setActiveStream(this, stream);
        updateAllDisplays();
        resetAutoCollapse();
    }

    private void updateAllDisplays() {
        int stream = Prefs.getActiveStream(this);
        int pct = VolumeHelper.getPercent(this, stream);
        boolean muted = VolumeHelper.isMuted(this, stream);

        if (pillPct != null) {
            pillPct.setText(pct + "%");
        }
        if (bubbleIcon != null) {
            bubbleIcon.setImageResource(muted ? R.drawable.ic_volume_off : R.drawable.ic_volume_up);
        }

        if (isPanelOpen && panelView != null) {
            panelIcon.setImageResource(muted ? R.drawable.ic_volume_off : R.drawable.ic_volume_up);
            panelTitle.setText(VolumeHelper.getStreamLabel(stream));
            panelPercent.setText(pct + "%");

            chipMedia.setBackgroundResource(stream == AudioManager.STREAM_MUSIC
                    ? R.drawable.bg_chip_active : R.drawable.bg_chip_idle);
            chipRing.setBackgroundResource(stream == AudioManager.STREAM_RING
                    ? R.drawable.bg_chip_active : R.drawable.bg_chip_idle);
            chipAlarm.setBackgroundResource(stream == AudioManager.STREAM_ALARM
                    ? R.drawable.bg_chip_active : R.drawable.bg_chip_idle);

            int min = VolumeHelper.getMin(this, stream);
            int max = VolumeHelper.getMax(this, stream);
            int cur = VolumeHelper.getCurrent(this, stream);
            if (!isUserSeeking) {
                panelSeekBar.setMax(Math.max(1, max - min));
                panelSeekBar.setProgress(Math.max(0, cur - min));
            }
            panelBtnMute.setText(muted ? "إلغاء الكتم" : "كتم");
        }
    }

    private DisplayMetrics getScreenMetrics() {
        DisplayMetrics dm = new DisplayMetrics();
        if (windowManager != null) {
            windowManager.getDefaultDisplay().getMetrics(dm);
        } else {
            dm = getResources().getDisplayMetrics();
        }
        return dm;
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
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }
}
