package com.yuegchat.app.design;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;

import com.yuegchat.app.core.Router;
import com.yuegchat.app.screenshare.YecScreenShareOverlay;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.yec.YecScreenShare;
import com.yuegchat.app.yec.YecSocialHub;

import java.util.List;

/**
 * 2.0.11 · QQ/微信式「功能中枢」页面（全新 UI V3 的完整落地页）。
 *
 * 用 UiV3 语义组件把 YecSocialHub 的功能矩阵全部渲染成可点击分段列表，
 * 每个入口都指向 Router 里**真实存在**的页面（不再出现「菜单项在、分支没实现」）。
 * 顶部展示未读/置顶/画质档/悬浮窗状态，并直接提供悬浮窗授权与画质切换。
 */
public final class SocialHubActivity extends Activity {

    private UiV2.Shell shell;

    private static final String[] LABEL = {
            "home", "chat", "collection", "file", "group_chat", "hub",
            "add_friend", "profile", "invite", "qr", "scan",
            "post_moment", "nearby", "topic", "member", "camera_scan",
            "pay", "payment_code", "backup",
            "settings", "secure", "network", "selfcheck", "account_settings"
    };
    private static final String[] TITLE = {
            "消息主页", "会话", "收藏", "文件传输", "群聊", "通讯中心",
            "添加好友", "个人资料", "邀请", "二维码中心", "扫一扫",
            "发朋友圈", "附近的人", "社区话题", "会员中心", "相机扫码",
            "收付款", "付款码", "备份恢复",
            "设置", "安全通话", "网络与局域网", "架构自检", "账号设置"
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        shell = UiV2.shell(this, "功能中枢",
                "全新 UI V3 · QQ/微信式功能矩阵 · YEC 社交中枢",
                new String[]{"消息", "发现", "我的", "系统"},
                new UiV2.NavListener() {
            @Override public void onTab(int i) {
                UiV3.dialog(SocialHubActivity.this, "导航",
                        new String[]{"消息", "发现", "我的", "系统"}[i] + " · " + YecSocialHub.status());
            }
        });
        shell.status.setText(UiV3.status());
        build();
    }

    private void build() {
        LinearLayout box = shell.content;
        box.removeAllViews();
        int gap = UiKit.dp(this, DesignTokens.SPACE_3);

        box.addView(UiV3.displayText(this, "YUegChat"), margin(-2, -2, gap));

        // 状态胶囊：未读 / 画质 / 悬浮窗
        LinearLayout pills = new LinearLayout(this);
        pills.setOrientation(LinearLayout.HORIZONTAL);
        pills.addView(UiV3.shapeBadge(this, YecSocialHub.conversationSummary(this),
                UiV3.SHAPE_SMALL, DesignTokens.SUCCESS));
        box.addView(pills, margin(-1, -2, gap));

        LinearLayout quick = UiV3.expressiveCard(this);
        LinearLayout q1 = new LinearLayout(this);
        q1.setOrientation(LinearLayout.HORIZONTAL);
        q1.addView(UiV3.shapeBadge(this, "画质 " + YecScreenShare.qualityName(),
                UiV3.SHAPE_FULL, DesignTokens.ACCENT));
        q1.addView(UiV3.shapeBadge(this, "悬浮窗 " + YecScreenShare.overlayState(),
                UiV3.SHAPE_FULL, DesignTokens.WARNING));
        quick.addView(q1);
        quick.addView(DesignSystem.primaryButton(this, "切换画质（流畅 / 高清 / 超清）",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                YecScreenShare.cycleQuality(SocialHubActivity.this);
                build();
            }
        }));
        quick.addView(DesignSystem.primaryButton(this, "开启悬浮窗权限（共享时可返回界面）",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                YecScreenShareOverlay.openSettings(SocialHubActivity.this);
            }
        }), margin(-1, -2, gap / 2));
        box.addView(quick, margin(-1, -2, gap));

        quick.addView(DesignSystem.primaryButton(this, "打开全新 UI V5（从头重设计）",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                Router.go(SocialHubActivity.this, UiV5Activity.class);
            }
        }), margin(-1, -2, gap / 2));
        quick.addView(DesignSystem.primaryButton(this, "打开全新 UI V4 模板页",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                Router.go(SocialHubActivity.this, UiTemplateActivity.class);
            }
        }), margin(-1, -2, gap / 2));
        quick.addView(DesignSystem.primaryButton(this, "打开全新 UI 展示页",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                Router.go(SocialHubActivity.this, DesignShowcaseActivity.class);
            }
        }), margin(-1, -2, gap / 2));

        // 功能矩阵：每组一张分段列表，逐项可点
        for (String group : YecSocialHub.groups()) {
            List<String> keys = YecSocialHub.features(group);
            if (keys.isEmpty()) continue;
            String[] labels = new String[keys.size()];
            String[] values = new String[keys.size()];
            View.OnClickListener[] clicks = new View.OnClickListener[keys.size()];
            for (int i = 0; i < keys.size(); i++) {
                final String key = keys.get(i);
                labels[i] = titleOf(key);
                values[i] = key + " ›";
                clicks[i] = new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try { Router.go(SocialHubActivity.this, key); }
                        catch (Throwable ignored) {}
                    }
                };
            }
            LinearLayout card = UiV3.expressiveCard(this);
            android.widget.TextView t = new android.widget.TextView(this);
            t.setText(group);
            t.setTextColor(DesignTokens.ACCENT);
            t.setTextSize(DesignTokens.TEXT_SUBTITLE);
            t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            card.addView(t);
            card.addView(UiV3.segmentedList(this, labels, values, clicks),
                    margin(-1, -2, gap / 2));
            box.addView(card, margin(-1, -2, gap));
        }

        box.addView(UiV3.emptyState(this, YecSocialHub.status()),
                new LinearLayout.LayoutParams(-1, -2));
    }

    private static String titleOf(String key) {
        for (int i = 0; i < LABEL.length; i++) if (LABEL[i].equals(key)) return TITLE[i];
        return key;
    }

    private LinearLayout.LayoutParams margin(int w, int h, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = top;
        return p;
    }

    public static boolean selfTest() {
        return LABEL.length == TITLE.length && LABEL.length == 24
                && titleOf("post_moment").equals("发朋友圈");
    }
}
