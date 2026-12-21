package com.yuegchat.app.design;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.yuegchat.app.ui.SelfCheckActivity;
import com.yuegchat.app.yec.YecAutoDetect;

/**
 * 2.0.10 · 全新完整 UI 展示页（UiV2 的可视化验收页）。
 *
 * 用户要「一个新的完整的 UI」——这一页用 UiV2 全套语义组件搭出完整界面：
 * 顶栏、状态胶囊、会话列表行、聊天气泡、输入栏、分节卡片、空态、底部导航，
 * 并提供主题切换（深色 / 浅色 / 跟随系统）、自动检测复检、进入架构自检。
 * 页面不含任何 0xFF... 裸色值与散落 dp 数，全部经 DesignTokens 取语义令牌。
 */
public final class DesignShowcaseActivity extends Activity {

    private UiV2.Shell shell;
    private int themeIndex = 0;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        shell = UiV2.shell(this, "全新 UI",
                "DesignTokens + DesignSystem + UiV2 · YEC/YU盾 语义色同源",
                new String[]{"界面", "组件", "主题", "系统"},
                new UiV2.NavListener() {
            @Override public void onTab(int i) { UiV2.dialog(DesignShowcaseActivity.this,
                    "导航", "已切换到「" + new String[]{"界面", "组件", "主题", "系统"}[i]
                            + "」· " + UiV2.status()); }
        });
        shell.status.setText(UiV2.status());
        build();
    }

    private void build() {
        LinearLayout box = shell.content;
        box.removeAllViews();
        int gap = com.yuegchat.app.ui.UiKit.dp(this, DesignTokens.SPACE_3);

        // 状态胶囊行
        LinearLayout pills = new LinearLayout(this);
        pills.setOrientation(LinearLayout.HORIZONTAL);
        pills.addView(UiV2.statusPill(this, "加密正常", DesignTokens.SUCCESS));
        pills.addView(UiV2.statusPill(this, "局域网已就绪", DesignTokens.ACCENT));
        pills.addView(UiV2.statusPill(this, "root 黄色预警", DesignTokens.WARNING));
        for (int i = 0; i < pills.getChildCount(); i++) {
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-2, -2);
            pp.setMargins(0, 0, gap, 0);
            pills.getChildAt(i).setLayoutParams(pp);
        }
        box.addView(pills, new LinearLayout.LayoutParams(-1, -2));

        // 会话列表卡片
        LinearLayout conv = UiV2.sectionCard(this, "消息");
        conv.addView(UiV2.conversationRow(this, "林囚宇", "在吗", "刚刚", 2, null));
        conv.addView(UiV2.conversationRow(this, "本地群聊", "创建群或按群号加入", "昨天", 0, null));
        conv.addView(UiV2.conversationRow(this, "测试n8", "[位置] 贵港市", "12月21日", 0, null));
        box.addView(conv, margin(-1, -2, gap));

        // 聊天气泡卡片
        LinearLayout chat = UiV2.sectionCard(this, "会话");
        chat.addView(UiV2.chatBubble(this, "屏幕共享现在能看完整画面了吗？", false),
                margin(-2, -2, gap / 2));
        chat.addView(UiV2.chatBubble(this, "能，切应用也会实时更新，还能同时说话。", true),
                margin(-2, -2, gap / 2));
        chat.addView(UiV2.inputBar(this, "发消息…", new View.OnClickListener() {
            @Override public void onClick(View v) {
                UiV2.dialog(DesignShowcaseActivity.this, "输入栏", "EditText 跳过图标标准化/字号缩放");
            }
        }), margin(-1, -2, gap));
        box.addView(chat, margin(-1, -2, gap));

        // 主题切换
        LinearLayout themeCard = UiV2.sectionCard(this, "主题 · 当前 " + UiV2.themeName());
        themeCard.addView(DesignSystem.primaryButton(this, "切换主题（深色 / 浅色 / 跟随系统）",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                themeIndex = (themeIndex + 1) % 3;
                UiV2.setTheme(DesignShowcaseActivity.this, themeIndex);
                UiV2.applyGlobal(DesignShowcaseActivity.this);
                shell.root.setBackgroundColor(DesignTokens.BG_BASE);
                shell.status.setText(UiV2.status());
                build();
            }
        }));
        box.addView(themeCard, margin(-1, -2, gap));

        // 两系统联动
        LinearLayout sysCard = UiV2.sectionCard(this, "两个系统");
        sysCard.addView(DesignSystem.primaryButton(this, "复检局域网 / 蓝牙自动检测",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                String s = YecAutoDetect.get().detect(DesignShowcaseActivity.this);
                UiV2.dialog(DesignShowcaseActivity.this, "自动检测", s);
                shell.status.setText(UiV2.status());
            }
        }));
        sysCard.addView(DesignSystem.primaryButton(this, "打开全新 UI V4 模板页",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new android.content.Intent(
                        DesignShowcaseActivity.this, UiTemplateActivity.class)); }
                catch (Throwable ignored) {}
            }
        }), margin(-1, -2, gap / 2));
        sysCard.addView(DesignSystem.primaryButton(this, "打开功能中枢（全新 UI V3）",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new android.content.Intent(
                        DesignShowcaseActivity.this, SocialHubActivity.class)); }
                catch (Throwable ignored) {}
            }
        }), margin(-1, -2, gap / 2));
        sysCard.addView(DesignSystem.primaryButton(this, "画质 / 悬浮窗设置",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new android.content.Intent(
                        DesignShowcaseActivity.this, SocialHubActivity.class)); }
                catch (Throwable ignored) {}
            }
        }), margin(-1, -2, gap / 2));
        sysCard.addView(DesignSystem.primaryButton(this, "进入架构自检",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new android.content.Intent(
                        DesignShowcaseActivity.this, SelfCheckActivity.class)); }
                catch (Throwable ignored) {}
            }
        }), margin(-1, -2, gap / 2));
        box.addView(sysCard, margin(-1, -2, gap));

        box.addView(UiV2.emptyState(this, "YUegChat · 全新 UI V3 · " + UiV3.status()),
                new LinearLayout.LayoutParams(-1, -2));
    }

    private LinearLayout.LayoutParams margin(int w, int h, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = top;
        return p;
    }
}
