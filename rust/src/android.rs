use jni::objects::{GlobalRef, JObject, JString, JValue};
use jni::{JNIEnv, JavaVM};
use std::sync::{Mutex, OnceLock};

static VM: OnceLock<JavaVM> = OnceLock::new();

pub fn store_vm(vm: JavaVM) {
    let _ = VM.set(vm);
}
pub fn vm() -> Option<&'static JavaVM> {
    VM.get()
}
pub fn global_ref(env: &mut JNIEnv<'_>, object: JObject<'_>) -> Option<GlobalRef> {
    env.new_global_ref(object).ok()
}
fn clear_exception(env: &mut JNIEnv<'_>) {
    if env.exception_check().unwrap_or(false) {
        let _ = env.exception_clear();
    }
}
fn env() -> Option<jni::AttachGuard<'static>> {
    VM.get()?.attach_current_thread().ok()
}

pub struct AndroidPrefs {
    context: GlobalRef,
}
impl AndroidPrefs {
    pub fn new(context: GlobalRef) -> Self {
        Self { context }
    }
    fn shared_prefs<'a>(&self, e: &mut JNIEnv<'a>) -> Option<JObject<'a>> {
        let name = e.new_string(crate::prefs::PREF_NAME).ok()?;
        let result = e.call_method(
            self.context.as_obj(),
            "getSharedPreferences",
            "(Ljava/lang/String;I)Landroid/content/SharedPreferences;",
            &[JValue::Object(&name), JValue::Int(0)],
        );
        match result {
            Ok(v) => v.l().ok(),
            Err(_) => {
                clear_exception(e);
                None
            }
        }
    }
    fn edit_put_int(&self, key: &str, value: i32) {
        let Some(mut e) = env() else { return };
        let Some(p) = self.shared_prefs(&mut e) else {
            return;
        };
        let Ok(k) = e.new_string(key) else { return };
        let editor = match e
            .call_method(
                &p,
                "edit",
                "()Landroid/content/SharedPreferences$Editor;",
                &[],
            )
            .and_then(|v| v.l())
        {
            Ok(v) => v,
            Err(_) => {
                clear_exception(&mut e);
                return;
            }
        };
        let result = e.call_method(
            &editor,
            "putInt",
            "(Ljava/lang/String;I)Landroid/content/SharedPreferences$Editor;",
            &[JValue::Object(&k), JValue::Int(value)],
        );
        if result.is_err() {
            clear_exception(&mut e);
            return;
        }
        if e.call_method(&editor, "apply", "()V", &[]).is_err() {
            clear_exception(&mut e);
        }
    }
    fn edit_put_bool(&self, key: &str, value: bool) {
        let Some(mut e) = env() else { return };
        let Some(p) = self.shared_prefs(&mut e) else {
            return;
        };
        let Ok(k) = e.new_string(key) else { return };
        let editor = match e
            .call_method(
                &p,
                "edit",
                "()Landroid/content/SharedPreferences$Editor;",
                &[],
            )
            .and_then(|v| v.l())
        {
            Ok(v) => v,
            Err(_) => {
                clear_exception(&mut e);
                return;
            }
        };
        let result = e.call_method(
            &editor,
            "putBoolean",
            "(Ljava/lang/String;Z)Landroid/content/SharedPreferences$Editor;",
            &[JValue::Object(&k), JValue::Bool(value as u8)],
        );
        if result.is_err() {
            clear_exception(&mut e);
            return;
        }
        if e.call_method(&editor, "apply", "()V", &[]).is_err() {
            clear_exception(&mut e);
        }
    }
    fn edit_put_string(&self, key: &str, value: &str) {
        let Some(mut e) = env() else { return };
        let Some(p) = self.shared_prefs(&mut e) else {
            return;
        };
        let (Ok(k), Ok(v)) = (e.new_string(key), e.new_string(value)) else {
            return;
        };
        let editor = match e
            .call_method(
                &p,
                "edit",
                "()Landroid/content/SharedPreferences$Editor;",
                &[],
            )
            .and_then(|v| v.l())
        {
            Ok(v) => v,
            Err(_) => {
                clear_exception(&mut e);
                return;
            }
        };
        let result = e.call_method(
            &editor,
            "putString",
            "(Ljava/lang/String;Ljava/lang/String;)Landroid/content/SharedPreferences$Editor;",
            &[JValue::Object(&k), JValue::Object(&v)],
        );
        if result.is_err() {
            clear_exception(&mut e);
            return;
        }
        if e.call_method(&editor, "apply", "()V", &[]).is_err() {
            clear_exception(&mut e);
        }
    }
}
impl crate::prefs::PrefsBackend for AndroidPrefs {
    fn get_string(&self, key: &str) -> Option<String> {
        let mut e = env()?;
        let p = self.shared_prefs(&mut e)?;
        let k = e.new_string(key).ok()?;
        let null = JObject::null();
        let v = match e.call_method(
            &p,
            "getString",
            "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
            &[JValue::Object(&k), JValue::Object(&null)],
        ) {
            Ok(v) => v.l().ok()?,
            Err(_) => {
                clear_exception(&mut e);
                return None;
            }
        };
        if v.is_null() {
            None
        } else {
            e.get_string(&JString::from(v))
                .ok()
                .map(|s| s.to_string_lossy().into_owned())
        }
    }
    fn get_int(&self, key: &str, default: i32) -> i32 {
        let Some(mut e) = env() else { return default };
        let Some(p) = self.shared_prefs(&mut e) else {
            return default;
        };
        let Ok(k) = e.new_string(key) else {
            return default;
        };
        match e
            .call_method(
                &p,
                "getInt",
                "(Ljava/lang/String;I)I",
                &[JValue::Object(&k), JValue::Int(default)],
            )
            .and_then(|v| v.i())
        {
            Ok(v) => v,
            Err(_) => {
                clear_exception(&mut e);
                default
            }
        }
    }
    fn get_bool(&self, key: &str, default: bool) -> bool {
        let Some(mut e) = env() else { return default };
        let Some(p) = self.shared_prefs(&mut e) else {
            return default;
        };
        let Ok(k) = e.new_string(key) else {
            return default;
        };
        match e
            .call_method(
                &p,
                "getBoolean",
                "(Ljava/lang/String;Z)Z",
                &[JValue::Object(&k), JValue::Bool(default as u8)],
            )
            .and_then(|v| v.z())
        {
            Ok(v) => v,
            Err(_) => {
                clear_exception(&mut e);
                default
            }
        }
    }
    fn put_string(&mut self, key: &str, value: &str) {
        self.edit_put_string(key, value)
    }
    fn put_int(&mut self, key: &str, value: i32) {
        self.edit_put_int(key, value)
    }
    fn put_bool(&mut self, key: &str, value: bool) {
        self.edit_put_bool(key, value)
    }
}

pub struct AndroidAudio {
    context: GlobalRef,
    manager: Mutex<Option<GlobalRef>>,
}
impl AndroidAudio {
    pub fn new(context: GlobalRef) -> Self {
        Self {
            context,
            manager: Mutex::new(None),
        }
    }
    fn manager(&self, e: &mut JNIEnv<'_>) -> Option<GlobalRef> {
        if let Some(m) = self.manager.lock().ok()?.as_ref() {
            return Some(m.clone());
        }
        let name = e.new_string("audio").ok()?;
        let obj = match e
            .call_method(
                self.context.as_obj(),
                "getSystemService",
                "(Ljava/lang/String;)Ljava/lang/Object;",
                &[JValue::Object(&name)],
            )
            .and_then(|v| v.l())
        {
            Ok(v) => v,
            Err(_) => {
                clear_exception(e);
                return None;
            }
        };
        if obj.is_null() {
            return None;
        }
        let global = e.new_global_ref(obj).ok()?;
        *self.manager.lock().ok()? = Some(global.clone());
        Some(global)
    }
    fn call_int(&self, name: &str, stream: i32) -> Option<i32> {
        let mut e = env()?;
        let m = self.manager(&mut e)?;
        match e
            .call_method(m.as_obj(), name, "(I)I", &[JValue::Int(stream)])
            .and_then(|v| v.i())
        {
            Ok(v) => Some(v),
            Err(_) => {
                clear_exception(&mut e);
                None
            }
        }
    }
}
impl crate::audio::AudioBackend for AndroidAudio {
    fn sdk_int(&self) -> i32 {
        let Some(mut e) = env() else { return 0 };
        match e
            .get_static_field("android/os/Build$VERSION", "SDK_INT", "I")
            .and_then(|v| v.i())
        {
            Ok(v) => v,
            Err(_) => {
                clear_exception(&mut e);
                0
            }
        }
    }
    fn get_stream_min_volume(&self, s: i32) -> Result<i32, ()> {
        self.call_int("getStreamMinVolume", s).ok_or(())
    }
    fn get_stream_max_volume(&self, s: i32) -> Option<i32> {
        self.call_int("getStreamMaxVolume", s)
    }
    fn get_stream_volume(&self, s: i32) -> Option<i32> {
        self.call_int("getStreamVolume", s)
    }
    fn set_stream_volume(&mut self, s: i32, index: i32, show_ui: bool) -> Result<(), ()> {
        let mut e = env().ok_or(())?;
        let m = self.manager(&mut e).ok_or(())?;
        let flags = if show_ui { 1 } else { 0 };
        match e.call_method(
            m.as_obj(),
            "setStreamVolume",
            "(III)V",
            &[JValue::Int(s), JValue::Int(index), JValue::Int(flags)],
        ) {
            Ok(_) => Ok(()),
            Err(_) => {
                clear_exception(&mut e);
                Err(())
            }
        }
    }
}

#[derive(Default)]
pub struct AndroidEnhancer {
    enhancer: Option<GlobalRef>,
}
impl AndroidEnhancer {
    pub fn new() -> Self {
        Self { enhancer: None }
    }
}
impl crate::boost::EnhancerBackend for AndroidEnhancer {
    fn exists(&self) -> bool {
        self.enhancer.is_some()
    }
    fn create(&mut self) -> Result<(), ()> {
        let mut e = env().ok_or(())?;
        match e
            .new_object(
                "android/media/audiofx/LoudnessEnhancer",
                "(I)V",
                &[JValue::Int(0)],
            )
            .and_then(|o| e.new_global_ref(o))
        {
            Ok(g) => {
                self.enhancer = Some(g);
                Ok(())
            }
            Err(_) => {
                clear_exception(&mut e);
                Err(())
            }
        }
    }
    fn set_target_gain(&mut self, gain: i32) -> Result<(), ()> {
        let Some(obj) = self.enhancer.as_ref() else {
            return Err(());
        };
        let mut e = env().ok_or(())?;
        match e.call_method(obj.as_obj(), "setTargetGain", "(I)V", &[JValue::Int(gain)]) {
            Ok(_) => Ok(()),
            Err(_) => {
                clear_exception(&mut e);
                Err(())
            }
        }
    }
    fn is_enabled(&mut self) -> Result<bool, ()> {
        let Some(obj) = self.enhancer.as_ref() else {
            return Err(());
        };
        let mut e = env().ok_or(())?;
        match e
            .call_method(obj.as_obj(), "getEnabled", "()Z", &[])
            .and_then(|v| v.z())
        {
            Ok(v) => Ok(v),
            Err(_) => {
                clear_exception(&mut e);
                Err(())
            }
        }
    }
    fn set_enabled(&mut self, enabled: bool) -> Result<(), ()> {
        let Some(obj) = self.enhancer.as_ref() else {
            return Err(());
        };
        let mut e = env().ok_or(())?;
        match e.call_method(
            obj.as_obj(),
            "setEnabled",
            "(Z)I",
            &[JValue::Bool(enabled as u8)],
        ) {
            Ok(_) => Ok(()),
            Err(_) => {
                clear_exception(&mut e);
                Err(())
            }
        }
    }
    fn release(&mut self) {
        if let Some(obj) = self.enhancer.take() {
            if let Some(mut e) = env() {
                let _ = e.call_method(obj.as_obj(), "setEnabled", "(Z)I", &[JValue::Bool(0)]);
                clear_exception(&mut e);
                let _ = e.call_method(obj.as_obj(), "release", "()V", &[]);
                clear_exception(&mut e);
            }
        }
    }
}
