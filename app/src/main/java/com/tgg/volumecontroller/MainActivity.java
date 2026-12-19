package com.tgg.volumecontroller;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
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

  private static final class StreamRow {
    final int stream;
    final SeekBar seekBar;
    final TextView percent;
    boolean seeking;
    StreamRow(int stream, SeekBar seekBar, TextView percent) {
      this.stream = stream;
      this.seekBar = seekBar;
      this.percent = percent;
    }
  }

  private TextView tvStatusBadge, tvPermissionHint, modeBubble, modePill, tvOpacityVal, tvBoostVal,
      tvBoostHint, tvTopSliderDimDelay;
  private Button btnToggleOverlay;
  private SeekBar seekOpacity, seekBoost;
  private Switch switchSystemUi, switchAutoStart;
  private TextView chipBoost100, chipBoost150, chipBoost200, chipBoost300;
  private final List<StreamRow> streamRows = new ArrayList<>();
  private boolean opacityUpdatePending;
  private int pendingOpacityValue = 90;

  private final Runnable sendOpacityRunnable = () -> {
    opacityUpdatePending = false;
    NativeBridge.nativeSetOpacityPercent(pendingOpacityValue);
    FloatingVolumeService.notifySettingsUpdated(this);
  };

  private final BroadcastReceiver updateReceiver = new BroadcastReceiver() {
    @Override
    public void onReceive(Context context, Intent intent) {
      if (intent == null)
        return;
      String action = intent.getAction();
      if (FloatingVolumeService.ACTION_STATE_CHANGED.equals(action))
        refreshServiceStatus();
      else if ("android.media.VOLUME_CHANGED_ACTION".equals(action)) {
        int changedStream = intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1);
        if (changedStream != -1)
          refreshStreamSlider(changedStream);
        else
          refreshAllSliders();
      } else
        refreshAllSliders();
    }
  };

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    NativeBridge.init(this);
    NativeBridge.nativeMainInit();
    setContentView(R.layout.activity_main);
    tvStatusBadge = findViewById(R.id.tv_status_badge);
    tvPermissionHint = findViewById(R.id.tv_permission_hint);
    btnToggleOverlay = findViewById(R.id.btn_toggle_overlay);
    modeBubble = findViewById(R.id.mode_bubble);
    modePill = findViewById(R.id.mode_pill);
    tvOpacityVal = findViewById(R.id.tv_opacity_val);
    tvTopSliderDimDelay = findViewById(R.id.tv_top_slider_dim_delay);
    seekOpacity = findViewById(R.id.seek_opacity);
    switchSystemUi = findViewById(R.id.switch_system_ui);
    switchAutoStart = findViewById(R.id.switch_auto_start);
    tvBoostVal = findViewById(R.id.tv_boost_val);
    tvBoostHint = findViewById(R.id.tv_boost_hint);
    seekBoost = findViewById(R.id.seek_boost);
    chipBoost100 = findViewById(R.id.chip_boost_100);
    chipBoost150 = findViewById(R.id.chip_boost_150);
    chipBoost200 = findViewById(R.id.chip_boost_200);
    chipBoost300 = findViewById(R.id.chip_boost_300);
    btnToggleOverlay.setOnClickListener(v -> onToggleOverlayClicked());
    modeBubble.setOnClickListener(v -> {
      NativeBridge.nativeSetMode("bubble");
      refreshModeChips();
      FloatingVolumeService.notifySettingsUpdated(this);
    });
    modePill.setOnClickListener(v -> {
      NativeBridge.nativeSetMode("pill");
      refreshModeChips();
      FloatingVolumeService.notifySettingsUpdated(this);
    });

    int savedOpacity = NativeBridge.nativeGetOpacityPercent();
    pendingOpacityValue = savedOpacity;
    seekOpacity.setMax(NativeBridge.nativeMainOpacitySeekMax());
    seekOpacity.setProgress(NativeBridge.nativeMainOpacityProgress());
    tvOpacityVal.setText(NativeBridge.nativeFormatPercent(savedOpacity));
    refreshTopSliderDimDelayLabel();
    tvTopSliderDimDelay.setOnClickListener(v -> showTopSliderDimDelayDialog());
    seekOpacity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      @Override
      public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
        if (!fromUser)
          return;
        int[] r = NativeBridge.nativeMainOpacityChanged(progress);
        pendingOpacityValue = r[0];
        if (r[1] != 0)
          tvOpacityVal.setText(NativeBridge.nativeFormatPercent(r[0]));
        if (!opacityUpdatePending) {
          opacityUpdatePending = true;
          bar.postDelayed(sendOpacityRunnable, 100);
        }
      }
      @Override
      public void onStartTrackingTouch(SeekBar bar) {}
      @Override
      public void onStopTrackingTouch(SeekBar bar) {
        bar.removeCallbacks(sendOpacityRunnable);
        opacityUpdatePending = false;
        NativeBridge.nativeSetOpacityPercent(pendingOpacityValue);
        FloatingVolumeService.notifySettingsUpdated(MainActivity.this);
      }
    });
    switchSystemUi.setChecked(NativeBridge.nativeIsShowSystemUi());
    switchSystemUi.setOnCheckedChangeListener((button, checked) -> {
      NativeBridge.nativeSetShowSystemUi(checked);
      FloatingVolumeService.notifySettingsUpdated(this);
    });
    switchAutoStart.setChecked(NativeBridge.nativeIsAutoStart());
    switchAutoStart.setOnCheckedChangeListener(
        (button, checked) -> NativeBridge.nativeSetAutoStart(checked));
    setupBoostControls();
    buildStreamRows();
    refreshModeChips();
    refreshServiceStatus();
    refreshAllSliders();
  }

  private void setupBoostControls() {
    seekBoost.setMax(NativeBridge.nativeMainBoostSeekMax());
    seekBoost.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      @Override
      public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
        if (!fromUser)
          return;
        applyBoostSnapshot(NativeBridge.nativeMainBoostSliderChanged(progress));
      }
      @Override
      public void onStartTrackingTouch(SeekBar bar) {}
      @Override
      public void onStopTrackingTouch(SeekBar bar) {
        NativeBridge.nativeMainBoostSliderStopped();
        FloatingVolumeService.notifySettingsUpdated(MainActivity.this);
        applyBoostSnapshot(NativeBridge.nativeMainBoostSnapshot());
      }
    });
    chipBoost100.setOnClickListener(v -> applyBoostPreset(100));
    chipBoost150.setOnClickListener(v -> applyBoostPreset(150));
    chipBoost200.setOnClickListener(v -> applyBoostPreset(200));
    chipBoost300.setOnClickListener(v -> applyBoostPreset(300));
  }

  private void showTopSliderDimDelayDialog() {
    int currentDelay = OverlayPreferences.getTopSliderDimDelaySeconds(this);
    int selectedIndex = currentDelay == 5 ? 1 : 0;
    new AlertDialog.Builder(this)
        .setTitle(R.string.label_top_slider_dim_delay)
        .setSingleChoiceItems(R.array.top_slider_dim_delay_options, selectedIndex, (dialog, which) -> {
          int delaySeconds = which == 1 ? 5 : 2;
          OverlayPreferences.setTopSliderDimDelaySeconds(this, delaySeconds);
          refreshTopSliderDimDelayLabel();
          FloatingVolumeService.notifySettingsUpdated(this);
          dialog.dismiss();
        })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  private void refreshTopSliderDimDelayLabel() {
    int delaySeconds = OverlayPreferences.getTopSliderDimDelaySeconds(this);
    tvTopSliderDimDelay.setText(delaySeconds == 5
        ? R.string.top_slider_dim_delay_5_seconds
        : R.string.top_slider_dim_delay_2_seconds);
  }
  private void applyBoostPreset(int percent) {
    int[] result = NativeBridge.nativeMainBoostPreset(percent);
    seekBoost.setProgress(NativeBridge.nativeMainBoostSliderProgress());
    FloatingVolumeService.notifySettingsUpdated(this);
    applyBoostSnapshot(result);
  }
  private void syncBoostFromPrefs() {
    int[] result = NativeBridge.nativeMainSyncBoost();
    seekBoost.setProgress(NativeBridge.nativeMainBoostSliderProgress());
    applyBoostSnapshot(result);
  }
  private void applyBoostSnapshot(int[] result) {
    int percent = result[NativeBridge.BOOST_PERCENT];
    tvBoostVal.setText(NativeBridge.nativeFormatBoostLabel(percent));
    tvBoostVal.setTextColor(
        getColor(UiRes.boostLabelColorRes(result[NativeBridge.BOOST_LABEL_COLOR])));
    int active = result[NativeBridge.BOOST_ACTIVE_CHIP];
    chipBoost100.setBackgroundResource(
        active == 100 ? R.drawable.bg_chip_active : R.drawable.bg_chip_idle);
    chipBoost150.setBackgroundResource(
        active == 150 ? R.drawable.bg_chip_active : R.drawable.bg_chip_idle);
    chipBoost200.setBackgroundResource(
        active == 200 ? R.drawable.bg_chip_active : R.drawable.bg_chip_idle);
    chipBoost300.setBackgroundResource(
        active == 300 ? R.drawable.bg_chip_active : R.drawable.bg_chip_idle);
    tvBoostHint.setText(UiRes.boostHintTextRes(result[NativeBridge.BOOST_HINT_CODE]));
    tvBoostHint.setTextColor(
        getColor(UiRes.boostHintColorRes(result[NativeBridge.BOOST_HINT_COLOR])));
  }

  @Override
  protected void onResume() {
    super.onResume();
    NativeBridge.nativeSetActivityVisible(true);
    IntentFilter filter = new IntentFilter("android.media.VOLUME_CHANGED_ACTION");
    filter.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
    filter.addAction(FloatingVolumeService.ACTION_STATE_CHANGED);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
      registerReceiver(updateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
    else
      registerReceiver(updateReceiver, filter);
    refreshServiceStatus();
    syncBoostFromPrefs();
    refreshAllSliders();
  }
  @Override
  protected void onPause() {
    NativeBridge.nativeSetActivityVisible(false);
    if (opacityUpdatePending && seekOpacity != null) {
      seekOpacity.removeCallbacks(sendOpacityRunnable);
      opacityUpdatePending = false;
      NativeBridge.nativeSetOpacityPercent(pendingOpacityValue);
      FloatingVolumeService.notifySettingsUpdated(this);
    }
    try {
      unregisterReceiver(updateReceiver);
    } catch (Exception ignored) {
    }
    super.onPause();
  }
  @Override
  protected void onDestroy() {
    NativeBridge.nativeMainOnDestroy();
    super.onDestroy();
  }

  private void buildStreamRows() {
    LinearLayout container = findViewById(R.id.sliders_container);
    LayoutInflater inflater = LayoutInflater.from(this);
    for (int stream : NativeBridge.nativeGetMainStreams()) {
      View view = inflater.inflate(R.layout.item_volume_row, container, false);
      TextView label = view.findViewById(R.id.row_label);
      TextView percent = view.findViewById(R.id.row_percent);
      SeekBar bar = view.findViewById(R.id.row_seekbar);
      ImageButton down = view.findViewById(R.id.row_btn_down);
      ImageButton up = view.findViewById(R.id.row_btn_up);
      label.setText(UiRes.streamLabelRes(NativeBridge.nativeStreamLabelCode(stream)));
      StreamRow row = new StreamRow(stream, bar, percent);
      streamRows.add(row);
      int[] state = NativeBridge.nativeMainRowState(stream, false);
      bar.setMax(state[NativeBridge.ROW_SEEK_MAX]);
      bar.setProgress(state[NativeBridge.ROW_PROGRESS]);
      percent.setText(NativeBridge.nativeFormatPercent(state[NativeBridge.ROW_PERCENT]));
      bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
        @Override
        public void onProgressChanged(SeekBar seek, int progress, boolean fromUser) {
          if (!fromUser)
            return;
          int[] r = NativeBridge.nativeMainSeek(stream, progress);
          if (r[NativeBridge.SEEK_UPDATE] != 0)
            percent.setText(NativeBridge.nativeFormatPercent(r[NativeBridge.SEEK_PERCENT]));
        }
        @Override
        public void onStartTrackingTouch(SeekBar seek) {
          row.seeking = true;
        }
        @Override
        public void onStopTrackingTouch(SeekBar seek) {
          row.seeking = false;
        }
      });
      down.setOnClickListener(v -> {
        NativeBridge.nativeMainAdjustRow(stream, -1);
        refreshStreamSlider(stream);
      });
      up.setOnClickListener(v -> {
        NativeBridge.nativeMainAdjustRow(stream, 1);
        refreshStreamSlider(stream);
      });
      container.addView(view);
    }
  }

  private void onToggleOverlayClicked() {
    if (NativeBridge.nativeIsServiceRunning()) {
      NativeBridge.nativeSetServiceEnabled(false);
      FloatingVolumeService.stop(this);
      refreshServiceStatus();
      return;
    }
    if (!Settings.canDrawOverlays(this)) {
      Toast.makeText(this, R.string.toast_grant_overlay, Toast.LENGTH_LONG).show();
      Intent intent = new Intent(
          Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
      startActivityForResult(intent, REQ_OVERLAY_PERMISSION);
      return;
    }
    requestNotificationPermissionIfNeeded();
    startOverlayNow();
  }
  private void requestNotificationPermissionIfNeeded() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED)
      requestPermissions(
          new String[] {Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF_PERMISSION);
  }
  private void startOverlayNow() {
    NativeBridge.nativeSetServiceEnabled(true);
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
      } else
        Toast.makeText(this, R.string.toast_overlay_denied, Toast.LENGTH_SHORT).show();
      refreshServiceStatus();
    }
  }

  private void refreshModeChips() {
    boolean bubble = "bubble".equals(NativeBridge.nativeGetMode());
    modeBubble.setBackgroundResource(bubble ? R.drawable.bg_chip_active : R.drawable.bg_chip_idle);
    modePill.setBackgroundResource(bubble ? R.drawable.bg_chip_idle : R.drawable.bg_chip_active);
  }
  private void refreshServiceStatus() {
    int[] status = NativeBridge.nativeMainStatus(Settings.canDrawOverlays(this));
    boolean running = status[NativeBridge.STATUS_RUNNING] != 0;
    tvStatusBadge.setText(UiRes.statusBadgeTextRes(running));
    tvStatusBadge.setTextColor(getColor(UiRes.statusBadgeColorRes(running)));
    tvPermissionHint.setText(UiRes.statusHintRes(status[NativeBridge.STATUS_HINT_CODE]));
    btnToggleOverlay.setText(UiRes.statusButtonRes(status[NativeBridge.STATUS_BUTTON_CODE]));
    btnToggleOverlay.setBackgroundResource(status[NativeBridge.STATUS_DANGER] != 0
            ? R.drawable.bg_btn_danger
            : R.drawable.bg_btn_primary);
    if (tvBoostHint != null)
      applyBoostSnapshot(NativeBridge.nativeMainBoostSnapshot());
  }
  private void refreshAllSliders() {
    for (StreamRow row : streamRows) updateRow(row);
  }
  private void refreshStreamSlider(int stream) {
    for (StreamRow row : streamRows)
      if (row.stream == stream) {
        updateRow(row);
        return;
      }
  }
  private void updateRow(StreamRow row) {
    int[] r = NativeBridge.nativeMainRowState(row.stream, row.seeking);
    if (r[NativeBridge.ROW_UPDATE_PROGRESS] != 0)
      row.seekBar.setProgress(r[NativeBridge.ROW_PROGRESS]);
    if (r[NativeBridge.ROW_UPDATE_PERCENT] != 0)
      row.percent.setText(NativeBridge.nativeFormatPercent(r[NativeBridge.ROW_PERCENT]));
  }
}
