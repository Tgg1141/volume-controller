pub const MIN_BOOST: i32 = 100;
pub const MAX_BOOST: i32 = 300;
pub const MAX_GAIN_MB: i32 = 1500;

pub fn clamp_percent(percent: i32) -> i32 {
    percent.clamp(MIN_BOOST, MAX_BOOST)
}

pub fn to_gain_mb(percent: i32) -> i32 {
    let percent = clamp_percent(percent);
    ((percent - MIN_BOOST) * MAX_GAIN_MB + (MAX_BOOST - MIN_BOOST) / 2) / (MAX_BOOST - MIN_BOOST)
}

pub fn format_label(percent: i32) -> String {
    let percent = clamp_percent(percent);
    if percent <= MIN_BOOST {
        return "100%".to_owned();
    }
    let tenths = (to_gain_mb(percent) + 5) / 10;
    format!("{percent}% (+{}.{:01} dB)", tenths / 10, tenths % 10)
}

pub trait EnhancerBackend {
    fn exists(&self) -> bool;
    fn create(&mut self) -> Result<(), ()>;
    fn set_target_gain(&mut self, gain_mb: i32) -> Result<(), ()>;
    fn is_enabled(&mut self) -> Result<bool, ()>;
    fn set_enabled(&mut self, enabled: bool) -> Result<(), ()>;
    fn release(&mut self);
}

pub struct BoostController<B: EnhancerBackend> {
    backend: B,
    supported: bool,
    last_applied_gain_mb: i32,
}

impl<B: EnhancerBackend> BoostController<B> {
    pub fn new(backend: B) -> Self {
        Self {
            backend,
            supported: true,
            last_applied_gain_mb: -1,
        }
    }

    pub fn is_supported(&self) -> bool {
        self.supported
    }
    pub fn last_applied_gain_mb(&self) -> i32 {
        self.last_applied_gain_mb
    }
    pub fn backend(&self) -> &B {
        &self.backend
    }
    pub fn backend_mut(&mut self) -> &mut B {
        &mut self.backend
    }

    pub fn apply(&mut self, percent: i32) -> bool {
        let percent = clamp_percent(percent);
        if percent <= MIN_BOOST {
            self.supported = true;
            self.release_backend();
            return true;
        }
        if !self.supported {
            return false;
        }
        let gain = to_gain_mb(percent);
        if self.backend.exists() && self.last_applied_gain_mb == gain {
            return true;
        }
        let result = (|| {
            if !self.backend.exists() {
                self.backend.create()?;
            }
            self.backend.set_target_gain(gain)?;
            if !self.backend.is_enabled()? {
                self.backend.set_enabled(true)?;
            }
            Ok::<(), ()>(())
        })();
        match result {
            Ok(()) => {
                self.last_applied_gain_mb = gain;
                self.supported = true;
                true
            }
            Err(()) => {
                self.release_backend();
                self.supported = false;
                false
            }
        }
    }

    pub fn reset_support_check(&mut self) {
        self.supported = true;
    }

    pub fn release(&mut self) {
        self.release_backend();
        self.supported = true;
    }

    fn release_backend(&mut self) {
        self.backend.release();
        self.last_applied_gain_mb = -1;
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::cell::RefCell;
    use std::rc::Rc;

    #[derive(Default)]
    struct MockState {
        exists: bool,
        enabled: bool,
        fail_at: Option<&'static str>,
        calls: Vec<String>,
    }
    #[derive(Clone, Default)]
    struct Mock(Rc<RefCell<MockState>>);
    impl EnhancerBackend for Mock {
        fn exists(&self) -> bool {
            self.0.borrow().exists
        }
        fn create(&mut self) -> Result<(), ()> {
            let mut s = self.0.borrow_mut();
            s.calls.push("create".into());
            if s.fail_at == Some("create") {
                return Err(());
            }
            s.exists = true;
            Ok(())
        }
        fn set_target_gain(&mut self, g: i32) -> Result<(), ()> {
            let mut s = self.0.borrow_mut();
            s.calls.push(format!("gain:{g}"));
            if s.fail_at == Some("gain") {
                Err(())
            } else {
                Ok(())
            }
        }
        fn is_enabled(&mut self) -> Result<bool, ()> {
            let mut s = self.0.borrow_mut();
            s.calls.push("enabled?".into());
            if s.fail_at == Some("query") {
                Err(())
            } else {
                Ok(s.enabled)
            }
        }
        fn set_enabled(&mut self, b: bool) -> Result<(), ()> {
            let mut s = self.0.borrow_mut();
            s.calls.push(format!("enabled:{b}"));
            if s.fail_at == Some("enable") {
                return Err(());
            }
            s.enabled = b;
            Ok(())
        }
        fn release(&mut self) {
            let mut s = self.0.borrow_mut();
            s.calls.push("release".into());
            s.exists = false;
            s.enabled = false;
        }
    }

    #[test]
    fn clamp_gain_and_labels() {
        assert_eq!(clamp_percent(99), 100);
        assert_eq!(clamp_percent(275), 275);
        assert_eq!(clamp_percent(301), 300);
        for (p, g) in [
            (100, 0),
            (125, 188),
            (150, 375),
            (200, 750),
            (250, 1125),
            (300, 1500),
        ] {
            assert_eq!(to_gain_mb(p), g);
        }
        assert_eq!(format_label(100), "100%");
        assert_eq!(format_label(150), "150% (+3.8 dB)");
        assert_eq!(format_label(200), "200% (+7.5 dB)");
        assert_eq!(format_label(300), "300% (+15.0 dB)");
    }

    #[test]
    fn applies_and_caches_gain() {
        let mock = Mock::default();
        let state = mock.0.clone();
        let mut c = BoostController::new(mock);
        assert!(c.apply(200));
        assert_eq!(
            state.borrow().calls,
            ["create", "gain:750", "enabled?", "enabled:true"]
        );
        let n = state.borrow().calls.len();
        assert!(c.apply(200));
        assert_eq!(state.borrow().calls.len(), n);
        assert!(c.apply(300));
        assert!(state.borrow().calls.iter().any(|v| v == "gain:1500"));
    }

    #[test]
    fn failure_disables_support_until_reset_or_off() {
        let mock = Mock::default();
        mock.0.borrow_mut().fail_at = Some("gain");
        let state = mock.0.clone();
        let mut c = BoostController::new(mock);
        assert!(!c.apply(200));
        assert!(!c.is_supported());
        assert!(!c.apply(250));
        c.reset_support_check();
        assert!(c.is_supported());
        assert!(c.apply(100));
        assert_eq!(c.last_applied_gain_mb(), -1);
        assert!(state.borrow().calls.contains(&"release".into()));
    }
}
