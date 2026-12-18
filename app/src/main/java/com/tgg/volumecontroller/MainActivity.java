package com.tgg.volumecontroller;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private static final int REQ_OVERLAY_PERMISSION = 2001;
    private static final int REQ_NOTIF_PERMISSION = 2002;

    private static final int[] STREAMS = new int[]{
            AudioManager.STREAM_MUSIC,
            AudioManager.STREAM_RING,
            AudioManager.STREAM_NOTIFICATION,
            AudioManager.STREAM_ALARM,
            AudioManager.STREAM_VOICE_CALL
    };

    private static final class StreamRow {
        final int stream;
        final int min;
        final int max;
        final SeekBar seekBar;
        final TextView percent;
        boolean seeking = false;
        int lastProgress = -1;
        int lastPct = -1;

        StreamRow(int stream, int min, int max, SeekBar seekBar, TextView percent) {
            this.stream = stream;
            this.min = min;
            this.max = max;
            this.seekBar = seekBar;
            this.percent = percent;
        }
    }

    private TextView tvStatusBadge;
    private TextView tvPermissionHint;
    private Button btnToggleOverlay;
    private TextView modeBubble;
    private TextView modePill;
    private TextView tvOpacityVal;
    private SeekBar seekOpacity;
    private Switch switchSystemUi;
    private Switch switchAutoStart;
    private final List<StreamRow> streamRows = new ArrayList<>(STREAMS.length);
    private boolean opacityUpdatePending = false;
    private int pendingOpacityValue = 90;
    private int lastOpacityLabel = -1;

    private final Runnable sendOpacityRunnable = new Runnable() {
        @Override
        public void run() {
            opacityUpdatePending = false;
            Prefs.setOpacityPercent(MainActivity.this, pendingOpacityValue);
            FloatingVolumeService.notifySettingsUpdated(MainActivity.this);
        }
    };

    private final BroadcastReceiver updateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();
            if (FloatingVolumeService.ACTION_STATE_CHANGED.equals(action)) {
                refreshServiceStatus();
            } else if ("android.media.VOLUME_CHANGED_ACTION".equals(action)) {
                int changedStream = intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1);
                if (changedStream != -1) {
                    refreshStreamSlider(changedStream);
                } else {
                    refreshAllSliders();
                }
            } else {
                refreshAllSliders();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatusBadge = findViewById(R.id.tv_status_badge);
        tvPermissionHint = findViewById(R.id.tv_permission_hint);
        btnToggleOverlay = findViewById(R.id.btn_toggle_overlay);
        modeBubble = findViewById(R.id.mode_bubble);
        modePill = findViewById(R.id.mode_pill);
        tvOpacityVal = findViewById(R.id.tv_opacity_val);
        seekOpacity = findViewById(R.id.seek_opacity);
        switchSystemUi = findViewById(R.id.switch_system_ui);
        switchAutoStart = findViewById(R.id.switch_auto_start);

        btnToggleOverlay.setOnClickListener(v -> onToggleOverlayClicked());

        modeBubble.setOnClickListener(v -> {
            Prefs.setMode(this, Prefs.MODE_BUBBLE);
            refreshModeChips();
            FloatingVolumeService.notifySettingsUpdated(this);
        });

        modePill.setOnClickListener(v -> {
            Prefs.setMode(this, Prefs.MODE_PILL);
            refreshModeChips();
            FloatingVolumeService.notifySettingsUpdated(this);
        });

        int savedOpacity = Prefs.getOpacityPercent(this);
        pendingOpacityValue = savedOpacity;
        lastOpacityLabel = savedOpacity;
        seekOpacity.setMax(70); // represents 30..100
        seekOpacity.setProgress(savedOpacity - 30);
        tvOpacityVal.setText(savedOpacity + "%");
        seekOpacity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                int val = 30 + progress;
                pendingOpacityValue = val;
                if (val != lastOpacityLabel) {
                    tvOpacityVal.setText(val + "%");
                    lastOpacityLabel = val;
                }
                if (!opacityUpdatePending) {
                    opacityUpdatePending = true;
                    seekBar.postDelayed(sendOpacityRunnable, 100);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                seekBar.removeCallbacks(sendOpacityRunnable);
                opacityUpdatePending = false;
                Prefs.setOpacityPercent(MainActivity.this, pendingOpacityValue);
                FloatingVolumeService.notifySettingsUpdated(MainActivity.this);
            }
        });

        switchSystemUi.setChecked(Prefs.isShowSystemUi(this));
        switchSystemUi.setOnCheckedChangeListener((btn, checked) -> {
            Prefs.setShowSystemUi(this, checked);
            FloatingVolumeService.notifySettingsUpdated(this);
        });

        switchAutoStart.setChecked(Prefs.isAutoStart(this));
        switchAutoStart.setOnCheckedChangeListener((btn, checked) -> Prefs.setAutoStart(this, checked));

        buildStreamRows();
        refreshModeChips();
        refreshServiceStatus();
        refreshAllSliders();
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter("android.media.VOLUME_CHANGED_ACTION");
        filter.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        filter.addAction(FloatingVolumeService.ACTION_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(updateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(updateReceiver, filter);
        }
        refreshServiceStatus();
        refreshAllSliders();
    }

    @Override
    protected void onPause() {
        if (opacityUpdatePending && seekOpacity != null) {
            seekOpacity.removeCallbacks(sendOpacityRunnable);
            opacityUpdatePending = false;
            Prefs.setOpacityPercent(this, pendingOpacityValue);
            FloatingVolumeService.notifySettingsUpdated(this);
        }
        try {
            unregisterReceiver(updateReceiver);
        } catch (Exception ignored) {
        }
        super.onPause();
    }

    private void buildStreamRows() {
        LinearLayout container = findViewById(R.id.sliders_container);
        LayoutInflater inflater = LayoutInflater.from(this);

        for (int stream : STREAMS) {
            View rowView = inflater.inflate(R.layout.item_volume_row, container, false);
            TextView label = rowView.findViewById(R.id.row_label);
            TextView percent = rowView.findViewById(R.id.row_percent);
            SeekBar seekBar = rowView.findViewById(R.id.row_seekbar);
            ImageButton btnDown = rowView.findViewById(R.id.row_btn_down);
            ImageButton btnUp = rowView.findViewById(R.id.row_btn_up);

            int min = VolumeHelper.getMin(this, stream);
            int max = VolumeHelper.getMax(this, stream);
            seekBar.setMax(Math.max(1, max - min));
            label.setText(VolumeHelper.getStreamLabel(this, stream));
            final StreamRow row = new StreamRow(stream, min, max, seekBar, percent);
            streamRows.add(row);

            seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                    if (!fromUser) return;
                    int target = row.min + progress;
                    VolumeHelper.setVolume(MainActivity.this, stream, target, false);
                    int pct = VolumeHelper.calcPercent(row.min, row.max, target);
                    if (pct != row.lastPct) {
                        percent.setText(pct + "%");
                        row.lastPct = pct;
                    }
                    row.lastProgress = progress;
                }

                @Override
                public void onStartTrackingTouch(SeekBar sb) {
                    row.seeking = true;
                }

                @Override
                public void onStopTrackingTouch(SeekBar sb) {
                    row.seeking = false;
                }
            });

            btnDown.setOnClickListener(v -> {
                VolumeHelper.adjust(this, stream, -1, Prefs.isShowSystemUi(this));
                refreshStreamSlider(stream);
            });

            btnUp.setOnClickListener(v -> {
                VolumeHelper.adjust(this, stream, 1, Prefs.isShowSystemUi(this));
                refreshStreamSlider(stream);
            });

            container.addView(rowView);
        }
    }

    private void onToggleOverlayClicked() {
        if (FloatingVolumeService.isRunning) {
            Prefs.setServiceEnabled(this, false);
            FloatingVolumeService.stop(this);
            refreshServiceStatus();
            return;
        }

        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, R.string.toast_grant_overlay, Toast.LENGTH_LONG).show();
            Intent intent = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())
            );
            startActivityForResult(intent, REQ_OVERLAY_PERMISSION);
            return;
        }

        requestNotificationPermissionIfNeeded();
        startOverlayNow();
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF_PERMISSION);
            }
        }
    }

    private void startOverlayNow() {
        Prefs.setServiceEnabled(this, true);
        FloatingVolumeService.start(this);
        tvStatusBadge.postDelayed(this::refreshServiceStatus, 250);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OVERLAY_PERMISSION) {
            if (Settings.canDrawOverlays(this)) {
                requestNotificationPermissionIfNeeded();
                startOverlayNow();
            } else {
                Toast.makeText(this, R.string.toast_overlay_denied, Toast.LENGTH_SHORT).show();
            }
            refreshServiceStatus();
        }
    }

    private void refreshModeChips() {
        boolean isBubble = Prefs.MODE_BUBBLE.equals(Prefs.getMode(this));
        modeBubble.setBackgroundResource(isBubble ? R.drawable.bg_chip_active : R.drawable.bg_chip_idle);
        modePill.setBackgroundResource(isBubble ? R.drawable.bg_chip_idle : R.drawable.bg_chip_active);
    }

    private void refreshServiceStatus() {
        boolean hasPerm = Settings.canDrawOverlays(this);
        boolean running = FloatingVolumeService.isRunning;

        if (running) {
            tvStatusBadge.setText(R.string.status_running);
            tvStatusBadge.setTextColor(getColor(R.color.accent_green));
            tvPermissionHint.setText(R.string.hint_running);
            btnToggleOverlay.setText(R.string.btn_stop_overlay);
            btnToggleOverlay.setBackgroundResource(R.drawable.bg_btn_danger);
        } else {
            tvStatusBadge.setText(R.string.status_stopped);
            tvStatusBadge.setTextColor(getColor(R.color.text_secondary));
            if (hasPerm) {
                tvPermissionHint.setText(R.string.hint_ready);
            } else {
                tvPermissionHint.setText(R.string.hint_need_perm);
            }
            btnToggleOverlay.setText(hasPerm ? R.string.btn_start_overlay : R.string.btn_grant_and_start);
            btnToggleOverlay.setBackgroundResource(R.drawable.bg_btn_primary);
        }
    }

    private void refreshAllSliders() {
        for (StreamRow row : streamRows) {
            updateRow(row);
        }
    }

    private void refreshStreamSlider(int stream) {
        for (StreamRow row : streamRows) {
            if (row.stream == stream) {
                updateRow(row);
                return;
            }
        }
    }

    private void updateRow(StreamRow row) {
        int cur = VolumeHelper.getCurrent(this, row.stream);
        int progress = Math.max(0, cur - row.min);
        if (!row.seeking && progress != row.lastProgress) {
            row.seekBar.setProgress(progress);
            row.lastProgress = progress;
        }
        int pct = VolumeHelper.calcPercent(row.min, row.max, cur);
        if (pct != row.lastPct) {
            row.percent.setText(pct + "%");
            row.lastPct = pct;
        }
    }
}
