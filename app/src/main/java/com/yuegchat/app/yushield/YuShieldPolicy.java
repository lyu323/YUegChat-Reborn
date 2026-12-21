package com.yuegchat.app.yushield;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 1.0.47 · YU盾 策略层。
 *
 * 只做「风险权重 + 本地开关 + 防护动作决策」，不申请权限、不提权、
 * 不读取用户数据、不上传任何信息。评分是启发式，不构成安全保证。
 */
public final class YuShieldPolicy {

    /** 风险权重：root/篡改类 > 调试类 > 网络/提示类 */
    public static final int W_ROOT = 40, W_TAMPER = 25, W_DEBUG = 12,
            W_CRYPTO = 30, W_NOTICE = 5, W_BACKEND = 0,
            /** 1.0.56：黄色预警（仅管理器/残留痕迹）权重，不计入异常 */
            W_WARN = 10;
    public static final int LEVEL_SAFE = 0, LEVEL_NOTICE = 1, LEVEL_ABNORMAL = 2, LEVEL_HIGH = 3;
    /** 1.0.56：黄色预警固定文案与专用颜色（装了 root 管理器 ≠ 已 root） */
    public static final String WARN_LABEL = "黄色预警 · 设备环境可能有 root 环境";
    public static final int WARN_COLOR = 0xFFFFD54F;

    private static final String PREF = "yushield_v1";
    private static final String K_SECURE = "flag_secure", K_AUTO = "auto_scan";

    private YuShieldPolicy() {}

    public static int levelOf(int score) {
        if (score >= 70) return LEVEL_HIGH;
        if (score >= 40) return LEVEL_ABNORMAL;
        if (score >= 15) return LEVEL_NOTICE;
        return LEVEL_SAFE;
    }

    public static String levelName(int level) {
        switch (level) {
            case LEVEL_HIGH: return "高危环境 root（设备环境异常）";
            case LEVEL_ABNORMAL: return "异常 · 设备环境异常";
            case LEVEL_NOTICE: return "注意";
            default: return "安全";
        }
    }

    /** 1.0.50：等级→颜色统一语义，页面不再各写一份红色常量 */
    public static int levelColor(int level) {
        switch (level) {
            case LEVEL_HIGH: return 0xFFFF3C4D;
            case LEVEL_ABNORMAL: return 0xFFFF8A3D;
            case LEVEL_NOTICE: return 0xFFFFB74D;
            default: return 0xFF00E5FF;
        }
    }

    public static boolean flagSecure(Context c) {
        try { return prefs(c).getBoolean(K_SECURE, false); }
        catch (Throwable t) { return false; }
    }

    public static void setFlagSecure(Context c, boolean on) {
        try { prefs(c).edit().putBoolean(K_SECURE, on).apply(); }
        catch (Throwable ignored) {}
    }

    public static boolean autoScan(Context c) {
        try { return prefs(c).getBoolean(K_AUTO, true); }
        catch (Throwable t) { return true; }
    }

    public static void setAutoScan(Context c, boolean on) {
        try { prefs(c).edit().putBoolean(K_AUTO, on).apply(); }
        catch (Throwable ignored) {}
    }

    /** 高价值动作的风险提示（只提示，不阻断业务，沿用 YEC 不阻断契约） */
    /** 1.0.56：黄色预警专用颜色 */
    public static int warnColor() { return WARN_COLOR; }

    public static String advice(String action, int level) {
        if (level < LEVEL_ABNORMAL) return "";
        return "YU盾：" + (level >= LEVEL_HIGH ? "检测到高危环境 root" : "当前设备环境异常") + "，" + (action == null ? "该操作" : action)
                + "建议在可信设备上进行（本机记账与加密链路仍按 YEC 契约运行）";
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }
}
