//! O(1) 读 / O(log n) 淘汰的 LRU 缓存（HashMap + BTreeMap 时钟序号）
//! 供头像/二维码/路由元数据缓存，避免重复解码 Bitmap 造成主线程掉帧。

use std::collections::{BTreeMap, HashMap};

pub struct LruCache {
    map: HashMap<String, (String, u64)>,
    clock: BTreeMap<u64, String>,
    seq: u64,
    cap: usize,
}

impl LruCache {
    pub fn new(cap: usize) -> Self {
        LruCache { map: HashMap::new(), clock: BTreeMap::new(), seq: 0, cap: cap.max(1) }
    }

    pub fn get(&mut self, k: &str) -> Option<String> {
        let (v, old) = match self.map.get(k) {
            Some(pair) => (pair.0.clone(), pair.1),
            None => return None,
        };
        self.clock.remove(&old);
        self.seq += 1;
        let t = self.seq;
        self.clock.insert(t, k.to_string());
        self.map.insert(k.to_string(), (v.clone(), t));
        Some(v)
    }

    pub fn put(&mut self, k: &str, v: &str) {
        if let Some(pair) = self.map.get(k) { let old = pair.1; self.clock.remove(&old); }
        self.seq += 1;
        let t = self.seq;
        self.map.insert(k.to_string(), (v.to_string(), t));
        self.clock.insert(t, k.to_string());
        while self.map.len() > self.cap {
            let oldest = match self.clock.keys().next().copied() { Some(x) => x, None => break };
            if let Some(key) = self.clock.remove(&oldest) { self.map.remove(&key); }
        }
    }

    pub fn len(&self) -> usize { self.map.len() }
    pub fn clear(&mut self) { self.map.clear(); self.clock.clear(); }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn eviction_order() {
        let mut c = LruCache::new(2);
        c.put("a", "1"); c.put("b", "2");
        assert_eq!(c.get("a"), Some("1".to_string()));   // a 变新
        c.put("c", "3");                                  // 淘汰 b
        assert_eq!(c.get("b"), None);
        assert_eq!(c.get("a"), Some("1".to_string()));
        assert_eq!(c.len(), 2);
    }
    #[test]
    fn overwrite_keeps_capacity() {
        let mut c = LruCache::new(2);
        c.put("a", "1"); c.put("a", "2"); c.put("b", "3");
        assert_eq!(c.get("a"), Some("2".to_string()));
        assert_eq!(c.len(), 2);
    }
}
