package com.yuegchat.app.yec;

import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;

import java.util.HashMap;
import java.util.Map;

/**
 * YEC 架构 · 帧预算调度器（"流畅高精密"的核心）。
 *
 * 问题：钱包写入 → RefreshBus.emit 一次 + 页面自己 refresh 一次 + onResume 又一次，
 * 同一帧内三次 removeAllViews 重建几十个 View，加上旧版玻璃叠层 invalidate，肉眼就是「一闪一闪」。
 *
 * 做法：
 *  · 每个 key 只保留最后一个任务（合并风暴），到点统一执行
 *  · 每帧预算：单次 tick 最多执行 MAX_PER_FRAME 个任务，超出顺延下一帧，保证 16ms 内不卡顿
 *  · 触摸/滑动期间冻结非关键更新（critical 优先级仍可执行），松手后放行
 *  · 全局统一 Handler，不各页面 new Handler
 */
public final class YecDispatcher {

    public static final int CRITICAL = 0, NORMAL = 1, LOW = 2;
    // 1.0.40：魔法数字收敛到 YecConstants
    private static final long FRAME_MS = YecConstants.FRAME_MS;
    private static final int MAX_PER_FRAME = YecConstants.MAX_PER_FRAME;

    private static final YecDispatcher I = new YecDispatcher();
    public static YecDispatcher get() { return I; }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Runnable> pending = new HashMap<String, Runnable>();
    private final Map<String, Integer> priorities = new HashMap<String, Integer>();
    private volatile boolean frozen = false, ticking = false;
    private volatile boolean moved = false;   // 1.0.40：区分点击与滑动
    private volatile int merged = 0, executed = 0;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            ticking = false;
            Runnable[] batch = new Runnable[MAX_PER_FRAME];
            int n = 0;
            synchronized (pending) {
                if (pending.isEmpty()) return;
                // 先取高优先级，再取普通；冻结时只放行 critical
                int[] order = {CRITICAL, NORMAL, LOW};
                for (int pr : order) {
                    java.util.Iterator<Map.Entry<String, Runnable>> it = pending.entrySet().iterator();
                    while (it.hasNext() && n < MAX_PER_FRAME) {
                        Map.Entry<String, Runnable> e = it.next();
                        Integer p = priorities.get(e.getKey());
                        if ((p == null ? NORMAL : p) != pr) continue;
                        if (frozen && pr != CRITICAL) continue;
                        batch[n++] = e.getValue();
                        it.remove(); priorities.remove(e.getKey());
                    }
                }
            }
            for (int i = 0; i < n; i++) {
                try { batch[i].run(); executed++; }
                catch (Throwable t) { YecMetrics.get().isolated(); }
            }
            synchronized (pending) {
                // 冻结期没有可执行任务时不要 16ms 空转，等 unfreeze 再唤醒
                if (!pending.isEmpty() && !frozen) startTick();
            }
        }
    };

    private final Runnable unfreeze = new Runnable() { @Override public void run() {
        frozen = false; synchronized (pending) { if (!pending.isEmpty()) startTick(); }
    }};

    private YecDispatcher() {}

    public void schedule(String key, int priority, Runnable task) {
        if (key == null || task == null) return;
        synchronized (pending) {
            if (pending.containsKey(key)) merged++;
            pending.put(key, task);
            priorities.put(key, priority);
            startTick();
        }
    }

    private void startTick() {
        if (ticking) return;
        ticking = true;
        main.postDelayed(tick, FRAME_MS);
    }

    /**
     * 1.0.40：纯点击（DOWN→UP 无 MOVE）立即解冻，滑动才保留 260ms 延迟。
     * 旧版任何 ACTION_UP 都冻结 260ms，快速连点输入框/按钮时普通更新被压后，
     * 体感就是「打字输入不了 / 点了没反应」（分析文档架构交互优化第 1 条）。
     */
    public void onTouch(MotionEvent e) {
        if (e == null) return;
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            moved = false;
            frozen = true;
            main.removeCallbacks(unfreeze);
        } else if (a == MotionEvent.ACTION_MOVE) {
            moved = true;
            frozen = true;
            main.removeCallbacks(unfreeze);
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            main.removeCallbacks(unfreeze);
            long delay = moved ? YecConstants.UNFREEZE_SCROLL_MS : YecConstants.UNFREEZE_TAP_MS;
            if (delay <= 0L) unfreeze.run(); else main.postDelayed(unfreeze, delay);
        }
    }

    /** 供自检与诊断：当前是否处于触摸冻结 */
    public boolean frozen() { return frozen; }

    public void cancel(String key) {
        synchronized (pending) { pending.remove(key); priorities.remove(key); }
    }

    public String status() {
        synchronized (pending) {
            return "YEC 帧调度 · 合并 " + merged + " · 执行 " + executed
                    + " · 待处理 " + pending.size() + " · " + (frozen ? "触摸冻结" : "运行")
                    + " · 预算 " + MAX_PER_FRAME + "/帧";
        }
    }
}
