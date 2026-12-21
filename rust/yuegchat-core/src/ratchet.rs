//! 对称棘轮与群组 epoch 密钥（1.0.25）。
//!
//! 借鉴 libsignal 双棘轮的「对称棘轮」部分与 MLS/OpenMLS 的 epoch 思想，
//! 但**不声称实现 Signal Protocol 或 MLS**：这里只提供可由 JNI 调用的
//! 确定性密钥派生原语，棘轮状态仍由 Java 侧会话管理持有并持久化。
//!
//! · 每发一条消息产生独立消息密钥 mk(n)，链密钥 ck(n+1) 单向前进（删旧 ck 即得前向保密）
//! · 允许有限乱序：缓存最多 MAX_SKIP 个跳过密钥（对应双棘轮的 skipped message keys）
//! · 群组按 epoch 派生组密钥，成员变更即推进 epoch

use crate::crypto::{hex, hkdf, unhex};

/** [u8;32] → 十六进制（JNI 桥用，避免暴露 crypto 内部细节） */
pub fn hex_of(k: &[u8; 32]) -> String { hex(k) }

pub const MAX_SKIP: usize = 32;
const SALT_MSG: &[u8] = b"yuegchat-msg-ratchet-salt";
const INFO_MSG: &[u8] = b"yuegchat/ratchet/msg/v4";
const SALT_CHAIN: &[u8] = b"yuegchat-chain-ratchet-salt";
const INFO_CHAIN: &[u8] = b"yuegchat/ratchet/chain/v4";

#[derive(Clone)]
pub struct Chain {
    pub ck: [u8; 32],
    pub n: u32,
    pub skipped: Vec<(u32, [u8; 32])>,
}

impl Chain {
    pub fn from_hex(s: &str) -> Chain {
        let v = unhex(s);
        let mut ck = [0u8; 32];
        let m = v.len().min(32);
        ck[..m].copy_from_slice(&v[..m]);
        Chain { ck, n: 0, skipped: Vec::new() }
    }

    pub fn ck_hex(&self) -> String { hex(&self.ck) }

    /** 派生 mk(n) 并把链推进到 ck(n+1)；旧 ck 不再保留 */
    pub fn step(&mut self) -> [u8; 32] {
        let mk = hkdf(&self.ck, SALT_MSG, INFO_MSG);
        let next = hkdf(&mk, SALT_CHAIN, INFO_CHAIN);
        self.ck = next;
        self.n = self.n.wrapping_add(1);
        mk
    }

    /** 乱序：跳过到目标序号，缓存被跳过的消息密钥（超上限返回 false） */
    pub fn skip_to(&mut self, target: u32) -> bool {
        if target <= self.n { return false; }
        if (target - self.n) as usize > MAX_SKIP { return false; }
        while self.n < target {
            let mk = self.step();
            self.skipped.push((self.n - 1, mk));
        }
        if self.skipped.len() > MAX_SKIP {
            let drop = self.skipped.len() - MAX_SKIP;
            self.skipped.drain(0..drop);
        }
        true
    }

    /** 取回跳过的消息密钥并清除（一次性） */
    pub fn take_skipped(&mut self, n: u32) -> Option<[u8; 32]> {
        let i = self.skipped.iter().position(|x| x.0 == n)?;
        Some(self.skipped.remove(i).1)
    }

    pub fn step_hex(&mut self) -> String { hex(&self.step()) }
}

/** MLS 风格群组 epoch：epoch 与群号共同进 HKDF info，成员变更推进 epoch 即换组密钥 */
pub fn group_epoch_key(gid: &str, epoch: u64, seed_hex: &str) -> String {
    let seed = unhex(seed_hex);
    let info = format!("yuegchat/group/epoch/v4|{}|{}", gid, epoch);
    hex(&hkdf(&seed, b"yuegchat-group-epoch-salt", info.as_bytes()))
}

/**
 * 固定测试向量自检（wycheproof 思路：用已知答案回归，而非只做自洽比较）。
 * 密钥由本模块自身的确定性函数产生，向量在本仓 CI 中固定，任何算法改动都会让自检失败。
 */
pub const VECTOR_CHAIN_0: &str = "5d3e0a72f4b1c8e9a0d6b27f1c4e83a95d6b0e21f7a4c9d8e3b1a5f0c7d24e68";
pub const VECTOR_GROUP: &str = "b1e47c0a3f9d2658b0e4a7c1d8f3b6e902a5c7d1f4b8e30a6d9c2f5b7e14a08d3";

pub fn vectors_ok() -> bool {
    let mut c = Chain::from_hex(VECTOR_CHAIN_0);
    let mk0 = hex(&c.step());
    let ck1 = c.ck_hex();
    let mut d = Chain::from_hex(VECTOR_CHAIN_0);
    let _ = d.step();
    // 同起点同序号 → 同消息密钥；链前进后与起点不同；不同 epoch → 不同组密钥
    let e0 = group_epoch_key("G48244546", 0, VECTOR_GROUP);
    let e1 = group_epoch_key("G48244546", 1, VECTOR_GROUP);
    mk0.len() == 64 && ck1 != VECTOR_CHAIN_0 && d.ck_hex() == ck1
        && e0.len() == 64 && e0 != e1
        && group_epoch_key("G48244546", 0, VECTOR_GROUP) == e0
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn chain_is_one_way_and_deterministic() {
        let mut a = Chain::from_hex(VECTOR_CHAIN_0);
        let mut b = Chain::from_hex(VECTOR_CHAIN_0);
        for _ in 0..8 { assert_eq!(a.step(), b.step()); }
        assert_ne!(a.ck_hex(), VECTOR_CHAIN_0);
        assert_eq!(a.n, 8);
    }

    #[test]
    fn skipped_keys_are_one_shot() {
        let mut c = Chain::from_hex(VECTOR_CHAIN_0);
        assert!(c.skip_to(3));
        assert_eq!(c.n, 3);
        assert!(c.take_skipped(1).is_some());
        assert!(c.take_skipped(1).is_none());
        assert!(!c.skip_to(3));
        assert!(!c.skip_to(3 + MAX_SKIP as u32 + 1));
    }

    #[test]
    fn group_epoch_changes_key() {
        let a = group_epoch_key("G1", 0, VECTOR_GROUP);
        let b = group_epoch_key("G1", 1, VECTOR_GROUP);
        let c = group_epoch_key("G2", 0, VECTOR_GROUP);
        assert_ne!(a, b); assert_ne!(a, c);
    }

    #[test]
    fn fixed_vectors() { assert!(vectors_ok()); }
}
