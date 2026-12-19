use crate::prefs::{
    Prefs, PrefsBackend, STREAM_ALARM, STREAM_MUSIC, STREAM_NOTIFICATION, STREAM_RING,
    STREAM_VOICE_CALL,
};
use std::collections::HashMap;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct StreamState {
    pub stream: i32,
    pub min: i32,
    pub max: i32,
    pub current: i32,
    pub percent: i32,
    pub muted: bool,
}

impl StreamState {
    pub fn new(stream: i32, min: i32, max: i32, current: i32) -> Self {
        Self {
            stream,
            min,
            max,
            current,
            percent: calc_percent(min, max, current),
            muted: current <= min,
        }
    }
}

pub trait AudioBackend {
    fn sdk_int(&self) -> i32;
    fn get_stream_min_volume(&self, stream: i32) -> Result<i32, ()>;
    fn get_stream_max_volume(&self, stream: i32) -> Option<i32>;
    fn get_stream_volume(&self, stream: i32) -> Option<i32>;
    fn set_stream_volume(&mut self, stream: i32, index: i32, show_ui: bool) -> Result<(), ()>;
}

pub struct VolumeController<B: AudioBackend> {
    backend: B,
    min_cache: HashMap<i32, i32>,
    max_cache: HashMap<i32, i32>,
}
impl<B: AudioBackend> VolumeController<B> {
    pub fn new(backend: B) -> Self {
        Self {
            backend,
            min_cache: HashMap::new(),
            max_cache: HashMap::new(),
        }
    }
    pub fn backend(&self) -> &B {
        &self.backend
    }
    pub fn backend_mut(&mut self) -> &mut B {
        &mut self.backend
    }
    pub fn get_min(&mut self, stream: i32) -> i32 {
        if let Some(v) = self.min_cache.get(&stream) {
            return *v;
        }
        let v = if self.backend.sdk_int() >= 28 {
            self.backend.get_stream_min_volume(stream).unwrap_or(0)
        } else if stream == STREAM_VOICE_CALL {
            1
        } else {
            0
        };
        self.min_cache.insert(stream, v);
        v
    }
    pub fn get_max(&mut self, stream: i32) -> i32 {
        if let Some(v) = self.max_cache.get(&stream) {
            return *v;
        }
        let v = self
            .backend
            .get_stream_max_volume(stream)
            .unwrap_or(15)
            .max(1);
        self.max_cache.insert(stream, v);
        v
    }
    pub fn get_current(&self, stream: i32) -> i32 {
        self.backend.get_stream_volume(stream).unwrap_or(0)
    }
    pub fn get_state(&mut self, stream: i32) -> StreamState {
        let min = self.get_min(stream);
        let max = self.get_max(stream);
        let current = self.get_current(stream);
        StreamState::new(stream, min, max, current)
    }
    pub fn get_percent(&mut self, stream: i32) -> i32 {
        self.get_state(stream).percent
    }
    pub fn set_volume(&mut self, stream: i32, target: i32, show_ui: bool) {
        let min = self.get_min(stream);
        let max = self.get_max(stream);
        let _ = self
            .backend
            .set_stream_volume(stream, target.clamp(min, max), show_ui);
    }
    pub fn adjust(&mut self, stream: i32, delta: i32, show_ui: bool) {
        let cur = self.get_current(stream);
        self.set_volume(stream, cur.saturating_add(delta), show_ui);
    }
    pub fn toggle_mute<P: PrefsBackend>(
        &mut self,
        prefs: &mut Prefs<P>,
        stream: i32,
        show_ui: bool,
    ) -> bool {
        let min = self.get_min(stream);
        let max = self.get_max(stream);
        let cur = self.get_current(stream);
        if cur > min {
            prefs.set_mute_restore_volume(stream, cur);
            self.set_volume(stream, min, show_ui);
            true
        } else {
            let saved = prefs.get_mute_restore_volume(stream);
            let restore = if saved > min && saved <= max {
                saved
            } else {
                (min + 1).max(java_round(max as f32 * 0.5))
            };
            self.set_volume(stream, restore, show_ui);
            false
        }
    }
}

pub fn calc_percent(min: i32, max: i32, current: i32) -> i32 {
    let range = (max - min).max(1);
    (java_round(((current - min) as f32 * 100.0) / range as f32)).clamp(0, 100)
}
pub fn java_round(value: f32) -> i32 {
    (value + 0.5).floor() as i32
}
pub fn stream_label_code(stream: i32) -> i32 {
    match stream {
        STREAM_MUSIC => 0,
        STREAM_RING => 1,
        STREAM_ALARM => 2,
        STREAM_NOTIFICATION => 3,
        STREAM_VOICE_CALL => 4,
        _ => 5,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashMap;
    #[derive(Default)]
    struct Mock {
        sdk: i32,
        mins: HashMap<i32, Result<i32, ()>>,
        maxes: HashMap<i32, Option<i32>>,
        current: HashMap<i32, Option<i32>>,
        sets: Vec<(i32, i32, bool)>,
        fail_set: bool,
    }
    impl AudioBackend for Mock {
        fn sdk_int(&self) -> i32 {
            self.sdk
        }
        fn get_stream_min_volume(&self, s: i32) -> Result<i32, ()> {
            self.mins.get(&s).cloned().unwrap_or(Ok(0))
        }
        fn get_stream_max_volume(&self, s: i32) -> Option<i32> {
            self.maxes.get(&s).cloned().unwrap_or(Some(15))
        }
        fn get_stream_volume(&self, s: i32) -> Option<i32> {
            self.current.get(&s).cloned().unwrap_or(Some(0))
        }
        fn set_stream_volume(&mut self, s: i32, v: i32, b: bool) -> Result<(), ()> {
            self.sets.push((s, v, b));
            if self.fail_set {
                return Err(());
            }
            self.current.insert(s, Some(v));
            Ok(())
        }
    }
    #[derive(Default)]
    struct Memory {
        ints: HashMap<String, i32>,
    }
    impl PrefsBackend for Memory {
        fn get_string(&self, _: &str) -> Option<String> {
            None
        }
        fn get_int(&self, k: &str, d: i32) -> i32 {
            *self.ints.get(k).unwrap_or(&d)
        }
        fn get_bool(&self, _: &str, d: bool) -> bool {
            d
        }
        fn put_string(&mut self, _: &str, _: &str) {}
        fn put_int(&mut self, k: &str, v: i32) {
            self.ints.insert(k.into(), v);
        }
        fn put_bool(&mut self, _: &str, _: bool) {}
    }
    #[test]
    fn percent_rounding_and_labels() {
        assert_eq!(calc_percent(0, 15, 1), 7);
        assert_eq!(calc_percent(0, 8, 1), 13);
        assert_eq!(calc_percent(5, 5, 9), 100);
        for (s, c) in [(3, 0), (2, 1), (4, 2), (5, 3), (0, 4), (9, 5)] {
            assert_eq!(stream_label_code(s), c);
        }
    }
    #[test]
    fn caches_clamps_and_mute_restore() {
        let mut backend = Mock {
            sdk: 28,
            ..Default::default()
        };
        backend.mins.insert(3, Ok(0));
        backend.maxes.insert(3, Some(15));
        backend.current.insert(3, Some(12));
        let mut v = VolumeController::new(backend);
        let mut p = Prefs::new(Memory::default());
        assert_eq!(v.get_min(3), 0);
        assert_eq!(v.get_max(3), 15);
        v.set_volume(3, 99, true);
        assert_eq!(v.backend().sets[0], (3, 15, true));
        assert!(v.toggle_mute(&mut p, 3, false));
        assert_eq!(p.get_mute_restore_volume(3), 15);
        assert!(!v.toggle_mute(&mut p, 3, false));
        assert_eq!(v.backend().sets.last().unwrap().1, 15);
    }
    #[test]
    fn fallbacks() {
        let mut b = Mock {
            sdk: 27,
            ..Default::default()
        };
        b.current.insert(0, None);
        b.maxes.insert(0, None);
        let mut v = VolumeController::new(b);
        assert_eq!(v.get_min(0), 1);
        assert_eq!(v.get_max(0), 15);
        assert_eq!(v.get_current(0), 0);
        assert_eq!(v.get_state(0).muted, true);
    }

    #[test]
    fn backend_errors_fall_back_and_mute_restore_uses_half_volume() {
        let mut backend = Mock {
            sdk: 28,
            fail_set: true,
            ..Default::default()
        };
        backend.mins.insert(3, Err(()));
        backend.maxes.insert(3, Some(15));
        backend.current.insert(3, Some(0));
        let mut volume = VolumeController::new(backend);
        let mut prefs = Prefs::new(Memory::default());
        assert_eq!(volume.get_min(3), 0);
        assert!(!volume.toggle_mute(&mut prefs, 3, false));
        assert_eq!(volume.backend().sets.last().unwrap().1, 8);
        assert_eq!(volume.get_current(3), 0);
        volume.set_volume(3, 10, true);
        assert_eq!(volume.backend().sets.last().unwrap(), &(3, 10, true));
    }
}
