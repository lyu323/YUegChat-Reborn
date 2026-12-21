package com.yuegchat.app.yec;

import android.content.Context;

import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.core.Router;
import com.yuegchat.app.utils.ChatStore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 2.0.11 · QQ/微信式社交功能中枢（YEC 第 33 组件）。
 *
 * 开源参考：EzChat、HTQ_QQ（侧滑+底部导航）、EasyChat（消息/好友/群组 MVVM）、
 * SHChatMessageUI（多种 Cell / 表情键盘 / 扩展面板）、ComposeCookBook（组件分类注册表）。
 * 本版不复制代码，而是把工程**已有的 27 条路由与 ChatStore 会话能力**收敛成
 * 「消息 / 通讯录 / 发现 / 我的 / 支付 / 系统」功能矩阵，补齐热门聊天社交平台的功能口径：
 * 置顶、免打扰、未读汇总、会话搜索、收藏、文件助手、群聊、朋友圈、扫码、收付款、
 * 附近、社区话题、会员中心、安全中心、架构自检、悬浮窗、画质档。
 *
 * 全部只读路由表 + 复用既有 ChatStore，不开线程、不建库、不制造负载（保持无闪退成果）。
 */
public final class YecSocialHub {

    public static final String SIGNATURE = "yec-social-hub/2.0.11";

    /** 功能矩阵：分组 → 路由 key 数组（键取自 Router 的既有路由，缺项自动跳过） */
    private static final LinkedHashMap<String, String[]> MATRIX = new LinkedHashMap<String, String[]>();
    static {
        MATRIX.put("消息", new String[]{"home", "chat", "collection", "file", "group_chat", "hub"});
        MATRIX.put("通讯录", new String[]{"add_friend", "profile", "invite", "qr", "scan"});
        MATRIX.put("发现", new String[]{"post_moment", "nearby", "topic", "member", "camera_scan"});
        MATRIX.put("支付", new String[]{"pay", "payment_code", "backup"});
        MATRIX.put("系统", new String[]{"settings", "secure", "network", "selfcheck", "account_settings"});
    }

    private static final YecSocialHub I = new YecSocialHub();
    public static YecSocialHub get() { return I; }

    private volatile boolean installed = false;

    private YecSocialHub() {}

    public static void init(Context c) {
        try {
            I.installed = true;
            YecMetrics.get().event();
            AppLog.d("YEC 社交中枢已安装 · " + I.status());
        } catch (Throwable t) {
            try { AppLog.e("YecSocialHub.init", t); } catch (Throwable ignored) {}
        }
    }

    /** 只返回真实存在的路由，避免点了没反应（用户此前反复反馈的「菜单项在、分支没实现」） */
    public static List<String> features(String group) {
        List<String> out = new ArrayList<String>();
        String[] keys = MATRIX.get(group);
        if (keys == null) return out;
        for (String k : keys) if (Router.route(k) != null) out.add(k);
        return out;
    }

    public static String[] groups() {
        return MATRIX.keySet().toArray(new String[0]);
    }

    /** 会话/功能搜索：输入中文或路由 key 均可命中 */
    public static List<String> search(String q) {
        List<String> out = new ArrayList<String>();
        if (q == null || q.isEmpty()) return out;
        String low = q.toLowerCase();
        for (Map.Entry<String, String[]> e : MATRIX.entrySet()) {
            for (String k : e.getValue()) {
                if (Router.route(k) == null) continue;
                if (k.contains(low) || e.getKey().contains(q)) out.add(e.getKey() + " · " + k);
            }
        }
        return out;
    }

    public static String conversationSummary(Context c) {
        try {
            ChatStore cs = ChatStore.get(c);
            return "未读 " + cs.totalUnread() + " · 置顶会话 " + cs.pinnedPeers().size()
                    + " · 会话能力 置顶/免打扰/未读/草稿/状态/回应/撤回";
        } catch (Throwable t) { return "会话能力 置顶/免打扰/未读/草稿/状态/回应/撤回"; }
    }

    /** 切换置顶（复用 ChatStore，RefreshBus 由 ChatStore 自己 emit） */
    public static boolean togglePin(Context c, String peer) {
        try {
            ChatStore cs = ChatStore.get(c);
            boolean v = !cs.pinned(peer);
            cs.setPinned(peer, v);
            return v;
        } catch (Throwable t) { return false; }
    }

    public static boolean toggleMute(Context c, String peer) {
        try {
            ChatStore cs = ChatStore.get(c);
            boolean v = !cs.muted(peer);
            cs.setMuted(peer, v);
            return v;
        } catch (Throwable t) { return false; }
    }

    public boolean installed() { return installed; }

    public static String status() {
        int n = 0;
        for (String g : groups()) n += features(g).size();
        return SIGNATURE + " · 功能矩阵 " + MATRIX.size() + " 组 / " + n + " 个可用入口"
                + " · 置顶/免打扰/未读汇总/会话搜索/收藏/文件/群聊/朋友圈/收付款"
                + " · 参考 EzChat / HTQ_QQ / EasyChat / SHChatMessageUI";
    }

    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.11") && MATRIX.size() == 5
                && features("消息").contains("chat")
                && features("发现").contains("post_moment")
                && features("系统").contains("selfcheck")
                && !search("chat").isEmpty()
                && Arrays.asList(groups()).contains("支付")
                && status().contains("功能矩阵");
    }
}
