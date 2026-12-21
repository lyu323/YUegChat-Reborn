package com.yuegchat.app;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.os.Build;
import com.yuegchat.app.ui.UiKit;


/** 全局初始化：崩溃留栈、通知渠道、外观偏好。 */
public class App extends Application {
    public static final String CHANNEL_ID = "yuegchat_messages";
    public static final String CHANNEL_NAME = "消息通知";

    public static android.app.Application app() { return AppHolder.app; }

    /** 当前前台页面（弱引用语义：仅持有引用供异常恢复判断，不阻止回收） */
    private static volatile android.app.Activity foreground;
    public static android.app.Activity foreground() { return foreground; }

    @Override
    public void onCreate() {
        super.onCreate();
        AppHolder.app = this;
        // 2.0.2：首启时间线最早打点（零 IO 开销，仅内存 + apply）
        try { com.yuegchat.app.yec.YecFirstLaunchGate.trace("app.onCreate", "开始"); }
        catch (Throwable ignored) {}
        // 1.0.54：高版本 Android 兼容/退出原因诊断最早安装（API 30+ 系统退出记录）
        try { com.yuegchat.app.core.YecPlatformCompat.install(this); } catch (Throwable ignored) {}
        // 1.0.57：退出防护统一治理层（前台轨迹 / 回收压力 / 守卫再武装）
        try { com.yuegchat.app.core.YecExitGuard.install(this); } catch (Throwable ignored) {}
        // 2.0.1：看门狗必须装在 YEC 组件初始化之前。旧版顺序反了，
        // YEC 21 组件（含首次 Keystore 生成 / DB 基线）这段最重的窗口完全没被保护。
        try { com.yuegchat.app.core.StartupGuard.install(this); } catch (Throwable ignored) {}
        // 2.0.1：Keystore RSA-2048 首次生成投 IO 线程预热，YecRuntime 到该组件时命中缓存
        try {
            com.yuegchat.app.core.AppExecutors.io(new Runnable() {
                @Override public void run() {
                    try { com.yuegchat.app.yec.YecKeyVault.master(App.this); }
                    catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
        // 1.0.35：YEC 全局运行态最早安装（总线/帧调度/不退出契约）
        try { com.yuegchat.app.yec.Yec.get().install(this); } catch (Throwable ignored) {}
        try { com.yuegchat.app.yec.YecFirstLaunchGate.trace("yec.runtime", "组件安装完成"); }
        catch (Throwable ignored) {}
        try { installCrashHandler(); } catch (Throwable ignored) {}
        // 1.0.22：主线程 Looper 守卫，点击/刷新回调抛异常不再导致进程被杀
        try { com.yuegchat.app.core.MainLooperGuard.install(this); } catch (Throwable ignored) {}
        // 1.0.58：位图生命周期守卫最早就位（Install 无 IO，仅初始化计数器）
        try { com.yuegchat.app.core.BitmapGuard.selfTest(); } catch (Throwable ignored) {}
        try { createNotificationChannel(); } catch (Throwable ignored) {}
        try { com.yuegchat.app.ui.UiKit.prefs(this); } catch (Throwable ignored) {}
        // 账号身份是页面依赖的必需项，保留同步但每个入口独立 try，失败不阻断启动
        try { com.yuegchat.app.utils.SessionManager.ensureUniqueAccount(this); }
        catch (Throwable t) { com.yuegchat.app.core.AppLog.e("ensureUniqueAccount", t); }
        try { com.yuegchat.app.core.Identity.ensureStable(this); }
        catch (Throwable t) { com.yuegchat.app.core.AppLog.e("ensureStable", t); }
        try { installUiHooks(); } catch (Throwable ignored) {}
        // 2.0.2 彻底重构：首启进程「零后台负载」。
        // 从头排查结论：系统以 REASON_PACKAGE_UPDATED(16)/PACKAGE_STATE_CHANGE(15)
        // 在应用更新后主动终止进程做收尾，且此前固定 2.5s/6s/8.5s 定时器拉起
        // TransportHub 绑端口、上线握手、60s 永久轮询、基线重算，正好撞进该窗口
        // → 打开约 10s 被系统杀；第二次启动 firstLaunch=false 走常规路径 → 不再退。
        // 现在首启进程内不启动任何长连接/发现/同步/共享/轮询，仅由
        // YecFirstLaunchGate 做有限次数稳定探测；到期不放行就把重活留给下次冷启。
        final com.yuegchat.app.yec.YecFirstLaunchGate gate =
                com.yuegchat.app.yec.YecFirstLaunchGate.get();
        com.yuegchat.app.core.AppExecutors.mainDelayed(new Runnable() {
            @Override public void run() {
                try { com.yuegchat.app.core.AppLog.d("RustCore " + com.yuegchat.app.core.RustCore.version()); }
                catch (Throwable ignored) {}
                try { com.yuegchat.app.yec.YecFirstLaunchGate.trace("app.postDelay", "首屏后轻量探测"); }
                catch (Throwable ignored) {}
                if (com.yuegchat.app.core.StartupGuard.safeMode()) return;
                gate.whenStable(new Runnable() {
                    @Override public void run() {
                        try { com.yuegchat.app.net.TransportHub.init(App.this); }
                        catch (Throwable ignored) {}
                        try { com.yuegchat.app.yec.MessageReliability.sync(App.this, ""); }
                        catch (Throwable ignored) {}
                        try { com.yuegchat.app.yec.YecDeviceShare.installAuto(App.this); }
                        catch (Throwable ignored) {}
                        try { com.yuegchat.app.yec.YecFirstLaunchGate.trace("gate.work",
                                "传输层/上线同步/自动共享已启动"); }
                        catch (Throwable ignored) {}
                    }
                });
            }
        }, com.yuegchat.app.core.StartupGuard.degraded() ? 4000L : 1800L);
    }

    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(base);
        try { com.yuegchat.app.core.YecPlatformCompat.install(this); } catch (Throwable ignored) {}
        try { installCrashHandler(); } catch (Throwable ignored) {}
    }

    /** 统一外观钩子：每个页面创建后自动应用主题色、沉浸式状态栏与字号档位 */
    private void installUiHooks() {
        UiKit.applyTheme(this);
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(android.app.Activity a, android.os.Bundle b) {
                // 1.0.45：活跃页面栈追踪，供 YecGuard 判断「finish 后是否还有页面承接」
                try { com.yuegchat.app.yec.YecGuard.get().onActivityCreated(a); }
                catch (Throwable ignored) {}
                // 1.0.41：静态外观入口（主题/图标/字号，无叠层与视图树监听）
                try { UiKit.applyImmersive(a); } catch (Throwable ignored) {}
                try { if (!com.yuegchat.app.core.StartupGuard.safeMode())
                        com.yuegchat.app.core.UiEngine.attach(a); } catch (Throwable ignored) {}
            }
            @Override public void onActivityStarted(android.app.Activity a) {}
            @Override public void onActivityResumed(android.app.Activity a) {
                foreground = a;
                try { com.yuegchat.app.yec.YecFirstLaunchGate.noteForeground(); }
                catch (Throwable ignored) {}
                try { com.yuegchat.app.yec.YecFirstLaunchGate.trace("activity.resume",
                        a.getClass().getSimpleName()); } catch (Throwable ignored) {}
                // 1.0.58：回前台位图体检，挂树前先清掉已回收的 drawable
                try { com.yuegchat.app.core.BitmapGuard.sanitizeAsync(a); }
                catch (Throwable ignored) {}
                try { com.yuegchat.app.core.YecExitGuard.onActivityResumed(App.this, a); }
                catch (Throwable ignored) {}
                try { com.yuegchat.app.yec.YecGuard.get().markForeground(true); } catch (Throwable ignored) {}
                // 1.0.54：Android 15+/17 回前台主动再武装主线程守卫
                try { com.yuegchat.app.core.YecPlatformCompat.onResume(); } catch (Throwable ignored) {}
                try { com.yuegchat.app.core.UiEngine.resume(a); } catch (Throwable ignored) {}
                // 1.0.51：任意页面回前台都发上线同步（门面自带节流 + 防重入），
                // 接收方被滑后台后回来，主动把别人发给自己的消息要回来
                try { com.yuegchat.app.yec.MessageReliability.sync(a, ""); }
                catch (Throwable ignored) {}
            }
            @Override public void onActivityPaused(android.app.Activity a) {
                if (foreground == a) foreground = null;
                try { com.yuegchat.app.yec.YecFirstLaunchGate.noteBackground(); }
                catch (Throwable ignored) {}
                try { com.yuegchat.app.core.YecExitGuard.onActivityPaused(App.this); }
                catch (Throwable ignored) {}
                try { com.yuegchat.app.yec.YecGuard.get().markForeground(false); } catch (Throwable ignored) {}
                try { com.yuegchat.app.core.UiEngine.pause(a); } catch (Throwable ignored) {}
            }
            @Override public void onActivityStopped(android.app.Activity a) {}
            @Override public void onActivitySaveInstanceState(android.app.Activity a, android.os.Bundle b) {}
            @Override public void onActivityDestroyed(android.app.Activity a) {
                try { com.yuegchat.app.yec.YecGuard.get().onActivityDestroyed(a); }
                catch (Throwable ignored) {}
                if (foreground == a) foreground = null;
                try { com.yuegchat.app.core.UiEngine.detach(a); } catch (Throwable ignored) {}
            }
        });
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        try { com.yuegchat.app.core.YecExitGuard.onTrimMemory(this, level); }
        catch (Throwable ignored) {}
    }

    @Override public void onLowMemory() {
        super.onLowMemory();
        try { com.yuegchat.app.core.YecExitGuard.onLowMemory(this); }
        catch (Throwable ignored) {}
    }

    private void installCrashHandler() {
        final Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        if (old instanceof CrashHandler) return;
        Thread.setDefaultUncaughtExceptionHandler(new CrashHandler(old));
    }

    private static final class CrashHandler implements Thread.UncaughtExceptionHandler {
        private final Thread.UncaughtExceptionHandler previous;
        CrashHandler(Thread.UncaughtExceptionHandler p) { previous = p; }

        @Override
        public void uncaughtException(Thread thread, Throwable ex) {
            final android.app.Application app = AppHolder.app;
            // 统一留痕（主线程由 MainLooperGuard 记录，这里主要接后台线程）
            try { com.yuegchat.app.core.CrashLog.write(app,
                    "uncaught/" + (thread == null ? "?" : thread.getName()), ex); }
            catch (Throwable ignored) {}

            // 非主线程崩溃：默认处理器会杀掉整个进程，正是「点个功能 App 突然消失」的元凶。
            // 这里只记录并让该线程自然结束，进程与界面保持存活。
            boolean main = thread != null && thread == android.os.Looper.getMainLooper().getThread();
            if (!main) {
                if (app != null) {
                    final String msg = "后台任务异常已隔离：" + com.yuegchat.app.core.CrashLog.shortCause(ex);
                    try { com.yuegchat.app.core.AppExecutors.main(new Runnable() {
                        @Override public void run() {
                            try { com.yuegchat.app.ui.UiKit.toast(app, msg); } catch (Throwable ignored) {}
                        }
                    }); } catch (Throwable ignored) {}
                }
                return;
            }

            // 2.0.0 硬契约：绘制/渲染期异常走静默隔离，绝不 toast / 恢复 / 重建。
            // 旧版在这里先 recoverIfForeground 再 toast，绘制异常逐帧抛出时会
            // 反复启动页面并创建 toast View，把一次绘制错误放大成 ANR 与杀进程。
            if (com.yuegchat.app.core.YecExitContract.silentIsolation(ex)) {
                try { com.yuegchat.app.core.BitmapGuard.heal(); } catch (Throwable ignored) {}
                try { com.yuegchat.app.core.YecExitGuard.noteRenderIsolation(); }
                catch (Throwable ignored) {}
                try { com.yuegchat.app.core.MainLooperGuard.resumeLoop(); }
                catch (Throwable ignored) {}
                return;
            }
            // 主线程兜底：统一由 YEC 不退出契约判定，后台异常绝不启动 Activity
            // 2.0.2：首启/系统包更新收尾窗口内绝不尝试页面恢复（从 Application 拉起
            // Activity 在高版本会撞后台启动限制，且此时系统本就在收尾，恢复只会放大退出）
            if (app != null && !crashLoop(app)
                    && !com.yuegchat.app.core.YecExitContract.quietRecovery()) {
                try {
                    if (com.yuegchat.app.yec.YecGuard.get().recoverIfForeground(app, ex)) return;
                } catch (Throwable ignored) {}
            }
            try { com.yuegchat.app.yec.YecFirstLaunchGate.trace("crash.main",
                    com.yuegchat.app.core.CrashLog.shortCause(ex)); } catch (Throwable ignored) {}
            // 1.0.29 深度排查：这是全工程唯一会把异常交给系统默认处理器（→ 杀进程 → 回桌面）
            // 的路径。此前只要 crashLoop 计数超 3、home 恢复失败或 allowHomeRecovery 达上限，
            // 就会走到这里，长时间使用后「点某个功能突然退出」几乎必然发生。
            // 现在：只要主线程守卫已安装，一律不交回系统，改为重新武装守卫并就地留痕；
            // 只有守卫尚未安装（Application 极早期 / so 加载前）才交给系统，避免无界面僵尸进程。
            if (com.yuegchat.app.core.MainLooperGuard.installed()) {
                // 2.0.0：守卫仍在时绝不交回系统；安装态保持 true 直到进程真的结束
                try { com.yuegchat.app.yec.YecGuard.get().noteExitAttempt("crash.main"); }
                catch (Throwable ignored) {}
                try { com.yuegchat.app.core.MainLooperGuard.rearm(); } catch (Throwable ignored) {}
                try {
                    com.yuegchat.app.core.AppExecutors.main(new Runnable() {
                        @Override public void run() {
                            try { com.yuegchat.app.ui.UiKit.toast(app,
                                    "已拦截异常，界面保持可用：" +
                                    com.yuegchat.app.core.CrashLog.shortCause(ex)); } catch (Throwable ignored) {}
                        }
                    });
                } catch (Throwable ignored) {}
                // 1.0.36：就地接回主线程消息循环，杜绝「守卫已装但 loop 已死」的隐形退出
                com.yuegchat.app.core.MainLooperGuard.resumeLoop();
                return;
            }
            if (previous != null) previous.uncaughtException(thread, ex);
        }

        /** 60 秒内 3 次以上视为崩溃循环，不再自动重启 */
        private boolean crashLoop(android.content.Context c) {
            try {
                android.content.SharedPreferences sp =
                        c.getSharedPreferences("yuegchat_crash", android.content.Context.MODE_PRIVATE);
                long now = System.currentTimeMillis();
                long last = sp.getLong("window_start", 0L);
                int n = sp.getInt("count", 0);
                if (now - last > 60000L) { n = 0; last = now; }
                n++;
                // apply() 异步落盘：崩溃路径上 commit() 同步写磁盘可能引发 ANR → 系统杀进程
                sp.edit().putLong("window_start", last).putInt("count", n).apply();
                return n > 3;
            } catch (Throwable t) { return true; }
        }


    }

    /** 供崩溃处理器拿到 Application，避免静态强引用泄漏 */
    static final class AppHolder { static Application app; }

    private void createNotificationChannel() {
        AppHolder.app = this;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("YUegChat 本地消息通知");
            ch.enableVibration(true);
            ch.setShowBadge(true);
            NotificationManager nm = (NotificationManager) getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
        // 预热外观偏好，避免首帧读取抖动
        UiKit.prefs(this);
    }
}
