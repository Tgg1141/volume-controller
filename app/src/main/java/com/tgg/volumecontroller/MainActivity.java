package com.tgg.volumecontroller;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public class MainActivity extends Activity {
  private static final int REQ_OVERLAY_PERMISSION = 2001;
  private static final int REQ_NOTIF_PERMISSION = 2002;

  private static final class StreamRow {
    final int stream;
    final TextView label;
    final SeekBar seekBar;
    final TextView percent;
    final ImageButton btnDown;
    final ImageButton btnUp;
    boolean seeking;

    StreamRow(
        int stream,
        TextView label,
        SeekBar seekBar,
        TextView percent,
        ImageButton btnDown,
        ImageButton btnUp) {
      this.stream = stream;
      this.label = label;
      this.seekBar = seekBar;
      this.percent = percent;
      this.btnDown = btnDown;
      this.btnUp = btnUp;
    }
  }

  private static final class ThemeOption {
    final GlassTheme theme;
    final ThemeSwatchView swatch;
    final TextView label;

    ThemeOption(GlassTheme theme, ThemeSwatchView swatch, TextView label) {
      this.theme = theme;
      this.swatch = swatch;
      this.label = label;
    }
  }

  private GlassBackdropView glassBackdrop;
  private ScrollView mainScroll;
  private final List<GlassCardView> glassCards = new ArrayList<>();
  private final List<ThemeOption> themeOptions = new ArrayList<>();
  private final Map<View, GlassSurfaceDrawable> glassDrawables = new IdentityHashMap<>();
  private final Map<View, RippleDrawable> rippleDrawables = new IdentityHashMap<>();
  private final Rect visibleCardRect = new Rect();
  private final int[] scrollLoc = new int[2];
  private final int[] backdropLoc = new int[2];
  private String lastSystemBarThemeId;
  private GlassSurfaceDrawable headerBubbleGlass;
  private GlassSurfaceDrawable statusBadgeGlass;

  private FrameLayout headerIconFrame;
  private ImageView headerIconImg;
  private TextView tvAppTitle, tvAppSubtitle, tvFooterTip;
  private TextView tvCardOverlayTitle, tvCardGlassTitle, tvCardSettingsTitle, tvCardBoostTitle,
      tvCardStreamsTitle;
  private TextView tvActiveThemeName, tvThemeGalleryLabel, tvFrostLabel, tvFrostVal, tvFrostClear,
      tvFrostFrosted, tvPanelBlurHint;
  private TextView tvOpacityLabel, tvTopSliderDimLabel;
  private TextView tvStatusBadge, tvPermissionHint, modeBubble, modePill, tvOpacityVal, tvBoostVal,
      tvBoostHint, tvTopSliderDimDelay;
  private Button btnToggleOverlay;
  private SeekBar seekOpacity, seekBoost, seekFrost;
  private Switch switchSystemUi, switchAutoStart, switchPanelBlur, switchBubbleRing, switchHaptics;
  private TextView chipBoost100, chipBoost150, chipBoost200, chipBoost300;
  private LinearLayout themeGalleryContainer;
  private final List<StreamRow> streamRows = new ArrayList<>();

  private GlassTheme activeTheme;
  private int frostPercent = GlassPreferences.DEFAULT_FROST_PERCENT;
  private int[] lastBoostSnapshot = {100, 1, 0, 100, 0, 0};
  private int[] lastStatusSnapshot = {0, 1, 0, 0};

  private boolean opacityUpdatePending;
  private int pendingOpacityValue = 90;
  private boolean frostUpdatePending;
  private int pendingFrostValue = GlassPreferences.DEFAULT_FROST_PERCENT;
  private float density = 1f;
  private Consumer<Boolean> blurEnabledListener;

  private final Runnable sendOpacityRunnable = () -> {
    opacityUpdatePending = false;
    NativeBridge.nativeSetOpacityPercent(pendingOpacityValue);
    FloatingVolumeService.notifySettingsUpdated(this);
  };

  private final Runnable sendFrostRunnable = () -> {
    frostUpdatePending = false;
    GlassPreferences.setFrostPercent(this, pendingFrostValue);
    FloatingVolumeService.notifySettingsUpdated(this);
  };

  private final ViewTreeObserver.OnScrollChangedListener scrollBlurListener = () -> {
    for (int i = 0; i < glassCards.size(); i++) {
      GlassCardView card = glassCards.get(i);
      if (card.getGlobalVisibleRect(visibleCardRect)) {
        card.invalidate();
      }
    }
  };

  private final View.OnLayoutChangeListener layoutOffsetListener =
      (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> syncCardOffsets();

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
    density = getResources().getDisplayMetrics().density;
    activeTheme = GlassPreferences.getTheme(this);
    frostPercent = GlassPreferences.getFrostPercent(this);
    pendingFrostValue = frostPercent;

    setContentView(R.layout.activity_main);
    bindViews();
    setupGlassBackdropAndScroll();
    buildThemeGallery();
    setupGlassControls();
    setupOverlayControls();
    setupBoostControls();
    buildStreamRows();

    applyGlassTheme(activeTheme, frostPercent);
    refreshModeChips();
    refreshServiceStatus();
    refreshAllSliders();
  }

  private void bindViews() {
    glassBackdrop = findViewById(R.id.glass_backdrop);
    mainScroll = findViewById(R.id.main_scroll);

    glassCards.clear();
    glassCards.add(findViewById(R.id.card_status));
    glassCards.add(findViewById(R.id.card_glass_themes));
    glassCards.add(findViewById(R.id.card_settings));
    glassCards.add(findViewById(R.id.card_boost));
    glassCards.add(findViewById(R.id.sliders_container));

    headerIconFrame = findViewById(R.id.header_icon_frame);
    headerIconImg = findViewById(R.id.header_icon_img);
    tvAppTitle = findViewById(R.id.tv_app_title);
    tvAppSubtitle = findViewById(R.id.tv_app_subtitle);
    tvFooterTip = findViewById(R.id.tv_footer_tip);

    tvCardOverlayTitle = findViewById(R.id.tv_card_overlay_title);
    tvCardGlassTitle = findViewById(R.id.tv_card_glass_title);
    tvCardSettingsTitle = findViewById(R.id.tv_card_settings_title);
    tvCardBoostTitle = findViewById(R.id.tv_card_boost_title);
    tvCardStreamsTitle = findViewById(R.id.tv_card_streams_title);

    tvActiveThemeName = findViewById(R.id.tv_active_theme_name);
    tvThemeGalleryLabel = findViewById(R.id.tv_theme_gallery_label);
    themeGalleryContainer = findViewById(R.id.theme_gallery_container);
    tvFrostLabel = findViewById(R.id.tv_frost_label);
    tvFrostVal = findViewById(R.id.tv_frost_val);
    tvFrostClear = findViewById(R.id.tv_frost_clear);
    tvFrostFrosted = findViewById(R.id.tv_frost_frosted);
    seekFrost = findViewById(R.id.seek_frost);
    switchPanelBlur = findViewById(R.id.switch_panel_blur);
    tvPanelBlurHint = findViewById(R.id.tv_panel_blur_hint);
    switchBubbleRing = findViewById(R.id.switch_bubble_ring);
    switchHaptics = findViewById(R.id.switch_haptics);

    tvStatusBadge = findViewById(R.id.tv_status_badge);
    tvPermissionHint = findViewById(R.id.tv_permission_hint);
    btnToggleOverlay = findViewById(R.id.btn_toggle_overlay);
    modeBubble = findViewById(R.id.mode_bubble);
    modePill = findViewById(R.id.mode_pill);
    tvOpacityLabel = findViewById(R.id.tv_opacity_label);
    tvOpacityVal = findViewById(R.id.tv_opacity_val);
    tvTopSliderDimLabel = findViewById(R.id.tv_top_slider_dim_label);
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
  }

  private void setupGlassBackdropAndScroll() {
    for (GlassCardView card : glassCards) {
      card.setBackdropSource(glassBackdrop, mainScroll);
    }
    if (mainScroll != null) {
      mainScroll.addOnLayoutChangeListener(layoutOffsetListener);
      mainScroll.getViewTreeObserver().addOnScrollChangedListener(scrollBlurListener);
    }
    if (glassBackdrop != null) {
      glassBackdrop.addOnLayoutChangeListener(layoutOffsetListener);
    }
  }

  private void syncCardOffsets() {
    if (glassBackdrop == null || mainScroll == null || mainScroll.getChildCount() == 0) {
      return;
    }
    View content = mainScroll.getChildAt(0);
    mainScroll.getLocationInWindow(scrollLoc);
    glassBackdrop.getLocationInWindow(backdropLoc);
    int baseOffsetX = (scrollLoc[0] - backdropLoc[0]) + content.getLeft();
    int baseOffsetY = (scrollLoc[1] - backdropLoc[1]) + content.getTop();
    for (int i = 0; i < glassCards.size(); i++) {
      glassCards.get(i).updateScrollOffset(baseOffsetX, baseOffsetY);
    }
  }

  private void buildThemeGallery() {
    themeGalleryContainer.removeAllViews();
    themeOptions.clear();
    int swatchW = Math.round(76 * density);
    int swatchH = Math.round(54 * density);
    int gap = Math.round(10 * density);

    GlassTheme[] themes = GlassTheme.all();
    for (int i = 0; i < themes.length; i++) {
      final GlassTheme theme = themes[i];
      LinearLayout item = new LinearLayout(this);
      item.setOrientation(LinearLayout.VERTICAL);
      item.setGravity(Gravity.CENTER_HORIZONTAL);
      LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(
          LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
      if (i > 0) {
        itemLp.setMarginStart(gap);
      }
      item.setLayoutParams(itemLp);
      item.setClickable(true);
      item.setFocusable(true);

      ThemeSwatchView swatch = new ThemeSwatchView(this, theme);
      LinearLayout.LayoutParams swatchLp = new LinearLayout.LayoutParams(swatchW, swatchH);
      swatch.setLayoutParams(swatchLp);

      TextView label = new TextView(this);
      label.setText(theme.nameRes);
      label.setTextSize(11.5f);
      label.setGravity(Gravity.CENTER);
      LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
          LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
      labelLp.topMargin = Math.round(5 * density);
      label.setLayoutParams(labelLp);

      item.addView(swatch);
      item.addView(label);
      item.setOnClickListener(v -> {
        tickHaptic(v);
        v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(80).withEndAction(() ->
            v.animate().scaleX(1f).scaleY(1f).setDuration(180)
                .setInterpolator(new OvershootInterpolator(1.6f)).start()
        ).start();
        selectTheme(theme);
      });

      themeGalleryContainer.addView(item);
      themeOptions.add(new ThemeOption(theme, swatch, label));
    }
  }

  private void selectTheme(GlassTheme theme) {
    activeTheme = theme;
    GlassPreferences.setThemeId(this, theme.id);
    applyGlassTheme(theme, frostPercent);
    FloatingVolumeService.notifySettingsUpdated(this);
  }

  private void setupGlassControls() {
    seekFrost.setMax(100);
    seekFrost.setProgress(frostPercent);
    tvFrostVal.setText(NativeBridge.nativeFormatPercent(frostPercent));
    seekFrost.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      @Override
      public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
        if (!fromUser)
          return;
        frostPercent = progress;
        pendingFrostValue = progress;
        tvFrostVal.setText(NativeBridge.nativeFormatPercent(progress));
        applyFrostOnly(progress);
        if (!frostUpdatePending) {
          frostUpdatePending = true;
          bar.postDelayed(sendFrostRunnable, 120);
        }
      }

      @Override
      public void onStartTrackingTouch(SeekBar bar) {}

      @Override
      public void onStopTrackingTouch(SeekBar bar) {
        bar.removeCallbacks(sendFrostRunnable);
        frostUpdatePending = false;
        GlassPreferences.setFrostPercent(MainActivity.this, pendingFrostValue);
        FloatingVolumeService.notifySettingsUpdated(MainActivity.this);
      }
    });

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      switchPanelBlur.setVisibility(View.VISIBLE);
      switchPanelBlur.setChecked(GlassPreferences.isPanelBlurEnabled(this));
      switchPanelBlur.setOnCheckedChangeListener((btn, checked) -> {
        tickHaptic(btn);
        GlassPreferences.setPanelBlurEnabled(this, checked);
        updatePanelBlurHint();
        FloatingVolumeService.notifySettingsUpdated(this);
      });
      WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
      if (wm != null) {
        blurEnabledListener = enabled -> runOnUiThread(this::updatePanelBlurHint);
        wm.addCrossWindowBlurEnabledListener(getMainExecutor(), blurEnabledListener);
      }
      updatePanelBlurHint();
    } else {
      switchPanelBlur.setVisibility(View.GONE);
      tvPanelBlurHint.setVisibility(View.GONE);
    }

    switchBubbleRing.setChecked(GlassPreferences.isBubbleRingEnabled(this));
    switchBubbleRing.setOnCheckedChangeListener((btn, checked) -> {
      tickHaptic(btn);
      GlassPreferences.setBubbleRingEnabled(this, checked);
      FloatingVolumeService.notifySettingsUpdated(this);
    });

    switchHaptics.setChecked(GlassPreferences.isHapticsEnabled(this));
    switchHaptics.setOnCheckedChangeListener((btn, checked) -> {
      GlassPreferences.setHapticsEnabled(this, checked);
      if (checked) {
        btn.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
      }
      FloatingVolumeService.notifySettingsUpdated(this);
    });
  }

  private void updatePanelBlurHint() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || tvPanelBlurHint == null) {
      return;
    }
    WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
    boolean supported = wm != null && wm.isCrossWindowBlurEnabled();
    boolean enabled = GlassPreferences.isPanelBlurEnabled(this);
    tvPanelBlurHint.setVisibility((enabled && !supported) ? View.VISIBLE : View.GONE);
  }

  private void setupOverlayControls() {
    btnToggleOverlay.setOnClickListener(v -> {
      tickHaptic(v);
      onToggleOverlayClicked();
    });
    modeBubble.setOnClickListener(v -> {
      tickHaptic(v);
      NativeBridge.nativeSetMode("bubble");
      refreshModeChips();
      FloatingVolumeService.notifySettingsUpdated(this);
    });
    modePill.setOnClickListener(v -> {
      tickHaptic(v);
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
    tvTopSliderDimDelay.setOnClickListener(v -> {
      tickHaptic(v);
      showTopSliderDimDelayDialog();
    });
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
      tickHaptic(button);
      NativeBridge.nativeSetShowSystemUi(checked);
      FloatingVolumeService.notifySettingsUpdated(this);
    });
    switchAutoStart.setChecked(NativeBridge.nativeIsAutoStart());
    switchAutoStart.setOnCheckedChangeListener((button, checked) -> {
      tickHaptic(button);
      NativeBridge.nativeSetAutoStart(checked);
    });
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
    chipBoost100.setOnClickListener(v -> {
      tickHaptic(v);
      applyBoostPreset(100);
    });
    chipBoost150.setOnClickListener(v -> {
      tickHaptic(v);
      applyBoostPreset(150);
    });
    chipBoost200.setOnClickListener(v -> {
      tickHaptic(v);
      applyBoostPreset(200);
    });
    chipBoost300.setOnClickListener(v -> {
      tickHaptic(v);
      applyBoostPreset(300);
    });
  }

  private void applyFrostOnly(int frost) {
    if (activeTheme == null) {
      return;
    }
    glassBackdrop.applyFrost(frost);
    for (int i = 0; i < glassCards.size(); i++) {
      glassCards.get(i).updateFrost(frost);
    }
    if (headerBubbleGlass != null) {
      headerBubbleGlass.updateTheme(activeTheme, frost);
    }
    if (statusBadgeGlass != null) {
      statusBadgeGlass.updateTheme(activeTheme, frost);
    }
    for (GlassSurfaceDrawable drawable : glassDrawables.values()) {
      drawable.updateTheme(activeTheme, frost);
    }
  }

  private void applyGlassTheme(GlassTheme theme, int frost) {
    if (theme == null) {
      return;
    }
    applySystemBars(theme);
    glassBackdrop.applyTheme(theme, frost);
    for (GlassCardView card : glassCards) {
      card.applyTheme(theme, frost);
    }

    // Header glass bubble (reused in-place)
    if (headerBubbleGlass == null) {
      headerBubbleGlass = new GlassSurfaceDrawable(
          theme, frost, GlassSurfaceDrawable.SHAPE_OVAL, GlassSurfaceDrawable.STYLE_BUBBLE, 27f,
          density);
      headerIconFrame.setBackground(headerBubbleGlass);
    } else {
      headerBubbleGlass.updateTheme(theme, frost);
    }
    headerIconImg.setImageTintList(ColorStateList.valueOf(theme.accent));

    // Typography hierarchy
    tvAppTitle.setTextColor(theme.textPrimary);
    tvAppSubtitle.setTextColor(theme.textSecondary);
    tvFooterTip.setTextColor(theme.textSecondary);
    tvCardOverlayTitle.setTextColor(theme.textPrimary);
    tvCardGlassTitle.setTextColor(theme.textPrimary);
    tvCardSettingsTitle.setTextColor(theme.textPrimary);
    tvCardBoostTitle.setTextColor(theme.textPrimary);
    tvCardStreamsTitle.setTextColor(theme.textPrimary);
    tvPermissionHint.setTextColor(theme.textSecondary);
    tvActiveThemeName.setText(theme.nameRes);
    tvActiveThemeName.setTextColor(theme.accent);
    tvThemeGalleryLabel.setTextColor(theme.textSecondary);
    tvFrostLabel.setTextColor(theme.textSecondary);
    tvFrostVal.setTextColor(theme.accent);
    tvFrostClear.setTextColor(theme.textSecondary);
    tvFrostFrosted.setTextColor(theme.textSecondary);
    tvPanelBlurHint.setTextColor(theme.accentAmber);
    tvOpacityLabel.setTextColor(theme.textSecondary);
    tvOpacityVal.setTextColor(theme.accent);
    tvTopSliderDimLabel.setTextColor(theme.textSecondary);

    // Theme gallery swatches
    for (ThemeOption option : themeOptions) {
      boolean isSelected = option.theme.id.equals(theme.id);
      option.swatch.setSelectedState(isSelected);
      option.label.setTextColor(isSelected ? theme.accent : theme.textSecondary);
      option.label.setTypeface(null, isSelected ? android.graphics.Typeface.BOLD
                                                : android.graphics.Typeface.NORMAL);
    }

    // Top slider dim delay chip
    styleChip(tvTopSliderDimDelay, true, theme, frost);

    // SeekBars
    styleSeekBar(seekFrost, theme.accent, theme.trackBg);
    styleSeekBar(seekOpacity, theme.accent, theme.trackBg);
    styleSeekBar(seekBoost, theme.accentAmber, theme.trackBg);

    // Switches
    styleSwitch(switchPanelBlur, theme);
    styleSwitch(switchBubbleRing, theme);
    styleSwitch(switchHaptics, theme);
    styleSwitch(switchSystemUi, theme);
    styleSwitch(switchAutoStart, theme);

    // Dynamic stream rows
    for (StreamRow row : streamRows) {
      row.label.setTextColor(theme.textPrimary);
      row.percent.setTextColor(theme.accent);
      styleSeekBar(row.seekBar, theme.accent, theme.trackBg);
      styleCircleBtn(row.btnDown, theme, frost, theme.textPrimary);
      styleCircleBtn(row.btnUp, theme, frost, theme.accent);
    }

    // Re-style interactive states
    refreshModeChips();
    applyStatusSnapshot(lastStatusSnapshot);
    applyBoostSnapshot(lastBoostSnapshot);
  }

  private void applySystemBars(GlassTheme theme) {
    if (theme.id.equals(lastSystemBarThemeId)) {
      return;
    }
    lastSystemBarThemeId = theme.id;
    Window window = getWindow();
    if (window == null) {
      return;
    }
    window.setStatusBarColor(theme.bgBase);
    window.setNavigationBarColor(theme.bgBase);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      WindowInsetsController controller = window.getInsetsController();
      if (controller != null) {
        int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        controller.setSystemBarsAppearance(theme.isLight ? mask : 0, mask);
      }
    } else {
      int flags = window.getDecorView().getSystemUiVisibility();
      if (theme.isLight) {
        flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
      } else {
        flags &= ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
      }
      window.getDecorView().setSystemUiVisibility(flags);
    }
  }

  private void styleChip(TextView chip, boolean active, GlassTheme theme, int frost) {
    int style = active ? GlassSurfaceDrawable.STYLE_ACTIVE : GlassSurfaceDrawable.STYLE_IDLE;
    GlassSurfaceDrawable bg = glassDrawables.get(chip);
    if (bg == null) {
      bg = new GlassSurfaceDrawable(
          theme, frost, GlassSurfaceDrawable.SHAPE_RECT, style, 13f, density);
      RippleDrawable ripple =
          (RippleDrawable) GlassSurfaceDrawable.wrapRipple(bg, theme.rippleColor);
      glassDrawables.put(chip, bg);
      rippleDrawables.put(chip, ripple);
      chip.setBackground(ripple);
    } else {
      bg.setStyle(style);
      bg.updateTheme(theme, frost);
      RippleDrawable ripple = rippleDrawables.get(chip);
      if (ripple != null) {
        ripple.setColor(ColorStateList.valueOf(theme.rippleColor));
      }
    }
    chip.setTextColor(active ? theme.onAccentText : theme.textPrimary);
  }

  private void styleCircleBtn(ImageButton btn, GlassTheme theme, int frost, int iconTint) {
    GlassSurfaceDrawable bg = glassDrawables.get(btn);
    if (bg == null) {
      bg = new GlassSurfaceDrawable(
          theme, frost, GlassSurfaceDrawable.SHAPE_OVAL, GlassSurfaceDrawable.STYLE_IDLE, 20f,
          density);
      RippleDrawable ripple =
          (RippleDrawable) GlassSurfaceDrawable.wrapRipple(bg, theme.rippleColor);
      glassDrawables.put(btn, bg);
      rippleDrawables.put(btn, ripple);
      btn.setBackground(ripple);
    } else {
      bg.updateTheme(theme, frost);
      RippleDrawable ripple = rippleDrawables.get(btn);
      if (ripple != null) {
        ripple.setColor(ColorStateList.valueOf(theme.rippleColor));
      }
    }
    btn.setImageTintList(ColorStateList.valueOf(iconTint));
  }

  private void stylePrimaryButton(Button btn, boolean danger, GlassTheme theme, int frost) {
    int style = danger ? GlassSurfaceDrawable.STYLE_DANGER : GlassSurfaceDrawable.STYLE_ACTIVE;
    GlassSurfaceDrawable bg = glassDrawables.get(btn);
    if (bg == null) {
      bg = new GlassSurfaceDrawable(
          theme, frost, GlassSurfaceDrawable.SHAPE_RECT, style, 18f, density);
      RippleDrawable ripple =
          (RippleDrawable) GlassSurfaceDrawable.wrapRipple(bg, theme.rippleColor);
      glassDrawables.put(btn, bg);
      rippleDrawables.put(btn, ripple);
      btn.setBackground(ripple);
    } else {
      bg.setStyle(style);
      bg.updateTheme(theme, frost);
      RippleDrawable ripple = rippleDrawables.get(btn);
      if (ripple != null) {
        ripple.setColor(ColorStateList.valueOf(theme.rippleColor));
      }
    }
    btn.setTextColor(theme.onAccentText);
  }

  private void styleSeekBar(SeekBar bar, int activeColor, int trackColor) {
    ColorStateList active = ColorStateList.valueOf(activeColor);
    bar.setProgressTintList(active);
    bar.setThumbTintList(active);
    bar.setProgressBackgroundTintList(ColorStateList.valueOf(trackColor));
  }

  private void styleSwitch(Switch sw, GlassTheme theme) {
    sw.setTextColor(theme.textPrimary);
    int[][] states = {
        new int[] {android.R.attr.state_checked},
        new int[] {-android.R.attr.state_checked}
    };
    int[] thumbColors = {
        theme.accent,
        theme.isLight ? 0xFFFFFFFF : 0xFFD4E0EE
    };
    int[] trackColors = {
        GlassTheme.withAlpha(theme.accent, theme.isLight ? 125 : 115),
        theme.trackBg
    };
    sw.setThumbTintList(new ColorStateList(states, thumbColors));
    sw.setTrackTintList(new ColorStateList(states, trackColors));
  }

  private void tickHaptic(View v) {
    if (v != null && GlassPreferences.isHapticsEnabled(this)) {
      v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }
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
    lastBoostSnapshot = result;
    int percent = result[NativeBridge.BOOST_PERCENT];
    tvBoostVal.setText(NativeBridge.nativeFormatBoostLabel(percent));
    tvBoostVal.setTextColor(boostLabelColor(result[NativeBridge.BOOST_LABEL_COLOR]));
    int active = result[NativeBridge.BOOST_ACTIVE_CHIP];
    styleChip(chipBoost100, active == 100, activeTheme, frostPercent);
    styleChip(chipBoost150, active == 150, activeTheme, frostPercent);
    styleChip(chipBoost200, active == 200, activeTheme, frostPercent);
    styleChip(chipBoost300, active == 300, activeTheme, frostPercent);
    tvBoostHint.setText(UiRes.boostHintTextRes(result[NativeBridge.BOOST_HINT_CODE]));
    tvBoostHint.setTextColor(boostHintColor(result[NativeBridge.BOOST_HINT_COLOR]));
  }

  private int boostLabelColor(int code) {
    return code == 2 ? activeTheme.accentRed
        : code == 1 ? activeTheme.accentAmber
                    : activeTheme.accent;
  }

  private int boostHintColor(int code) {
    return code == 2 ? activeTheme.accentRed
        : code == 1 ? activeTheme.accentAmber
                    : activeTheme.textSecondary;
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

    // Sync glass preferences if changed externally
    GlassTheme savedTheme = GlassPreferences.getTheme(this);
    int savedFrost = GlassPreferences.getFrostPercent(this);
    if (!savedTheme.id.equals(activeTheme.id) || savedFrost != frostPercent) {
      activeTheme = savedTheme;
      frostPercent = savedFrost;
      pendingFrostValue = savedFrost;
      seekFrost.setProgress(savedFrost);
      tvFrostVal.setText(NativeBridge.nativeFormatPercent(savedFrost));
      applyGlassTheme(activeTheme, frostPercent);
    }
    updatePanelBlurHint();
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
    if (frostUpdatePending && seekFrost != null) {
      seekFrost.removeCallbacks(sendFrostRunnable);
      frostUpdatePending = false;
      GlassPreferences.setFrostPercent(this, pendingFrostValue);
      FloatingVolumeService.notifySettingsUpdated(this);
    }
    try {
      unregisterReceiver(updateReceiver);
    } catch (Exception ignored) {
    }
    super.onPause();
  }

  @Override
  protected void onStop() {
    if (activeTheme != null) {
      AppIconManager.applyIconForTheme(getApplicationContext(), activeTheme.id);
    }
    super.onStop();
  }

  @Override
  protected void onDestroy() {
    if (mainScroll != null) {
      mainScroll.removeOnLayoutChangeListener(layoutOffsetListener);
      mainScroll.getViewTreeObserver().removeOnScrollChangedListener(scrollBlurListener);
    }
    if (glassBackdrop != null) {
      glassBackdrop.removeOnLayoutChangeListener(layoutOffsetListener);
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurEnabledListener != null) {
      WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
      if (wm != null) {
        wm.removeCrossWindowBlurEnabledListener(blurEnabledListener);
      }
      blurEnabledListener = null;
    }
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
      StreamRow row = new StreamRow(stream, label, bar, percent, down, up);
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
        tickHaptic(v);
        NativeBridge.nativeMainAdjustRow(stream, -1);
        refreshStreamSlider(stream);
      });
      up.setOnClickListener(v -> {
        tickHaptic(v);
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
    styleChip(modeBubble, bubble, activeTheme, frostPercent);
    styleChip(modePill, !bubble, activeTheme, frostPercent);
  }

  private void refreshServiceStatus() {
    applyStatusSnapshot(NativeBridge.nativeMainStatus(Settings.canDrawOverlays(this)));
  }

  private void applyStatusSnapshot(int[] status) {
    lastStatusSnapshot = status;
    boolean running = status[NativeBridge.STATUS_RUNNING] != 0;
    tvStatusBadge.setText(UiRes.statusBadgeTextRes(running));
    tvStatusBadge.setTextColor(running ? activeTheme.accentGreen : activeTheme.textSecondary);
    if (statusBadgeGlass == null) {
      statusBadgeGlass = new GlassSurfaceDrawable(
          activeTheme, frostPercent, GlassSurfaceDrawable.SHAPE_RECT,
          GlassSurfaceDrawable.STYLE_IDLE, 13f, density);
      tvStatusBadge.setBackground(statusBadgeGlass);
    } else {
      statusBadgeGlass.updateTheme(activeTheme, frostPercent);
    }
    tvPermissionHint.setText(UiRes.statusHintRes(status[NativeBridge.STATUS_HINT_CODE]));
    btnToggleOverlay.setText(UiRes.statusButtonRes(status[NativeBridge.STATUS_BUTTON_CODE]));
    stylePrimaryButton(btnToggleOverlay, status[NativeBridge.STATUS_DANGER] != 0,
        activeTheme, frostPercent);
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
