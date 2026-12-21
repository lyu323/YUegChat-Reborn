//! 多通道消息去重：局域网 / 蓝牙 / TCP / HTTP 同一信封只落库一次

use std::sync::Mutex;

const MAX: usize = 2048;
static SEEN: Mutex<Vec<String>> = Mutex::new(Vec::new());

pub fn first_seen(id: &str) -> bool {
    if id.is_empty() { return false; }
    let mut v = SEEN.lock().unwrap_or_else(|e| e.into_inner());
    if v.iter().any(|x| x == id) { return false; }
    if v.len() >= MAX { v.remove(0); }
    v.push(id.to_string());
    true
}

pub fn seen_count() -> usize {
    SEEN.lock().map(|v| v.len()).unwrap_or(0)
}
