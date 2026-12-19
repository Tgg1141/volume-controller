use crate::boost::{clamp_percent as clamp_boost, MAX_BOOST, MIN_BOOST};

pub const PREF_NAME: &str = "volume_controller_prefs";
pub const MODE_BUBBLE: &str = "bubble";
pub const MODE_PILL: &str = "pill";
pub const STREAM_MUSIC: i32 = 3;
pub const STREAM_RING: i32 = 2;
pub const STREAM_ALARM: i32 = 4;
pub const STREAM_NOTIFICATION: i32 = 5;
pub const STREAM_VOICE_CALL: i32 = 0;

const KEY_MODE: &str = "overlay_mode";
const KEY_OPACITY: &str = "overlay_opacity";
const KEY_SHOW_SYSTEM_UI: &str = "show_system_ui";
const KEY_AUTO_START: &str = "auto_start";
const KEY_SERVICE_ENABLED: &str = "service_enabled";
const KEY_ACTIVE_STREAM: &str = "active_stream";
const KEY_POS_Y: &str = "pos_y";
const KEY_ON_RIGHT: &str = "on_right";
const KEY_HIDDEN: &str = "is_hidden";
const KEY_TOP_SLIDER: &str = "top_slider";
const KEY_MUTE_RESTORE_PREFIX: &str = "mute_restore_";
const KEY_BOOST_PERCENT: &str = "boost_percent";

pub trait PrefsBackend {
    fn get_string(&self, key: &str) -> Option<String>;
    fn get_int(&self, key: &str, default: i32) -> i32;
    fn get_bool(&self, key: &str, default: bool) -> bool;
    fn put_string(&mut self, key: &str, value: &str);
    fn put_int(&mut self, key: &str, value: i32);
    fn put_bool(&mut self, key: &str, value: bool);
}

pub struct Prefs<B: PrefsBackend> {
    backend: B,
}

impl<B: PrefsBackend> Prefs<B> {
    pub fn new(backend: B) -> Self {
        Self { backend }
    }
    pub fn backend(&self) -> &B {
        &self.backend
    }
    pub fn backend_mut(&mut self) -> &mut B {
        &mut self.backend
    }
    pub fn into_backend(self) -> B {
        self.backend
    }

    pub fn get_mode(&self) -> String {
        self.backend
            .get_string(KEY_MODE)
            .unwrap_or_else(|| MODE_BUBBLE.into())
    }
    pub fn set_mode(&mut self, mode: &str) {
        self.backend.put_string(KEY_MODE, mode);
    }
    pub fn get_opacity_percent(&self) -> i32 {
        self.backend.get_int(KEY_OPACITY, 90).clamp(30, 100)
    }
    pub fn set_opacity_percent(&mut self, percent: i32) {
        self.backend.put_int(KEY_OPACITY, percent.clamp(30, 100));
    }
    pub fn is_show_system_ui(&self) -> bool {
        self.backend.get_bool(KEY_SHOW_SYSTEM_UI, false)
    }
    pub fn set_show_system_ui(&mut self, value: bool) {
        self.backend.put_bool(KEY_SHOW_SYSTEM_UI, value);
    }
    pub fn is_auto_start(&self) -> bool {
        self.backend.get_bool(KEY_AUTO_START, true)
    }
    pub fn set_auto_start(&mut self, value: bool) {
        self.backend.put_bool(KEY_AUTO_START, value);
    }
    pub fn is_service_enabled(&self) -> bool {
        self.backend.get_bool(KEY_SERVICE_ENABLED, false)
    }
    pub fn set_service_enabled(&mut self, value: bool) {
        self.backend.put_bool(KEY_SERVICE_ENABLED, value);
    }
    pub fn get_active_stream(&self) -> i32 {
        let stream = self.backend.get_int(KEY_ACTIVE_STREAM, STREAM_MUSIC);
        if [STREAM_MUSIC, STREAM_RING, STREAM_ALARM].contains(&stream) {
            stream
        } else {
            STREAM_MUSIC
        }
    }
    pub fn set_active_stream(&mut self, stream: i32) {
        self.backend.put_int(KEY_ACTIVE_STREAM, stream);
    }
    pub fn get_pos_y(&self, default: i32) -> i32 {
        self.backend.get_int(KEY_POS_Y, default)
    }
    pub fn is_on_right(&self) -> bool {
        self.backend.get_bool(KEY_ON_RIGHT, true)
    }
    pub fn is_hidden(&self) -> bool {
        self.backend.get_bool(KEY_HIDDEN, false)
    }
    pub fn is_top_slider(&self) -> bool {
        self.backend.get_bool(KEY_TOP_SLIDER, false)
    }
    pub fn save_position(&mut self, y: i32, on_right: bool, hidden: bool, top_slider: bool) {
        self.backend.put_int(KEY_POS_Y, y);
        self.backend.put_bool(KEY_ON_RIGHT, on_right);
        self.backend.put_bool(KEY_HIDDEN, hidden);
        self.backend.put_bool(KEY_TOP_SLIDER, top_slider);
    }
    pub fn get_mute_restore_volume(&self, stream: i32) -> i32 {
        self.backend
            .get_int(&format!("{KEY_MUTE_RESTORE_PREFIX}{stream}"), -1)
    }
    pub fn set_mute_restore_volume(&mut self, stream: i32, vol: i32) {
        self.backend
            .put_int(&format!("{KEY_MUTE_RESTORE_PREFIX}{stream}"), vol);
    }
    pub fn get_boost_percent(&self) -> i32 {
        self.backend
            .get_int(KEY_BOOST_PERCENT, MIN_BOOST)
            .clamp(MIN_BOOST, MAX_BOOST)
    }
    pub fn set_boost_percent(&mut self, percent: i32) {
        self.backend
            .put_int(KEY_BOOST_PERCENT, clamp_boost(percent));
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashMap;

    #[derive(Default, Clone)]
    struct Memory {
        strings: HashMap<String, String>,
        ints: HashMap<String, i32>,
        bools: HashMap<String, bool>,
    }
    impl PrefsBackend for Memory {
        fn get_string(&self, k: &str) -> Option<String> {
            self.strings.get(k).cloned()
        }
        fn get_int(&self, k: &str, d: i32) -> i32 {
            *self.ints.get(k).unwrap_or(&d)
        }
        fn get_bool(&self, k: &str, d: bool) -> bool {
            *self.bools.get(k).unwrap_or(&d)
        }
        fn put_string(&mut self, k: &str, v: &str) {
            self.strings.insert(k.into(), v.into());
        }
        fn put_int(&mut self, k: &str, v: i32) {
            self.ints.insert(k.into(), v);
        }
        fn put_bool(&mut self, k: &str, v: bool) {
            self.bools.insert(k.into(), v);
        }
    }
    #[test]
    fn defaults_clamps_and_keys_match_java() {
        let mut p = Prefs::new(Memory::default());
        assert_eq!(p.get_mode(), "bubble");
        assert_eq!(p.get_opacity_percent(), 90);
        p.set_opacity_percent(29);
        assert_eq!(p.backend().ints["overlay_opacity"], 30);
        p.backend_mut().ints.insert("overlay_opacity".into(), 500);
        assert_eq!(p.get_opacity_percent(), 100);
        assert!(!p.is_show_system_ui());
        assert!(p.is_auto_start());
        assert!(!p.is_service_enabled());
        assert_eq!(p.get_active_stream(), 3);
        assert_eq!(p.get_pos_y(123), 123);
        assert!(p.is_on_right());
        assert!(!p.is_hidden());
        assert_eq!(p.get_boost_percent(), 100);
        p.set_active_stream(5);
        assert_eq!(p.get_active_stream(), 3);
        p.backend_mut().ints.insert("active_stream".into(), 2);
        assert_eq!(p.get_active_stream(), 2);
        p.save_position(77, false, true, false);
        assert_eq!(p.backend().ints["pos_y"], 77);
        assert_eq!(p.backend().bools["on_right"], false);
        assert_eq!(p.backend().bools["is_hidden"], true);
        assert_eq!(p.backend().bools["top_slider"], false);
        p.set_mute_restore_volume(3, 8);
        assert_eq!(p.backend().ints["mute_restore_3"], 8);
        p.set_boost_percent(301);
        assert_eq!(p.backend().ints["boost_percent"], 300);
    }
}
