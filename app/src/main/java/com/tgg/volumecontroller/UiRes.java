package com.tgg.volumecontroller;

public final class UiRes {
  private UiRes() {}
  public static int streamLabelRes(int code) {
    switch (code) {
      case 0:
        return R.string.stream_media;
      case 1:
        return R.string.stream_ring;
      case 2:
        return R.string.stream_alarm;
      case 3:
        return R.string.stream_notification;
      case 4:
        return R.string.stream_voice_call;
      default:
        return R.string.stream_default;
    }
  }
  public static int boostLabelColorRes(int code) {
    return code == 2 ? R.color.accent_red : code == 1 ? R.color.accent_amber : R.color.accent;
  }
  public static int boostHintTextRes(int code) {
    return code == 2 ? R.string.boost_unsupported
        : code == 1  ? R.string.boost_bg_hint
                     : R.string.boost_warning;
  }
  public static int boostHintColorRes(int code) {
    return code == 2 ? R.color.accent_red
        : code == 1  ? R.color.accent_amber
                     : R.color.text_secondary;
  }
  public static int statusHintRes(int code) {
    return code == 2 ? R.string.hint_need_perm
        : code == 1  ? R.string.hint_ready
                     : R.string.hint_running;
  }
  public static int statusButtonRes(int code) {
    return code == 2 ? R.string.btn_stop_overlay
        : code == 1  ? R.string.btn_grant_and_start
                     : R.string.btn_start_overlay;
  }
  public static int statusBadgeTextRes(boolean running) {
    return running ? R.string.status_running : R.string.status_stopped;
  }
  public static int statusBadgeColorRes(boolean running) {
    return running ? R.color.accent_green : R.color.text_secondary;
  }
  public static int panelBoostColorRes(int code) {
    return code == 3 ? R.color.text_secondary
        : code == 2  ? R.color.accent_red
        : code == 1  ? R.color.accent_amber
                     : R.color.accent;
  }
}
