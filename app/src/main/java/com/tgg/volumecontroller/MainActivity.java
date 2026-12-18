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
        final SeekBar seekBar;
        final TextView percent;
        boolean seeking = false;

        StreamRow(int stream, SeekBar seekBar, TextView percent) {
            this.stream = stream;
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
    private final List<StreamRow> streamRows = new ArrayList<>();

    private final BroadcastReceiver updateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (FloatingVolumeService.ACTION_STATE_CHANGED.equals(intent.getAction())) {
                refreshServiceStatus();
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
        seekOpacity.setMax(70); // represents 30..100
        seekOpacity.setProgress(savedOpacity - 30);
        tvOpacityVal.setText(savedOpacity + "%");
        seekOpacity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                int val = 30 + progress;
                tvOpacityVal.setText(val + "%");
                Prefs.setOpacityPercent(MainActivity.this, val);
                FloatingVolumeService.notifySettingsUpdated(MainActivity.this);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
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

            label.setText(VolumeHelper.getStreamLabel(stream));
            final StreamRow row = new StreamRow(stream, seekBar, percent);
            streamRows.add(row);

            seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                    if (!fromUser) return;
                    int min = VolumeHelper.getMin(MainActivity.this, stream);
                    VolumeHelper.setVolume(MainActivity.this, stream, min + progress, false);
                    percent.setText(VolumeHelper.getPercent(MainActivity.this, stream) + "%");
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
                refreshAllSliders();
            });

            btnUp.setOnClickListener(v -> {
                VolumeHelper.adjust(this, stream, 1, Prefs.isShowSystemUi(this));
                refreshAllSliders();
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
            Toast.makeText(this, "اسمح للتطبيق بالظهور فوق التطبيقات الأخرى", Toast.LENGTH_LONG).show();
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
                Toast.makeText(this, "لم يتم منح إذن الظهور فوق التطبيقات", Toast.LENGTH_SHORT).show();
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
            tvStatusBadge.setText("يعمل الآن");
            tvStatusBadge.setTextColor(getColor(R.color.accent_green));
            tvPermissionHint.setText("الزر العائم ظاهر فوق التطبيقات. اسحبه لأي مكان أو اضغط عليه للتحكم.");
            btnToggleOverlay.setText("إيقاف الزر العائم");
            btnToggleOverlay.setBackgroundResource(R.drawable.bg_btn_danger);
        } else {
            tvStatusBadge.setText("متوقف");
            tvStatusBadge.setTextColor(getColor(R.color.text_secondary));
            if (hasPerm) {
                tvPermissionHint.setText("الإذن ممنوح وجاهز. اضغط بالأسفل لتشغيل الزر العائم.");
            } else {
                tvPermissionHint.setText("اضغط بالأسفل لمنح إذن «الظهور فوق التطبيقات الأخرى» ثم التشغيل.");
            }
            btnToggleOverlay.setText(hasPerm ? "تشغيل الزر العائم" : "منح الإذن وتشغيل الزر");
            btnToggleOverlay.setBackgroundResource(R.drawable.bg_btn_primary);
        }
    }

    private void refreshAllSliders() {
        for (StreamRow row : streamRows) {
            int min = VolumeHelper.getMin(this, row.stream);
            int max = VolumeHelper.getMax(this, row.stream);
            int cur = VolumeHelper.getCurrent(this, row.stream);
            if (!row.seeking) {
                row.seekBar.setMax(Math.max(1, max - min));
                row.seekBar.setProgress(Math.max(0, cur - min));
            }
            row.percent.setText(VolumeHelper.getPercent(this, row.stream) + "%");
        }
    }
}
