# Rust Rewrite Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Rewrite Volume Controller (`v1.3.0`) so all application logic lives in Rust via JNI while preserving the exact existing Android UI, resources, package, version, preferences compatibility, and behavior.

**Architecture:** A new Rust `cdylib`/`rlib` crate (`rust/`) owns preferences, audio/boost operations, floating-window state/geometry, and main-screen state. Java keeps only Android component classes and View/WindowManager/Notification adapters, calling `NativeBridge` native methods and applying returned state. Existing XML/resources/manifest stay unchanged.

**Tech Stack:** Rust 1.100 (edition 2021, `jni = "0.21"`), Android Gradle Plugin 8.4.2, Java 17, Android NDK r27, cargo-ndk, GitHub Actions.

**Spec:** `docs/superpowers/specs/2026-12-19-rust-rewrite-design.md`

## Global Constraints

- Package `com.tgg.volumecontroller`, `versionCode 4`, `versionName 1.3.0`, release file `VolumeController-v1.3.apk`, tag `v1.3.0`.
- Do not change any file under `app/src/main/res/**` or `app/src/main/AndroidManifest.xml`.
- Keep all existing strings, layouts, colors, styles, drawables, icons, request codes (`2001`, `2002`), notification channel/id (`floating_volume_channel`, `1001`), action strings, and broadcast action names.
- Preserve SharedPreferences file `volume_controller_prefs` and every existing key/default/clamp: `overlay_mode`, `overlay_opacity` (30..100, default 90), `show_system_ui` (false), `auto_start` (true), `service_enabled` (false), `active_stream` (MUSIC/RING/ALARM only, default MUSIC), `pos_y`, `on_right` (true), `is_hidden` (false), `mute_restore_<stream>` (-1), `boost_percent` (100..300, default 100).
- Java is a thin adapter: no thresholds, arithmetic, clamping, state transitions, formatting decisions, audio/boost policy, geometry decisions, or render-diff decisions in Java. Threading/timing plumbing (Handler delays, ValueAnimator) stays in Java using Rust-supplied values/decisions.
- Rust release profile: `opt-level = "z"`, `lto = true`, `codegen-units = 1`, `panic = "unwind"`, `strip = "symbols"`. All JNI entry points wrap work in `catch_unwind`.
- Signing stays unchanged (Gradle debug signing / CI ephemeral key); no new keystore/secrets.
- Release workflow overwrites existing `v1.3.0` asset `VolumeController-v1.3.apk`.

## Review Focus

- **JNI/framework failures:** `AudioManager` null, `SecurityException` on volume set (DND), restricted session `0` for `LoudnessEnhancer`, or Java exceptions must degrade exactly like the Java app and never poison cached min/max/support or crash. Tests: Audio error/missing-manager tests in Task 3; boost create/enable failure tests in Task 1; JNI guard test in Task 6.
- **Existing prefs compatibility:** Preferences written by Java `v1.3.0` must read identically; invalid/out-of-range values clamp like Java. Tests: exact key/default/clamp tests in Task 2.
- **Edge geometry in RTL/rotation/small screens:** `Gravity.LEFT` coordinates, hidden left/right negative/overflow X, rotation clamping, and view wider than screen must match exact formulas. Tests: geometry + rotation + clamp tests in Task 4.
- **Drag-to-hide/reveal boundaries:** release within 20dp edge zone, overhang beyond 8dp threshold, center snap, hidden tap/reveal, and hidden pill button touch handling. Tests: snap/reveal/touch-state tests in Task 4.
- **Render cache/render-skip correctness:** repeated updates must not redraw unchanged values, but changes while seeking or hidden must still apply on next update. Tests: display diff and main row cache tests in Tasks 4 and 5.

## File Structure

- Create: `rust/Cargo.toml`, `rust/src/lib.rs`, `rust/src/boost.rs`, `rust/src/prefs.rs`, `rust/src/audio.rs`, `rust/src/floating.rs`, `rust/src/main_ui.rs`, `rust/src/android.rs`, `rust/src/core.rs`
- Create: `app/src/main/java/com/tgg/volumecontroller/NativeBridge.java`, `app/src/main/java/com/tgg/volumecontroller/UiRes.java`
- Modify: `app/src/main/java/com/tgg/volumecontroller/MainActivity.java`, `FloatingVolumeService.java`, `BootReceiver.java`, `VolumeTileService.java`
- Delete: `app/src/main/java/com/tgg/volumecontroller/Prefs.java`, `VolumeHelper.java`, `BoostHelper.java`
- Create: `scripts/build-rust.sh`
- Modify: `app/build.gradle`, `app/proguard-rules.pro`, `.github/workflows/build-apk.yml`, `.gitignore`

### Task 1: Rust crate scaffold and boost module

**Files:**
- Create: `rust/Cargo.toml`, `rust/src/lib.rs`, `rust/src/boost.rs`
- Modify: `.gitignore`

**Interfaces:**
- Produces:
  - `boost::MIN_BOOST: i32 = 100`, `MAX_BOOST: i32 = 300`, `MAX_GAIN_MB: i32 = 1500`
  - `boost::clamp_percent(i32) -> i32`
  - `boost::to_gain_mb(i32) -> i32`
  - `boost::format_label(i32) -> String`
  - `boost::EnhancerBackend` trait: `exists(&self)->bool`, `create(&mut self)->Result<(),()>`, `set_target_gain(&mut self, i32)->Result<(),()>`, `is_enabled(&mut self)->Result<bool,()>`, `set_enabled(&mut self, bool)->Result<(),()>`, `release(&mut self)`
  - `boost::BoostController<B: EnhancerBackend>` with `new(B)`, `is_supported(&self)->bool`, `last_applied_gain_mb(&self)->i32`, `apply(&mut self, percent: i32) -> bool`, `reset_support_check(&mut self)`, `release(&mut self)`

- [ ] **Step 1: Scaffold crate and write failing boost tests**
  Add `rust/Cargo.toml` (`name = "volume_controller_core"`, `edition = "2021"`, `[lib] crate-type = ["cdylib", "rlib"]`, `[dependencies] jni = "0.21"`), `rust/src/lib.rs` declaring `pub mod boost; pub mod prefs;` progressively, and `.gitignore` entries `/rust/target` and `app/src/main/jniLibs`. In `boost.rs` tests assert:
  - clamp: `99->100`, `100->100`, `275->275`, `301->300`.
  - gain: `100->0`, `125->188`, `150->375`, `200->750`, `250->1125`, `300->1500`.
  - label: `100 -> "100%"`, `150 -> "150% (+3.8 dB)"`, `300 -> "300% (+15.0 dB)"`, `200 -> "200% (+7.5 dB)"`.
  - mock enhancer records calls. `apply(200)` creates, sets gain 750, `is_enabled=false` enables, returns true; repeat uses cache (no extra calls). `apply(300)` sets 1500 and skips enable when already enabled. Any `Err` releases and sets unsupported; further applies return false; `reset_support_check` allows retry; `apply(100)` releases and returns true with supported true even after failure; `release()` resets last gain to `-1`, supported true.
  Use integer tenths formatting `(gain_mb + 5) / 10` rendered as `X.Y` to match Java `String.format(Locale.US, "%d%% (+%.1f dB)", ...)`.

- [ ] **Step 2: Run tests to confirm failure**
  Run: `cargo test --manifest-path rust/Cargo.toml boost::`
  Expected: compile failure (modules/items not defined).

- [ ] **Step 3: Implement boost module**
  Implement exact Java `BoostHelper` state machine: `clamped <= 100` sets supported true, releases enhancer, `last=-1`, returns true; if `!supported` return false without touching enhancer; cached `exists && last==gain` returns true; otherwise create if missing, set target gain, enable if not enabled, cache gain, return true; on any `Err` release, `supported=false`, return false. `reset_support_check` sets supported true; `release` releases and resets last, supported true. Use `boost::` only no Android dependencies.

- [ ] **Step 4: Run tests**
  Run: `cargo test --manifest-path rust/Cargo.toml boost::`
  Expected: PASS.

- [ ] **Step 5: Commit**
  ```bash
  git add rust/Cargo.toml rust/src/lib.rs rust/src/boost.rs .gitignore
  git commit -m "Add Rust boost core module"
  ```

### Task 2: Rust preferences module

**Files:**
- Create: `rust/src/prefs.rs`
- Modify: `rust/src/lib.rs`

**Interfaces:**
- Consumes: `boost::clamp_percent`
- Produces:
  - constants `PREF_NAME`, `MODE_BUBBLE="bubble"`, `MODE_PILL="pill"`, `STREAM_MUSIC=3`, `STREAM_RING=2`, `STREAM_ALARM=4`, `STREAM_NOTIFICATION=5`, `STREAM_VOICE_CALL=0`
  - trait `PrefsBackend`: `get_string(&self,key:&str)->Option<String>`, `get_int(&self,key:&str,default:i32)->i32`, `get_bool(&self,key:&str,default:bool)->bool`, `put_string(&mut self,key:&str,value:&str)`, `put_int(&mut self,key:&str,value:i32)`, `put_bool(&mut self,key:&str,value:bool)`
  - `prefs::Prefs<B: PrefsBackend>` with `new(B)`, and exact Java methods: `get_mode`, `set_mode`, `get_opacity_percent`, `set_opacity_percent`, `is_show_system_ui`, `set_show_system_ui`, `is_auto_start`, `set_auto_start`, `is_service_enabled`, `set_service_enabled`, `get_active_stream`, `set_active_stream`, `get_pos_y(default: i32)`, `is_on_right`, `is_hidden`, `save_position(y,on_right,hidden)`, `get_mute_restore_volume(stream)`, `set_mute_restore_volume(stream,vol)`, `get_boost_percent`, `set_boost_percent`.

- [ ] **Step 1: Write failing prefs tests with in-memory backend**
  Assert exact keys/defaults: mode default `"bubble"`; opacity default 90, `set(29)` stores 30, `set(101)` stores 100, `get` clamps raw `5->30`, `500->100`; booleans defaults false/true/false; active stream raw invalid `5` (NOTIFICATION) or `-1` returns MUSIC `3`, raw `2`/`4`/`3` return themselves, `set_active_stream` writes raw value; `save_position` writes `pos_y`, `on_right`, `is_hidden`; mute restore key `mute_restore_3`; boost default 100 and clamps on get/set; `get_pos_y(123)` returns default when missing.

- [ ] **Step 2: Run tests to confirm failure**
  Run: `cargo test --manifest-path rust/Cargo.toml prefs::`
  Expected: compile failure.

- [ ] **Step 3: Implement prefs module**
  Use exact key strings from Global Constraints and the `PrefsBackend` trait; keep behaviors identical to Java `Prefs.java`.

- [ ] **Step 4: Run tests**
  Run: `cargo test --manifest-path rust/Cargo.toml prefs::`
  Expected: PASS.

- [ ] **Step 5: Commit**
  ```bash
  git add rust/src/lib.rs rust/src/prefs.rs
  git commit -m "Add Rust preferences module"
  ```

### Task 3: Rust audio module

**Files:**
- Create: `rust/src/audio.rs`
- Modify: `rust/src/lib.rs`

**Interfaces:**
- Consumes: `prefs::{Prefs, PrefsBackend}` and stream constants
- Produces:
  - `audio::StreamState { pub stream: i32, pub min: i32, pub max: i32, pub current: i32, pub percent: i32, pub muted: bool }`
  - `audio::StreamLabel` codes via `stream_label_code(stream: i32) -> i32`: 0 media, 1 ring, 2 alarm, 3 notification, 4 voice_call, 5 default
  - trait `AudioBackend`: `sdk_int(&self)->i32`, `get_stream_min_volume(&self,stream:i32)->Result<i32,()>`, `get_stream_max_volume(&self,stream:i32)->Option<i32>`, `get_stream_volume(&self,stream:i32)->Option<i32>`, `set_stream_volume(&mut self,stream:i32,index:i32,show_ui:bool)->Result<(),()>`
  - `audio::VolumeController<B: AudioBackend>` with `new(B)`, `get_min(&mut self,stream)->i32`, `get_max(&mut self,stream)->i32`, `get_current(&mut self,stream)->i32`, `get_state(&mut self,stream)->StreamState`, `get_percent(&mut self,stream)->i32`, `set_volume(&mut self,stream,target,show_ui)`, `adjust(&mut self,stream,delta,show_ui)`, `toggle_mute<P: PrefsBackend>(&mut self,prefs:&mut Prefs<P>,stream,show_ui)->bool`
  - `audio::calc_percent(min,max,current) -> i32`

- [ ] **Step 1: Write failing audio tests**
  Use mock backend + in-memory prefs. Assert:
  - SDK < 28 min: voice call `1`, others `0`; SDK >= 28 calls min and caches once; min Err falls back `0`. max default `15` when `None`, otherwise `max(1, value)`; caches per stream.
  - current `None -> 0`; percent via Java `Math.round(x)` = `floor(x + 0.5)`: `calc_percent(0,15,1)=7`, `calc_percent(0,8,1)=13`, clamped `0..100`; `muted = current <= min`.
  - `set_volume` clamps target to min..max, passes `show_ui` to backend, ignores backend `Err` without panicking; `adjust` adds delta to current then clamps.
  - `toggle_mute`: unmuted stores current in `mute_restore_<stream>`, sets min, returns true; muted restores saved if `saved > min && saved <= max`, otherwise `max(min + 1, java_round(max * 0.5))` (e.g. min0/max15 -> 8), returns false.
  - label codes for all five streams and unknown stream `-> 5`.

- [ ] **Step 2: Run tests to confirm failure**
  Run: `cargo test --manifest-path rust/Cargo.toml audio::`
  Expected: compile failure.

- [ ] **Step 3: Implement audio module**
  Match `VolumeHelper.java` exactly, including caches and error swallowing. Implement `java_round_f32(x: f32) -> i32` as `(x + 0.5).floor() as i32` (later shared helper may live in `lib.rs` but keep private here or pub for reuse).

- [ ] **Step 4: Run tests**
  Run: `cargo test --manifest-path rust/Cargo.toml audio::`
  Expected: PASS.

- [ ] **Step 5: Commit**
  ```bash
  git add rust/src/lib.rs rust/src/audio.rs
  git commit -m "Add Rust audio control module"
  ```

### Task 4: Rust floating-window logic module

**Files:**
- Create: `rust/src/floating.rs`
- Modify: `rust/src/lib.rs`

**Interfaces:**
- Consumes: `audio::StreamState`, stream constants
- Produces (pure, testable; JNI wraps these):
  - constants: `AUTO_COLLAPSE_MS=8000`, `HOLD_INITIAL_DELAY_MS=350`, `HOLD_REPEAT_INTERVAL_MS=110`, `HIDE_THRESHOLD_DP=8`, `EDGE_TOUCH_ZONE_DP=20`, `PEEK_PILL_DP=14`, `PEEK_BUBBLE_DP=16`, `MIN_Y_DP=24`, `DEFAULT_Y_DP=80`, `PANEL_MIN_EDGE_DP=8`, `PANEL_MIN_Y_DP=32`, `PANEL_WIDTH_DP=250`
  - `dp(density: f32, value: i32) -> i32` using Java float rounding
  - `peek_px(pill: bool, density: f32) -> i32`
  - `anchor_target_x(pill,on_right,hidden,view_w,screen_w,density) -> i32`
  - `initial_y(screen_h, view_h, density, saved_y) -> i32`
  - `opacity_alpha(opacity_percent: i32, hidden: bool) -> f32`
  - `DragState { start_x,start_y,touch_x,touch_y,dragged }` with `down`, `move(...) -> DragMoveResult`, `read DRAGGED`
  - `DragMoveResult { dragged: bool, drag_started: bool, x: i32, y: i32, moved: bool }`
  - `SnapDecision { on_right: bool, hidden: bool }` + `snap_decision(from_x, release_raw_x, view_w, screen_w, density)`
  - `panel_position(on_right, anchor_x, anchor_y, anchor_w, anchor_h, panel_w, panel_h, screen_w, screen_h, density) -> (i32,i32)`
  - `PanelBoostUi { percent: i32, ok: bool, color_code: i32 }`
  - `FloatingState` with fields/methods for `panel_open`, `active_stream`, flags `is_user_seeking`, `is_user_seeking_boost`, render caches, `update_all_displays(&mut self, state:&StreamState, boost_supported: bool) -> u8` bitmask (`1 anchor_pct`, `2 anchor_muted`, `4 panel_muted`, `8 panel_stream`, `16 panel_pct`, `32 panel_range`, `64 panel_progress`, `128 panel_boost`), `mark_panel_opening`, `panel_closed`, `reset_anchor_caches`, plus getters used by JNI (`current_pct`, `current_muted`, `current_stream`, `current_range=max(1,max-min)`, `current_progress=max(0,current-min)`, `panel_boost_ui`).
  - boost color rule shared: `boost_color_code(ok, percent)` -> 0 accent, 1 amber, 2 red, 3 secondary: `!ok -> 3`, `>250 -> 2`, `>100 -> 1`, else `0`.

- [ ] **Step 1: Write failing floating logic tests**
  Assert exact formulas:
  - `dp(1.5, 16)=24`; `dp(2.0, 3)=6`; float rounding e.g. `dp(1.1, 5)=6` (`5.5` rounds to 6).
  - target X: visible right `max(0, W - w - dp(4))`; visible left `dp(4)`; hidden right `W - peek`; hidden left `-(w - peek)`; pill peek 14dp, bubble 16dp.
  - initial Y: `clamp(max(dp(24), screen_h - view_h - dp(24)), saved_y)` with fallback defaultY not needed in pure function; separate default computed as `max(dp(80),(screen_h-view_h)/2)` in init helper.
  - alpha: visible `opacity/100`; hidden `max(0.35, base*0.55)`.
  - Drag: slop threshold strictly `abs(dx)>slop || abs(dy)>slop`; dx/dy use Java rounding; while not dragged x/y stay start; clamp X `[-(w-peek), screen_w-peek]`; clamp Y `[dp(24), screen_h - h - dp(24)]`; drag_started true only on first exceed; moved false when clamped value unchanged.
  - Snap: `hideLeft = from_x <= -dp(8) || release_raw_x <= dp(20)`; `hideRight = from_x + w >= W + dp(8) || release_raw_x >= W - dp(20)`; left checked before right; otherwise hidden false and right = `(from_x + w/2) >= W/2` (integer division); target computed by `anchor_target_x`. Test all boundaries (`-8`, `20`, right equivalents, center split, left overhang + right release).
  - Panel position: right `max(dp(8), anchor_x - dp(250) - dp(8))`; left `min(W - dp(250) - dp(8), anchor_x + anchor_w + dp(8))`; y `clamp(centered, dp(32), screen_h - panel_h - dp(32))`.
  - `update_all_displays`: first call sets both anchor bits, panel bits only when panel_open true; duplicate call returns 0; muted -> unmuted toggles; stream change triggers title/chips update; percent change; range/progress only when `!is_user_seeking`; `last_range` set when range differs from `-1`/previous; panel progress cache updates only when not seeking; boost updates only when `!is_user_seeking_boost && boostPercent != lastPanelBoost`; mark_panel_opening resets panel caches; panel_closed clears panel_open; reset_anchor_caches resets lastAnchor pct/muted to -1.

- [ ] **Step 2: Run tests to confirm failure**
  Run: `cargo test --manifest-path rust/Cargo.toml floating::`
  Expected: compile failure.

- [ ] **Step 3: Implement floating module**
  Implement pure logic matching `FloatingVolumeService.java` (`getAnchorTargetX`, `getPeekPx`, `applyOpacity`, drag listener math, `snapAnchorToEdge`, `revealAnchor`, `positionPanelNextToAnchor`, `updateAllDisplays` caches). Keep JNI/Android calls out of this module.

- [ ] **Step 4: Run tests**
  Run: `cargo test --manifest-path rust/Cargo.toml floating::`
  Expected: PASS.

- [ ] **Step 5: Commit**
  ```bash
  git add rust/src/lib.rs rust/src/floating.rs
  git commit -m "Add Rust floating window logic module"
  ```

### Task 5: Rust main-screen UI state module

**Files:**
- Create: `rust/src/main_ui.rs`
- Modify: `rust/src/lib.rs`

**Interfaces:**
- Consumes: `audio::StreamState`, `floating::boost_color_code`, boost constants, prefs/audio values passed in
- Produces:
  - `MainUiState { current_boost: i32, boost_ok: bool, last_opacity_label: i32, row_last: HashMap<i32,(i32,i32)> }` with `new(saved_opacity)`, `reset_rows`
  - `boost_snapshot(state, running) -> BoostUi { percent, ok, label_color, active_chip_percent, hint_code, hint_color }` (colors: label codes 0 accent,1 amber,2 red; hint codes 0 warning,1 bg_hint,2 unsupported; hint color codes 0 secondary,1 amber,2 red)
  - `status_snapshot(running, has_overlay_permission) -> StatusUi { running, hint_code, button_text_code, danger }`
  - `row_snapshot(state, stream_state, seeking) -> RowUi { min,max,current,percent,progress,seek_max,update_progress,update_percent }`
  - `opacity_changed(state, progress) -> (i32 value, bool update_label)`
  - `select_stream(stream) -> bool changed`? use simple `active_stream_changed(old,new)->bool` or implement in core.
  - `boost_color_code` re-exported from floating.

- [ ] **Step 1: Write failing main UI tests**
  Assert:
  - Boost label color: `!ok -> red`; `100 ok -> accent`; `150 ok -> amber`; `250 ok -> amber`; `251 ok -> red`; `300 ok -> red`.
  - Hint: `!ok && percent>100 -> unsupported/red`; else `percent>100 && !running -> bg_hint/amber`; else `warning/secondary`. Active chip percent equals percent only for `100,150,200,300`, else `0`.
  - Status: running -> hint 0 (`hint_running`), button 2 (`btn_stop_overlay`), danger true; stopped+perm -> hint 1 (`hint_ready`), button 0 (`btn_start_overlay`), danger false; stopped+no perm -> hint 2 (`hint_need_perm`), button 1 (`btn_grant_and_start`), danger false.
  - Row snapshot: initial caches absent -> update flags true, progress `max(0,current-min)`, seek_max `max(1,max-min)`, percent from state; same values -> flags false; value changes update; when seeking, progress cache not updated and update_progress false, but percent updates independently.
  - Opacity: progress `0 -> value 30`, `70 -> 100`, out-of-range clamps; `last_opacity_label` initially saved; same value second time `update_label=false`, changed value returns true and updates.

- [ ] **Step 2: Run tests to confirm failure**
  Run: `cargo test --manifest-path rust/Cargo.toml main_ui::`
  Expected: compile failure.

- [ ] **Step 3: Implement main_ui module**
  Mirror `MainActivity.renderBoostUi`, `refreshServiceStatus`, `updateRow`, opacity listener, and `BoostHelper.formatLabel` usage. Keep all color/threshold/hint decisions here.

- [ ] **Step 4: Run tests**
  Run: `cargo test --manifest-path rust/Cargo.toml main_ui::`
  Expected: PASS.

- [ ] **Step 5: Commit**
  ```bash
  git add rust/src/lib.rs rust/src/main_ui.rs
  git commit -m "Add Rust main UI state module"
  ```

### Task 6: Android JNI backends, core state, non-floating bridge, and Java `NativeBridge`

**Files:**
- Create: `rust/src/android.rs`, `rust/src/core.rs`
- Create: `app/src/main/java/com/tgg/volumecontroller/NativeBridge.java`, `app/src/main/java/com/tgg/volumecontroller/UiRes.java`
- Modify: `rust/src/lib.rs`

**Interfaces:**
- Produces `android.rs`: `store_vm(&JavaVM)` (called from `JNI_OnLoad`), `AndroidPrefs` implementing `PrefsBackend`, `AndroidAudio` implementing `AudioBackend`, `AndroidEnhancer` implementing `EnhancerBackend` (all backed by application `Context` `GlobalRef` + `JavaVM`; catch/clear JNI exceptions, lazy cache `AudioManager` global ref, lazy create/release `LoudnessEnhancer(0)` with disable+release on release, `AudioManager.getStreamMinVolume` only on SDK>=28, flags `1` for `FLAG_SHOW_UI` else `0`, catch set-volume errors).
- Produces `core.rs`: global `Mutex<Option<AppCore>>` with `context`, `prefs`, `audio`, `boost`, `service_running`, `activity_visible`, `main_ui`, `floating: Option<...>` (floating filled in Task 7); helper `jni_guard(default, f)` using `catch_unwind(AssertUnwindSafe(...))`.
- Produces `NativeBridge.java` all native method declarations and array-index constants (exact list below; `UiRes.java` resource-code mapping only).
- Static Java init: `static { System.loadLibrary("volume_controller_core"); }`, `public static void init(Context context) { nativeInit(context.getApplicationContext()); }`.

- [ ] **Step 1: Write JNI-guard unit test in `core.rs`**
  Assert `jni_guard(7, || panic!("boom")) == 7` and `jni_guard(7, || 9) == 9`.

- [ ] **Step 2: Run test to confirm failure**
  Run: `cargo test --manifest-path rust/Cargo.toml core::`
  Expected: compile failure.

- [ ] **Step 3: Implement `android.rs`, `core.rs`, and non-floating JNI exports**
  Implement JNI calls against Android framework using `jni` crate (`JNI_OnLoad` stores `JavaVM`; `AndroidPrefs` uses `getSharedPreferences("volume_controller_prefs", 0)` + `getString/getInt/getBoolean/edit().put...(..).apply()`; `AndroidAudio` uses `getSystemService("audio")` cached global ref + methods `getStreamMinVolume(I)I`, `getStreamMaxVolume(I)I`, `getStreamVolume(I)I`, `setStreamVolume(III)V`; `AndroidEnhancer` uses `new LoudnessEnhancer(0)`, `setTargetGain(I)I`, `getEnabled()Z`, `setEnabled(Z)I`, `release()V`; build SDK via `android.os.Build$VERSION.SDK_INT` static field). Export JNI functions in `lib.rs` matching `NativeBridge` names for: `nativeInit`, all prefs getters/setters, `nativeIsServiceRunning`, `nativeSetActivityVisible`, boost helpers (`nativeGetBoostPercent`, `nativeSetBoostPercent`, `nativeApplyBoost`, `nativeResetBoostSupport`, `nativeReleaseBoost`, `nativeIsBoostSupported`, `nativeFormatBoostLabel`), stream label/metadata (`nativeStreamLabelCode`, `nativeGetMainStreams` returning `{3,2,5,4,0}`), and all `nativeMain*` methods below. Match original Java behavior exactly:
  - `nativeMainInit()`: reset `main_ui` to `new(saved_opacity)` with `current_boost=100`, `boost_ok=true`, row caches empty; `last_opacity_label = prefs.get_opacity_percent()`.
  - `nativeMainStatus(hasPerm)`: update/use `service_running`.
  - `nativeMainRowState(stream, seeking)`: `audio.get_state`, `main_ui::row_snapshot`.
  - `nativeMainSeek(stream, progress)`: `min=audio.get_min`; target `min+progress`; `audio.set_volume(stream,target,false)`; percent = `calc_percent(min,max,target)`; update row cache exactly like Java onProgressChanged (`lastProgress=progress`; if pct changed update `lastPct`) and return `[percent, updatePct ? 1 : 0]`.
  - `nativeMainAdjustRow(stream, delta)`: `audio.adjust(stream,delta,prefs.is_show_system_ui())`; then return row snapshot with `seeking=false`.
  - `nativeMainSyncBoost()`: `current_boost = prefs.get_boost_percent()`; if `>100` reset support check + apply, else `boost_ok=true`; return boost snapshot (uses `service_running`).
  - `nativeMainBoostSliderChanged(progress)`: `current_boost = 100 + progress` (clamped); `boost_ok = boost.apply(current_boost)`; return boost snapshot.
  - `nativeMainBoostSliderStopped()`: `prefs.set_boost_percent(current_boost)`.
  - `nativeMainBoostPreset(percent)`: `current_boost = clamp(percent)`; `prefs.set_boost_percent(current_boost)`; `boost.reset_support_check()`; `boost_ok = boost.apply(current_boost)`; return boost snapshot.
  - `nativeMainBoostSnapshot()`: return boost snapshot using stored `current_boost`/`boost_ok` and `service_running` (computes label color, active chip, hint code/color).
  - `nativeMainOpacityProgress()`: `prefs.get_opacity_percent() - 30`.
  - `nativeMainOpacityChanged(progress)`: value `30 + progress`; update `last_opacity_label` only if changed; return `[value, changed ? 1 : 0]`.
  - `nativeMainOnDestroy()`: if `!service_running` call `boost.release()`.
  - `nativeSetActivityVisible(boolean)` updates flag; `nativeFloatingOnCreate/Destroy` are Task 7 (Task 6 can leave them unimplemented until Task 7).
  - All JNI methods check `AppCore` initialized; if not, return default safely. All panic-contained by `jni_guard`.
  Add exact `NativeBridge.java` declarations/constants:
  ```
  // prefs/running
  nativeInit(Context), nativeGetMode():String, nativeSetMode(String), nativeGetOpacityPercent():int,
  nativeSetOpacityPercent(int), nativeIsShowSystemUi():boolean, nativeSetShowSystemUi(boolean),
  nativeIsAutoStart():boolean, nativeSetAutoStart(boolean), nativeIsServiceEnabled():boolean,
  nativeSetServiceEnabled(boolean), nativeIsServiceRunning():boolean, nativeSetActivityVisible(boolean)
  // boost/audio/meta
  nativeGetBoostPercent():int, nativeSetBoostPercent(int), nativeApplyBoost(int):boolean,
  nativeResetBoostSupport(), nativeReleaseBoost(), nativeIsBoostSupported():boolean,
  nativeFormatBoostLabel(int):String, nativeStreamLabelCode(int):int, nativeGetMainStreams():int[]
  // main
  nativeMainInit(), nativeMainStatus(boolean):int[], nativeMainRowState(int,boolean):int[],
  nativeMainSeek(int,int):int[], nativeMainAdjustRow(int,int):int[], nativeMainSyncBoost():int[],
  nativeMainBoostSliderChanged(int):int[], nativeMainBoostSliderStopped(), nativeMainBoostPreset(int):int[],
  nativeMainBoostSnapshot():int[],
  nativeMainOpacityProgress():int, nativeMainOpacityChanged(int):int[], nativeMainOnDestroy()
  ```
  Constants:
  `BOOST_PERCENT=0, BOOST_OK=1, BOOST_LABEL_COLOR=2, BOOST_ACTIVE_CHIP=3, BOOST_HINT_CODE=4, BOOST_HINT_COLOR=5`;
  `ROW_MIN=0, ROW_MAX=1, ROW_CURRENT=2, ROW_PERCENT=3, ROW_PROGRESS=4, ROW_SEEK_MAX=5, ROW_UPDATE_PROGRESS=6, ROW_UPDATE_PERCENT=7`;
  `STATUS_RUNNING=0, STATUS_HINT_CODE=1, STATUS_BUTTON_CODE=2, STATUS_DANGER=3`;
  `SEEK_PERCENT=0, SEEK_UPDATE=1`.
  `UiRes.java` maps codes to resource IDs only (`streamLabelRes`, `boostLabelColorRes`, `boostHintTextRes`, `boostHintColorRes`, `statusHintRes`, `statusButtonRes`, `statusBadgeTextRes`, `statusBadgeColorRes`, `panelBoostColorRes`, `panelBoostText(ok,percent)`), using exact R.string/R.color names from `strings.xml`/`colors.xml`.
  Floating declarations/constants listed in Task 7 may be added to `NativeBridge.java` in Task 7.

- [ ] **Step 4: Run Rust tests and host check**
  Run: `cargo test --manifest-path rust/Cargo.toml`
  Run: `cargo check --manifest-path rust/Cargo.toml`
  Expected: PASS (old Java code still present and compiles independently; no Java edits yet).

- [ ] **Step 5: Commit**
  ```bash
  git add rust/src/android.rs rust/src/core.rs rust/src/lib.rs app/src/main/java/com/tgg/volumecontroller/NativeBridge.java app/src/main/java/com/tgg/volumecontroller/UiRes.java
  git commit -m "Add Android JNI backends and core bridge"
  ```

### Task 7: Floating JNI bridge

**Files:**
- Modify: `rust/src/core.rs`, `rust/src/lib.rs`
- Modify: `app/src/main/java/com/tgg/volumecontroller/NativeBridge.java`

**Interfaces:**
- Produces floating `AppCore` runtime holding: `FloatingState`, `pill_mode`, `active_stream`, `show_system_ui`, `opacity_percent`, `boost_percent`, `boost_ok/panel_boost_ok`, `anchor_x/y`, `anchor_w/h`, `screen_w/h`, `density`, drag state, touch/drag flags per Task 4.
- `NativeBridge` add declarations/constants:
  ```
  nativeFloatingInit(int screenW,int screenH,float density,int viewW,int viewH):int[] // {x,y,hidden,onRight}
  nativeFloatingReloadSettings():int[] // {modeChanged}
  nativeFloatingAlpha():float
  nativeFloatingOnConfigChanged(int screenW,int screenH,int viewW,int viewH):int[] // {x,y,hidden,onRight}
  nativeFloatingTouchDown(float rawX,float rawY,int currentX,int currentY)
  nativeFloatingTouchMove(float rawX,float rawY,int viewW,int viewH,float touchSlop):int[] // {dragged,dragStarted,x,y,moved}
  nativeFloatingTouchEnd(float rawX,int viewW,int viewH,boolean isUp,boolean hasClickListener):int[] // {animate,fromX,targetX,invokeClick}
  nativeFloatingToggle():int[] // {action,fromX,targetX}; action 0 none,1 animate/reveal,2 open panel,3 close panel
  nativeFloatingAnchorButtonTouch(boolean isUp):int[] // {consumed,animate,fromX,targetX}
  nativeFloatingStepActiveStream(int delta)
  nativeFloatingMarkPanelOpening()
  nativeFloatingPanelClosed()
  nativeFloatingIsPanelOpen():boolean
  nativeFloatingUpdateAllDisplays():int // bitmask
  nativeFloatingCurrentPct():int
  nativeFloatingCurrentMuted():boolean
  nativeFloatingCurrentStream():int
  nativeFloatingCurrentRange():int
  nativeFloatingCurrentProgress():int
  nativeFloatingPanelBoostChanged(int progress):int[] // {percent,ok,colorCode}
  nativeFloatingPanelBoostSnapshot():int[] // {percent,ok,colorCode}
  nativeFloatingPanelSeekChanged(int progress)
  nativeFloatingSeekTracking(boolean seeking)
  nativeFloatingBoostTrackStart()
  nativeFloatingBoostTrackStopAndSave()
  nativeFloatingSelectStream(int stream):boolean
  nativeFloatingToggleMute()
  nativeFloatingPanelPosition(int panelWidth,int panelHeight,int anchorW,int anchorH):int[] // {x,y}
  nativeFloatingPanelWidth():int // dp(250)
  nativeFloatingAutoCollapseMs():int
  nativeFloatingHoldInitialDelayMs():int
  nativeFloatingHoldRepeatIntervalMs():int
  nativeFloatingOnCreate()
  nativeFloatingOnDestroy()
  ```
  Bitmask constants: `UPDATE_ANCHOR_PCT=1, UPDATE_ANCHOR_MUTED=2, UPDATE_PANEL_MUTED=4, UPDATE_PANEL_STREAM=8, UPDATE_PANEL_PCT=16, UPDATE_PANEL_RANGE=32, UPDATE_PANEL_PROGRESS=64, UPDATE_PANEL_BOOST=128`.
  Panel boost array indices: `PANEL_BOOST_PERCENT=0, PANEL_BOOST_OK=1, PANEL_BOOST_COLOR=2`.
  Coordinate array constants: `COORD_X=0, COORD_Y=1, COORD_HIDDEN=2, COORD_ON_RIGHT=3`;
  touch move: `TOUCH_DRAGGED=0, TOUCH_DRAG_STARTED=1, TOUCH_X=2, TOUCH_Y=3, TOUCH_MOVED=4`;
  touch end: `END_ANIMATE=0, END_FROM=1, END_TO=2, END_CLICK=3`;
  toggle: `TOGGLE_ACTION=0, TOGGLE_FROM=1, TOGGLE_TO=2` with actions `TOGGLE_NONE=0, TOGGLE_REVEAL=1, TOGGLE_OPEN=2, TOGGLE_CLOSE=3`;
  anchor button: `BTN_CONSUMED=0, BTN_ANIMATE=1, BTN_FROM=2, BTN_TO=3`.

- [ ] **Step 1: Add pure-helper unit tests in `floating.rs` if gaps found while wiring**
  Verify tests cover reload settings/mode-change flag helper (`mode_changed(old_mode,new_mode)`), stream selection change flag, panel boost snapshot/color for `!ok`, `100`, `150`, `250`, `251`, `300`.

- [ ] **Step 2: Run tests to confirm failure**
  Run: `cargo test --manifest-path rust/Cargo.toml floating::`
  Expected: fails until helpers added.

- [ ] **Step 3: Implement floating JNI exports**
  Exact semantics mirroring current `FloatingVolumeService.java`:
  - `nativeFloatingOnCreate()`: set `service_running=true`; `activity_visible` untouched.
  - `nativeFloatingInit(screenW,screenH,density,viewW,viewH)`: refresh cached prefs (`active_stream`, `show_system_ui`, `opacity_percent`, `boost_percent`), if `boost_percent>100` call `boost.apply`; load mode/`on_right`/`is_hidden`; compute `y = initial_y` using `saved_y = prefs.get_pos_y(defaultY)` where `defaultY=max(dp(80),(screenH-viewH)/2)` and `maxY=max(dp(24),screenH-viewH-dp(24))`, clamp y to `dp(24)..maxY`; `x = anchor_target_x(...)`; reset anchor/panel render caches, clear panel_open; return `{x,y,hidden?1:0,onRight?1:0}`.
  - `nativeFloatingReloadSettings()`: refresh cached prefs, `boost.apply(boost_percent)` (even 100 -> releases); compare mode before/after; return `{modeChanged?1:0}`. Do not reset anchor caches here.
  - `nativeFloatingAlpha()`: `opacity_alpha(opacity_percent, hidden)`.
  - `nativeFloatingOnConfigChanged(...)`: update screen metrics; clamp stored/current y with same `maxY` and set x target based on on_right/hidden; return `{x,y,hidden,onRight}` (use same viewW/H passed).
  - `nativeFloatingTouchDown(rawX,rawY,currentX,currentY)`: sync `anchor_x=currentX`, `anchor_y=currentY`; call `DragState.down(anchor_x,anchor_y,rawX,rawY)`.
  - `nativeFloatingTouchMove(...)`: call DragState.move with current anchor clamp; if drag starts while panel_open Java will hide panel via `dragStarted` result; update stored anchor_x/y; return `{dragged?1:0, dragStarted?1:0, x, y, moved?1:0}` (on non-dragged return current x,y and flags false/0).
  - `nativeFloatingTouchEnd(rawX,...,isUp,hasClickListener)`: if `dragged`: compute `snap_decision` from current anchor_x/y and release rawX; update `on_right/is_hidden`; compute targetX via `anchor_target_x`; save position prefs with current y/on_right/hidden; fromX=anchor_x; set anchor_x=targetX; animate = fromX != targetX; return `{animate?1:0, fromX, targetX, 0}`. If !dragged && isUp: if hidden -> reveal (`hidden=false`, save prefs, targetX, fromX, set anchor_x targetX, animate); else if hasClickListener -> invokeClick=1; else no-op. Clear drag state. If !isUp not dragged -> no-op.
  - `nativeFloatingToggle()`: if hidden -> reveal (same save/alpha/target semantics) return action=1, fromX, targetX; else if panel_open -> action=3; else action=2.
  - `nativeFloatingAnchorButtonTouch(isUp)`: if !hidden return `{0,0,0,0}`; if hidden and isUp -> reveal (save prefs, target), return `{1, animate, fromX, targetX}`; if hidden and not up -> `{1,0,0,0}`.
  - `nativeFloatingStepActiveStream(delta)`: `audio.adjust(active_stream, delta, show_system_ui)`.
  - `nativeFloatingMarkPanelOpening()`: `state.panel_open=true`, reset panel caches, reset `panel_boost_ok`? original cache reset includes lastPanelBoost=-1; keep boostPercent; clear panel caches.
  - `nativeFloatingPanelClosed()`: `panel_open=false`; reset panel caches; `is_user_seeking_boost=false`; leave `is_user_seeking` as original.
  - `nativeFloatingIsPanelOpen()`: read state flag.
  - `nativeFloatingUpdateAllDisplays()`: call `audio.get_state(active_stream)`, run `state.update_all_displays(&state, boost.is_supported())`; store panel boost snapshot data exactly: if bit 128 set, `panel_boost_ok = boost.is_supported()` and set lastPanelBoost internally in state (as original `updatePanelBoostLabel` does). Return bitmask.
  - Getters return state's cached current values (store `last_state` in runtime on each update; when called before update default state computed? Java only calls after bit set; define getters recompute from `last_stream_state` stored during update, or call audio state? Original uses local `state` computed in updateAllDisplays. Store it). Range = `max(1,max-min)`; progress = `max(0,current-min)`.
  - `nativeFloatingPanelSeekChanged(progress)`: `min=audio.get_min(active_stream)`, set volume `min+progress` false.
  - `nativeFloatingSeekTracking(seeking)` sets flag.
  - `nativeFloatingBoostTrackStart()`: set `is_user_seeking_boost=true`.
  - `nativeFloatingBoostTrackStopAndSave()`: set `is_user_seeking_boost=false`; `prefs.set_boost_percent(boost_percent)`.
  - `nativeFloatingPanelBoostChanged(progress)`: `boost_percent=100+progress` (clamped), `panel_boost_ok = boost.apply(boost_percent)`, update `lastPanelBoost=boost_percent`, compute color `boost_color_code(ok, boost_percent)`, return `{percent, ok?1:0, color}`. Does NOT persist prefs.
  - `nativeFloatingPanelBoostSnapshot()`: return `{boost_percent, panel_boost_ok?1:0, color}` using current stored panel_boost_ok.
  - `nativeFloatingSelectStream(stream)`: if same return false; else active_stream=stream, `prefs.set_active_stream(stream)`, return true.
  - `nativeFloatingToggleMute()`: `audio.toggle_mute(&mut prefs, active_stream, show_system_ui)`; ignore return.
  - `nativeFloatingPanelPosition(panelWidth,panelHeight,anchorW,anchorH)`: call `panel_position(...)` with panelWidth as passed px? Original computes `panelW=dp(250)` for position, panelHeight actual, anchor_x/y stored, on_right, screen dims, density; Java passes actual measured panel width/height but original uses dp(250) for panelW; use `dp(density, PANEL_WIDTH_DP)` for `panel_w` and clamp; anchorW/anchorH passed from Java view width/height. Return `{x,y}`.
  - `nativeFloatingPanelWidth()` returns `dp(density, PANEL_WIDTH_DP)`; timing getters return `AUTO_COLLAPSE_MS`, `HOLD_INITIAL_DELAY_MS`, `HOLD_REPEAT_INTERVAL_MS`.
  - `nativeFloatingOnDestroy()`: `service_running=false`; if `!activity_visible` call `boost.release()`.
  - `nativeFloatingInit` needs Java passes `mode`? Java reads `NativeBridge.nativeGetMode()` to pick layout, then calls init; Rust also reads prefs mode. Fine.

- [ ] **Step 4: Run tests/check**
  Run: `cargo test --manifest-path rust/Cargo.toml`
  Run: `cargo check --manifest-path rust/Cargo.toml`
  Expected: PASS.

- [ ] **Step 5: Commit**
  ```bash
  git add rust/src/core.rs rust/src/lib.rs app/src/main/java/com/tgg/volumecontroller/NativeBridge.java
  git commit -m "Add Rust floating bridge and JNI exports"
  ```

### Task 8: Thin Java shell — `MainActivity`, `BootReceiver`, `VolumeTileService`

**Files:**
- Modify: `app/src/main/java/com/tgg/volumecontroller/MainActivity.java`
- Modify: `app/src/main/java/com/tgg/volumecontroller/BootReceiver.java`
- Modify: `app/src/main/java/com/tgg/volumecontroller/VolumeTileService.java`

**Interfaces:**
- Consumes: `NativeBridge`, `UiRes`, `FloatingVolumeService` start/stop/notify; Task 6/7 native methods/constants.
- Produces: thin UI/platform adapters with same layout IDs, listeners, lifecycles, permissions, intents, toasts, request codes, receiver filters.

- [ ] **Step 1: Rewrite `MainActivity`**
  Keep exact XML/view binding and UI order/flows from current file; remove all logic state (no `StreamRow` min/max/lastProgress/lastPct, no `currentBoost`/`boostOk`/`lastOpacityLabel`, no `isVisible`, no boost color/hint/status decisions). Required wiring:
  - `onCreate`: `NativeBridge.init(this)` before `super.onCreate`, then `NativeBridge.nativeMainInit()` after `setContentView`/find views. Bind same listeners; for mode chips call `NativeBridge.nativeSetMode("bubble"/"pill")`, `refreshModeChips()`, notify service. Opacity: saved=`nativeGetOpacityPercent()`, `seekOpacity.setMax(70)`, `seekOpacity.setProgress(nativeMainOpacityProgress())`, label `saved+"%"`; listener on progress fromUser: `int[] r=nativeMainOpacityChanged(progress)` -> `pendingOpacityValue=r[0]`; if `r[1]==1` set label `r[0]+"%"`; postDelayed 100ms debounce unchanged; onStop remove callbacks, `pendingOpacityValue` stored, pending=false, `nativeSetOpacityPercent(pendingOpacityValue)`, notify service. Switches use native getters/setters + notify system UI; auto-start only prefs. Boost controls: seek max 200; slider fromUser `applyBoostSnapshot(nativeMainBoostSliderChanged(progress))`; stop `nativeMainBoostSliderStopped()`, notify service, `applyBoostSnapshot(nativeMainBoostSnapshot())`; presets call `nativeMainBoostPreset(percent)`, set seek progress `snapshot[BOOST_PERCENT]-100`, notify service, `applyBoostSnapshot(snapshot)`. `buildStreamRows` uses `nativeGetMainStreams()`, inflates `item_volume_row`, gets label resource via `UiRes.streamLabelRes(nativeStreamLabelCode(stream))`, gets initial `nativeMainRowState(stream,false)` and sets seek max `ROW_SEEK_MAX` + applies update flags; seek listener fromUser: `int[] r=nativeMainSeek(stream,progress)` and if `r[SEEK_UPDATE]==1` set percent `r[SEEK_PERCENT]+"%"`; onStart/Stop set `row.seeking`; up/down call `nativeMainAdjustRow(stream, ±1)` and apply row update flags. Keep order `setupBoostControls(); buildStreamRows(); refreshModeChips(); refreshServiceStatus(); refreshAllSliders();`.
  - `applyBoostSnapshot(int[] snap)`: set `tvBoostVal` text `nativeFormatBoostLabel(snap[BOOST_PERCENT])`, label color `UiRes.boostLabelColorRes(snap[BOOST_LABEL_COLOR])`; chips active/idle based on `snap[BOOST_ACTIVE_CHIP]` (`100/150/200/300` else none active); hint text `UiRes.boostHintTextRes(snap[BOOST_HINT_CODE])`, hint color `UiRes.boostHintColorRes(snap[BOOST_HINT_COLOR])`.
  - `applyRowUpdate(StreamRow row,int[] r)`: if `r[ROW_UPDATE_PROGRESS]==1` set seek progress; if `r[ROW_UPDATE_PERCENT]==1` set percent text.
  - `refreshServiceStatus`: `int[] st=NativeBridge.nativeMainStatus(Settings.canDrawOverlays(this))`; badge text/color via `UiRes` using `STATUS_RUNNING`; hint via `STATUS_HINT_CODE`; button text via `STATUS_BUTTON_CODE`; button background `STATUS_DANGER==1 ? bg_btn_danger : bg_btn_primary`; then `renderBoostUi()` -> `applyBoostSnapshot(nativeMainBoostSnapshot())`.
  - `refreshAllSliders`/`refreshStreamSlider(stream)`: call `nativeMainRowState(stream, row.seeking)` and apply flags (note native caches own all last values).
  - `onResume`: `nativeSetActivityVisible(true)`; register receiver same; `refreshServiceStatus()`; `int[] snap=nativeMainSyncBoost(); seekBoost.setProgress(snap[BOOST_PERCENT]-100); applyBoostSnapshot(snap); refreshAllSliders();`. `onPause`: `nativeSetActivityVisible(false)`; flush pending opacity with `nativeSetOpacityPercent`; unregister. `onDestroy`: `nativeMainOnDestroy()`.
  - `onToggleOverlayClicked`: check `NativeBridge.nativeIsServiceRunning()`; stop sets `nativeSetServiceEnabled(false)` + `FloatingVolumeService.stop`; start checks overlay permission, asks notification permission same, `startOverlayNow` sets native enabled true + starts + 250ms refresh. Keep `updateReceiver` volume/state behavior (on state changed refresh status; volume changed refresh one stream or all; else refresh all) using native row state getters. Keep `Toast`, intents, request codes 2001/2002, `requestPermissions`, `onActivityResult` exact.
  - Remove all old `Prefs`/`VolumeHelper`/`BoostHelper`/`FloatingVolumeService.isRunning` references from this file.

- [ ] **Step 2: Rewrite `BootReceiver` and `VolumeTileService`**
  - `BootReceiver.onReceive`: `NativeBridge.init(context)`; same action check; condition `NativeBridge.nativeIsAutoStart() && NativeBridge.nativeIsServiceEnabled() && Settings.canDrawOverlays(context)` -> `FloatingVolumeService.start(context)`.
  - `VolumeTileService`: `NativeBridge.init(this)` in `onCreate` (or before each native call; ensure `nativeInit` called); `onStartListening` sync; `onClick` checks overlay permission then starts `MainActivity` with `NEW_TASK` via `startActivityAndCollapse` if missing; else toggles using `nativeIsServiceRunning`, `nativeSetServiceEnabled`, `FloatingVolumeService.start/stop`; `syncTile` reads `nativeIsServiceRunning`, state active/inactive, label `R.string.tile_label`. `requestUpdate` unchanged.

- [ ] **Step 3: Verify no legacy logic references in these three files**
  Run: `rg "Prefs\\.|VolumeHelper|BoostHelper|FloatingVolumeService\\.isRunning|isVisible" app/src/main/java/com/tgg/volumecontroller/MainActivity.java app/src/main/java/com/tgg/volumecontroller/BootReceiver.java app/src/main/java/com/tgg/volumecontroller/VolumeTileService.java`
  Expected: no matches (except `FloatingVolumeService.start/stop/notifySettingsUpdated`).
  Run: `cargo test --manifest-path rust/Cargo.toml`
  Expected: PASS.

- [ ] **Step 4: Commit**
  ```bash
  git add app/src/main/java/com/tgg/volumecontroller/MainActivity.java app/src/main/java/com/tgg/volumecontroller/BootReceiver.java app/src/main/java/com/tgg/volumecontroller/VolumeTileService.java
  git commit -m "Rewire main screen, boot receiver, and tile to Rust core"
  ```

### Task 9: Thin Java shell — `FloatingVolumeService` and delete old helpers

**Files:**
- Modify: `app/src/main/java/com/tgg/volumecontroller/FloatingVolumeService.java`
- Delete: `app/src/main/java/com/tgg/volumecontroller/Prefs.java`, `VolumeHelper.java`, `BoostHelper.java`

**Interfaces:**
- Consumes: Task 7 floating native methods/constants, `NativeBridge`, `UiRes`, existing XML layouts/resources.
- Produces: thin floating service adapter; old Java helper classes removed.

- [ ] **Step 1: Rewrite `FloatingVolumeService`**
  Keep exact XML inflation, view IDs, WindowManager flags/types/gravity, notification channel/id/actions/foreground compat, receiver filters, permission checks, broadcast actions, gesture exclusion, click/touch/repeat/panel behavior. Replace logic:
  - `onCreate`: `NativeBridge.init(this)`, `NativeBridge.nativeFloatingOnCreate()`, same setup (windowManager, handler, touchSlop, refreshScreenMetrics, channel, foreground notification, receiver). Native init/boost happens on first `setupAnchorView` via `nativeFloatingInit`; keep `refreshScreenMetrics()` platform metrics.
  - `setupAnchorView`: remove cache reload/state fields; mode string from `nativeGetMode()` for layout choice; measure estW/H; `int[] init=NativeBridge.nativeFloatingInit(screenWidth,screenHeight,density,estW,estH)`; create params with same flags including `FLAG_LAYOUT_NO_LIMITS`, gravity LEFT, set x/y from `init[COORD_X/Y]`; attach same listeners; `applyOpacity()` reads `nativeFloatingAlpha()`; `applyGestureExclusion()` same; `updateAllDisplays()`; add view.
  - `attachDragListener`: ACTION_DOWN cancels animator, calls `nativeFloatingTouchDown(rawX,rawY,anchorParams.x,anchorParams.y)`; ACTION_MOVE calls `nativeFloatingTouchMove(rawX,rawY,viewW,viewH,touchSlop)`; if `TOUCH_DRAG_STARTED==1` and panel open hidePanel(); if `TOUCH_MOVED==1` set anchorParams x/y from `TOUCH_X/TOUCH_Y` and updateViewSafe; ACTION_UP/CANCEL calls `nativeFloatingTouchEnd(rawX,w,h,action==UP,onClick!=null)`; call `applyOpacity()`; if `END_ANIMATE==1` call `animateAnchorX(r[END_FROM],r[END_TO])`; if `END_CLICK==1` run `onClick` (native handles hidden tap reveal internally; if onClick null no click). Keep same behavior via Rust results.
  - `attachRepeatButton`: if `isAnchorButton`: call `nativeFloatingAnchorButtonTouch(action==UP)`; if `BTN_CONSUMED==1`: when action==UP call `applyOpacity()`; if `BTN_ANIMATE==1` call `animateAnchorX(r[BTN_FROM],r[BTN_TO])`; return true. Otherwise same pressed/timing logic; repeat runnable calls `nativeFloatingStepActiveStream(delta); updateAllDisplays(); resetAutoCollapse();` with delays from native timing getters (store in fields on create). On UP/CANCEL same cleanup.
  - `togglePanel`: `int[] t=nativeFloatingToggle()`; action `t[TOGGLE_ACTION]`: `TOGGLE_REVEAL` -> `applyOpacity(); if (t[TOGGLE_FROM] != t[TOGGLE_TO]) animateAnchorX(t[TOGGLE_FROM],t[TOGGLE_TO]);`; `TOGGLE_OPEN` -> `showPanel()`; `TOGGLE_CLOSE` -> `hidePanel()`.
  - `animateAnchorX(from,target)`: same ValueAnimator `ofInt`, duration 160, `DecelerateInterpolator`, update listener updates anchorParams.x/updateViewSafe if changed.
  - `showPanel`: inflate/bind same views; chips listener calls `nativeFloatingSelectStream(stream)`, if changed updateAllDisplays, always resetAutoCollapse; repeat buttons with `isAnchorButton=false`; panel seek fromUser `nativeFloatingPanelSeekChanged(progress); updateAllDisplays(); resetAutoCollapse()`; seek start/stop `nativeFloatingSeekTracking(true/false)` + remove/reset auto collapse; boost slider fromUser `int[] b=nativeFloatingPanelBoostChanged(progress); updatePanelBoostLabel(b); resetAutoCollapse()`; boost start `nativeFloatingBoostTrackStart()` + remove auto; stop `nativeFloatingBoostTrackStopAndSave()` + reset; mute click `nativeFloatingToggleMute(); updateAllDisplays(); resetAutoCollapse()`; settings/close same. Panel params width `NativeBridge.nativeFloatingPanelWidth()`, height WRAP_CONTENT, same flags/gravity; call `nativeFloatingMarkPanelOpening()`; `updateAllDisplays()`; measure panel and position using `nativeFloatingPanelPosition(panelW,panelH,anchorW,anchorH)` with `panelW=NativeBridge.nativeFloatingPanelWidth()`, `anchorW/H` from view when >0 else measured dimensions (matching originals); set panelParams x/y from returned `COORD_X/Y`; then add view and resetAutoCollapse.
  - `updateAllDisplays`: call native bitmask; apply flags to views exactly per Task 7 constants:
    - anchor pct -> pillPct.setText(nativeFloatingCurrentPct+"%"); anchor muted -> bubbleIcon.setImageResource(muted?ic_volume_off:ic_volume_up);
    - if panel open/view present: muted -> panelIcon resource + panelBtnMute text; stream -> panelTitle label using `UiRes.streamLabelRes(nativeStreamLabelCode(stream))` + chip backgrounds exact; pct -> panelPercent text; range -> `panelSeekBar.setMax(nativeFloatingCurrentRange())`; progress -> setProgress(nativeFloatingCurrentProgress()); boost -> panelBoostSeekBar.setProgress(snapshot[PANEL_BOOST_PERCENT]-100) + `updatePanelBoostLabel(snapshot)`.
  - `updatePanelBoostLabel(int[] b)`: set text `b[OK]==1 ? b[PERCENT]+"%" : "N/A"` (via `UiRes.panelBoostText`) and color `UiRes.panelBoostColorRes(b[COLOR])`.
  - `hidePanel`: remove/cancel refs same; call `nativeFloatingPanelClosed()`.
  - `resetAutoCollapse`: if `!nativeFloatingIsPanelOpen()` return; remove/postDelayed autoCollapse with `nativeFloatingAutoCollapseMs()`.
  - `onConfigurationChanged`: refreshScreenMetrics; if anchor: cancel animator; `int[] r=nativeFloatingOnConfigChanged(screenWidth,screenHeight,viewW,viewH)`; set anchorParams x/y; updateViewSafe; if panel view open (`panelView != null && nativeFloatingIsPanelOpen()`) positionPanelNextToAnchor (measure panel + nativeFloatingPanelPosition + updateViewSafe if attached).
  - `onStartCommand`: same ACTION handling; VOL_UP/DOWN call `nativeFloatingStepActiveStream(±1); updateAllDisplays();`; UPDATE_SETTINGS permission same then `int[] r=nativeFloatingReloadSettings(); if(anchorView==null || r[0]==1){hidePanel();setupAnchorView();} else {applyOpacity();updateAllDisplays();}`.
  - `onDestroy`: call `nativeFloatingOnDestroy()`; same cancel/handler/hidePanel/remove/unregister/broadcast/state updates; no static `isRunning` field; no BoostHelper.
  - Keep `public static void start/stop/notifySettingsUpdated`, `broadcastStateChanged`, notification builder, receiver unchanged except references.

- [ ] **Step 2: Delete obsolete helper classes and verify**
  Run: `git rm app/src/main/java/com/tgg/volumecontroller/Prefs.java app/src/main/java/com/tgg/volumecontroller/VolumeHelper.java app/src/main/java/com/tgg/volumecontroller/BoostHelper.java`
  Run: `rg "Prefs|VolumeHelper|BoostHelper|isRunning|MainActivity\\.isVisible" app/src/main/java/com/tgg/volumecontroller`
  Expected: only native method/constant names or unrelated (no deleted Java class references). Confirm resources/manifest untouched: `git diff --stat 9ac5c7e -- app/src/main/res app/src/main/AndroidManifest.xml` (empty).
  Run: `cargo test --manifest-path rust/Cargo.toml`
  Expected: PASS.

- [ ] **Step 3: Commit**
  ```bash
  git add app/src/main/java/com/tgg/volumecontroller/FloatingVolumeService.java
  git commit -m "Rewire floating service to Rust core and remove Java helpers"
  ```

### Task 10: Gradle/Rust build integration, ProGuard, CI, and release verification

**Files:**
- Create: `scripts/build-rust.sh`
- Modify: `app/build.gradle`, `app/proguard-rules.pro`, `.github/workflows/build-apk.yml`

**Interfaces:**
- Consumes: Rust crate, Gradle Android build, GitHub Actions.
- Produces: reproducible release APK with `libvolume_controller_core.so` in all 4 ABIs, overwriting `v1.3.0` asset `VolumeController-v1.3.apk`.

- [ ] **Step 1: Add build script and Gradle hook**
  Create executable `scripts/build-rust.sh`:
  ```bash
  #!/usr/bin/env bash
  set -euo pipefail
  ROOT="$(cd "$(dirname "$0")/.." && pwd)"
  OUT="$ROOT/app/src/main/jniLibs"
  rm -rf "$OUT"
  mkdir -p "$OUT"
  export RUSTFLAGS="${RUSTFLAGS:-} -C link-arg=-Wl,-z,max-page-size=16384"
  cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -t x86 -p 26 -o "$OUT" build --release --manifest-path "$ROOT/rust/Cargo.toml"
  ```
  In `app/build.gradle` add after `android {}`:
  ```groovy
  tasks.register('buildRust', Exec) {
      workingDir rootProject.projectDir
      commandLine 'bash', 'scripts/build-rust.sh'
  }
  tasks.named('preBuild') { dependsOn 'buildRust' }
  ```
  Keep package/version/signing/proguard settings unchanged.
  In `app/proguard-rules.pro` add:
  ```
  -keep class com.tgg.volumecontroller.NativeBridge { *; }
  ```
  (Critical: JNI symbol names include the Java class/method names.)

- [ ] **Step 2: Update GitHub Actions workflow**
  In `.github/workflows/build-apk.yml`:
  - Keep `push`/`workflow_dispatch`, permissions, JDK 17, release tag `v1.3.0`, release name/body/assets `VolumeController-v1.3.apk`.
  - Add after JDK setup:
    ```yaml
    - name: Set up Rust
      uses: dtolnay/rust-toolchain@stable
      with:
        targets: aarch64-linux-android,armv7-linux-androideabi,i686-linux-android,x86_64-linux-android
    - name: Install cargo-ndk
      run: cargo install cargo-ndk --version 3.5.4 --locked
    ```
  - Update SDK step to install NDK `27.0.12077973`, write `ANDROID_NDK_HOME` and `ANDROID_NDK_ROOT` to `$GITHUB_ENV` (`SDK_ROOT="${ANDROID_HOME:-/usr/local/lib/android/sdk}"`; NDK path `$SDK_ROOT/ndk/27.0.12077973`), keeping platform 34/build-tools 34.0.0.
  - Add `cargo test --manifest-path rust/Cargo.toml` step before Gradle build.
  - Add APK native lib verification step after build/copy: assert `unzip -l app/build/outputs/apk/release/app-release.apk | grep -c 'lib/.*/libvolume_controller_core.so'` equals `4`.
  - In publish step add `overwrite_files: true` (keep tag/name/body/files) so existing `v1.3.0` asset `VolumeController-v1.3.apk` is replaced.

- [ ] **Step 3: Verify locally before push**
  Run: `cargo test --manifest-path rust/Cargo.toml` -> PASS.
  Run: `git diff --stat 0464509 -- app/src/main/res app/src/main/AndroidManifest.xml` -> empty.
  Check `app/build.gradle` still has `applicationId "com.tgg.volumecontroller"`, `versionCode 4`, `versionName "1.3.0"`.
  If local Android SDK/NDK unavailable, defer APK build check to CI step 4.

- [ ] **Step 4: Commit, push, and verify CI/release**
  ```bash
  git add scripts/build-rust.sh app/build.gradle app/proguard-rules.pro .github/workflows/build-apk.yml
  git commit -m "Build Rust core in Gradle and CI"
  git push origin main
  ```
  Watch `gh run watch <run-id> --repo Tgg1141/volume-controller --exit-status`; expected build success including Rust tests and 4-ABI check. Verify release `v1.3.0` still has asset `VolumeController-v1.3.apk` with updated size; optionally download APK and confirm `unzip -l` shows all four `.so` files. If CI fails, fix reported errors and push follow-up commit.

## Self-Review

- **Spec coverage:** Goals/non-goals/constraints covered by Tasks 1-10: Rust modules own prefs/boost/audio/floating/main UI; Java shell keeps resources/manifest/package/version/prefs keys; build/CI overwrite same `v1.3.0` asset; signing unchanged. Checked no resource/manifest edits. Manual device smoke checklist from spec should be run by user after release (same features + prefs).
- **Step scan:** Every task has failing test/check -> implementation -> passing test/check -> commit; Java tasks have grep/cargo checks and final CI build verification.
- **Type consistency:** `PrefsBackend`, `AudioBackend`, `EnhancerBackend`, `FloatingState`, `MainUiState`, native method names/array constants, `UiRes` helpers, and `COORD_*`/`TOUCH_*`/`UPDATE_*`/`END_*`/`TOGGLE_*`/`BTN_*`/`PANEL_BOOST_*` constants are defined once and reused consistently; `nativeMainBoostSnapshot` and floating timing/panel-width methods are included in Task 6/7 interfaces.
- **Review Focus:** Each of the five focus lines has a named test in Task 1/2/3/4/5/6 (boost failure: Task 1; prefs compat: Task 2; audio errors: Task 3; geometry/RTL/rotation/small-screen: Task 4; drag/snap/reveal boundaries: Task 4; render caches: Tasks 4/5; panic guard: Task 6).
- **Proportion:** Plan states signatures, exact values, and test assertions; implementation bodies are left to the task executors.

