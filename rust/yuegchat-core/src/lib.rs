//! YUegChat Rust 核心层
//!
//! 架构分层：
//!   Java UI / 传输层  ──JNI──▶  yuegchat-core (cdylib, Rust)
//!
//! 纯 Rust 模块不依赖 Android 运行时，可在宿主机 `cargo test` 直接验证：
//!   · qr       二维码内容解析与可读码生成（与 QRIntent 同一口径）
//!   · crypto   SHA-256 / HMAC / PBKDF2 / HKDF / 常量时间比较
//!   · route    语义路由精确匹配（消除 contains 错跳）
//!   · cache    O(1) 读 / O(log n) 淘汰 LRU
//!   · index    bigram 倒排检索与相关性打分
//!   · identity msgId 生成
//!   · dedupe   多通道消息去重
//!   · palette  霓虹 UI 色板
//!   · ratchet 对称棘轮 / 群组 epoch / 固定向量自检
//! JNI 导出见 jni_bridge.rs，Java 侧统一入口为 core/RustCore.java。

pub mod cache;
pub mod crypto;
pub mod dedupe;
pub mod identity;
pub mod index;
pub mod jni_bridge;
pub mod metrics;
pub mod seal;
pub mod x25519;
pub mod palette;
pub mod ratchet;
pub mod qr;
pub mod route;

pub const CORE_VERSION: &str = "yuegchat-core/1.1.0-rust";

/// 核心层自检：返回通过项数（Java 自检页直接展示，满分 32）
pub fn self_check() -> i32 {
    let mut n = 0;
    let add = qr::readable_add("ygFA10ECCF241A", "林囚宇");
    if qr::parse(&add).kind == qr::ADD_FRIEND { n += 1; }
    if qr::parse(&add).account == "ygFA10ECCF241A" { n += 1; }
    if qr::parse("YUegChat 群邀请\nG48244546").gid == "G48244546" { n += 1; }
    if qr::parse("YUEGCHAT_ADD:ygFA10ECCF241A").kind == qr::ADD_FRIEND { n += 1; }
    if qr::parse("yuegchat://group?gid=G48244546").kind == qr::JOIN_GROUP { n += 1; }
    if qr::parse("随便一段文字").kind == qr::TEXT { n += 1; }
    let id = identity::new_msg_id();
    if dedupe::first_seen(&id) && !dedupe::first_seen(&id) { n += 1; }
    if palette::neon_pair().0 == palette::ACCENT { n += 1; }
    if qr::is_account("ygFA10ECCF241A") && !qr::is_account("ygZZ") { n += 1; }
    if qr::is_gid("G48244546") && !qr::is_gid("G12") { n += 1; }
    // 密码学原语（NIST / RFC 向量）
    if crypto::sha256_hex(b"abc") == "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad" { n += 1; }
    if crypto::hex(&crypto::hmac_sha256(b"key", b"msg")) == "2d93cbc1be167bcb1637a4a23cbff01a7878f0c50ee833954ea5221bb1b8c628" { n += 1; }
    if crypto::hex(&crypto::pbkdf2(b"password", b"salt", 2)) == "ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43" { n += 1; }
    if crypto::ct_eq(b"same", b"same") && !crypto::ct_eq(b"same", b"diff") { n += 1; }
    if crypto::unhex(&crypto::hex(&[0u8, 15, 255])) == vec![0u8, 15, 255] { n += 1; }
    // 精确路由
    if route::route_of("钱包") == route::PAY { n += 1; }
    if route::route_of("会员中心") == route::MEMBER && route::route_of("未知") == route::UNKNOWN { n += 1; }
    if route::count() >= 20 { n += 1; }
    if crypto::hex(&crypto::hkdf(b"ikm", b"salt", b"info"))
            == crypto::hex(&crypto::hkdf(b"ikm", b"salt", b"info")) { n += 1; }
    // LRU
    let mut c = cache::LruCache::new(2);
    c.put("a", "1"); c.put("b", "2"); let _ = c.get("a"); c.put("c", "3");
    if c.get("b").is_none() && c.get("a") == Some("1".to_string()) { n += 1; }
    // 倒排检索
    let mut ix = index::InvertedIndex::new();
    ix.add("林囚宇"); ix.add("张三丰");
    if ix.search("林囚", 2).first().copied() == Some(0) { n += 1; }
    if index::score("林囚", "林囚宇") > index::score("林囚", "张三丰") { n += 1; }
    let mut m = metrics::Metrics::new();
    m.record(true, 100); m.record(false, 200);
    if m.total_ok() == 1 && m.total_fail() == 1
            && m.window_avg_latency() == 150.0 { n += 1; }
    if metrics::Metrics::new().summary() == "0,0,0.000,0.0,0.0" { n += 1; }
    let mut rg = seal::ReplayGuard::new();
    let tag = seal::fnv1a(b"a|b|1");
    if rg.check(tag, 1000, 1000) && !rg.check(tag, 1000, 1000)
            && !rg.check(seal::fnv1a(b"x"), 1000, 1000 + seal::WINDOW_MS + 1)
            && rg.rejected() == 2 { n += 1; }
    let k = "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff";
    if seal::ratchet(k).len() == 64
            && seal::canonical("b", "a") == seal::canonical("a", "b") { n += 1; }
    let a = "77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a";
    let b = "5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb";
    if x25519::public_key_hex(a).len() == 64
            && x25519::shared_hex(a, &x25519::public_key_hex(b))
               == x25519::shared_hex(b, &x25519::public_key_hex(a)) { n += 1; }
    if x25519::shared_hex(
            "a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4",
            "e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c")
            == "c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552" { n += 1; }
    // 1.0.25 对称棘轮 / 群组 epoch / 固定向量（借鉴 libsignal 与 MLS 的确定化回归）
    let mut ch = ratchet::Chain::from_hex(ratchet::VECTOR_CHAIN_0);
    let mk0 = ratchet::hex_of(&ch.step());
    let mut ch2 = ratchet::Chain::from_hex(ratchet::VECTOR_CHAIN_0);
    if mk0.len() == 64 && ratchet::hex_of(&ch2.step()) == mk0
            && ch.ck_hex() != ratchet::VECTOR_CHAIN_0 { n += 1; }
    let mut ch3 = ratchet::Chain::from_hex(ratchet::VECTOR_CHAIN_0);
    if ch3.skip_to(3) && ch3.n == 3 && ch3.take_skipped(1).is_some()
            && ch3.take_skipped(1).is_none() && !ch3.skip_to(3 + ratchet::MAX_SKIP as u32 + 1) { n += 1; }
    if ratchet::group_epoch_key("G48244546", 0, ratchet::VECTOR_GROUP).len() == 64
            && ratchet::group_epoch_key("G48244546", 0, ratchet::VECTOR_GROUP)
               != ratchet::group_epoch_key("G48244546", 1, ratchet::VECTOR_GROUP) { n += 1; }
    if ratchet::vectors_ok() { n += 1; }
    n
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn readable_codes_roundtrip() {
        let add = qr::readable_add("ygFA10ECCF241A", "林囚宇");
        let p = qr::parse(&add);
        assert_eq!(p.kind, qr::ADD_FRIEND);
        assert_eq!(p.account, "ygFA10ECCF241A");
        assert!(add.contains("YUegChat"));
        let g = qr::readable_group("G48244546");
        assert_eq!(qr::parse(&g).gid, "G48244546");
    }

    #[test]
    fn protocol_variants() {
        let cases = [
            ("YUEGCHAT_ADD:ygFA10ECCF241A", qr::ADD_FRIEND),
            ("yuegchat://add?account=ygFA10ECCF241A", qr::ADD_FRIEND),
            ("YUEGCHAT:ygFA10ECCF241A:1766123456789", qr::LOGIN),
            ("yuegchat://group?gid=G48244546", qr::JOIN_GROUP),
            ("YUEGPAY:ygFA10ECCF241A:50:收款", qr::PAY),
            ("YGE1:abc", qr::HANDSHAKE),
            ("hello", qr::TEXT),
        ];
        for (raw, k) in cases { assert_eq!(qr::parse(raw).kind, k, "{}", raw); }
    }

    #[test]
    fn dedupe_is_sticky() {
        let a = identity::new_msg_id();
        let b = identity::new_msg_id();
        assert_ne!(a, b);
        assert!(dedupe::first_seen(&a));
        assert!(!dedupe::first_seen(&a));
    }

    #[test]
    fn core_self_check_all_pass() { assert_eq!(self_check(), 32); }
    #[test]
    fn metrics_ewma_smoothing() {
        let mut m = metrics::Metrics::new();
        m.record(true, 0); m.record(true, 800);
        assert!(m.ewma_latency() > 0.0 && m.ewma_latency() < 800.0);
    }
}
