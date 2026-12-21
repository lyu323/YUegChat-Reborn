package com.yuegchat.app.ui;

import android.database.Cursor;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.core.RefreshBus;
import com.yuegchat.app.utils.MemberStore;
import com.yuegchat.app.utils.ProfileStore;
import com.yuegchat.app.utils.SessionManager;
import com.yuegchat.app.utils.WalletStore;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 会员中心（1.0.21）：等级 / 经验 / 签到 / 积分兑换套餐 / 权益矩阵 / 开通记录 / 装扮 / 云端。 */
public class MemberCenterActivity extends BaseActivity implements RefreshBus.Client {

    private LinearLayout box, rightsBox, ordersBox;
    private TextView tvVip, tvLevel, tvExp, tvExpire, tvPoints, tvSign;
    private View expBar;
    private MemberStore ms;
    private WalletStore ws;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); UiKit.applyTheme(this); } catch (Throwable ignored) {}
        ms = MemberStore.get(this);
        ws = WalletStore.get(this);
        UiKit.Screen s = UiKit.screen(this, "会员中心",
                "本机权益 · 等级成长 · 积分兑换，全部本地生效");
        box = s.box;
        RefreshBus.register(this);
        build();
    }

    @Override protected void onDestroy() { RefreshBus.unregister(this); super.onDestroy(); }

    private void build() {
        String account = SessionManager.getInstance(this).getAccountId();

        // VIP 大卡
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 18), UiKit.dp(this, 20), UiKit.dp(this, 18));
        GradientDrawable g = UiKit.gradient(UiKit.PURPLE, UiKit.CYAN, 18, this);
        head.setBackground(g);
        tvVip = UiKit.text(this, "", 20, UiKit.C_FFFFFF);
        tvVip.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        head.addView(tvVip);
        tvLevel = UiKit.text(this, "", 13, 0xFFE6F7FA);
        head.addView(tvLevel);
        LinearLayout barBg = new LinearLayout(this);
        barBg.setOrientation(LinearLayout.HORIZONTAL);
        barBg.setPadding(0, UiKit.dp(this, 12), 0, UiKit.dp(this, 6));
        barBg.setBackground(UiKit.round(0x33FFFFFF, 6, this));
        expBar = new View(this);
        expBar.setBackground(UiKit.round(UiKit.C_00E5FF, 6, this));
        barBg.addView(expBar, new LinearLayout.LayoutParams(0, UiKit.dp(this, 6)));
        head.addView(barBg);
        tvExp = UiKit.text(this, "", 11, 0xFFE6F7FA);
        head.addView(tvExp);
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        tvExpire = UiKit.text(this, "", 12, 0xFFE6F7FA);
        tvPoints = UiKit.text(this, "", 12, 0xFFE6F7FA);
        line.addView(tvExpire, new LinearLayout.LayoutParams(0, -2, 1f));
        line.addView(tvPoints);
        head.addView(line);
        box.addView(head);

        box.addView(UiKit.iconRow(this, "每日签到", "积分 + 经验，会员双倍，同一天只发一次", "签到",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    int n = ms.signIn();
                    UiKit.toast(MemberCenterActivity.this, n > 0 ? "签到成功 · 积分 +" + n + " · 经验 +" + (ms.isVip() ? 20 : 10)
                            : "今天已经签过啦");
                } }));
        tvSign = UiKit.text(this, "", 11, UiKit.TEXT_MUTED);
        box.addView(tvSign);

        // 套餐兑换
        box.addView(UiKit.section(this, "会员套餐（积分兑换）"));
        LinearLayout plans = UiKit.card(this);
        plans.setOrientation(LinearLayout.VERTICAL);
        for (final MemberStore.Plan p : MemberStore.PLANS) {
            TextView t = UiKit.text(this, p.name + "   ·   " + p.label, 14, UiKit.TEXT);
            t.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 12), UiKit.dp(this, 12), UiKit.dp(this, 12));
            t.setBackground(UiKit.round(UiKit.C_1C2333, 10, this));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = UiKit.dp(this, 8);
            t.setLayoutParams(lp);
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { confirmPlan(p); }
            });
            UiKit.press(t);
            plans.addView(t);
        }
        box.addView(plans);

        // 权益矩阵
        box.addView(UiKit.section(this, "权益矩阵"));
        rightsBox = new LinearLayout(this);
        rightsBox.setOrientation(LinearLayout.VERTICAL);
        box.addView(rightsBox);

        // 开通记录
        box.addView(UiKit.section(this, "开通记录"));
        ordersBox = new LinearLayout(this);
        ordersBox.setOrientation(LinearLayout.VERTICAL);
        box.addView(ordersBox);

        // 装扮（保留原有能力）
        box.addView(UiKit.section(this, "主题与装扮"));
        box.addView(UiKit.iconRow(this, "切换主题强调色", "6 套配色，全 App 统一换色", UiKit.accentName(this),
                new View.OnClickListener() { @Override public void onClick(View v) {
                    int cur = UiKit.prefs(MemberCenterActivity.this).getInt("accent", 0);
                    UiKit.prefs(MemberCenterActivity.this).edit().putInt("accent", (cur + 1) % UiKit.ACCENT_COUNT).commit();
                    UiKit.applyTheme(MemberCenterActivity.this);
                    UiKit.toast(MemberCenterActivity.this, "已切换为「" + UiKit.accentName(MemberCenterActivity.this) + "」");
                    softRefresh();
                } }));
        box.addView(UiKit.iconRow(this, "卡片圆角风格", "紧凑 / 标准 / 圆润 / 胶囊", UiKit.radiusName(this),
                new View.OnClickListener() { @Override public void onClick(View v) {
                    int cur = UiKit.prefs(MemberCenterActivity.this).getInt("radius", 1);
                    UiKit.prefs(MemberCenterActivity.this).edit().putInt("radius", (cur + 1) % UiKit.RADIUS_COUNT).commit();
                    UiKit.toast(MemberCenterActivity.this, "已切换为「" + UiKit.radiusName(MemberCenterActivity.this) + "」");
                    softRefresh();
                } }));
        box.addView(UiKit.iconRow(this, "界面字号", "小 / 标准 / 大 / 特大", UiKit.textScaleName(this),
                new View.OnClickListener() { @Override public void onClick(View v) {
                    int cur = UiKit.prefs(MemberCenterActivity.this).getInt("text_scale", 1);
                    UiKit.prefs(MemberCenterActivity.this).edit().putInt("text_scale", (cur + 1) % 4).commit();
                    softRefresh();
                } }));

        box.addView(UiKit.section(this, "数据与账号"));
        box.addView(UiKit.iconRow(this, "云端数据", "上传 / 恢复钱包与权益快照", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    com.yuegchat.app.core.Nav.go(MemberCenterActivity.this, "云端数据");
                } }));
        box.addView(UiKit.iconRow(this, "钱包", "余额 / 账单 / 收款码", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    com.yuegchat.app.core.Nav.go(MemberCenterActivity.this, "钱包");
                } }));
        box.addView(UiKit.iconRow(this, "备份与还原", "导出 / 导入本地数据", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    try { com.yuegchat.app.core.Router.start(MemberCenterActivity.this,
                            new android.content.Intent(MemberCenterActivity.this,
                                    com.yuegchat.app.activities.BackupRestoreActivity.class)); }
                    catch (Throwable t) { UiKit.toast(MemberCenterActivity.this, "打开失败"); }
                } }));

        LinearLayout note = UiKit.card(this);
        note.addView(UiKit.text(this,
                "· 本地版没有支付与账号后端：套餐用签到/活跃积分兑换，不会产生任何扣费\n"
              + "· 等级由经验自动晋升，会员到期后自动回到普通用户\n"
              + "· 装扮、钱包、会员状态都可经「云端数据」同步到你自己的后端", 11, UiKit.TEXT_SUB));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = UiKit.dp(this, 12);
        box.addView(note, lp);
        refresh();
    }

    private void confirmPlan(final MemberStore.Plan p) {
        com.yuegchat.app.ui.CyberDialog.show(this, com.yuegchat.app.core.Icons.VIP, "兑换 " + p.name,
                "有效期 " + p.days + " 天 · 消耗 " + p.cost + " 积分\n当前积分 " + ws.points()
                        + "\n兑换为本地记账，不产生真实扣费。",
                "确认兑换", new Runnable() {
                    @Override public void run() {
                        UiKit.toast(MemberCenterActivity.this, ms.openVip(p)
                                ? "已开通 " + p.name : "积分不足，去签到或领取钱包奖励");
                        refresh();
                    }
                }, "取消", null);
    }

    /** 1.0.35：主题/圆角/字号切换不再 recreate，改局部重扫 + 行值同步 */
    private void softRefresh() {
        try {
            View root = getWindow().getDecorView();
            UiKit.updateRowValue(root, "切换主题强调色", UiKit.accentName(this));
            UiKit.updateRowValue(root, "卡片圆角风格", UiKit.radiusName(this));
            UiKit.updateRowValue(root, "界面字号", UiKit.textScaleName(this));
            com.yuegchat.app.core.UiEngine.repaint(this);
            com.yuegchat.app.yec.YecStore.get().commit(
                    com.yuegchat.app.yec.YecStore.APPEARANCE);
        } catch (Throwable ignored) {}
    }

    private void refresh() {
        if (isFinishing()) return;
        String acc = SessionManager.getInstance(this).getAccountId();
        tvVip.setText("👑 " + ms.vipType() + "  ·  " + ProfileStore.displayName(this, acc));
        tvLevel.setText(ms.levelName() + "  ·  经验 " + ms.exp() + " / " + ms.nextExp());
        tvExp.setText("成长进度 " + Math.round(ms.progress() * 100) + "%");
        tvExpire.setText("会员到期：" + ms.expireText());
        tvPoints.setText("可用积分 " + ws.points());
        tvSign.setText(ms.signedToday() ? "· 今日已签到，明天再来" : "· 今日未签到，点击上方领取");
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) expBar.getLayoutParams();
        lp.weight = Math.max(0.02f, ms.progress());
        expBar.setLayoutParams(lp);

        rightsBox.removeAllViews();
        List<String[]> rights = ms.rights();
        for (String[] r : rights) {
            LinearLayout item = UiKit.card(this);
            item.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 8), UiKit.dp(this, 12), UiKit.dp(this, 8));
            LinearLayout l = new LinearLayout(this);
            l.setOrientation(LinearLayout.HORIZONTAL);
            TextView t = UiKit.text(this, r[0], 13, UiKit.TEXT);
            l.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
            l.addView(UiKit.text(this, r[1], 11,
                    "已开放".equals(r[1]) || "生效".equals(r[1]) ? UiKit.SUCCESS : UiKit.C_00E5FF));
            item.addView(l);
            item.addView(UiKit.text(this, r[2], 11, UiKit.TEXT_MUTED));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
            ilp.bottomMargin = UiKit.dp(this, 6);
            rightsBox.addView(item, ilp);
        }

        ordersBox.removeAllViews();
        Cursor c = ms.orders();
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());
        int n = 0;
        if (c != null) {
            try {
                while (c.moveToNext()) {
                    LinearLayout item = UiKit.card(this);
                    item.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 8), UiKit.dp(this, 12), UiKit.dp(this, 8));
                    item.addView(UiKit.text(this, c.getString(c.getColumnIndex("plan"))
                            + "  ·  " + c.getInt(c.getColumnIndex("days")) + " 天", 13, UiKit.TEXT));
                    item.addView(UiKit.text(this, f.format(new Date(c.getLong(c.getColumnIndex("ts"))))
                            + "  ·  消耗 " + c.getInt(c.getColumnIndex("cost_points")) + " 积分", 11, UiKit.TEXT_MUTED));
                    LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
                    ilp.bottomMargin = UiKit.dp(this, 6);
                    ordersBox.addView(item, ilp);
                    n++;
                }
            } catch (Throwable ignored) {}
            finally { try { c.close(); } catch (Throwable ignored) {} }
        }
        if (n == 0) ordersBox.addView(UiKit.text(this, "· 暂无开通记录，用积分兑换套餐后显示", 11, UiKit.TEXT_MUTED));
    }

    @Override public void onRefresh(int type) { if (type == RefreshBus.ALL) refresh(); }
}
