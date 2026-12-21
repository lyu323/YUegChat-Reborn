package com.yuegchat.app.core;

/**
 * 帧率守卫：抑制无意义的重复重建。
 * 旧版 HomeActivity.onResume() 无条件重建 5 个页面（每次 removeAllViews + 查库 + 建几十个 View），
 * 从任意二级页返回都会掉帧；RefreshBus 又会在同一帧再刷一次。
 * 这里按 key 做最小间隔节流 + 数据指纹比对，指纹未变直接跳过重建。
 */
public final class FrameGuard {

    private static final long MIN_INTERVAL_MS = 160;
    private final long[] last = new long[8];
    private final String[] sig = new String[8];

    public boolean allow(int key, String fingerprint) {
        if (key < 0 || key >= last.length) return true;
        long now = android.os.SystemClock.elapsedRealtime();
        String fp = fingerprint == null ? "" : fingerprint;
        if (fp.equals(sig[key]) && now - last[key] < 3000) return false;   // 3 秒内同数据不重建
        if (now - last[key] < MIN_INTERVAL_MS) return false;                 // 高频事件节流
        sig[key] = fp;
        last[key] = now;
        return true;
    }

    /** 数据层明确变更后强制下一次刷新（忽略指纹与节流） */
    public void invalidate(int key) {
        if (key >= 0 && key < last.length) { last[key] = 0; sig[key] = null; }
    }

    public void invalidateAll() {
        for (int i = 0; i < last.length; i++) invalidate(i);
    }

    /** 用 Rust 核心层 SHA-256 压缩指纹，避免超长字符串常驻 */
    public static String digest(String raw) {
        return RustCore.sha256Hex(raw == null ? "" : raw);
    }
}
