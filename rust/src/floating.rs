use crate::audio::StreamState;
use crate::boost::{clamp_percent, MIN_BOOST};
use crate::prefs::{STREAM_ALARM, STREAM_MUSIC, STREAM_RING};

pub const AUTO_COLLAPSE_MS: i32 = 8000;
pub const SNAP_ANIMATION_MS: i32 = 160;
pub const HOLD_INITIAL_DELAY_MS: i32 = 350;
pub const HOLD_REPEAT_INTERVAL_MS: i32 = 110;
pub const HIDE_THRESHOLD_DP: i32 = 8;
pub const EDGE_TOUCH_ZONE_DP: i32 = 20;
pub const PEEK_PILL_DP: i32 = 14;
pub const PEEK_BUBBLE_DP: i32 = 16;
pub const MIN_Y_DP: i32 = 24;
pub const TOP_SLIDER_ZONE_DP: i32 = 48;
pub const DEFAULT_Y_DP: i32 = 80;
pub const PANEL_MIN_EDGE_DP: i32 = 8;
pub const PANEL_MIN_Y_DP: i32 = 32;
pub const PANEL_WIDTH_DP: i32 = 250;
pub const UPDATE_ANCHOR_PCT: u8 = 1;
pub const UPDATE_ANCHOR_MUTED: u8 = 2;
pub const UPDATE_PANEL_MUTED: u8 = 4;
pub const UPDATE_PANEL_STREAM: u8 = 8;
pub const UPDATE_PANEL_PCT: u8 = 16;
pub const UPDATE_PANEL_RANGE: u8 = 32;
pub const UPDATE_PANEL_PROGRESS: u8 = 64;
pub const UPDATE_PANEL_BOOST: u8 = 128;

pub fn java_round(value: f32) -> i32 {
    (value + 0.5).floor() as i32
}
pub fn dp(density: f32, value: i32) -> i32 {
    java_round(value as f32 * density)
}
pub fn peek_px(pill: bool, density: f32) -> i32 {
    dp(density, if pill { PEEK_PILL_DP } else { PEEK_BUBBLE_DP })
}
pub fn anchor_target_x(
    pill: bool,
    on_right: bool,
    hidden: bool,
    view_w: i32,
    screen_w: i32,
    density: f32,
) -> i32 {
    if hidden {
        let peek = peek_px(pill, density);
        if on_right {
            screen_w - peek
        } else {
            -(view_w - peek)
        }
    } else if on_right {
        (screen_w - view_w - dp(density, 4)).max(0)
    } else {
        dp(density, 4)
    }
}
pub fn top_slider_target_x(view_w: i32, screen_w: i32) -> i32 {
    ((screen_w - view_w) / 2).max(0)
}
pub fn initial_y(screen_h: i32, view_h: i32, density: f32, saved_y: i32) -> i32 {
    let min = dp(density, MIN_Y_DP);
    let max = (screen_h - view_h - min).max(min);
    saved_y.clamp(min, max)
}
pub fn default_y(screen_h: i32, view_h: i32, density: f32) -> i32 {
    dp(density, DEFAULT_Y_DP).max((screen_h - view_h) / 2)
}
pub fn opacity_alpha(percent: i32, hidden: bool) -> f32 {
    let base = percent.clamp(30, 100) as f32 / 100.0;
    if hidden {
        0.35f32.max(base * 0.55)
    } else {
        base
    }
}

#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct DragState {
    pub start_x: i32,
    pub start_y: i32,
    pub touch_x: f32,
    pub touch_y: f32,
    pub dragged: bool,
}
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct DragMoveResult {
    pub dragged: bool,
    pub drag_started: bool,
    pub x: i32,
    pub y: i32,
    pub moved: bool,
}
impl DragState {
    pub fn down(&mut self, x: i32, y: i32, raw_x: f32, raw_y: f32) {
        self.start_x = x;
        self.start_y = y;
        self.touch_x = raw_x;
        self.touch_y = raw_y;
        self.dragged = false;
    }
    pub fn move_to(
        &mut self,
        raw_x: f32,
        raw_y: f32,
        view_w: i32,
        view_h: i32,
        screen_w: i32,
        screen_h: i32,
        density: f32,
        touch_slop: f32,
        pill: bool,
    ) -> DragMoveResult {
        let dx = java_round(raw_x - self.touch_x);
        let dy = java_round(raw_y - self.touch_y);
        let started =
            !self.dragged && (dx.abs() as f32 > touch_slop || dy.abs() as f32 > touch_slop);
        if started {
            self.dragged = true;
        }
        if !self.dragged {
            return DragMoveResult {
                x: self.start_x,
                y: self.start_y,
                ..Default::default()
            };
        }
        let peek = peek_px(pill, density);
        let x = (self.start_x + dx).clamp(-(view_w - peek), screen_w - peek);
        let min_y = dp(density, MIN_Y_DP);
        let max_y = (screen_h - view_h - min_y).max(min_y);
        let y = (self.start_y + dy).clamp(min_y, max_y);
        DragMoveResult {
            dragged: true,
            drag_started: started,
            x,
            y,
            moved: x != self.start_x || y != self.start_y,
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct SnapDecision {
    pub on_right: bool,
    pub hidden: bool,
}
pub fn snap_decision(
    from_x: i32,
    release_raw_x: f32,
    view_w: i32,
    screen_w: i32,
    density: f32,
) -> SnapDecision {
    let hide_left = from_x <= -dp(density, HIDE_THRESHOLD_DP)
        || release_raw_x <= dp(density, EDGE_TOUCH_ZONE_DP) as f32;
    let hide_right = from_x + view_w >= screen_w + dp(density, HIDE_THRESHOLD_DP)
        || release_raw_x >= (screen_w - dp(density, EDGE_TOUCH_ZONE_DP)) as f32;
    if hide_left {
        SnapDecision {
            on_right: false,
            hidden: true,
        }
    } else if hide_right {
        SnapDecision {
            on_right: true,
            hidden: true,
        }
    } else {
        SnapDecision {
            on_right: from_x + view_w / 2 >= screen_w / 2,
            hidden: false,
        }
    }
}
pub fn panel_position(
    on_right: bool,
    anchor_x: i32,
    anchor_y: i32,
    anchor_w: i32,
    anchor_h: i32,
    panel_w: i32,
    panel_h: i32,
    screen_w: i32,
    screen_h: i32,
    density: f32,
) -> (i32, i32) {
    let edge = dp(density, PANEL_MIN_EDGE_DP);
    let x = if on_right {
        (anchor_x - panel_w - edge).max(edge)
    } else {
        (anchor_x + anchor_w + edge).min(screen_w - panel_w - edge)
    };
    let y = anchor_y + anchor_h / 2 - panel_h / 2;
    let min = dp(density, PANEL_MIN_Y_DP);
    let max = (screen_h - panel_h - min).max(min);
    (x, y.clamp(min, max))
}
pub fn boost_color_code(ok: bool, percent: i32) -> i32 {
    if !ok {
        3
    } else if percent > 250 {
        2
    } else if percent > 100 {
        1
    } else {
        0
    }
}
pub fn mode_changed(old_mode: &str, new_mode: &str) -> bool {
    old_mode != new_mode
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct PanelBoostUi {
    pub percent: i32,
    pub ok: bool,
    pub color_code: i32,
}
pub fn panel_boost_label(percent: i32, ok: bool) -> String {
    if ok {
        crate::main_ui::format_percent(clamp_percent(percent))
    } else {
        "N/A".to_owned()
    }
}
impl PanelBoostUi {
    pub fn new(percent: i32, ok: bool) -> Self {
        let percent = clamp_percent(percent);
        Self {
            percent,
            ok,
            color_code: boost_color_code(ok, percent),
        }
    }
}

#[derive(Clone, Debug)]
pub struct FloatingState {
    pub panel_open: bool,
    pub active_stream: i32,
    pub is_user_seeking: bool,
    pub is_user_seeking_boost: bool,
    pub boost_percent: i32,
    pub last_anchor_pct: i32,
    pub last_anchor_muted: i32,
    pub last_panel_stream: i32,
    pub last_panel_pct: i32,
    pub last_panel_muted: i32,
    pub last_panel_range: i32,
    pub last_panel_progress: i32,
    pub last_panel_boost: i32,
    pub current: Option<StreamState>,
}
impl Default for FloatingState {
    fn default() -> Self {
        Self::new()
    }
}
impl FloatingState {
    pub fn new() -> Self {
        Self {
            panel_open: false,
            active_stream: STREAM_MUSIC,
            is_user_seeking: false,
            is_user_seeking_boost: false,
            boost_percent: MIN_BOOST,
            last_anchor_pct: -1,
            last_anchor_muted: -1,
            last_panel_stream: -1,
            last_panel_pct: -1,
            last_panel_muted: -1,
            last_panel_range: -1,
            last_panel_progress: -1,
            last_panel_boost: -1,
            current: None,
        }
    }
    pub fn current_pct(&self) -> i32 {
        self.current.map(|s| s.percent).unwrap_or(0)
    }
    pub fn current_muted(&self) -> bool {
        self.current.map(|s| s.muted).unwrap_or(true)
    }
    pub fn current_stream(&self) -> i32 {
        self.current.map(|s| s.stream).unwrap_or(self.active_stream)
    }
    pub fn current_range(&self) -> i32 {
        self.current.map(|s| (s.max - s.min).max(1)).unwrap_or(1)
    }
    pub fn current_progress(&self) -> i32 {
        self.current
            .map(|s| (s.current - s.min).max(0))
            .unwrap_or(0)
    }
    pub fn panel_boost_ui(&self, ok: bool) -> PanelBoostUi {
        PanelBoostUi::new(self.boost_percent, ok)
    }
    pub fn mark_panel_opening(&mut self) {
        self.panel_open = true;
        self.reset_panel_caches();
    }
    pub fn panel_closed(&mut self) {
        self.panel_open = false;
        self.reset_panel_caches();
        self.is_user_seeking_boost = false;
    }
    pub fn reset_anchor_caches(&mut self) {
        self.last_anchor_pct = -1;
        self.last_anchor_muted = -1;
    }
    pub fn reset_panel_caches(&mut self) {
        self.last_panel_stream = -1;
        self.last_panel_pct = -1;
        self.last_panel_muted = -1;
        self.last_panel_range = -1;
        self.last_panel_progress = -1;
        self.last_panel_boost = -1;
    }
    pub fn update_all_displays(&mut self, state: StreamState, boost_supported: bool) -> u8 {
        self.current = Some(state);
        let mut bits = 0;
        if state.percent != self.last_anchor_pct {
            bits |= UPDATE_ANCHOR_PCT;
            self.last_anchor_pct = state.percent;
        }
        let muted = if state.muted { 1 } else { 0 };
        if muted != self.last_anchor_muted {
            bits |= UPDATE_ANCHOR_MUTED;
            self.last_anchor_muted = muted;
        }
        if self.panel_open {
            if muted != self.last_panel_muted {
                bits |= UPDATE_PANEL_MUTED;
                self.last_panel_muted = muted;
            }
            if state.stream != self.last_panel_stream {
                bits |= UPDATE_PANEL_STREAM;
                self.last_panel_stream = state.stream;
            }
            if state.percent != self.last_panel_pct {
                bits |= UPDATE_PANEL_PCT;
                self.last_panel_pct = state.percent;
            }
            if !self.is_user_seeking {
                let range = (state.max - state.min).max(1);
                if range != self.last_panel_range {
                    bits |= UPDATE_PANEL_RANGE;
                    self.last_panel_range = range;
                }
                let progress = (state.current - state.min).max(0);
                if progress != self.last_panel_progress {
                    bits |= UPDATE_PANEL_PROGRESS;
                    self.last_panel_progress = progress;
                }
            }
            if !self.is_user_seeking_boost && self.boost_percent != self.last_panel_boost {
                bits |= UPDATE_PANEL_BOOST;
                self.last_panel_boost = self.boost_percent;
            }
        }
        let _ = boost_supported;
        bits
    }
}

pub fn allowed_stream(stream: i32) -> i32 {
    if [STREAM_MUSIC, STREAM_RING, STREAM_ALARM].contains(&stream) {
        stream
    } else {
        STREAM_MUSIC
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn geometry_and_alpha() {
        assert_eq!(dp(1.5, 16), 24);
        assert_eq!(dp(1.1, 5), 6);
        assert_eq!(anchor_target_x(false, true, false, 40, 100, 1.0), 56);
        assert_eq!(anchor_target_x(true, true, true, 40, 100, 1.0), 86);
        assert_eq!(anchor_target_x(false, false, true, 40, 100, 1.0), -24);
        assert_eq!(opacity_alpha(50, true), 0.35);
        assert_eq!(opacity_alpha(80, false), 0.8);
        assert_eq!(initial_y(300, 80, 1.0, 500), 196);
        assert_eq!(
            panel_position(true, 200, 100, 40, 40, 100, 81, 400, 400, 1.0),
            (92, 80)
        );
    }
    #[test]
    fn drag_and_snap_edges() {
        let mut d = DragState::default();
        d.down(10, 50, 10.0, 50.0);
        assert!(
            !d.move_to(20.0, 50.0, 40, 40, 100, 200, 1.0, 10.0, false)
                .dragged
        );
        let r = d.move_to(21.0, 51.0, 40, 40, 100, 200, 1.0, 10.0, false);
        assert!(r.drag_started);
        assert_eq!(r.x, 21);
        assert_eq!(
            snap_decision(-8, 50.0, 40, 100, 1.0),
            SnapDecision {
                on_right: false,
                hidden: true
            }
        );
        assert_eq!(
            snap_decision(20, 80.0, 40, 100, 1.0),
            SnapDecision {
                on_right: true,
                hidden: true
            }
        );
        assert_eq!(
            snap_decision(30, 90.0, 40, 100, 1.0),
            SnapDecision {
                on_right: true,
                hidden: true
            }
        );
        assert_eq!(
            snap_decision(30, 50.0, 40, 100, 1.0),
            SnapDecision {
                on_right: true,
                hidden: false
            }
        );
    }
    #[test]
    fn display_cache_and_panel_flags() {
        let mut f = FloatingState::new();
        let s = StreamState::new(3, 0, 15, 5);
        let b = f.update_all_displays(s, true);
        assert_eq!(b, UPDATE_ANCHOR_PCT | UPDATE_ANCHOR_MUTED);
        assert_eq!(f.update_all_displays(s, true), 0);
        f.mark_panel_opening();
        let b = f.update_all_displays(s, true);
        assert_eq!(
            b & (UPDATE_PANEL_MUTED
                | UPDATE_PANEL_STREAM
                | UPDATE_PANEL_PCT
                | UPDATE_PANEL_RANGE
                | UPDATE_PANEL_PROGRESS
                | UPDATE_PANEL_BOOST),
            UPDATE_PANEL_MUTED
                | UPDATE_PANEL_STREAM
                | UPDATE_PANEL_PCT
                | UPDATE_PANEL_RANGE
                | UPDATE_PANEL_PROGRESS
                | UPDATE_PANEL_BOOST
        );
    }
    #[test]
    fn panel_boost_colors() {
        assert_eq!(panel_boost_label(150, true), "150%");
        assert_eq!(panel_boost_label(150, false), "N/A");
        assert_eq!(PanelBoostUi::new(100, true).color_code, 0);
        assert_eq!(PanelBoostUi::new(150, true).color_code, 1);
        assert_eq!(PanelBoostUi::new(251, true).color_code, 2);
        assert_eq!(PanelBoostUi::new(200, false).color_code, 3);
    }
}
