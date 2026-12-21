package com.yuegchat.app.yec;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 1.0.53 · YEC 全局显示名门面（备注问题的根因修复）。
 *
 * 旧版备注只写在 yuegchat_chat_info/note_<peer>，且只有 ChatActivity 一处读取，
 * 导致「备注了不显示 / 只在聊天界面才显示」（图三标题显示"测试"，图四会话列表、
 * 图五资料弹窗、通话页、通知全都是"YUegChat 用户"）。
 *
 * 现在所有需要展示对端名字的地方统一走 of()：
 *   本机备注 → 落库用户名/资料卡昵称 → 调用方 fallback → 可读账号短码
 * setNote() 统一写偏好 + 发 RefreshBus(MESSAGE|FRIEND) + 推 YecStore 版本，
 * 会话列表 / 联系人 / 聊天页 / 资料弹窗 / 通话页 / 通知会一起刷新。
 */
public final class YecDisplayName {

    private static final String PREF = "yuegchat_chat_info";
    private static final String P_NOTE = "note_";

    private YecDisplayName() {}

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** 备注原文（空串 = 未设置） */
    public static String note(Context c, String peer) {
        if (c == null || peer == null || peer.isEmpty()) return "";
        try { String s = p(c).getString(P_NOTE + peer, ""); return s == null ? "" : s.trim(); }
        catch (Throwable t) { return ""; }
    }

    /** 写备注并通知全 App 刷新（YEC 版本事件 + 兼容刷新总线） */
    public static void setNote(Context c, String peer, String note) {
        if (c == null || peer == null || peer.isEmpty()) return;
        try { p(c).edit().putString(P_NOTE + peer, note == null ? "" : note.trim()).apply(); }
        catch (Throwable ignored) {}
        try { com.yuegchat.app.core.RefreshBus.emit(com.yuegchat.app.core.RefreshBus.MESSAGE); }
        catch (Throwable ignored) {}
        try { com.yuegchat.app.core.RefreshBus.emit(com.yuegchat.app.core.RefreshBus.FRIEND); }
        catch (Throwable ignored) {}
        try { YecStore.get().commit(YecStore.FRIEND); } catch (Throwable ignored) {}
        try { YecUiContract.noteAction("note"); } catch (Throwable ignored) {}
    }

    /** 全局统一显示名：备注优先，其次资料卡/数据库昵称，最后账号短码 */
    public static String of(Context c, String peer, String fallback) {
        if (c == null || peer == null || peer.isEmpty()) return fallback == null ? "" : fallback;
        String n = note(c, peer);
        if (!n.isEmpty()) return n;
        try {
            String d = com.yuegchat.app.utils.ProfileStore.displayName(c, peer);
            if (d != null && !d.isEmpty() && !"本地访客".equals(d)) return d;
        } catch (Throwable ignored) {}
        if (fallback != null && !fallback.isEmpty()) return fallback;
        return peer.length() > 14 ? peer.substring(0, 8) + "…" : peer;
    }

    /** 兼容 ChatActivity / ChatInfoActivity 旧调用 */
    public static String of(Context c, String peer) { return of(c, peer, null); }

    /** 会话列表预览用的短名（不带未读/时间） */
    public static String shortOf(Context c, String peer) {
        String s = of(c, peer, null);
        return s.length() > 18 ? s.substring(0, 17) + "…" : s;
    }

    /** 自检：不依赖 UI，不与持久化状态冲突 */
    public static boolean selfTest(Context c) {
        if (c == null) return false;
        String peer = "selftest-" + java.util.UUID.randomUUID().toString();
        String before = note(c, peer);
        setNote(c, peer, "临时备注A");
        boolean ok = "临时备注A".equals(note(c, peer))
                && "临时备注A".equals(of(c, peer, "兜底名"))
                && status().contains("全局显示名");
        // 收尾：恢复原值（正常为空），不污染真实偏好
        try { p(c).edit().putString(P_NOTE + peer, before).apply(); } catch (Throwable ignored) {}
        return ok;
    }

    public static String status() {
        return "YEC 全局显示名 · 备注优先 · 会话/联系人/聊天/资料/通话/通知同源 · "
                + Yec.VERSION + " / " + com.yuegchat.app.yushield.YuShield.VERSION;
    }
}
