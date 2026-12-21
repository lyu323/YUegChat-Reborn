package com.yuegchat.app.core;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 统一线程与主线程投递：替代各页面零散 new Thread / new Handler(Looper.getMainLooper())，
 * 长期后台服务用命名线程池，短任务用 cached 池，UI 回调统一走 main()。
 */
public final class AppExecutors {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicInteger SEQ = new AtomicInteger(1);
    private static final ThreadFactory NAMED = new ThreadFactory() {
        @Override public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "yuegchat-" + SEQ.getAndIncrement());
            t.setDaemon(true);
            return t;
        }
    };
    private static final ExecutorService POOL = Executors.newCachedThreadPool(NAMED);

    private AppExecutors() {}

    public static void io(Runnable r) {
        if (r == null) return;
        try { POOL.execute(safe(r)); } catch (Throwable t) { AppLog.e("AppExecutors.io", t); }
    }

    /** 长期运行的服务循环：独立命名线程，不占池 */
    public static Thread loop(String name, Runnable r) {
        Thread t = new Thread(safe(r), "yuegchat-" + name);
        t.setDaemon(true);
        t.start();
        return t;
    }

    public static void main(Runnable r) {
        if (r == null) return;
        try { MAIN.post(safe(r)); } catch (Throwable t) { AppLog.e("AppExecutors.main", t); }
    }

    public static void mainDelayed(Runnable r, long ms) {
        if (r == null) return;
        try { MAIN.postDelayed(safe(r), ms); } catch (Throwable t) { AppLog.e("AppExecutors.mainDelayed", t); }
    }

    public static void cancel(Runnable r) { try { MAIN.removeCallbacks(r); } catch (Throwable ignored) {} }

    private static Runnable safe(final Runnable r) {
        return new Runnable() {
            @Override public void run() {
                try { r.run(); } catch (Throwable t) { AppLog.e("task", t); }
            }
        };
    }
}
