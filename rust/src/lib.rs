pub mod android;
pub mod audio;
pub mod boost;
pub mod core;
pub mod floating;
pub mod main_ui;
pub mod prefs;

use jni::objects::{JClass, JObject, JString};
use jni::sys::{jboolean, jfloat, jint, jintArray, jstring, JNI_VERSION_1_6};
use jni::{JNIEnv, JavaVM};
use std::ffi::c_void;

#[no_mangle]
pub extern "system" fn JNI_OnLoad(vm: JavaVM, _reserved: *mut c_void) -> jint {
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| android::store_vm(vm)))
        .map(|_| JNI_VERSION_1_6)
        .unwrap_or(0)
}

fn int_array(env: &mut JNIEnv<'_>, values: &[i32]) -> jintArray {
    let Ok(array) = env.new_int_array(values.len() as jint) else {
        return std::ptr::null_mut();
    };
    if env.set_int_array_region(&array, 0, values).is_err() {
        return std::ptr::null_mut();
    }
    array.into_raw()
}
fn string_arg(env: &mut JNIEnv<'_>, value: JString<'_>) -> Option<String> {
    env.get_string(&value)
        .ok()
        .map(|v| v.to_string_lossy().into_owned())
}
fn new_string(env: &mut JNIEnv<'_>, value: String) -> jstring {
    env.new_string(value)
        .map(|v| v.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

macro_rules! bool_getter {
    ($name:ident,$expr:expr) => {
        #[no_mangle]
        pub extern "system" fn $name(_env: JNIEnv, _class: JClass) -> jboolean {
            core::jni_guard(0, || {
                core::with_core(|c| ($expr)(c) as jboolean).unwrap_or(0)
            })
        }
    };
}
macro_rules! int_getter {
    ($name:ident,$expr:expr) => {
        #[no_mangle]
        pub extern "system" fn $name(_env: JNIEnv, _class: JClass) -> jint {
            core::jni_guard(0, || core::with_core(|c| ($expr)(c)).unwrap_or(0))
        }
    };
}

bool_getter!(
    Java_com_tgg_volumecontroller_NativeBridge_nativeIsShowSystemUi,
    |c: &mut core::AppCore| c.prefs.is_show_system_ui()
);
bool_getter!(
    Java_com_tgg_volumecontroller_NativeBridge_nativeIsAutoStart,
    |c: &mut core::AppCore| c.prefs.is_auto_start()
);
bool_getter!(
    Java_com_tgg_volumecontroller_NativeBridge_nativeIsServiceEnabled,
    |c: &mut core::AppCore| c.prefs.is_service_enabled()
);
bool_getter!(
    Java_com_tgg_volumecontroller_NativeBridge_nativeIsServiceRunning,
    |c: &mut core::AppCore| c.service_running
);
bool_getter!(
    Java_com_tgg_volumecontroller_NativeBridge_nativeIsBoostSupported,
    |c: &mut core::AppCore| c.boost.is_supported()
);
int_getter!(
    Java_com_tgg_volumecontroller_NativeBridge_nativeGetOpacityPercent,
    |c: &mut core::AppCore| c.prefs.get_opacity_percent()
);
int_getter!(
    Java_com_tgg_volumecontroller_NativeBridge_nativeGetBoostPercent,
    |c: &mut core::AppCore| c.prefs.get_boost_percent()
);

#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeGetMode(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    core::jni_guard(std::ptr::null_mut(), || {
        let mode = core::with_core(|c| c.prefs.get_mode()).unwrap_or_else(|| "bubble".into());
        new_string(&mut env, mode)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeSetMode(
    mut env: JNIEnv,
    _class: JClass,
    value: JString,
) {
    core::jni_guard((), || {
        if let Some(v) = string_arg(&mut env, value) {
            let _ = core::with_core(|c| c.prefs.set_mode(&v));
        }
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeSetOpacityPercent(
    _env: JNIEnv,
    _class: JClass,
    value: jint,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| c.prefs.set_opacity_percent(value));
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeSetShowSystemUi(
    _env: JNIEnv,
    _class: JClass,
    value: jboolean,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| c.prefs.set_show_system_ui(value != 0));
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeSetAutoStart(
    _env: JNIEnv,
    _class: JClass,
    value: jboolean,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| c.prefs.set_auto_start(value != 0));
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeSetServiceEnabled(
    _env: JNIEnv,
    _class: JClass,
    value: jboolean,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| c.prefs.set_service_enabled(value != 0));
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeSetActivityVisible(
    _env: JNIEnv,
    _class: JClass,
    value: jboolean,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| c.activity_visible = value != 0);
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeSetBoostPercent(
    _env: JNIEnv,
    _class: JClass,
    value: jint,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| c.prefs.set_boost_percent(value));
    })
}

#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeApplyBoost(
    _env: JNIEnv,
    _class: JClass,
    value: jint,
) -> jboolean {
    core::jni_guard(0, || {
        core::with_core(|c| {
            let p = boost::clamp_percent(value);
            c.main_ui.current_boost = p;
            c.main_ui.boost_ok = c.boost.apply(p);
            c.main_ui.boost_ok as jboolean
        })
        .unwrap_or(0)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeResetBoostSupport(
    _env: JNIEnv,
    _class: JClass,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| c.boost.reset_support_check());
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeReleaseBoost(
    _env: JNIEnv,
    _class: JClass,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| c.boost.release());
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFormatBoostLabel(
    mut env: JNIEnv,
    _class: JClass,
    value: jint,
) -> jstring {
    core::jni_guard(std::ptr::null_mut(), || {
        new_string(&mut env, boost::format_label(value))
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFormatPercent(
    mut env: JNIEnv,
    _class: JClass,
    value: jint,
) -> jstring {
    core::jni_guard(std::ptr::null_mut(), || {
        new_string(&mut env, main_ui::format_percent(value))
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFormatPanelBoostLabel(
    mut env: JNIEnv,
    _class: JClass,
    ok: jboolean,
    percent: jint,
) -> jstring {
    core::jni_guard(std::ptr::null_mut(), || {
        new_string(&mut env, floating::panel_boost_label(percent, ok != 0))
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeStreamLabelCode(
    _env: JNIEnv,
    _class: JClass,
    value: jint,
) -> jint {
    core::jni_guard(5, || audio::stream_label_code(value))
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeGetMainStreams(
    mut env: JNIEnv,
    _class: JClass,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        int_array(&mut env, &[3, 2, 5, 4, 0])
    })
}

#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeMainInit(
    _env: JNIEnv,
    _class: JClass,
) {
    core::jni_guard((), || {
        let _ = core::with_core(core::main_init);
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeMainStatus(
    mut env: JNIEnv,
    _class: JClass,
    permission: jboolean,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a = core::with_core(|c| core::status_array(core::status_ui(c, permission != 0)))
            .unwrap_or_else(|| vec![0; 4]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeMainRowState(
    mut env: JNIEnv,
    _class: JClass,
    stream: jint,
    seeking: jboolean,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a = core::with_core(|c| core::main_row_state(c, stream, seeking != 0))
            .unwrap_or_else(|| vec![0; 8]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeMainSeek(
    mut env: JNIEnv,
    _class: JClass,
    stream: jint,
    progress: jint,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a =
            core::with_core(|c| core::main_seek(c, stream, progress)).unwrap_or_else(|| vec![0; 2]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeMainAdjustRow(
    mut env: JNIEnv,
    _class: JClass,
    stream: jint,
    delta: jint,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a = core::with_core(|c| core::main_adjust_row(c, stream, delta))
            .unwrap_or_else(|| vec![0; 8]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeMainSyncBoost(
    mut env: JNIEnv,
    _class: JClass,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a =
            core::with_core(core::main_sync_boost).unwrap_or_else(|| vec![100, 1, 0, 100, 0, 0]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeMainBoostSliderChanged(
    mut env: JNIEnv,
    _class: JClass,
    progress: jint,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a = core::with_core(|c| core::main_boost_slider_changed(c, progress))
            .unwrap_or_else(|| vec![100, 1, 0, 100, 0, 0]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeMainBoostSliderStopped(
    _env: JNIEnv,
    _class: JClass,
) {
    core::jni_guard((), || {
        let _ = core::with_core(core::main_boost_slider_stopped);
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeMainBoostPreset(
    mut env: JNIEnv,
    _class: JClass,
    percent: jint,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a = core::with_core(|c| core::main_boost_preset(c, percent))
            .unwrap_or_else(|| vec![100, 1, 0, 100, 0, 0]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeMainBoostSnapshot(
    mut env: JNIEnv,
    _class: JClass,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a = core::with_core(|c| core::main_boost_snapshot(c))
            .unwrap_or_else(|| vec![100, 1, 0, 100, 0, 0]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeMainOpacityProgress(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    core::jni_guard(60, || {
        core::with_core(|c| c.prefs.get_opacity_percent() - 30).unwrap_or(60)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeMainOpacitySeekMax(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    core::jni_guard(70, || 100 - 30)
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeMainBoostSeekMax(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    core::jni_guard(200, || boost::MAX_BOOST - boost::MIN_BOOST)
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeMainBoostSliderProgress(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    core::jni_guard(0, || {
        core::with_core(|c| c.main_ui.current_boost - boost::MIN_BOOST).unwrap_or(0)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeMainOpacityChanged(
    mut env: JNIEnv,
    _class: JClass,
    progress: jint,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a = core::with_core(|c| core::main_opacity_changed(c, progress))
            .unwrap_or_else(|| vec![30, 0]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeMainOnDestroy(
    _env: JNIEnv,
    _class: JClass,
) {
    core::jni_guard((), || {
        let _ = core::with_core(core::main_on_destroy);
    })
}

#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingInit(
    mut env: JNIEnv,
    _class: JClass,
    screen_w: jint,
    screen_h: jint,
    density: jfloat,
    view_w: jint,
    view_h: jint,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a = core::with_core(|c| {
            core::floating_init(c, screen_w, screen_h, density, view_w, view_h)
        })
        .unwrap_or_else(|| vec![0; 4]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingReloadSettings(
    mut env: JNIEnv,
    _class: JClass,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a = core::with_core(core::floating_reload).unwrap_or_else(|| vec![0]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingAlpha(
    _env: JNIEnv,
    _class: JClass,
) -> jfloat {
    core::jni_guard(0.9, || {
        core::with_core(|c| floating::opacity_alpha(c.floating.opacity_percent, c.floating.hidden))
            .unwrap_or(0.9)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingOnConfigChanged(
    mut env: JNIEnv,
    _class: JClass,
    screen_w: jint,
    screen_h: jint,
    view_w: jint,
    view_h: jint,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a = core::with_core(|c| core::floating_config(c, screen_w, screen_h, view_w, view_h))
            .unwrap_or_else(|| vec![0; 4]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingTouchDown(
    _env: JNIEnv,
    _class: JClass,
    raw_x: jfloat,
    raw_y: jfloat,
    current_x: jint,
    current_y: jint,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| {
            c.floating.anchor_x = current_x;
            c.floating.anchor_y = current_y;
            c.floating.drag.down(current_x, current_y, raw_x, raw_y);
        });
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingTouchMove(
    mut env: JNIEnv,
    _class: JClass,
    raw_x: jfloat,
    raw_y: jfloat,
    view_w: jint,
    view_h: jint,
    touch_slop: jfloat,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a = core::with_core(|c| {
            core::floating_touch_move(c, raw_x, raw_y, view_w, view_h, touch_slop)
        })
        .unwrap_or_else(|| vec![0; 5]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingTouchEnd(
    mut env: JNIEnv,
    _class: JClass,
    raw_x: jfloat,
    view_w: jint,
    view_h: jint,
    is_up: jboolean,
    has_click: jboolean,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a = core::with_core(|c| {
            core::floating_touch_end(c, raw_x, view_w, view_h, is_up != 0, has_click != 0)
        })
        .unwrap_or_else(|| vec![0; 5]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingIsTopSlider(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    core::jni_guard(0, || {
        core::with_core(|c| core::floating_is_top_slider(c)).unwrap_or(false) as jboolean
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingHide(
    mut env: JNIEnv,
    _class: JClass,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a = core::with_core(core::floating_hide).unwrap_or_else(|| vec![0; 3]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingToggle(
    mut env: JNIEnv,
    _class: JClass,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a = core::with_core(core::floating_toggle).unwrap_or_else(|| vec![0; 3]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingAnchorButtonTouch(
    mut env: JNIEnv,
    _class: JClass,
    is_up: jboolean,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a = core::with_core(|c| core::floating_anchor_button(c, is_up != 0))
            .unwrap_or_else(|| vec![0; 4]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingStepActiveStream(
    _env: JNIEnv,
    _class: JClass,
    delta: jint,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| core::floating_step(c, delta));
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingMarkPanelOpening(
    _env: JNIEnv,
    _class: JClass,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| c.floating.state.mark_panel_opening());
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingPanelClosed(
    _env: JNIEnv,
    _class: JClass,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| c.floating.state.panel_closed());
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingIsPanelOpen(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    core::jni_guard(0, || {
        core::with_core(|c| c.floating.state.panel_open as jboolean).unwrap_or(0)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingUpdateAllDisplays(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    core::jni_guard(0, || core::with_core(core::floating_update).unwrap_or(0))
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingCurrentPct(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    core::jni_guard(0, || {
        core::with_core(|c| c.floating.state.current_pct()).unwrap_or(0)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingCurrentMuted(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    core::jni_guard(1, || {
        core::with_core(|c| c.floating.state.current_muted() as jboolean).unwrap_or(1)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingCurrentStream(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    core::jni_guard(3, || {
        core::with_core(|c| c.floating.state.current_stream()).unwrap_or(3)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingCurrentRange(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    core::jni_guard(1, || {
        core::with_core(|c| c.floating.state.current_range()).unwrap_or(1)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingCurrentProgress(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    core::jni_guard(0, || {
        core::with_core(|c| c.floating.state.current_progress()).unwrap_or(0)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingPanelBoostChanged(
    mut env: JNIEnv,
    _class: JClass,
    progress: jint,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a = core::with_core(|c| core::floating_panel_boost_changed(c, progress))
            .unwrap_or_else(|| vec![100, 1, 0]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingPanelBoostSnapshot(
    mut env: JNIEnv,
    _class: JClass,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let a = core::with_core(|c| {
            core::panel_boost_array(c.floating.state.panel_boost_ui(c.floating.panel_boost_ok))
        })
        .unwrap_or_else(|| vec![100, 1, 0]);
        int_array(&mut env, &a)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingPanelSeekChanged(
    _env: JNIEnv,
    _class: JClass,
    progress: jint,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| {
            let stream = c.floating.active_stream;
            let min = c.audio.get_min(stream);
            c.audio
                .set_volume(stream, min.saturating_add(progress), false);
        });
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingSeekTracking(
    _env: JNIEnv,
    _class: JClass,
    seeking: jboolean,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| c.floating.state.is_user_seeking = seeking != 0);
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingBoostTrackStart(
    _env: JNIEnv,
    _class: JClass,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| c.floating.state.is_user_seeking_boost = true);
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingBoostTrackStopAndSave(
    _env: JNIEnv,
    _class: JClass,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| {
            c.floating.state.is_user_seeking_boost = false;
            c.prefs.set_boost_percent(c.floating.boost_percent);
        });
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingSelectStream(
    _env: JNIEnv,
    _class: JClass,
    stream: jint,
) -> jboolean {
    core::jni_guard(0, || {
        core::with_core(|c| {
            if ![3, 2, 4].contains(&stream) || stream == c.floating.active_stream {
                return false as jboolean;
            }
            c.floating.active_stream = stream;
            c.floating.state.active_stream = stream;
            c.prefs.set_active_stream(stream);
            true as jboolean
        })
        .unwrap_or(0)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingToggleMute(
    _env: JNIEnv,
    _class: JClass,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| {
            let stream = c.floating.active_stream;
            let show = c.floating.show_system_ui;
            let _ = c.audio.toggle_mute(&mut c.prefs, stream, show);
        });
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingPanelPosition(
    mut env: JNIEnv,
    _class: JClass,
    _panel_width: jint,
    panel_height: jint,
    anchor_w: jint,
    anchor_h: jint,
) -> jintArray {
    core::jni_guard(std::ptr::null_mut(), || {
        let (x, y) =
            core::with_core(|c| core::floating_panel_position(c, panel_height, anchor_w, anchor_h))
                .unwrap_or((0, 0));
        int_array(&mut env, &[x, y])
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingPanelWidth(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    core::jni_guard(250, || {
        core::with_core(|c| floating::dp(c.floating.density, floating::PANEL_WIDTH_DP))
            .unwrap_or(250)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingBoostSeekMax(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    core::jni_guard(200, || boost::MAX_BOOST - boost::MIN_BOOST)
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingBoostSliderProgress(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    core::jni_guard(0, || {
        core::with_core(|c| c.floating.boost_percent - boost::MIN_BOOST).unwrap_or(0)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingFallbackAnchorSize(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    core::jni_guard(54, || {
        core::with_core(|c| floating::dp(c.floating.density, 54)).unwrap_or(54)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingFallbackPanelHeight(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    core::jni_guard(210, || {
        core::with_core(|c| floating::dp(c.floating.density, 210)).unwrap_or(210)
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingAutoCollapseMs(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    core::jni_guard(floating::AUTO_COLLAPSE_MS, || floating::AUTO_COLLAPSE_MS)
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingSnapAnimationMs(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    core::jni_guard(floating::SNAP_ANIMATION_MS, || floating::SNAP_ANIMATION_MS)
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingHoldInitialDelayMs(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    core::jni_guard(floating::HOLD_INITIAL_DELAY_MS, || {
        floating::HOLD_INITIAL_DELAY_MS
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingHoldRepeatIntervalMs(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    core::jni_guard(floating::HOLD_REPEAT_INTERVAL_MS, || {
        floating::HOLD_REPEAT_INTERVAL_MS
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingOnCreate(
    _env: JNIEnv,
    _class: JClass,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| c.service_running = true);
    })
}
#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeFloatingOnDestroy(
    _env: JNIEnv,
    _class: JClass,
) {
    core::jni_guard((), || {
        let _ = core::with_core(|c| {
            c.service_running = false;
            if !c.activity_visible {
                c.boost.release();
            }
        });
    })
}

#[no_mangle]
pub extern "system" fn Java_com_tgg_volumecontroller_NativeBridge_nativeInit(
    mut env: JNIEnv,
    _class: JClass,
    context: JObject,
) {
    core::jni_guard((), || core::native_init(&mut env, context));
}
