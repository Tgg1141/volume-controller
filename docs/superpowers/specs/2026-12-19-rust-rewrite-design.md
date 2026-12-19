# Rust Rewrite Design — Volume Controller

Date: 2026-12-19
Status: Draft for approval

## Intent and why

Rewrite the Volume Controller Android app's logic in Rust while keeping the
existing app an **exact copy** of today's `v1.3.0` from the user's point of
view: same UI, same features, same behavior, same package
`com.tgg.volumecontroller`, same version, and same release artifact name.
The goal is a Rust implementation of all application logic, not a redesign.

## Goals

- Move all application logic out of Java into a Rust crate compiled as a
  native library and loaded through JNI.
- Keep the exact current UI: all XML layouts, drawables, colors, styles,
  strings (English and Arabic), icons, theme, manifest declarations, package
  name `com.tgg.volumecontroller`, `versionCode 4`, and `versionName 1.3.0`.
- Keep every current behavior, including edge hiding/revealing, floating
  bubble/pill modes, panel controls, Sound Booster (100%–300%),
  volume-stream controls, opacity, notifications, Quick Settings tile,
  boot auto-start, edit/persisted position, and all timings/thresholds.
- Preserve compatibility with existing installs: same SharedPreferences file
  name and keys, same defaults/clamping, same broadcast/action strings, same
  request codes and notification IDs, so updating over the Java `v1.3.0`
  with a matching signature keeps settings and behaves the same. Signing
  stays exactly as today (Gradle debug signing config / CI ephemeral key;
  no secrets or keystore changes), so an uninstall may still be required
  between CI builds, the same as previous releases.
- Keep the existing Gradle/Android project shell and CI release flow.

## Non-goals

- No UI redesign, no new features, no string/layout/resource changes.
- No change to package id, version, permissions, exported components, or
  minimum/target SDK.
- No change to the user-visible release name/tag (`v1.3.0`).

## Anti-goals

- Do not leave business logic duplicated in Java.
- Do not drop any feature to make the port simpler.
- Do not replace Android framework UI with a custom Rust-rendered UI.
- Do not break prefs compatibility or behavior on Arabic/RTL devices.

## Constraints

- Android requires Java/Kotlin manifest components and Android View
  listeners. Therefore the Java side must remain as a thin platform adapter
  for Activity/Service/Tile/Receiver classes, view binding, and WindowManager
  calls.
- All decisions, calculations, state machines, preferences, audio/boost
  operations, geometry, thresholds, and render-diff logic live in Rust.
- The APK will grow because it will contain Rust native libraries; size is
  not required to remain ~47 KB.
- Builds must work in GitHub Actions from a clean checkout with no local
  Rust/Android toolchain assumptions.

## Approaches considered

1. **Rust core + thin Java shell (chosen).** Keep the Android project,
   resources, and minimal component/view adapters in Java. Port all logic to
   a Rust `cdylib` via JNI. Preserves exact UI and behavior; adds native lib
   size and NDK/CI work.
2. **Pure Rust app (`NativeActivity`/custom renderer).** Rejects exact copy:
   XML UI cannot be preserved, non-activity Android components still require
   Java shims, and behavior/accessibility/perf differ.
3. **Only audio engine in Rust.** Smaller change, but does not satisfy the
   request to rewrite the app in Rust.

## Architecture

### Repository layout

- `rust/` — new Rust crate (`volume_controller_core`) with `Cargo.toml` and
  `src/`:
  - `lib.rs` — JNI entry points (`#[no_mangle] extern "system"`) and panic
    containment.
  - `android.rs` — JNI helpers/cached JVM/application context and safe calls
    to Android framework objects.
  - `prefs.rs` — all persisted preferences, keys, defaults, and clamping.
  - `audio.rs` — stream constants/cache, min/max/current queries, percent
    math, volume set/adjust, mute toggle/restore, stream-label keys.
  - `boost.rs` — `LoudnessEnhancer` session `0` state machine, clamp/gain/
    label/support math, attach/apply/reset/release.
  - `floating.rs` — floating anchor/panel state machine, drag/snap/hide
    thresholds, reveal, geometry, opacity alpha, rotation clamping, render
    cache/diff state, auto-collapse/selection logic.
  - `main_ui.rs` — main-screen state, boost UI state, opacity debounce value,
    service status state, stream rows state, and view-update decision data.
  - `model.rs` — plain shared types/enums returned across JNI.
- `app/src/main/java/com/tgg/volumecontroller/` — only thin platform shell:
  - `MainActivity.java` — inflates existing layout, binds views, registers
    receiver, forwards input/lifecycle events to Rust, applies returned UI
    state (string resource ids, colors, backgrounds, text, toggle states).
  - `FloatingVolumeService.java` — foreground service lifecycle, notification
    build, WindowManager add/update/remove, XML inflation, view hierarchy and
    touch/seek callbacks, animation/Handler scheduling. All decisions and
    computed values come from Rust.
  - `VolumeTileService.java`, `BootReceiver.java` — thin component wrappers
    calling Rust for decisions/actions.
  - `NativeBridge.java` — `System.loadLibrary("volume_controller_core")` and
    native method declarations; no business logic.
  - `Prefs.java`, `VolumeHelper.java`, `BoostHelper.java` are removed.
- Existing resources (`res/**`), `AndroidManifest.xml`, `strings.xml` files,
  layouts, drawables, colors, styles, and locale config remain byte-for-byte
  unchanged.

### Java/Rust boundary

Java is a platform adapter only: it owns Android `View`, `WindowManager`,
`Handler`, `Intent`, `Notification`, `NotificationChannel`, `PendingIntent`,
`TileService`, `Activity`, `Service`, and `BroadcastReceiver` wiring. It
performs no threshold checks, arithmetic, clamping, state transitions,
formatting decisions, audio policy, boost policy, geometry decisions, or
render-diff decisions.

Rust is the source of truth for all application state and calculations.
Native methods take primitive/value arguments and return primitive values or
small immutable state snapshots/command records. Java applies those results
to views/windows. Examples of Rust-owned decisions:

- Stream percent calculation, min/max caching, clamping, set/adjust volume,
  mute restore choice, muted status, stream label key.
- Boost clamp (`100..300`), linear gain `((p - 100) * 1500) / 200` rounded,
  label formatting (`100%` or `N% (+X.X dB)`), supported flag, session-0
  `LoudnessEnhancer` lifecycle, release when `100%` or inactive.
- Preferences file/keys/defaults/clamping and cache refresh rules.
- Main-screen state: mode bump, opacity value/label/color state, service
  status text/button/background selection, boost label/color/chip/hint
  selection, stream row percent/progress/last-render cache.
- Floating state: current mode, hidden/right flags, position x/y, panel open
  state, active stream, opacity alpha (with hidden dimming
  `max(0.35, base*0.55)`), drag clamping (`minX = -(w - peek)`,
  `maxX = screenW - peek`, vertical clamp `24dp`), peek size (`14dp` pill /
  `16dp` bubble), hide thresholds (`8dp` position, `20dp` release zone),
  target X for right/left hidden/visible, snap edge choice, reveal, rotation
  clamping, panel placement math, and render cache keys.

Android-side threading/timers remain in Java as platform plumbing: Handler
delays (auto-collapse `8000ms`, hold repeat `350ms`/`110ms`, opacity debounce
`100ms`, status refresh `250ms`) and `ValueAnimator` duration `160ms` with
`DecelerateInterpolator` are applied by Java using constants/decisions
provided by Rust. Rust supplies event/state results at each callback.

JNI details:

- Use the `jni` crate (or equivalent thin JNI crate) for safe JNI bindings;
  no other runtime dependencies.
- `JNI_OnLoad` stores the `JavaVM`; Rust obtains an application `Context`
  global reference at initialization and releases boost effects on lifecycle
  end.
- All native entry points catch panics (`catch_unwind`) and translate errors
  to safe default/no-op returns; never unwind across FFI.
- Java calls use the same main-thread/Handler patterns as today. Rust caches
  `AudioManager`/min/max like the current Java app; prefs use Android
  `SharedPreferences` via JNI as the backing store so existing data remains.
- JNI exceptions from framework calls (e.g. DND `SecurityException`,
  restricted audio session) are cleared/handled exactly like today's Java
  `try/catch` behavior.

### Build and CI

- Add a Gradle task (or script invoked by Gradle) that builds the Rust crate
  for all four Android ABIs (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`)
  with Android NDK and copies `libvolume_controller_core.so` into generated
  `jniLibs/<abi>/` before native-lib packaging. Pure host `cargo test` is
  available separately for Rust unit tests.
- Release profile: `opt-level = "z"`, `lto = true`, `codegen-units = 1`,
  `panic = "unwind"` (required so native entry points can contain panics with
  `catch_unwind`), `strip = "symbols"`; link with 16 KB page alignment for
  64-bit ABIs.
- Update `.github/workflows/build-apk.yml` to set up Rust targets and
  cargo-ndk + Android NDK (r27 or newer), run Rust tests, build all ABIs,
  and continue building the existing Gradle release APK.
- Keep release identity `VolumeController-v1.3.apk`, package
  `com.tgg.volumecontroller`, `versionCode 4`, and tag `v1.3.0`. Workflow
  uploads/overwrites the existing `v1.3.0` release asset named
  `VolumeController-v1.3.apk` (`overwrite_files: true` or equivalent),
  preserving the release title/body intent.
- Add ProGuard keep rule for `NativeBridge` native methods; R8 shrinking
  stays enabled.

### Exact behavior preservation checklist

- All `v1.3.0` features: bubble/pill modes, edge drag-to-hide on both edges,
  peeking tab tap/drag reveal, hidden dimming, persisted hidden/right/y,
  rotation handling, panel show/hide/position, stream chips, volume slider,
  mute/unmute with restore, boost slider in panel, auto-collapse, repeat
  buttons, settings button, notification actions, permission flow, Quick
  Settings tile, boot/replaced auto-start, opacity debounce, Arabic/English
  RTL-safe LEFT gravity layout, overlay permission intents, toasts, request
  codes, broadcast actions/package, notification channel/id, `dp()`
  rounding, and cache/render-skip behavior.
- Bug-for-bug behavior is intentional where observable, including existing
  strings/hints and safety warnings.

## Testing and verification

- Rust unit tests cover: preference defaults/clamping/validation; stream
  percent rounding and muted logic; min/max cache behavior; boost gain/label/
  clamp and support state; opacity alpha; anchor target X and drag clamps for
  bubble/pill; hide thresholds/release zones on both edges; reveal/rotation
  clamping; panel placement math; main UI boost color/chip/hint decisions;
  service status decisions; render cache diffs.
- CI builds all four ABIs, runs `cargo test`, builds the release APK, and
  verifies package/version and presence of all `.so` files.
- Manual/device acceptance checklist mirrors the feature list above and
  checks updating over Java `v1.3.0` retains preferences and behaves
  identically.

## What is left to the builder

- Exact JNI method signatures/types and Rust structs implementing the model
  above.
- Exact Gradle task wiring and CI NDK/cargo-ndk versions.
- Rust unit test fixtures and implementation order.
- Any minor naming/organization inside `rust/src` that keeps the stated
  boundary and behavior.
