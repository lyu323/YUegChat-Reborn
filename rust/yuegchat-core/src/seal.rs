//! 认证加密辅助层（1.0.22）：防重放窗口 + 会话密钥链（简化 ratchet）。
//! 纯 Rust、零依赖、O(1)，供 JNI 透传给 Java 的 SECURE3 端到端加密使用。

use crate::crypto::{hex, hkdf, unhex};

pub const WINDOW_MS: u64 = 300_000;      // 5 分钟
const CAP: usize = 256;

pub struct ReplayGuard {
    seen: [u64; CAP],
    head: usize,
    used: usize,
    rejected: u64,
    accepted: u64,
}

impl ReplayGuard {
    pub fn new() -> Self {
        ReplayGuard { seen: [0; CAP], head: 0, used: 0, rejected: 0, accepted: 0 }
    }

    /// tag = fnv1a(规范化会话标识|时间戳|密文摘要)；时间窗外或窗口内重复即拒绝
    pub fn check(&mut self, tag: u64, ts_ms: u64, now_ms: u64) -> bool {
        let drift = if now_ms > ts_ms { now_ms - ts_ms } else { ts_ms - now_ms };
        if drift > WINDOW_MS {
            self.rejected += 1;
            return false;
        }
        for i in 0..self.used {
            if self.seen[i] == tag {
                self.rejected += 1;
                return false;
            }
        }
        self.seen[self.head] = tag;
        self.head = (self.head + 1) % CAP;
        if self.used < CAP { self.used += 1; }
        self.accepted += 1;
        true
    }

    pub fn rejected(&self) -> u64 { self.rejected }
    pub fn accepted(&self) -> u64 { self.accepted }
}

/** FNV-1a 64：非密码学哈希，仅用于窗口去重的键压缩（认证由 AES-GCM 负责） */
pub fn fnv1a(data: &[u8]) -> u64 {
    let mut h: u64 = 0xcbf29ce484222325;
    for &b in data {
        h ^= b as u64;
        h = h.wrapping_mul(0x100000001b3);
    }
    h
}

/** 会话密钥链：k(n+1) = HKDF(k(n), "yuegchat-ratchet-salt", "yuegchat/ratchet/v3") */
pub fn ratchet(key_hex: &str) -> String {
    let k = unhex(key_hex);
    hex(&hkdf(&k, b"yuegchat-ratchet-salt", b"yuegchat/ratchet/v3"))
}

/// 规范化会话 AAD：双方账号字典序拼接，保证收发两端构造出完全相同的上下文
pub fn canonical(a: &str, b: &str) -> String {
    if a <= b { format!("{}|{}", a, b) } else { format!("{}|{}", b, a) }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn rejects_replay_and_old_timestamp() {
        let mut g = ReplayGuard::new();
        assert!(g.check(fnv1a(b"a|b|1"), 1_000, 1_100));
        assert!(!g.check(fnv1a(b"a|b|1"), 1_000, 1_100), "重复包必须拒绝");
        assert!(g.check(fnv1a(b"a|b|2"), 1_000, 1_200));
        assert!(!g.check(fnv1a(b"a|b|3"), 1_000, 1_000 + WINDOW_MS + 1), "超窗必须拒绝");
        assert_eq!(g.rejected(), 2);
        assert_eq!(g.accepted(), 2);
    }
    #[test]
    fn ring_wraps() {
        let mut g = ReplayGuard::new();
        for i in 0..600u64 { assert!(g.check(fnv1a(&i.to_le_bytes()), 1_000, 1_000)); }
        assert_eq!(g.accepted(), 600);
    }
    #[test]
    fn ratchet_is_stable_and_changes() {
        let a = "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff";
        let b = ratchet(a);
        assert_eq!(b.len(), 64);
        assert_eq!(b, ratchet(a));
        assert_ne!(b, ratchet(&b));
    }
    #[test]
    fn canonical_is_symmetric() {
        assert_eq!(canonical("ygBBB", "ygAAA"), canonical("ygAAA", "ygBBB"));
    }
}
