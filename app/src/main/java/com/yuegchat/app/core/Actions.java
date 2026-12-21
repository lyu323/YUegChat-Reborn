package com.yuegchat.app.core;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;

import com.yuegchat.app.ui.UiKit;

/**
 * 统一动作分发：快捷菜单、通信中心共用的动作表。
 * 旧版动作逻辑塞在 HomeActivity 的 switch 里，别的入口只能复制粘贴 / 错跳。
 */
public final class Actions {

    public static final int CREATE_GROUP = 0, CREATE_TOPIC = 1, ADD_FRIEND_OR_GROUP = 2,
            SCAN = 3, SEND_FILE = 4, PAY = 5, SECURE_CALL = 6, INVITE = 7, SETTINGS = 8;

    private static volatile long lastRunAt = 0L;

    private Actions() {}

    public static String[] labels() {
        return new String[]{"创建群聊", "创建社区话题", "加好友 / 群", "扫一扫", "传文件",
                "收付款", "发起加密通话", "分享邀请链接", "设置中心"};
    }

    /** 与 labels()/icons() 同源的副标题，避免调用方硬编码数组长度错位 */
    public static String[] subs() {
        return new String[]{"建本地群、按群号加入", "发布到社区话题列表", "按账号加好友或按群号入群",
                "内置相机 / 相册识别二维码", "选文件存本机并投递文件信息", "生成离线收款信息码",
                "会话密钥与端到端加密消息", "生成可被扫一扫识别的邀请码",
                "外观、字号、诊断与关于"};
    }

    public static String[] icons() {
        return new String[]{Icons.GROUP, Icons.TOPIC, Icons.ADD, Icons.SCAN, Icons.FILE,
                Icons.PAY, Icons.SECURE, Icons.INVITE, Icons.SETTINGS};
    }

    /** 按语义名执行，供路由复用 */
    public static void run(Activity a, String route) {
        if (a == null || route == null) return;
        run(a, routeIndex(route));
    }

    public static int routeIndex(String route) {
        if ("group".equals(route)) return CREATE_GROUP;
        if ("topic".equals(route)) return CREATE_TOPIC;
        if ("add_friend".equals(route)) return ADD_FRIEND_OR_GROUP;
        if ("scan".equals(route)) return SCAN;
        if ("file".equals(route)) return SEND_FILE;
        if ("pay".equals(route)) return PAY;
        if ("secure".equals(route)) return SECURE_CALL;
        if ("invite".equals(route)) return INVITE;
        if ("settings".equals(route)) return SETTINGS;
        return -1;
    }

    public static void run(Activity a, int id) {
        if (a == null || a.isFinishing()) return;
        // 1.0.24：连点防护，避免一次误触叠出多个页面，返回时像「退出 App」
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastRunAt < 350L) return;
        lastRunAt = now;
        try {
            switch (id) {
                case CREATE_GROUP: {
                    Bundle b = new Bundle(); b.putBoolean("action_create", true);
                    Router.go(a, "group", b); break;
                }
                case CREATE_TOPIC: {
                    Bundle b = new Bundle(); b.putBoolean("action_create", true);
                    Router.go(a, "topic", b); break;
                }
                case ADD_FRIEND_OR_GROUP: {
                    final Bundle join = new Bundle(); join.putBoolean("action_join", true);
                    com.yuegchat.app.ui.CyberDialog.list(a, Icons.ADD, "加好友 / 群",
                            new String[]{"添加好友（按账号）", "加入本地群（按群号）", "群聊中心"},
                            new Runnable[]{
                                new Runnable() { @Override public void run() { Router.go(a, "add_friend"); } },
                                new Runnable() { @Override public void run() { Router.go(a, "group", join); } },
                                new Runnable() { @Override public void run() { Router.go(a, "group"); } }
                            });
                    break;
                }
                case SCAN: {
                    // 1.0.33：直接开相机扫码页；旧版先落 ScanQRActivity 再 auto_scan 跳一次，
                    // 用户看到的就是「一打开扫码先闪出图二那个中转页」。
                    Router.go(a, "scan"); break;
                }
                case SEND_FILE: Router.go(a, "file"); break;
                case PAY: Router.go(a, "pay"); break;
                case SECURE_CALL: Router.go(a, "secure"); break;
                case INVITE: Router.go(a, "invite"); break;
                case SETTINGS: Router.go(a, "settings"); break;
                default: UiKit.toast(a, "未知动作");
            }
        } catch (Throwable t) {
            AppLog.e("Actions.run", t);
            UiKit.toast(a, "打开失败：" + t.getClass().getSimpleName());
        }
    }
}
