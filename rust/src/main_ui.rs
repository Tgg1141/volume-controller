use crate::audio::StreamState;
use crate::boost::{clamp_percent, format_label};
pub use crate::floating::boost_color_code;
use std::collections::HashMap;

pub fn format_percent(percent: i32) -> String {
    format!("{percent}%")
}

#[derive(Clone, Debug)]
pub struct MainUiState {
    pub current_boost: i32,
    pub boost_ok: bool,
    pub last_opacity_label: i32,
    row_last: HashMap<i32, (i32, i32)>,
}
impl MainUiState {
    pub fn new(saved_opacity: i32) -> Self {
        Self {
            current_boost: 100,
            boost_ok: true,
            last_opacity_label: saved_opacity,
            row_last: HashMap::new(),
        }
    }
    pub fn reset_rows(&mut self) {
        self.row_last.clear();
    }
}
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct BoostUi {
    pub percent: i32,
    pub ok: bool,
    pub label: String,
    pub label_color: i32,
    pub active_chip_percent: i32,
    pub hint_code: i32,
    pub hint_color: i32,
}
pub fn boost_snapshot(percent: i32, ok: bool, running: bool) -> BoostUi {
    let percent = clamp_percent(percent);
    let label_color = if !ok || percent > 250 {
        2
    } else if percent > 100 {
        1
    } else {
        0
    };
    let hint_code = if !ok && percent > 100 {
        2
    } else if percent > 100 && !running {
        1
    } else {
        0
    };
    let hint_color = if hint_code == 2 {
        2
    } else if hint_code == 1 {
        1
    } else {
        0
    };
    let active = if [100, 150, 200, 300].contains(&percent) {
        percent
    } else {
        0
    };
    BoostUi {
        percent,
        ok,
        label: format_label(percent),
        label_color,
        active_chip_percent: active,
        hint_code,
        hint_color,
    }
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct StatusUi {
    pub running: bool,
    pub hint_code: i32,
    pub button_text_code: i32,
    pub danger: bool,
}
pub fn status_snapshot(running: bool, has_overlay_permission: bool) -> StatusUi {
    if running {
        StatusUi {
            running,
            hint_code: 0,
            button_text_code: 2,
            danger: true,
        }
    } else if has_overlay_permission {
        StatusUi {
            running,
            hint_code: 1,
            button_text_code: 0,
            danger: false,
        }
    } else {
        StatusUi {
            running,
            hint_code: 2,
            button_text_code: 1,
            danger: false,
        }
    }
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct RowUi {
    pub min: i32,
    pub max: i32,
    pub current: i32,
    pub percent: i32,
    pub progress: i32,
    pub seek_max: i32,
    pub update_progress: bool,
    pub update_percent: bool,
}
impl MainUiState {
    pub fn row_snapshot(&mut self, stream: i32, state: StreamState, seeking: bool) -> RowUi {
        let progress = (state.current - state.min).max(0);
        let old = self.row_last.get(&stream).copied();
        let up_pct = old.map(|x| x.1 != state.percent).unwrap_or(true);
        let up_progress = !seeking && old.map(|x| x.0 != progress).unwrap_or(true);
        if !seeking || old.is_none() {
            self.row_last.insert(stream, (progress, state.percent));
        } else if up_pct {
            self.row_last
                .insert(stream, (old.unwrap().0, state.percent));
        }
        RowUi {
            min: state.min,
            max: state.max,
            current: state.current,
            percent: state.percent,
            progress,
            seek_max: (state.max - state.min).max(1),
            update_progress: up_progress,
            update_percent: up_pct,
        }
    }
    pub fn record_seek(&mut self, stream: i32, progress: i32, percent: i32) -> bool {
        let old = self.row_last.get(&stream).copied();
        let changed = old.map(|x| x.1 != percent).unwrap_or(true);
        self.row_last.insert(stream, (progress, percent));
        changed
    }
    pub fn opacity_changed(&mut self, progress: i32) -> (i32, bool) {
        let value = (30 + progress).clamp(30, 100);
        let changed = value != self.last_opacity_label;
        if changed {
            self.last_opacity_label = value;
        }
        (value, changed)
    }
}
pub fn active_stream_changed(old: i32, new: i32) -> bool {
    old != new
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn boost_status_and_row_caches() {
        assert_eq!(format_percent(73), "73%");
        let mut ui = MainUiState::new(90);
        let b = boost_snapshot(150, true, false);
        assert_eq!(b.label_color, 1);
        assert_eq!(b.hint_code, 1);
        assert_eq!(b.active_chip_percent, 150);
        assert_eq!(boost_snapshot(300, false, true).label_color, 2);
        assert_eq!(status_snapshot(false, false).button_text_code, 1);
        let s = StreamState::new(3, 0, 15, 7);
        assert!(ui.row_snapshot(3, s, false).update_progress);
        assert!(!ui.row_snapshot(3, s, false).update_percent);
        let (v, changed) = ui.opacity_changed(70);
        assert_eq!(v, 100);
        assert!(changed);
        assert!(!ui.opacity_changed(70).1);
        let unsupported = boost_snapshot(200, false, true);
        assert_eq!(unsupported.hint_code, 2);
        assert_eq!(unsupported.hint_color, 2);
        assert_eq!(status_snapshot(true, false).button_text_code, 2);
        assert!(status_snapshot(true, true).danger);
        assert_eq!(status_snapshot(false, true).hint_code, 1);
        let seeking = ui.row_snapshot(3, StreamState::new(3, 0, 15, 9), true);
        assert!(!seeking.update_progress);
        assert!(seeking.update_percent);
    }
}
