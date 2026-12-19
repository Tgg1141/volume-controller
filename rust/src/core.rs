use crate::android::{self, AndroidAudio, AndroidEnhancer, AndroidPrefs};
use crate::audio::{self, StreamState, VolumeController};
use crate::boost::{self, BoostController};
use crate::floating::{self, DragState, FloatingState, PanelBoostUi};
use crate::main_ui::{self, BoostUi, MainUiState, RowUi, StatusUi};
use crate::prefs::{Prefs, STREAM_MUSIC};
use jni::objects::{GlobalRef, JObject};
use jni::JNIEnv;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::Mutex;

pub fn jni_guard<T>(default: T, f: impl FnOnce() -> T) -> T {
    catch_unwind(AssertUnwindSafe(f)).unwrap_or(default)
}

pub struct FloatingRuntime {
    pub state: FloatingState,
    pub pill_mode: bool,
    pub active_stream: i32,
    pub show_system_ui: bool,
    pub opacity_percent: i32,
    pub boost_percent: i32,
    pub boost_ok: bool,
    pub panel_boost_ok: bool,
    pub anchor_x: i32,
    pub anchor_y: i32,
    pub anchor_w: i32,
    pub anchor_h: i32,
    pub screen_w: i32,
    pub screen_h: i32,
    pub density: f32,
    pub drag: DragState,
    pub on_right: bool,
    pub hidden: bool,
    pub top_slider: bool,
}
impl Default for FloatingRuntime {
    fn default() -> Self {
        Self {
            state: FloatingState::new(),
            pill_mode: false,
            active_stream: STREAM_MUSIC,
            show_system_ui: false,
            opacity_percent: 90,
            boost_percent: 100,
            boost_ok: true,
            panel_boost_ok: true,
            anchor_x: 0,
            anchor_y: 0,
            anchor_w: 0,
            anchor_h: 0,
            screen_w: 0,
            screen_h: 0,
            density: 1.0,
            drag: DragState::default(),
            on_right: true,
            hidden: false,
            top_slider: false,
        }
    }
}

pub struct AppCore {
    pub context: GlobalRef,
    pub prefs: Prefs<AndroidPrefs>,
    pub audio: VolumeController<AndroidAudio>,
    pub boost: BoostController<AndroidEnhancer>,
    pub service_running: bool,
    pub activity_visible: bool,
    pub main_ui: MainUiState,
    pub floating: FloatingRuntime,
}
static CORE: Mutex<Option<AppCore>> = Mutex::new(None);

pub fn with_core<R>(f: impl FnOnce(&mut AppCore) -> R) -> Option<R> {
    let mut g = CORE.lock().unwrap_or_else(|e| e.into_inner());
    g.as_mut().map(f)
}
pub fn native_init(env: &mut JNIEnv<'_>, context: JObject<'_>) {
    let mut slot = CORE.lock().unwrap_or_else(|e| e.into_inner());
    if slot.is_some() {
        return;
    }
    let Some(global) = android::global_ref(env, context) else {
        return;
    };
    let prefs = Prefs::new(AndroidPrefs::new(global.clone()));
    let audio = VolumeController::new(AndroidAudio::new(global.clone()));
    let boost = BoostController::new(AndroidEnhancer::new());
    let saved = prefs.get_opacity_percent();
    let c = AppCore {
        context: global,
        prefs,
        audio,
        boost,
        service_running: false,
        activity_visible: false,
        main_ui: MainUiState::new(saved),
        floating: FloatingRuntime::default(),
    };
    *slot = Some(c);
}

pub fn boost_ui(c: &AppCore) -> BoostUi {
    main_ui::boost_snapshot(
        c.main_ui.current_boost,
        c.main_ui.boost_ok,
        c.service_running,
    )
}
pub fn status_ui(c: &AppCore, permission: bool) -> StatusUi {
    main_ui::status_snapshot(c.service_running, permission)
}
pub fn boost_array(s: BoostUi) -> Vec<i32> {
    vec![
        s.percent,
        s.ok as i32,
        s.label_color,
        s.active_chip_percent,
        s.hint_code,
        s.hint_color,
    ]
}
pub fn status_array(s: StatusUi) -> Vec<i32> {
    vec![
        s.running as i32,
        s.hint_code,
        s.button_text_code,
        s.danger as i32,
    ]
}
pub fn row_array(r: RowUi) -> Vec<i32> {
    vec![
        r.min,
        r.max,
        r.current,
        r.percent,
        r.progress,
        r.seek_max,
        r.update_progress as i32,
        r.update_percent as i32,
    ]
}
pub fn stream_state(c: &mut AppCore, stream: i32) -> StreamState {
    c.audio.get_state(stream)
}
pub fn panel_boost_array(s: PanelBoostUi) -> Vec<i32> {
    vec![s.percent, s.ok as i32, s.color_code]
}

pub fn main_init(c: &mut AppCore) {
    let opacity = c.prefs.get_opacity_percent();
    c.main_ui = MainUiState::new(opacity);
    c.main_ui.current_boost = 100;
    c.main_ui.boost_ok = true;
}
pub fn main_row_state(c: &mut AppCore, stream: i32, seeking: bool) -> Vec<i32> {
    let s = c.audio.get_state(stream);
    row_array(c.main_ui.row_snapshot(stream, s, seeking))
}
pub fn main_seek(c: &mut AppCore, stream: i32, progress: i32) -> Vec<i32> {
    let min = c.audio.get_min(stream);
    let target = min.saturating_add(progress);
    c.audio.set_volume(stream, target, false);
    let max = c.audio.get_max(stream);
    let pct = audio::calc_percent(min, max, target);
    let update = c.main_ui.record_seek(stream, progress, pct);
    vec![pct, update as i32]
}
pub fn main_adjust_row(c: &mut AppCore, stream: i32, delta: i32) -> Vec<i32> {
    let show = c.prefs.is_show_system_ui();
    c.audio.adjust(stream, delta, show);
    main_row_state(c, stream, false)
}
pub fn main_sync_boost(c: &mut AppCore) -> Vec<i32> {
    c.main_ui.current_boost = c.prefs.get_boost_percent();
    if c.main_ui.current_boost > boost::MIN_BOOST {
        c.boost.reset_support_check();
        c.main_ui.boost_ok = c.boost.apply(c.main_ui.current_boost);
    } else {
        c.main_ui.boost_ok = true;
    }
    boost_array(boost_ui(c))
}
pub fn main_boost_slider_changed(c: &mut AppCore, progress: i32) -> Vec<i32> {
    c.main_ui.current_boost = boost::clamp_percent(boost::MIN_BOOST.saturating_add(progress));
    c.main_ui.boost_ok = c.boost.apply(c.main_ui.current_boost);
    boost_array(boost_ui(c))
}
pub fn main_boost_slider_stopped(c: &mut AppCore) {
    c.prefs.set_boost_percent(c.main_ui.current_boost);
}
pub fn main_boost_preset(c: &mut AppCore, percent: i32) -> Vec<i32> {
    c.main_ui.current_boost = boost::clamp_percent(percent);
    c.prefs.set_boost_percent(c.main_ui.current_boost);
    c.boost.reset_support_check();
    c.main_ui.boost_ok = c.boost.apply(c.main_ui.current_boost);
    boost_array(boost_ui(c))
}
pub fn main_boost_snapshot(c: &AppCore) -> Vec<i32> {
    boost_array(boost_ui(c))
}
pub fn main_opacity_changed(c: &mut AppCore, progress: i32) -> Vec<i32> {
    let (v, changed) = c.main_ui.opacity_changed(progress);
    vec![v, changed as i32]
}
pub fn main_on_destroy(c: &mut AppCore) {
    if !c.service_running {
        c.boost.release();
    }
}

pub fn refresh_floating_prefs(c: &mut AppCore) {
    c.floating.active_stream = c.prefs.get_active_stream();
    c.floating.state.active_stream = c.floating.active_stream;
    c.floating.show_system_ui = c.prefs.is_show_system_ui();
    c.floating.opacity_percent = c.prefs.get_opacity_percent();
    c.floating.boost_percent = c.prefs.get_boost_percent();
    c.floating.state.boost_percent = c.floating.boost_percent;
}
pub fn reveal(c: &mut AppCore) -> (i32, i32, bool) {
    let f = &mut c.floating;
    let from = f.anchor_x;
    let w = if f.anchor_w > 0 {
        f.anchor_w
    } else {
        floating::dp(f.density, 54)
    };
    let x = if f.top_slider {
        floating::top_slider_target_x(w, f.screen_w)
    } else {
        floating::anchor_target_x(f.pill_mode, f.on_right, false, w, f.screen_w, f.density)
    };
    f.hidden = false;
    f.anchor_x = x;
    c.prefs.save_position(f.anchor_y, f.on_right, false, f.top_slider);
    (from, x, from != x)
}

pub fn floating_init(
    c: &mut AppCore,
    screen_w: i32,
    screen_h: i32,
    density: f32,
    view_w: i32,
    view_h: i32,
) -> Vec<i32> {
    refresh_floating_prefs(c);
    let f = &mut c.floating;
    f.screen_w = screen_w;
    f.screen_h = screen_h;
    f.density = if density > 0.0 { density } else { 1.0 };
    f.anchor_w = view_w;
    f.anchor_h = view_h;
    f.pill_mode = c.prefs.get_mode() == crate::prefs::MODE_PILL;
    if f.boost_percent > boost::MIN_BOOST {
        c.main_ui.current_boost = f.boost_percent;
        c.main_ui.boost_ok = c.boost.apply(f.boost_percent);
        f.boost_ok = c.main_ui.boost_ok;
        f.panel_boost_ok = f.boost_ok;
    }
    f.on_right = c.prefs.is_on_right();
    f.hidden = c.prefs.is_hidden();
    f.top_slider = c.prefs.is_top_slider();
    let default = floating::default_y(screen_h, view_h, f.density);
    let saved = c.prefs.get_pos_y(default);
    f.anchor_y = if f.top_slider {
        floating::dp(f.density, floating::MIN_Y_DP)
    } else {
        floating::initial_y(screen_h, view_h, f.density, saved)
    };
    f.anchor_x = anchor_target_x(f, view_w);
    f.state = FloatingState::new();
    f.state.active_stream = f.active_stream;
    f.state.boost_percent = f.boost_percent;
    f.state.panel_open = false;
    vec![f.anchor_x, f.anchor_y, f.hidden as i32, f.on_right as i32]
}
pub fn floating_reload(c: &mut AppCore) -> Vec<i32> {
    let was_pill = c.floating.pill_mode;
    refresh_floating_prefs(c);
    c.main_ui.current_boost = c.floating.boost_percent;
    c.main_ui.boost_ok = c.boost.apply(c.floating.boost_percent);
    c.floating.boost_ok = c.main_ui.boost_ok;
    c.floating.panel_boost_ok = c.main_ui.boost_ok;
    let is_pill = c.prefs.get_mode() == crate::prefs::MODE_PILL;
    vec![(was_pill != is_pill) as i32]
}
pub fn floating_config(
    c: &mut AppCore,
    screen_w: i32,
    screen_h: i32,
    view_w: i32,
    view_h: i32,
) -> Vec<i32> {
    let f = &mut c.floating;
    f.screen_w = screen_w;
    f.screen_h = screen_h;
    f.anchor_w = view_w;
    f.anchor_h = view_h;
    let min = floating::dp(f.density, floating::MIN_Y_DP);
    let max = (screen_h - view_h - min).max(min);
    f.anchor_y = if f.top_slider { min } else { f.anchor_y.clamp(min, max) };
    f.anchor_x = anchor_target_x(f, view_w);
    vec![f.anchor_x, f.anchor_y, f.hidden as i32, f.on_right as i32]
}
pub fn floating_touch_move(
    c: &mut AppCore,
    raw_x: f32,
    raw_y: f32,
    view_w: i32,
    view_h: i32,
    touch_slop: f32,
) -> Vec<i32> {
    let f = &mut c.floating;
    f.anchor_w = view_w;
    f.anchor_h = view_h;
    let old_x = f.anchor_x;
    let old_y = f.anchor_y;
    let mut r = f.drag.move_to(
        raw_x,
        raw_y,
        view_w,
        view_h,
        f.screen_w,
        f.screen_h,
        f.density,
        touch_slop,
        f.pill_mode,
    );
    if r.dragged {
        r.moved = r.x != old_x || r.y != old_y;
        f.anchor_x = r.x;
        f.anchor_y = r.y;
    }
    vec![
        r.dragged as i32,
        r.drag_started as i32,
        r.x,
        r.y,
        r.moved as i32,
    ]
}
pub fn floating_touch_end(
    c: &mut AppCore,
    raw_x: f32,
    view_w: i32,
    view_h: i32,
    is_up: bool,
    has_click: bool,
) -> Vec<i32> {
    let f = &mut c.floating;
    f.anchor_w = view_w;
    f.anchor_h = view_h;
    let dragged = f.drag.dragged;
    let mut out = vec![0, 0, 0, 0, f.top_slider as i32];
    if dragged {
        let from = f.anchor_x;
        let snap = floating::snap_decision(from, raw_x, view_w, f.screen_w, f.density);
        f.on_right = snap.on_right;
        f.hidden = snap.hidden;
        let top_zone = floating::dp(f.density, floating::TOP_SLIDER_ZONE_DP);
        f.top_slider = !f.hidden && f.anchor_y <= top_zone;
        if f.top_slider {
            f.anchor_y = floating::dp(f.density, floating::MIN_Y_DP);
        }
        let to = anchor_target_x(f, view_w);
        f.anchor_x = to;
        c.prefs.save_position(f.anchor_y, f.on_right, f.hidden, f.top_slider);
        out = vec![(from != to) as i32, from, to, 0, f.top_slider as i32];
    } else if is_up && f.hidden {
        let from = f.anchor_x;
        f.hidden = false;
        let to = anchor_target_x(f, view_w);
        f.anchor_x = to;
        c.prefs.save_position(f.anchor_y, f.on_right, false, f.top_slider);
        out = vec![(from != to) as i32, from, to, 0, f.top_slider as i32];
    } else if is_up && has_click {
        out[3] = 1;
    }
    f.drag.dragged = false;
    out
}
pub fn floating_toggle(c: &mut AppCore) -> Vec<i32> {
    if c.floating.hidden {
        let (from, to, _animate) = reveal(c);
        vec![1, from, to]
    } else if c.floating.state.panel_open {
        vec![3, 0, 0]
    } else {
        vec![2, 0, 0]
    }
}
pub fn floating_hide(c: &mut AppCore) -> Vec<i32> {
    let f = &mut c.floating;
    if f.hidden {
        return vec![0, f.anchor_x, f.anchor_x];
    }
    let from = f.anchor_x;
    f.hidden = true;
    let to = floating::anchor_target_x(
        f.pill_mode,
        f.on_right,
        true,
        f.anchor_w,
        f.screen_w,
        f.density,
    );
    f.anchor_x = to;
    c.prefs.save_position(f.anchor_y, f.on_right, true, f.top_slider);
    vec![(from != to) as i32, from, to]
}
pub fn floating_is_top_slider(c: &AppCore) -> bool {
    c.prefs.is_top_slider()
}
pub fn floating_anchor_button(c: &mut AppCore, is_up: bool) -> Vec<i32> {
    if !c.floating.hidden {
        return vec![0, 0, 0, 0];
    }
    if !is_up {
        return vec![1, 0, 0, 0];
    }
    let (from, to, animate) = reveal(c);
    vec![1, animate as i32, from, to]
}
pub fn floating_step(c: &mut AppCore, delta: i32) {
    let stream = c.floating.active_stream;
    let show = c.floating.show_system_ui;
    c.audio.adjust(stream, delta, show);
}
pub fn floating_update(c: &mut AppCore) -> i32 {
    let stream = c.floating.active_stream;
    let state = c.audio.get_state(stream);
    let bits = c
        .floating
        .state
        .update_all_displays(state, c.boost.is_supported());
    if bits & floating::UPDATE_PANEL_BOOST != 0 {
        c.floating.panel_boost_ok = c.boost.is_supported();
    }
    bits as i32
}
pub fn floating_panel_boost_changed(c: &mut AppCore, progress: i32) -> Vec<i32> {
    let percent = boost::clamp_percent(boost::MIN_BOOST.saturating_add(progress));
    c.floating.boost_percent = percent;
    c.floating.state.boost_percent = percent;
    c.main_ui.current_boost = percent;
    c.floating.panel_boost_ok = c.boost.apply(percent);
    c.floating.boost_ok = c.floating.panel_boost_ok;
    c.floating.state.last_panel_boost = percent;
    panel_boost_array(PanelBoostUi::new(percent, c.floating.panel_boost_ok))
}
pub fn floating_panel_position(
    c: &AppCore,
    panel_h: i32,
    anchor_w: i32,
    anchor_h: i32,
) -> (i32, i32) {
    let f = &c.floating;
    let panel_w = floating::dp(f.density, floating::PANEL_WIDTH_DP);
    floating::panel_position(
        f.on_right, f.anchor_x, f.anchor_y, anchor_w, anchor_h, panel_w, panel_h, f.screen_w,
        f.screen_h, f.density,
    )
}

fn anchor_target_x(f: &FloatingRuntime, view_w: i32) -> i32 {
    if f.top_slider && !f.hidden {
        floating::top_slider_target_x(view_w, f.screen_w)
    } else {
        floating::anchor_target_x(
            f.pill_mode,
            f.on_right,
            f.hidden,
            view_w,
            f.screen_w,
            f.density,
        )
    }
}

#[cfg(test)]
mod tests {
    use super::jni_guard;

    #[test]
    fn ffi_guard_returns_default_after_panic_and_passes_values() {
        assert_eq!(jni_guard(7, || panic!("guarded panic")), 7);
        assert_eq!(jni_guard(7, || 9), 9);
    }
}
