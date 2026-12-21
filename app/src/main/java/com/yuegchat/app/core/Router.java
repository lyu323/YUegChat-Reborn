package com.yuegchat.app.core;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import com.yuegchat.app.activities.HomeActivity;
import com.yuegchat.app.ui.UiKit;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 统一路由层：全 App 的页面跳转只经此处，带参数/标志位/动效偏好/异常兜底。
 * 旧版 39 个页面散落 com.yuegchat.app.core.Router.start(this, new Intent(...))，跳转口径不一致且异常会直接崩。
 */
public final class Router {

    private static final Map<String, Class<?>> ROUTES = new LinkedHashMap<String, Class<?>>();
    static {
        ROUTES.put("home", HomeActivity.class);
        ROUTES.put("chat", com.yuegchat.app.activities.ChatActivity.class);
        ROUTES.put("add_friend", com.yuegchat.app.activities.AddFriendActivity.class);
        ROUTES.put("scan", com.yuegchat.app.activities.CameraScanActivity.class);   // 1.0.33 直达相机，不再经「启动扫码」中转页
        ROUTES.put("camera_scan", com.yuegchat.app.activities.CameraScanActivity.class);
        ROUTES.put("qr_login", com.yuegchat.app.activities.QRLoginActivity.class);
        ROUTES.put("post_moment", com.yuegchat.app.activities.PostMomentActivity.class);
        ROUTES.put("profile", com.yuegchat.app.activities.UserProfileActivity.class);
        ROUTES.put("edit_profile", com.yuegchat.app.activities.EditProfileActivity.class);
        ROUTES.put("settings", com.yuegchat.app.ui.SettingsActivity.class);
        ROUTES.put("qr", com.yuegchat.app.ui.QRCenterActivity.class);
        ROUTES.put("nearby", com.yuegchat.app.ui.NearbyActivity.class);
        ROUTES.put("network", com.yuegchat.app.ui.NetworkActivity.class);
        ROUTES.put("member", com.yuegchat.app.ui.MemberCenterActivity.class);
        ROUTES.put("group", com.yuegchat.app.ui.GroupCenterActivity.class);
        ROUTES.put("group_chat", com.yuegchat.app.ui.GroupChatActivity.class);
        ROUTES.put("topic", com.yuegchat.app.ui.CommunityTopicActivity.class);
        ROUTES.put("pay", com.yuegchat.app.ui.PayCodeActivity.class);
        ROUTES.put("payment_code", com.yuegchat.app.ui.PaymentCodeActivity.class);
        ROUTES.put("file", com.yuegchat.app.ui.FileTransferActivity.class);
        ROUTES.put("invite", com.yuegchat.app.ui.InviteActivity.class);
        ROUTES.put("secure", com.yuegchat.app.ui.SecureCallActivity.class);
        ROUTES.put("collection", com.yuegchat.app.ui.CollectionActivity.class);
        ROUTES.put("hub", com.yuegchat.app.ui.CommunicationHubActivity.class);
        ROUTES.put("selfcheck", com.yuegchat.app.ui.SelfCheckActivity.class);
        ROUTES.put("account_settings", com.yuegchat.app.activities.AccountSettingsActivity.class);
        ROUTES.put("backup", com.yuegchat.app.activities.BackupRestoreActivity.class);
    }

    private Router() {}

    public static Class<?> route(String name) { return ROUTES.get(name); }

    public static Map<String, Class<?>> all() { return ROUTES; }

    public static void go(Activity a, Class<?> cls) { go(a, cls, null); }

    public static void go(Activity a, String name) { go(a, name, null); }

    public static void go(Activity a, String name, Bundle extras) {
        Class<?> cls = route(name);
        if (cls == null) {
            // 旧版静默 return，用户点功能「没反应」像闪退；现在明确反馈
            AppLog.e("Router.unknownRoute", new IllegalArgumentException(String.valueOf(name)));
            try { UiKit.toast(a, "功能暂未开放：" + name); } catch (Throwable ignored) {}
            return;
        }
        go(a, cls, extras);
    }

    public static void go(Activity a, Class<?> cls, Bundle extras) {
        if (a == null || cls == null || a.isFinishing()) return;
        try {
            Intent i = new Intent(a, cls);
            if (extras != null) i.putExtras(extras);
            a.startActivity(i);
            if (UiKit.animation(a)) a.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        } catch (Throwable t) {
            AppLog.e("Router.go", t);
            UiKit.toast(a, "打开失败：" + t.getClass().getSimpleName());
        }
    }

    /** 安全启动任意 Intent：捕获 ActivityNotFound / 权限 / 状态异常，避免整页闪退 */
    public static boolean start(Activity a, Intent i) {
        if (a == null || i == null || a.isFinishing()) return false;
        try { a.startActivity(i); return true; }
        catch (Throwable t) { AppLog.e("Router.start", t); UiKit.toast(a, "打开失败：" + t.getClass().getSimpleName()); return false; }
    }

    /** 带一个字符串 extra 的常用跳转 */
    public static void goWith(Activity a, Class<?> cls, String key, String value) {
        Bundle b = new Bundle();
        b.putString(key, value);
        go(a, cls, b);
    }

    public static void back(Activity a) { UiKit.back(a); }

    /** 回到主页并清栈顶：通知点击、崩溃恢复统一入口 */
    public static boolean home(Context c, Bundle extras) {
        if (c == null) return false;
        try {
            Intent i = new Intent(c, HomeActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            if (extras != null) i.putExtras(extras);
            if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            // 1.0.36：统一由 YEC 不退出契约剥离危险 flag
            com.yuegchat.app.yec.YecGuard.get().guardIntent(i, "router.home");
            com.yuegchat.app.yec.YecGuard.get().noteExitAttempt("router.home");
            c.startActivity(i);
            return true;
        } catch (Throwable t) { AppLog.e("Router.home", t); return false; }
    }
}
