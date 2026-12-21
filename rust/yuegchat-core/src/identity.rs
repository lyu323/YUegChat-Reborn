//! 消息 ID：时间 + 原子序号 + 地址熵，纯 Rust，无外部随机源依赖

use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

static SEQ: AtomicU64 = AtomicU64::new(1);

pub fn now_ms() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as u64).unwrap_or(0)
}

pub fn new_msg_id() -> String {
    let n = SEQ.fetch_add(1, Ordering::Relaxed);
    let t = now_ms();
    let salt = (&SEQ as *const _ as u64).wrapping_mul(0x9E3779B97F4A7C15);
    format!("{:012x}{:06x}{:08x}", t & 0xFFFFFFFFFFFF, n & 0xFFFFFF, (salt ^ n) as u32)
}
