package com.yuegchat.app.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 1.0.51 · 聊天加号面板（QQ 图 + 微信图结合）。
 *
 * 旧版「发送媒体」是一个居中列表弹窗（CyberBuilder.setItems），只有三项 + 取消，
 * 与 QQ / 微信「输入栏下方展开的图标网格」体验完全不一致。
 * 现在改成贴底的 3×4 网格：图标徽标 + 文案，点外部收起，顶部带 YEC 媒体管线状态。
 *
 * 全部动作都映射到工程里已存在的能力，不做空壳入口：
 * 相册/拍摄/视频/文件走 YecMedia.importUri（加密信封），音视频走加密会话，
 * 钱包/文件传输/收藏/云端数据走既有页面。
 */
public final class MediaPanel {

    public static final int ALBUM = 1, CAMERA = 2, VIDEO = 3, FILE = 4,
            VOICE_CALL = 5, VIDEO_CALL = 6, LOCATION = 7, FILE_HUB = 8,
            RED_PACK = 9, TRANSFER = 10, FAVORITE = 11, CLOUD = 12,
            /** 2.0.6：对齐 QQ 加号面板（用户图六）新增屏幕分享 / 截图 / 提醒 / 勿扰 */
            SCREEN_SHARE = 13, SCREENSHOT = 14, REMIND = 15, DND = 16;

    /** 1.0.52：第 4 列是分组，决定图标圆底与标签色（YEC UI 契约统一口径） */
    private static final String[][] ITEMS = {
            {"🖼", "相册", "ALBUM", "media"}, {"📷", "拍摄", "CAMERA", "media"},
            {"🎬", "发送视频", "VIDEO", "media"}, {"📁", "发送文件", "FILE", "file"},
            {"📞", "语音通话", "VOICE_CALL", "voice"}, {"📹", "视频通话", "VIDEO_CALL", "video"},
            {"📍", "位置", "LOCATION", "back"}, {"🗂", "文件传输", "FILE_HUB", "file"},
            {"🧧", "红包", "RED_PACK", "wallet"}, {"💸", "转账", "TRANSFER", "wallet"},
            {"⭐", "收藏", "FAVORITE", "favorite"}, {"☁", "云端数据", "CLOUD", "cloud"},
            {"🖥", "屏幕分享", "SCREEN_SHARE", "video"}, {"▣", "截图", "SCREENSHOT", "file"},
            {"🔔", "提醒", "REMIND", "voice"}, {"🌙", "请勿打扰", "DND", "back"},
    };

    public interface Action { void on(int action); }

    private MediaPanel() {}

    public static Dialog show(final Activity a, final Action action) {
        final Dialog d = new Dialog(a);
        try { d.requestWindowFeature(Window.FEATURE_NO_TITLE); } catch (Throwable ignored) {}
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(UiKit.round(UiKit.C_141A26, 18, a));
        int pad = UiKit.dp(a, 14);
        root.setPadding(pad, UiKit.dp(a, 12), pad, UiKit.dp(a, 28));

        // 顶部：标题 + 收起，中间嵌 YEC 媒体管线状态（两系统融入 App 的可观测入口）
        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = UiKit.text(a, "发送媒体", 15,
                com.yuegchat.app.yec.YecUiContract.BACK);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = UiKit.text(a, "收起 ✕", 12,
                com.yuegchat.app.yec.YecUiContract.MORE);
        close.setPadding(UiKit.dp(a, 10), UiKit.dp(a, 4), UiKit.dp(a, 4), UiKit.dp(a, 4));
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { try { d.dismiss(); } catch (Throwable ignored) {} }
        });
        bar.addView(close);
        root.addView(bar);
        TextView tip = UiKit.text(a, "YEC 媒体管线 · 强制加密 · 分块 64KB · 限额与篡改拒绝 · "
                + com.yuegchat.app.yec.YecUiContract.status(), 10, UiKit.TEXT_FAINT);
        tip.setPadding(0, UiKit.dp(a, 2), 0, UiKit.dp(a, 10));
        root.addView(tip);
        root.addView(UiKit.divider(a));

        // 2.0.6：4 行 × 4 列图标网格（QQ 式加号面板，含屏幕分享）
        for (int r = 0; r < 4; r++) {
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, UiKit.dp(a, 12), 0, UiKit.dp(a, 4));
            for (int col = 0; col < 4; col++) {
                final int idx = r * 4 + col;
                if (idx >= ITEMS.length) {
                    row.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
                    continue;
                }
                LinearLayout cell = new LinearLayout(a);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                String group = ITEMS[idx][3];
                TextView icon = UiKit.text(a, ITEMS[idx][0], 22,
                        com.yuegchat.app.yec.YecUiContract.colorOf(group));
                icon.setGravity(Gravity.CENTER);
                icon.setBackground(UiKit.round(
                        com.yuegchat.app.yec.YecUiContract.tintOf(group), 14, a));
                int sz = UiKit.dp(a, 46);
                cell.addView(icon, new LinearLayout.LayoutParams(sz, sz));
                TextView label = UiKit.text(a, ITEMS[idx][1], 11,
                        com.yuegchat.app.yec.YecUiContract.colorOf(group));
                label.setGravity(Gravity.CENTER);
                label.setPadding(0, UiKit.dp(a, 6), 0, 0);
                cell.addView(label);
                final int act = actionOf(ITEMS[idx][2]);
                final String grp = group;
                cell.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try { d.dismiss(); } catch (Throwable ignored) {}
                        if (action != null) try {
                            com.yuegchat.app.yec.YecUiContract.noteAction(grp);
                            action.on(act);
                        } catch (Throwable ignored) {}
                    }
                });
                UiKit.press(cell);
                row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1f));
            }
            root.addView(row);
        }
        // 2.0.6：QQ 式分页指示点（当前为单页 16 格）
        LinearLayout dots = new LinearLayout(a);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER);
        dots.setPadding(0, UiKit.dp(a, 10), 0, 0);
        for (int i = 0; i < 2; i++) {
            TextView dot = UiKit.text(a, "•", 12, i == 0 ? UiKit.TEXT_SUB : UiKit.TEXT_FAINT);
            dot.setPadding(UiKit.dp(a, 4), 0, UiKit.dp(a, 4), 0);
            dots.addView(dot);
        }
        root.addView(dots);
        d.setContentView(root);
        try {
            Window w = d.getWindow();
            if (w != null) {
                w.setGravity(Gravity.BOTTOM);
                w.setLayout(-1, -2);
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setDimAmount(0.55f);
            }
            d.setCanceledOnTouchOutside(true);
        } catch (Throwable ignored) {}
        com.yuegchat.app.yec.YecUiContract.noteAction("panel");
        try { d.show(); } catch (Throwable ignored) {}
        return d;
    }

    private static int actionOf(String k) {
        if ("ALBUM".equals(k)) return ALBUM;
        if ("CAMERA".equals(k)) return CAMERA;
        if ("VIDEO".equals(k)) return VIDEO;
        if ("FILE".equals(k)) return FILE;
        if ("VOICE_CALL".equals(k)) return VOICE_CALL;
        if ("VIDEO_CALL".equals(k)) return VIDEO_CALL;
        if ("LOCATION".equals(k)) return LOCATION;
        if ("SCREEN_SHARE".equals(k)) return SCREEN_SHARE;
        if ("SCREENSHOT".equals(k)) return SCREENSHOT;
        if ("REMIND".equals(k)) return REMIND;
        if ("DND".equals(k)) return DND;
        if ("FILE_HUB".equals(k)) return FILE_HUB;
        if ("RED_PACK".equals(k)) return RED_PACK;
        if ("TRANSFER".equals(k)) return TRANSFER;
        if ("FAVORITE".equals(k)) return FAVORITE;
        return CLOUD;
    }

    /**
     * 2.0.7：面板契约改为「按 ITEMS 实际长度」，不再硬编码 12 格。
     * 2.0.6 把 3×4 扩成 4×4 16 格后忘了改这里，导致自检页 3 张卡片 +
     * YEC 自检 3 项（1.0.51/1.0.52/1.0.53）连锁飘红——图一 107/110 的根因。
     */
    public static boolean selfTest() {
        return ITEMS.length == GRID_ROWS * GRID_COLS && ITEMS.length == 16
                && ITEMS[0].length == 4
                && actionOf("ALBUM") == ALBUM && actionOf("CLOUD") == CLOUD
                && actionOf("TRANSFER") == TRANSFER && actionOf("VIDEO_CALL") == VIDEO_CALL
                && actionOf("SCREEN_SHARE") == SCREEN_SHARE
                && actionOf("DND") == DND;
    }

    public static final int GRID_ROWS = 4, GRID_COLS = 4;

    public static String status() {
        return "聊天加号面板 · 4×4 网格 16 项 · 贴底可收起 · 分组配色（YEC UI 契约）"
                + " · 16 项全部映射可用能力 · 屏幕分享为 MediaProjection 真共享";
    }
}
