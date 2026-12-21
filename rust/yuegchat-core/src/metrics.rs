//! 传输层可观测性：固定容量滑动窗口 + EWMA 投递延迟，O(1) 记录、零分配查询。
//! 供 TransportHub 统计发件成功率与平均耗时，UI 的「通信中心」直接展示。

pub struct Metrics {
    ok: [u64; 64],          // 环形窗口：成功标记
    lat: [u64; 64],         // 延迟毫秒
    head: usize,
    used: usize,
    ewma: f64,
    total_ok: u64,
    total_fail: u64,
}

impl Metrics {
    pub fn new() -> Self {
        Metrics { ok: [0; 64], lat: [0; 64], head: 0, used: 0,
                  ewma: 0.0, total_ok: 0, total_fail: 0 }
    }

    pub fn record(&mut self, success: bool, latency_ms: u64) {
        let i = self.head;
        self.ok[i] = if success { 1 } else { 0 };
        self.lat[i] = latency_ms.min(600_000);
        self.head = (i + 1) % 64;
        if self.used < 64 { self.used += 1; }
        if success { self.total_ok += 1; } else { self.total_fail += 1; }
        // 指数加权平均，alpha = 1/8，避免长尾抖动
        let x = latency_ms as f64;
        self.ewma = if self.total_ok + self.total_fail == 1 { x }
                    else { self.ewma * 0.875 + x * 0.125 };
    }

    pub fn window_success_rate(&self) -> f64 {
        if self.used == 0 { return 0.0; }
        let mut n = 0u64;
        for i in 0..self.used { n += self.ok[i]; }
        n as f64 / self.used as f64
    }

    pub fn window_avg_latency(&self) -> f64 {
        if self.used == 0 { return 0.0; }
        let mut n = 0u64;
        for i in 0..self.used { n += self.lat[i]; }
        n as f64 / self.used as f64
    }

    pub fn ewma_latency(&self) -> f64 { self.ewma }
    pub fn total_ok(&self) -> u64 { self.total_ok }
    pub fn total_fail(&self) -> u64 { self.total_fail }

    /// "成功数,失败数,窗口成功率,窗口均延迟,EWMA延迟"（单行，JNI 直接透传）
    pub fn summary(&self) -> String {
        format!("{},{},{:.3},{:.1},{:.1}", self.total_ok, self.total_fail,
                self.window_success_rate(), self.window_avg_latency(), self.ewma_latency())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn window_rate_and_latency() {
        let mut m = Metrics::new();
        m.record(true, 100); m.record(true, 300); m.record(false, 200);
        assert_eq!(m.window_success_rate(), 2.0 / 3.0);
        assert_eq!(m.window_avg_latency(), 200.0);
        assert_eq!(m.total_ok(), 2);
        assert_eq!(m.total_fail(), 1);
        assert!(m.ewma_latency() > 0.0);
        assert_eq!(m.summary().split(',').count(), 5);
    }
    #[test]
    fn ring_wraps_at_64() {
        let mut m = Metrics::new();
        for _ in 0..100 { m.record(true, 10); }
        assert_eq!(m.window_success_rate(), 1.0);
        assert_eq!(m.total_ok(), 100);
        assert_eq!(m.window_avg_latency(), 10.0);
    }
    #[test]
    fn empty_is_zero() {
        let m = Metrics::new();
        assert_eq!(m.window_success_rate(), 0.0);
        assert_eq!(m.summary(), "0,0,0.000,0.0,0.0");
    }
}
