package com.yuegchat.app.core;

import android.app.Activity;
import android.content.Intent;

import com.yuegchat.app.ui.UiKit;

/**
 * 精确语义路由（1.0.18）：label → 目标页的唯一权威映射。
 *
 * 旧版各页面用 label.contains("钱包") || contains("会员") || contains("装扮")
 * 一把抓到会员中心，导致「点钱包跳到会员中心」「点相册跳到收藏」这类错跳。
 * 现在由 Rust 核心层的字符串跳转表做精确匹配，Java 侧只把 id 映射到 Class，
 * 所有页面（抽屉 / 我页 / 资料页 / 快捷菜单）共用同一张表。
 */
public final class Nav {

    public static final int UNKNOWN = 0, HUB = 1, NETWORK = 2, QR = 3, NEARBY = 4,
            COLLECTION = 5, FILE = 6, PAY = 7, MEMBER = 8, SETTINGS = 9,
            ACCOUNT_SETTINGS = 10, SECURE = 11, GROUP = 12, SCAN = 13,
            ADD_FRIEND = 14, INVITE = 15, BACKUP = 16, EDIT_PROFILE = 17,
            PROFILE = 18, SELFCHECK = 19, QR_LOGIN = 20, POST_MOMENT = 21,
            TOPIC = 22, GROUP_CHAT = 23, LOGOUT = 24, CLOUD = 25, SECURITY = 26, KEY_EXCHANGE = 27, YU_SHIELD = 28;

    private Nav() {}

    public static int id(String label) { return RustCore.routeId(label); }

    public static Class<?> target(String label) { return target(id(label)); }

    public static Class<?> target(int id) {
        switch (id) {
            case HUB: return com.yuegchat.app.ui.CommunicationHubActivity.class;
            case NETWORK: return com.yuegchat.app.ui.NetworkActivity.class;
            case QR: return com.yuegchat.app.ui.QRCenterActivity.class;
            case NEARBY: return com.yuegchat.app.ui.NearbyActivity.class;
            case COLLECTION: return com.yuegchat.app.ui.CollectionActivity.class;
            case FILE: return com.yuegchat.app.ui.FileTransferActivity.class;
            case PAY: return com.yuegchat.app.ui.WalletActivity.class;
            case MEMBER: return com.yuegchat.app.ui.MemberCenterActivity.class;
            case SETTINGS: return com.yuegchat.app.ui.SettingsActivity.class;
            case ACCOUNT_SETTINGS: return com.yuegchat.app.activities.AccountSettingsActivity.class;
            case SECURE: return com.yuegchat.app.ui.SecureCallActivity.class;
            case GROUP: return com.yuegchat.app.ui.GroupCenterActivity.class;
            case SCAN: return com.yuegchat.app.activities.CameraScanActivity.class;
            case ADD_FRIEND: return com.yuegchat.app.activities.AddFriendActivity.class;
            case INVITE: return com.yuegchat.app.ui.InviteActivity.class;
            case BACKUP: return com.yuegchat.app.activities.BackupRestoreActivity.class;
            case EDIT_PROFILE: return com.yuegchat.app.activities.EditProfileActivity.class;
            case PROFILE: return com.yuegchat.app.activities.UserProfileActivity.class;
            case SELFCHECK: return com.yuegchat.app.ui.SelfCheckActivity.class;
            case QR_LOGIN: return com.yuegchat.app.activities.QRLoginActivity.class;
            case POST_MOMENT: return com.yuegchat.app.activities.PostMomentActivity.class;
            case TOPIC: return com.yuegchat.app.ui.CommunityTopicActivity.class;
            case GROUP_CHAT: return com.yuegchat.app.ui.GroupChatActivity.class;
            case CLOUD: return com.yuegchat.app.ui.CloudDataActivity.class;
            case SECURITY: return com.yuegchat.app.ui.SecurityCenterActivity.class;
            case KEY_EXCHANGE: return com.yuegchat.app.ui.KeyExchangeActivity.class;
            case YU_SHIELD: return com.yuegchat.app.yushield.YuShieldActivity.class;
            default: return null;
        }
    }

    /** 统一入口：精确匹配 → Router 安全跳转 → 未知项明确提示，绝不猜页面 */
    public static boolean go(Activity a, String label) {
        if (a == null) return false;
        int id = id(label);
        if (id == LOGOUT) return false;   // 退出登录由页面自行处理，避免误触
        Class<?> cls = target(id);
        if (cls == null) {
            CyberDialogCompat.hint(a, label);
            return false;
        }
        Router.go(a, cls);
        return true;
    }

    /** 兼容层：未知功能给统一霓虹弹窗，不再用系统白底 Builder */
    public static final class CyberDialogCompat {
        public static void hint(Activity a, String label) {
            com.yuegchat.app.ui.CyberDialog.show(a,
                    Icons.HELP, label == null ? "功能" : label,
                    "本地版未收录该模块（远程后端已关闭）。\n功能入口集中在「设置中心」。",
                    "知道了", null, null, null);
        }
    }

    /** 带 flag 的退出登录等自定义跳转仍走 Router 的 Intent 包装 */
    public static void logout(Activity a, Class<?> login) {
        if (a == null || login == null) return;
        try { com.yuegchat.app.utils.SessionManager.getInstance(a).logout(); } catch (Throwable ignored) {}
        try {
            // 1.0.29 深度排查：CLEAR_TASK 会先清空整个任务栈，一旦目标页没起来就直接掉回桌面；
            // 且旧版是裸 startActivity + 无条件 finish，异常时同样表现成「点一下就退出」。
            // 改为 CLEAR_TOP|SINGLE_TOP + Router 安全启动，只有确认启动成功才收尾。
            Intent i = new Intent(a, login);
            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            com.yuegchat.app.yec.YecGuard.get().guardIntent(i, "nav.logout");
            com.yuegchat.app.yec.YecGuard.get().noteExitAttempt("nav.logout");
            if (!Router.start(a, i)) { UiKit.toast(a, "退出失败，请重试"); return; }
            // 1.0.34：旧版在这里 UiKit.back(a) —— 主页是 task root，back 会先
            // Router.home(CLEAR_TOP) 把刚启动的登录页清掉，再 finish 主页 → 任务栈空 → 回桌面。
            // 这是「抽屉点退出登录就莫名退出 App」的真实路径。现在只让登录页压栈，不动主页。
        } catch (Throwable t) { AppLog.e("Nav.logout", t); UiKit.toast(a, "退出失败"); }
    }
}
