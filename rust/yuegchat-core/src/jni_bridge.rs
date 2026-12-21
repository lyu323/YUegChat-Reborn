//! JNI 桥：Java 侧 com.yuegchat.app.core.RustCore 的 native 实现
//! 只做字符串/标量转换，业务逻辑全部落在 lib.rs 的纯 Rust 模块里。

use jni_sys::{jboolean, jclass, jint, jlong, jstring, JNIEnv, JNINativeInterface_};
use std::ffi::{CStr, CString};
use std::sync::{Mutex, OnceLock};

use crate::{cache, crypto, dedupe, identity, index, metrics, palette, qr, route, seal, self_check, x25519, CORE_VERSION};

fn global_seal() -> &'static Mutex<seal::ReplayGuard> {
    static M: OnceLock<Mutex<seal::ReplayGuard>> = OnceLock::new();
    M.get_or_init(|| Mutex::new(seal::ReplayGuard::new()))
}

fn global_metrics() -> &'static Mutex<metrics::Metrics> {
    static M: OnceLock<Mutex<metrics::Metrics>> = OnceLock::new();
    M.get_or_init(|| Mutex::new(metrics::Metrics::new()))
}

fn global_cache() -> &'static Mutex<cache::LruCache> {
    static C: OnceLock<Mutex<cache::LruCache>> = OnceLock::new();
    C.get_or_init(|| Mutex::new(cache::LruCache::new(128)))
}

type Env = *mut JNIEnv;

unsafe fn fns<'a>(env: Env) -> &'a JNINativeInterface_ { &**env }

unsafe fn to_jstring(env: Env, s: &str) -> jstring {
    let c = CString::new(s).unwrap_or_else(|_| CString::new("").unwrap());
    match fns(env).NewStringUTF {
        Some(f) => f(env, c.as_ptr()),
        None => std::ptr::null_mut(),
    }
}

unsafe fn from_jstring(env: Env, s: jstring) -> String {
    if s.is_null() { return String::new(); }
    let t = fns(env);
    let p = match t.GetStringUTFChars { Some(f) => f(env, s, std::ptr::null_mut()), None => return String::new() };
    if p.is_null() { return String::new(); }
    let out = CStr::from_ptr(p).to_string_lossy().into_owned();
    if let Some(f) = t.ReleaseStringUTFChars { f(env, s, p); }
    out
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_versionNative(env: Env, _c: jclass) -> jstring {
    unsafe { to_jstring(env, CORE_VERSION) }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_coreCheckNative(_env: Env, _c: jclass) -> jint {
    self_check()
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_accentNative(_env: Env, _c: jclass) -> jint {
    palette::ACCENT
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_paletteNative(env: Env, _c: jclass) -> jstring {
    let s = format!("{}{}{}{}{}{}{}", palette::ACCENT as u32, qr::SEP,
        palette::ACCENT_PURPLE as u32, qr::SEP, palette::BG_CARD as u32, qr::SEP,
        palette::DANGER as u32);
    unsafe { to_jstring(env, &s) }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_newMsgIdNative(env: Env, _c: jclass) -> jstring {
    unsafe { to_jstring(env, &identity::new_msg_id()) }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_dedupeNative(env: Env, _c: jclass, id: jstring) -> jboolean {
    let s = unsafe { from_jstring(env, id) };
    if dedupe::first_seen(&s) { 1 } else { 0 }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_seenCountNative(_env: Env, _c: jclass) -> jint {
    dedupe::seen_count() as jint
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_qrParseNative(env: Env, _c: jclass, raw: jstring) -> jstring {
    let s = unsafe { from_jstring(env, raw) };
    let out = qr::parse(&s).serialize();
    unsafe { to_jstring(env, &out) }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_readableAddNative(
    env: Env, _c: jclass, account: jstring, name: jstring) -> jstring {
    let a = unsafe { from_jstring(env, account) };
    let n = unsafe { from_jstring(env, name) };
    unsafe { to_jstring(env, &qr::readable_add(&a, &n)) }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_readableGroupNative(
    env: Env, _c: jclass, gid: jstring) -> jstring {
    let g = unsafe { from_jstring(env, gid) };
    unsafe { to_jstring(env, &qr::readable_group(&g)) }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_sha256Native(env: Env, _c: jclass, s: jstring) -> jstring {
    let v = unsafe { from_jstring(env, s) };
    unsafe { to_jstring(env, &crypto::sha256_hex(v.as_bytes())) }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_hmacNative(
    env: Env, _c: jclass, key: jstring, msg: jstring) -> jstring {
    let k = unsafe { from_jstring(env, key) };
    let m = unsafe { from_jstring(env, msg) };
    unsafe { to_jstring(env, &crypto::hex(&crypto::hmac_sha256(k.as_bytes(), m.as_bytes()))) }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_pbkdf2Native(
    env: Env, _c: jclass, pass: jstring, salt: jstring, rounds: jint) -> jstring {
    let p = unsafe { from_jstring(env, pass) };
    let s = unsafe { from_jstring(env, salt) };
    let out = crypto::hex(&crypto::pbkdf2(p.as_bytes(), s.as_bytes(), rounds.max(1) as u32));
    unsafe { to_jstring(env, &out) }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_hkdfNative(
    env: Env, _c: jclass, ikm: jstring, salt: jstring, info: jstring) -> jstring {
    let i = unsafe { from_jstring(env, ikm) };
    let s = unsafe { from_jstring(env, salt) };
    let f = unsafe { from_jstring(env, info) };
    unsafe { to_jstring(env, &crypto::hex(&crypto::hkdf(i.as_bytes(), s.as_bytes(), f.as_bytes()))) }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_ctEqNative(
    env: Env, _c: jclass, a: jstring, b: jstring) -> jboolean {
    let x = unsafe { from_jstring(env, a) };
    let y = unsafe { from_jstring(env, b) };
    if crypto::ct_eq(x.as_bytes(), y.as_bytes()) { 1 } else { 0 }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_routeNative(env: Env, _c: jclass, label: jstring) -> jint {
    let s = unsafe { from_jstring(env, label) };
    route::route_of(&s)
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_scoreNative(
    env: Env, _c: jclass, q: jstring, candidate: jstring) -> jint {
    let a = unsafe { from_jstring(env, q) };
    let b = unsafe { from_jstring(env, candidate) };
    index::score(&a, &b)
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_cachePutNative(
    env: Env, _c: jclass, k: jstring, v: jstring) {
    let key = unsafe { from_jstring(env, k) };
    let val = unsafe { from_jstring(env, v) };
    if let Ok(mut c) = global_cache().lock() { c.put(&key, &val); }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_cacheGetNative(env: Env, _c: jclass, k: jstring) -> jstring {
    let key = unsafe { from_jstring(env, k) };
    let out = global_cache().lock().ok().and_then(|mut c| c.get(&key)).unwrap_or_default();
    unsafe { to_jstring(env, &out) }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_cacheSizeNative(_env: Env, _c: jclass) -> jint {
    global_cache().lock().map(|c| c.len() as jint).unwrap_or(0)
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_metricsRecordNative(
    _env: Env, _c: jclass, ok: jboolean, latency_ms: jint) {
    if let Ok(mut m) = global_metrics().lock() {
        m.record(ok != 0, latency_ms.max(0) as u64);
    }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_metricsSummaryNative(env: Env, _c: jclass) -> jstring {
    let out = global_metrics().lock().map(|m| m.summary()).unwrap_or_default();
    unsafe { to_jstring(env, &out) }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_sealCheckNative(
    env: Env, _c: jclass, tag: jstring, ts_ms: jlong) -> jboolean {
    let s = unsafe { from_jstring(env, tag) };
    if let Ok(mut g) = global_seal().lock() {
        let key = seal::fnv1a(s.as_bytes());
        let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_millis() as u64).unwrap_or(0);
        if g.check(key, ts_ms.max(0) as u64, now) { 1 } else { 0 }
    } else { 0 }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_sealRejectedNative(_env: Env, _c: jclass) -> jint {
    global_seal().lock().map(|g| g.rejected() as jint).unwrap_or(0)
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_sealRatchetNative(env: Env, _c: jclass, k: jstring) -> jstring {
    let s = unsafe { from_jstring(env, k) };
    unsafe { to_jstring(env, &seal::ratchet(&s)) }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_sealCanonicalNative(
    env: Env, _c: jclass, a: jstring, b: jstring) -> jstring {
    let x = unsafe { from_jstring(env, a) };
    let y = unsafe { from_jstring(env, b) };
    unsafe { to_jstring(env, &seal::canonical(&x, &y)) }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_x25519PublicNative(
    env: Env, _c: jclass, sk: jstring) -> jstring {
    let s = unsafe { from_jstring(env, sk) };
    unsafe { to_jstring(env, &x25519::public_key_hex(&s)) }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_x25519SharedNative(
    env: Env, _c: jclass, sk: jstring, pk: jstring) -> jstring {
    let a = unsafe { from_jstring(env, sk) };
    let b = unsafe { from_jstring(env, pk) };
    unsafe { to_jstring(env, &x25519::shared_hex(&a, &b)) }
}

// ── 1.0.25：对称棘轮 / 群组 epoch / 固定向量（ratchet.rs） ──────────────────
#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_ratchetStepNative(
    env: Env, _c: jclass, ck_hex: jstring) -> jstring {
    let s = unsafe { from_jstring(env, ck_hex) };
    let mut c = crate::ratchet::Chain::from_hex(&s);
    let mk = crate::ratchet::hex_of(&c.step());
    let out = format!("{}|{}", mk, c.ck_hex());
    unsafe { to_jstring(env, &out) }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_groupEpochKeyNative(
    env: Env, _c: jclass, gid: jstring, epoch: jlong, seed: jstring) -> jstring {
    let g = unsafe { from_jstring(env, gid) };
    let s = unsafe { from_jstring(env, seed) };
    let out = crate::ratchet::group_epoch_key(&g, epoch.max(0) as u64, &s);
    unsafe { to_jstring(env, &out) }
}

#[no_mangle]
pub extern "C" fn Java_com_yuegchat_app_core_RustCore_vectorCheckNative(_env: Env, _c: jclass) -> jboolean {
    if crate::ratchet::vectors_ok() { 1 } else { 0 }
}
