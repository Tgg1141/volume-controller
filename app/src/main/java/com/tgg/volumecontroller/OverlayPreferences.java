package com.tgg.volumecontroller;

import android.content.Context;

final class OverlayPreferences {
  private static final String PREFERENCES_NAME = "volume_controller_prefs";
  private static final String TOP_SLIDER_DIM_DELAY_SECONDS = "top_slider_dim_delay_seconds";

  private OverlayPreferences() {}

  static int getTopSliderDimDelaySeconds(Context context) {
    int saved = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        .getInt(TOP_SLIDER_DIM_DELAY_SECONDS, 2);
    return saved == 5 ? 5 : 2;
  }

  static void setTopSliderDimDelaySeconds(Context context, int seconds) {
    int normalized = seconds == 5 ? 5 : 2;
    context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        .edit()
        .putInt(TOP_SLIDER_DIM_DELAY_SECONDS, normalized)
        .apply();
  }
}
