package com.yuegchat.app.core;

import android.util.Log;

/** 统一日志入口：固定 TAG、异常安全、可全局关闭调试输出。 */
public final class AppLog {
    public static final String TAG = "YUegChat";
    private static volatile boolean debug = false;

    private AppLog() {}

    public static void d(String msg) { if (debug) try { Log.d(TAG, msg); } catch (Throwable ignored) {} }

    public static void e(String where, Throwable t) {
        try { Log.e(TAG, where, t); } catch (Throwable ignored) {}
    }

    public static void e(String where, String msg) {
        try { Log.e(TAG, where + "：" + msg); } catch (Throwable ignored) {}
    }
}
