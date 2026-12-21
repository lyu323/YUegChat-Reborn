package com.yuegchat.app.yec;

import android.app.Activity;

import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.ui.UiKit;

/**
 * YEC 架构 · 生命周期与"不退出"承诺守卫。
 *
 * 这是「莫名其妙退出 App」反复修不好的收口点：此前修复分散在
 * MainLooperGuard / CrashHandler / UiKit.back / Nav.logout / Router.home 五处，
 * 每处各自判断"能不能 finish / 能不能 CLEAR_TASK"，口径不一致，总有一条组合路径
 * 把最后一个 Activity finish 掉或清空任务栈 → 用户看到的就是「点一下回到桌面」。
 *
 * YEC 统一契约（唯一权威）：
 *  1) 任何路径都不调用 killProcess / System.exit / CLEAR_TASK
 *  2) 任务栈根页面（主页）永不 finish，返回一律 moveTaskToBack（保留栈与状态）
 *  3) 非根页面返回：先确认有页面承接，再 finish
 *  4) 异常恢复只在 App 明确处于前台时发生；后台异常只留痕，绝不把 App 拉回前台
 *  5) 所有"本应退出"的拦截计数可观测（YecMetrics）
 */
public final class YecGuard {

    private static final YecGuard I = new YecGuard();
    public static YecGuard get() { return I; }

    private volatile long lastForegroundAt = 0L;
    /**
     * 1.0.45：「莫名其妙退出 App」重点排查成果 —— 活跃 Activity 栈追踪。
     * 旧版 safeFinish 只靠 a.isTaskRoot() 判断：当任务栈里其它页面已被
     * CLEAR_TOP/系统回收清掉、或页面从 NEW_TASK 单独栈启动时，当前页虽非 root，
     * finish 后依然没有任何页面承接 → 直接回桌面。现在以真实活跃页面数为准。
     */
    private final java.util.List<java.lang.ref.WeakReference<Activity>> active =
            java.util.Collections.synchronizedList(
                    new java.util.ArrayList<java.lang.ref.WeakReference<Activity>>());
    /** 1.0.36：退出路径审计 —— 记录每一条「本应把 App 带向桌面」的尝试及拦截结果 */
    private final java.util.List<String> audits = new java.util.ArrayList<String>();
    private volatile int blocked = 0, finishes = 0, intentGuards = 0;

    private YecGuard() {}

    /** 1.0.40：检测到强制退出路径（System.exit / killProcess 等）时的告警埋点。
     *  Java 层无法 hook 这两种调用，但统一在此留痕 + 计数，配合 CI 静态扫描拦截新增调用。 */
    public void reportForcedExit(String where) {
        try {
            blocked++;
            YecMetrics.get().exitPrevented();
            YecMetrics.get().guarded();
            synchronized (audits) {
                audits.add(0, "强制退出告警 " + (where == null ? "unknown" : where));
                while (audits.size() > 24) audits.remove(audits.size() - 1);
            }
            AppLog.e("YecGuard 检测到强制退出路径：" + where, (Throwable) null);
        } catch (Throwable ignored) {}
    }

    /** 由 Application 生命周期回调维护活跃页面栈 */
    public void onActivityCreated(Activity a) {
        if (a == null) return;
        synchronized (active) {
            java.util.Iterator<java.lang.ref.WeakReference<Activity>> it = active.iterator();
            while (it.hasNext()) {
                Activity x = it.next().get();
                if (x == null || x == a || x.isFinishing() || x.isDestroyed()) it.remove();
            }
            active.add(new java.lang.ref.WeakReference<Activity>(a));
        }
    }

    public void onActivityDestroyed(Activity a) {
        if (a == null) return;
        synchronized (active) {
            java.util.Iterator<java.lang.ref.WeakReference<Activity>> it = active.iterator();
            while (it.hasNext()) { Activity x = it.next().get(); if (x == null || x == a) it.remove(); }
        }
    }

    /** 当前仍存活且未 finishing 的页面数 */
    public int activeCount() {
        synchronized (active) {
            java.util.Iterator<java.lang.ref.WeakReference<Activity>> it = active.iterator();
            while (it.hasNext()) {
                Activity x = it.next().get();
                if (x == null || x.isFinishing() || x.isDestroyed()) it.remove();
            }
            return active.size();
        }
    }

    /** 由 Application 生命周期回调标记，判断"最近是否在前台" */
    public void markForeground(boolean fg) {
        if (fg) lastForegroundAt = android.os.SystemClock.elapsedRealtime();
    }

    public boolean appForeground() {
        try { if (com.yuegchat.app.App.foreground() != null) return true; } catch (Throwable ignored) {}
        return android.os.SystemClock.elapsedRealtime() - lastForegroundAt < 1500L;
    }

    /** 总线派发前的宿主判定：只有前台 Activity 接收事件，后台页不会被唤醒重绘 */
    public boolean isForegroundHost(Activity a) {
        if (a == null || a.isFinishing()) return false;
        try { return com.yuegchat.app.App.foreground() == a; } catch (Throwable ignored) {}
        return true;
    }

    /**
     * 统一返回：替代 UiKit.back 里的分散逻辑。
     * 主页/任务根一律 moveTaskToBack（等价于按 Home 键，栈完整保留）；
     * 绝不 finish 最后一个页面，绝不因"恢复主页成功"就 finish 自己。
     */
    public void safeBack(Activity a) {
        if (a == null || a.isFinishing()) return;
        try {
            boolean root = a.isTaskRoot();
            boolean home = isHome(a);
            if (home) {
                YecMetrics.get().exitPrevented();
                try { a.moveTaskToBack(true); }
                catch (Throwable t) { /* 退到后台失败也绝不 finish */ }
                return;
            }
            if (root) {
                // 1.0.41：从通知/外部/快捷入口单独起的任务栈里，二级页自己就是 task root。
                // 旧版一律 moveTaskToBack → 用户点返回/某个功能就像「退出 App 回桌面」。
                // 现在由主页接管任务栈，绝不把最后可见页面推到后台。
                rootToHome(a, "safeBack");
                return;
            }
            safeFinish(a, "safeBack");
            try { if (UiKit.animation(a)) a.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out); }
            catch (Throwable ignored) {}
        } catch (Throwable t) {
            YecMetrics.get().guarded();
            AppLog.e("YecGuard.safeBack", t);
            try { a.moveTaskToBack(true); } catch (Throwable ignored) {}
        }
    }

    /**
     * 1.0.36 统一收尾：全工程唯一允许 finish Activity 的入口。
     * 根页面 / 主页一律拒绝 finish（改 moveTaskToBack），非根页面还要确认
     * 任务栈仍有效，杜绝「最后一个页面被 finish → 回桌面」。
     */
    public void safeFinish(Activity a, String path) {
        if (a == null || a.isFinishing()) return;
        boolean root;
        try { root = a.isTaskRoot() || isHome(a); } catch (Throwable t) { root = true; }
        if (root) {
            blocked++;
            YecMetrics.get().exitPrevented();
            if (isHome(a)) {
                audit(path, "主页 finish 被拦截 → moveTaskToBack");
                try { a.moveTaskToBack(true); } catch (Throwable ignored) {}
            } else {
                // 1.0.41：根但非主页 → 启动主页接管，不推后台、不 finish 最后一个页面
                rootToHome(a, path);
            }
            return;
        }
        int alive = activeCount();
        if (alive <= 1) {
            // 1.0.45：当前是唯一活页，finish 就会回桌面 —— 改由主页接管，绝不 finish
            blocked++;
            YecMetrics.get().exitPrevented();
            audit(path, "唯一活页 finish 被拦截 → 主页接管（活跃页 " + alive + "）");
            rootToHome(a, path + ".onlyPage");
            return;
        }
        try {
            a.finish();
            finishes++;
            audit(path, "非根页面已安全 finish（活跃页 " + alive + "）");
        } catch (Throwable t) {
            blocked++;
            audit(path, "finish 异常已拦截");
            YecMetrics.get().guarded();
            try { a.moveTaskToBack(true); } catch (Throwable ignored) {}
        }
    }

    /**
     * 1.0.41：根页面但非主页时的唯一收尾方式 —— 由主页接管任务栈。
     * 绝不 finish 自己（启动失败时栈就空了）、绝不 moveTaskToBack（体感=退出 App）。
     */
    private void rootToHome(Activity a, String path) {
        audit(path, "根页面非主页 → 主页接管任务栈");
        try {
            android.content.Intent i = new android.content.Intent(
                    a, com.yuegchat.app.activities.HomeActivity.class);
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
            guardIntent(i, path);
            a.startActivity(i);
            intentGuards++;
        } catch (Throwable t) {
            AppLog.e("YecGuard.rootToHome", t);
            YecMetrics.get().guarded();
            try { a.moveTaskToBack(true); } catch (Throwable ignored) {}
        }
    }

    /** 启动 Intent 前剥离会清空任务栈 / 制造双栈的危险 flag */
    public android.content.Intent guardIntent(android.content.Intent i, String path) {
        if (i == null) return null;
        try {
            int f = i.getFlags();
            int bad = android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK;
            if ((f & bad) != 0) {
                i.setFlags(f & ~bad);
                intentGuards++;
                audit(path, "移除 CLEAR_TASK（防止清空任务栈回桌面）");
            }
            // NEW_TASK + CLEAR_TOP 组合从非 Activity 上下文启动会制造第二个任务栈
            if (!(path != null && path.startsWith("router.home"))
                    && (i.getFlags() & android.content.Intent.FLAG_ACTIVITY_NEW_TASK) != 0
                    && (i.getFlags() & android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0) {
                i.setFlags(i.getFlags() & ~android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                intentGuards++;
                audit(path, "移除 NEW_TASK（防止双任务栈）");
            }
        } catch (Throwable ignored) {}
        return i;
    }

    public void noteExitAttempt(String path) { audit(path, "退出尝试已登记"); }

    private void audit(String path, String result) {
        try {
            synchronized (audits) {
                audits.add((path == null ? "?" : path) + " → " + result);
                while (audits.size() > 40) audits.remove(0);
            }
        } catch (Throwable ignored) {}
    }

    public String auditTrail() {
        synchronized (audits) {
            if (audits.isEmpty()) return "无退出路径记录";
            StringBuilder b = new StringBuilder();
            int from = Math.max(0, audits.size() - 6);
            for (int i = from; i < audits.size(); i++) {
                if (b.length() > 0) b.append(" / ");
                b.append(audits.get(i));
            }
            return b.toString();
        }
    }

    private boolean isHome(Activity a) {
        try { return a instanceof com.yuegchat.app.activities.HomeActivity; }
        catch (Throwable ignored) { return false; }
    }

    /** 异常恢复唯一入口：后台绝不启动 Activity；前台才考虑回主页 */
    public boolean recoverIfForeground(android.content.Context c, Throwable t) {
        try { com.yuegchat.app.core.CrashLog.write(c, "yec-guard", t); } catch (Throwable ignored) {}
        try { AppLog.e("YecGuard", t); } catch (Throwable ignored) {}
        YecMetrics.get().guarded();
        if (!appForeground()) return false;
        // 1.0.45：普通点击/刷新异常一律留在当前页，不再 CLEAR_TOP 清栈回主页
        // （用户体感就是「点一下功能突然跳走/像退出」）。只有页面生命周期异常
        // 或已无活跃页面时才允许主页恢复。
        int alive = activeCount();
        boolean lifecycle = com.yuegchat.app.core.MainLooperGuard.lifecycleCrash(t);
        if (alive > 0 && !lifecycle) {
            audit("recover", "已有 " + alive + " 个活跃页，保持当前页不回主页");
            return false;
        }
        if (!com.yuegchat.app.core.StartupGuard.allowHomeRecovery()) return false;
        try {
            android.os.Bundle b = new android.os.Bundle();
            b.putBoolean("crash_recover", true);
            b.putString("crash_summary", com.yuegchat.app.core.CrashLog.shortCause(t));
            return com.yuegchat.app.core.Router.home(c, b);
        } catch (Throwable ignored) { return false; }
    }

    public String status() {
        return "YEC 不退出契约 · " + (appForeground() ? "前台" : "后台")
                + " · 拦截 " + blocked + " / 安全 finish " + finishes
                + " / Intent 守卫 " + intentGuards + " · 活跃页 " + activeCount()
                + " · " + YecMetrics.get().summary();
    }
}
