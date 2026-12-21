package com.yuegchat.app.ui;

import android.database.Cursor;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.core.RefreshBus;
import com.yuegchat.app.utils.WalletStore;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 钱包中心（1.0.21）：余额 / 积分 / 充值 / 转账 / 收款码 / 扫码收款 / 账单明细。 */
public class WalletActivity extends BaseActivity implements RefreshBus.Client {

    private LinearLayout box, billBox;
    private TextView tvBalance, tvPoints, tvIn, tvOut, tvCount;
    private WalletStore ws;
    private String filterKind = "全部";
    private TextView tvFilter;
    private String lastFingerprint = "";
    private final java.util.List<View[]> billRows = new java.util.ArrayList<View[]>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); UiKit.applyTheme(this); } catch (Throwable ignored) {}
        ws = WalletStore.get(this);
        // 1.0.35：进入钱包即对账一次，把旧版遗留「有账单、余额 0」自动补齐
        try { ws.reconcileIfNeeded(); } catch (Throwable ignored) {}
        UiKit.Screen s = UiKit.screen(this, "钱包",
                "本机记账 · 充值/转账为离线信息交换，不产生真实资金往来");
        box = s.box;
        RefreshBus.register(this);
        // 1.0.34：钱包页接入 YEC 架构流水线，只收 wallet 版本号事件
        com.yuegchat.app.yec.YecStore.get().subscribe(this,
                com.yuegchat.app.yec.YecStore.WALLET,
                new com.yuegchat.app.yec.YecBus.Subscriber() {
                    @Override public boolean onYecEvent(String topic, long version) {
                        requestRefresh(); return true;
                    }
                });
        com.yuegchat.app.utils.AppLock.guard(this);
        build();
        // 1.0.46：扫一扫识别付款码/收款码后带参直达，不再跳去加好友
        try {
            String to = getIntent().getStringExtra("transfer_to");
            String code = getIntent().getStringExtra("scan_code");
            String payCode = getIntent().getStringExtra("pay_code");
            String reqFrom = getIntent().getStringExtra("request_from");
            if (payCode != null && !payCode.isEmpty()) applyScanCode(payCode);
            else if (reqFrom != null && !reqFrom.isEmpty()) askReceiveFrom(reqFrom);
            else if (to != null && !to.isEmpty()) askTransferTo(to);
            else if (code != null && !code.isEmpty()) applyScanCode(code);
        } catch (Throwable ignored) {}
        // 1.0.50：进钱包立刻走统一门面补投（转账 + 聊天/好友在途信封）
        try { com.yuegchat.app.yec.MessageReliability.retry(this); }
        catch (Throwable ignored) {}
    }

    @Override protected void onDestroy() {
        RefreshBus.unregister(this);
        com.yuegchat.app.yec.YecStore.get().unsubscribe(this);
        com.yuegchat.app.yec.YecDispatcher.get().cancel("wallet.refresh");
        super.onDestroy();
    }

    /** 所有刷新请求经帧预算调度器合并：同一帧多次事件只刷一次 */
    private void requestRefresh() {
        com.yuegchat.app.yec.YecDispatcher.get().schedule("wallet.refresh",
                com.yuegchat.app.yec.YecDispatcher.NORMAL,
                new Runnable() { @Override public void run() { refresh(); } });
    }

    private void build() {
        // 余额大卡
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 20), UiKit.dp(this, 20), UiKit.dp(this, 18));
        GradientDrawable g = UiKit.gradient(UiKit.CYAN, UiKit.PURPLE, 18, this);
        head.setBackground(g);
        head.addView(UiKit.text(this, "账户余额（元）", 12, 0xFFE6F7FA));
        tvBalance = UiKit.text(this, "", 34, UiKit.C_FFFFFF);
        tvBalance.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        tvBalance.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 8));
        head.addView(tvBalance);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        tvPoints = UiKit.text(this, "", 12, 0xFFE6F7FA);
        tvIn = UiKit.text(this, "", 12, 0xFFE6F7FA);
        tvOut = UiKit.text(this, "", 12, 0xFFE6F7FA);
        row.addView(tvPoints, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(tvIn, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(tvOut, new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(row);
        box.addView(head);

        // 快捷操作 4 宫格
        // 1.0.50：钱包高价值动作统一挂 YU盾 风险结论（root 高危红字提示，不阻断业务）
        try {
            com.yuegchat.app.yushield.YuShield ys =
                    com.yuegchat.app.yushield.YuShield.get();
            if (ys.abnormal()) {
                TextView risk = UiKit.text(this,
                        ys.rooted() ? "高危环境 root：本机检出 root 方案，转账/收付款建议在可信设备上进行"
                                   : "YU盾：设备环境异常，转账/收付款建议在可信设备上进行",
                        11, ys.rooted() ? 0xFFFF3C4D : 0xFFFFB74D);
                box.addView(risk);
            }
        } catch (Throwable ignored) {}
        box.addView(UiKit.section(this, "快捷操作"));
        LinearLayout quick = new LinearLayout(this);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        quick.addView(quickBtn("充值", new Runnable() { @Override public void run() { askRecharge(); } }));
        quick.addView(quickBtn("转账", new Runnable() { @Override public void run() { askTransfer(); } }));
        quick.addView(quickBtn("收款码", new Runnable() { @Override public void run() {
            UiKit.go(WalletActivity.this, PayCodeActivity.class);
        } }));
        // 1.0.45：付款码入口（此前只有收款码，用户反馈「没有付款码」）
        quick.addView(quickBtn("付款码", new Runnable() { @Override public void run() {
            UiKit.go(WalletActivity.this, PaymentCodeActivity.class);
        } }));
        quick.addView(quickBtn("扫码付款", new Runnable() { @Override public void run() { askScanReceive(); } }));
        box.addView(quick);
        // 1.0.49：在途转账 / 待确认收款请求（离线补领可观测、可重试、可撤回）
        final com.yuegchat.app.utils.TransferLedger led =
                com.yuegchat.app.utils.TransferLedger.get(this);
        box.addView(UiKit.iconRow(this, "在途转账与收款请求",
                led.status() + " · 上线自动补投，24h 未确认自动冲正", "管理",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    showPending(led);
                }}));

        box.addView(UiKit.iconRow(this, "会员中心", "等级 / 积分兑换套餐 / 权益", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    com.yuegchat.app.core.Nav.go(WalletActivity.this, "会员中心");
                } }));
        box.addView(UiKit.iconRow(this, "云端数据", "把钱包与权益快照同步到云端", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    com.yuegchat.app.core.Nav.go(WalletActivity.this, "云端数据");
                } }));
        box.addView(UiKit.iconRow(this, "奖励入账", "本地奖励 1.00 元 + 10 积分（演示流水）", "领取",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    com.yuegchat.app.utils.WalletSecurity.authorize(WalletActivity.this, 0,
                            "领取奖励", new Runnable() { @Override public void run() {
                        UiKit.toast(WalletActivity.this,
                                ws.gift(100, 10, "每日奖励") ? "奖励已入账：¥1.00 + 10 积分" : "领取失败");
                    }});
                } }));

        box.addView(UiKit.section(this, "钱包安全"));
        box.addView(UiKit.iconRow(this, "支付口令与限额", "PBKDF2 口令 · 单笔 / 日累计限额 · 错误冷却",
                com.yuegchat.app.utils.WalletSecurity.pinEnabled(this) ? "已启用" : "未启用",
                new View.OnClickListener() { @Override public void onClick(View v) { securityDialog(); } }));
        box.addView(UiKit.iconRow(this, "导出账单", "最近 200 笔 JSON 复制到剪贴板", "导出",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.copy(WalletActivity.this, "钱包账单", ws.exportBillsJson());
                } }));
        box.addView(UiKit.iconRow(this, "红冲最近一笔", "生成反向流水冲正，原账单保留可追溯", "红冲",
                new View.OnClickListener() { @Override public void onClick(View v) { reverseLast(); } }));
        box.addView(UiKit.iconRow(this, "账务自检与修复", "按账单重算余额 / 累计收支 / 积分，修复历史不一致", "修复",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    String r = ws.repairNow();
                    UiKit.toast(WalletActivity.this, r);
                    lastFingerprint = "";
                    requestRefresh();
                } }));

        box.addView(UiKit.section(this, "账单明细"));
        tvCount = UiKit.text(this, "", 11, UiKit.TEXT_MUTED);
        box.addView(tvCount);
        tvFilter = UiKit.text(this, "", 11, UiKit.C_00E5FF);
        box.addView(tvFilter);
        LinearLayout filters = new LinearLayout(this);
        filters.setOrientation(LinearLayout.HORIZONTAL);
        String[] ks = {"全部", "充值", "转账", "消费", "收款"};
        for (final String k : ks) {
            TextView t = UiKit.text(this, k, 11, UiKit.C_00E5FF);
            t.setGravity(Gravity.CENTER);
            t.setBackground(UiKit.round(UiKit.C_1C2333, 8, this));
            t.setPadding(UiKit.dp(this, 4), UiKit.dp(this, 8), UiKit.dp(this, 4), UiKit.dp(this, 8));
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, -2, 1f);
            flp.setMargins(UiKit.dp(this, 2), UiKit.dp(this, 8), UiKit.dp(this, 2), UiKit.dp(this, 4));
            t.setLayoutParams(flp);
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { filterKind = k; refresh(); }
            });
            UiKit.press(t);
            filters.addView(t);
        }
        box.addView(filters);
        billBox = new LinearLayout(this);
        billBox.setOrientation(LinearLayout.VERTICAL);
        box.addView(billBox);

        LinearLayout note = UiKit.card(this);
        note.addView(UiKit.text(this,
                "· 金额以「分」为单位存储，流水事务保证余额不为负，同一单号只记一次\n"
              + "· 充值 / 转账 / 收款码都是离线信息交换，本地版没有支付与结算后端\n"
              + "· 账单可经「云端数据」备份，后端原样存快照，不解析也不结算", 11, UiKit.TEXT_SUB));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = UiKit.dp(this, 12);
        box.addView(note, lp);
        lastFingerprint = "";
        refresh();
    }

    private View quickBtn(final String label, final Runnable act) {
        TextView t = UiKit.text(this, label, 13, UiKit.C_00E5FF);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setBackground(UiKit.round(UiKit.C_1C2333, 12, this));
        t.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 14), UiKit.dp(this, 6), UiKit.dp(this, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMargins(UiKit.dp(this, 4), UiKit.dp(this, 4), UiKit.dp(this, 4), UiKit.dp(this, 4));
        t.setLayoutParams(lp);
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { try { act.run(); } catch (Throwable ignored) {} }
        });
        UiKit.press(t);
        return t;
    }

    private void refresh() {
        if (isFinishing()) return;
        long bal = ws.balance();
        String fp = bal + "|" + ws.points() + "|" + ws.totalIn() + "|" + ws.totalOut()
                + "|" + ws.billCount() + "|" + filterKind
                + "|" + com.yuegchat.app.utils.WalletSecurity.singleLimit(this)
                + "|" + com.yuegchat.app.utils.WalletSecurity.pinEnabled(this);
        if (fp.equals(lastFingerprint)) return;   // 数据指纹未变：零重绘
        lastFingerprint = fp;
        tvBalance.setText("¥ " + WalletStore.yuan(bal));
        tvPoints.setText("积分 " + ws.points());
        tvIn.setText("累计收入\n¥" + WalletStore.yuan(ws.totalIn()));
        tvOut.setText("累计支出\n¥" + WalletStore.yuan(ws.totalOut()));
        tvCount.setText("共 " + ws.billCount() + " 笔 · 当前筛选「" + filterKind + "」");
        if (tvFilter != null) tvFilter.setText(ws.statsText()
                + " · 单笔限额 ¥" + WalletStore.yuan(com.yuegchat.app.utils.WalletSecurity.singleLimit(this)));
        // 1.0.34：账单列表差异更新。旧版每次刷新 removeAllViews 再新建几十个 View，
        // 与旧版玻璃叠层/总线广播叠在一起就是「点一下闪一下」。现在条数不变只改文本。
        Cursor c = ws.bills(filterKind, 0, 0, 20);
        java.util.List<String[]> rows = new java.util.ArrayList<String[]>();
        SimpleDateFormat f = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());
        if (c != null) {
            try {
                while (c.moveToNext()) {
                    String kind = c.getString(c.getColumnIndex("kind"));
                    long amt = c.getLong(c.getColumnIndex("amount"));
                    long ts = c.getLong(c.getColumnIndex("ts"));
                    String peer = c.getString(c.getColumnIndex("peer"));
                    String note = c.getString(c.getColumnIndex("note"));
                    String sub = f.format(new Date(ts)) + " · " + (note == null ? "" : note)
                            + (peer == null || peer.isEmpty() ? "" : " · " + peer);
                    rows.add(new String[]{kind,
                            (amt >= 0 ? "+" : "-") + "¥" + WalletStore.yuan(Math.abs(amt)),
                            amt >= 0 ? "G" : "R", sub});
                }
            } catch (Throwable ignored) {}
            finally { try { c.close(); } catch (Throwable ignored) {} }
        }
        if (rows.isEmpty()) {
            billBox.removeAllViews(); billRows.clear();
            billBox.addView(UiKit.empty(this, "", "暂无账单", "充值、转账或领取奖励后会出现在这里"));
            return;
        }
        if (billRows.size() == rows.size()) {
            for (int i = 0; i < rows.size(); i++) {
                View[] vs = billRows.get(i); String[] r = rows.get(i);
                ((TextView) vs[0]).setText(r[0]);
                ((TextView) vs[1]).setText(r[1]);
                ((TextView) vs[1]).setTextColor("G".equals(r[2]) ? UiKit.SUCCESS : UiKit.DANGER);
                ((TextView) vs[2]).setText(r[3]);
            }
            return;
        }
        billBox.removeAllViews(); billRows.clear();
        for (String[] r : rows) {
            LinearLayout item = UiKit.card(this);
            item.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 10), UiKit.dp(this, 14), UiKit.dp(this, 10));
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            TextView k = UiKit.text(this, r[0], 14, UiKit.TEXT);
            k.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            line.addView(k, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView v = UiKit.text(this, r[1], 15, "G".equals(r[2]) ? UiKit.SUCCESS : UiKit.DANGER);
            v.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            line.addView(v);
            item.addView(line);
            TextView sub = UiKit.text(this, r[3], 11, UiKit.TEXT_MUTED);
            item.addView(sub);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = UiKit.dp(this, 8);
            billBox.addView(item, lp);
            billRows.add(new View[]{k, v, sub});
        }
    }

    // ---------------- 弹窗表单 ----------------
    private EditText amountEdit(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        return e;
    }
    private EditText textEdit(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        return e;
    }
    private LinearLayout form(EditText... es) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 12), UiKit.dp(this, 20), 0);
        for (EditText e : es) l.addView(e);
        return l;
    }

    private void reverseLast() {
        Cursor c = null;
        long id = -1;
        try {
            c = ws.bills(1);
            if (c != null && c.moveToFirst()) id = c.getLong(c.getColumnIndex("bill_id"));
        } catch (Throwable ignored) {}
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
        if (id < 0) { UiKit.toast(this, "暂无可红冲账单"); return; }
        final long billId = id;
        com.yuegchat.app.utils.WalletSecurity.authorize(this, 0, "红冲确认", new Runnable() {
            @Override public void run() {
                UiKit.toast(WalletActivity.this, ws.reverse(billId) ? "已红冲并生成反向流水" : "该账单不可重复红冲");
            }
        });
    }

    /** 支付口令 + 限额设置 */
    private void securityDialog() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 12), UiKit.dp(this, 20), 0);
        final EditText pin = new EditText(this);
        pin.setHint("设置 6 位支付口令（留空不改）");
        pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pin.setTextColor(UiKit.TEXT); pin.setHintTextColor(UiKit.TEXT_MUTED);
        l.addView(pin);
        final EditText single = new EditText(this);
        single.setHint("单笔限额（元），默认 5000");
        single.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        single.setText(String.valueOf(WalletStore.yuan(com.yuegchat.app.utils.WalletSecurity.singleLimit(this))));
        single.setTextColor(UiKit.TEXT); single.setHintTextColor(UiKit.TEXT_MUTED);
        l.addView(single);
        final EditText daily = new EditText(this);
        daily.setHint("日累计限额（元），默认 20000");
        daily.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        daily.setText(String.valueOf(WalletStore.yuan(com.yuegchat.app.utils.WalletSecurity.dailyLimit(this))));
        daily.setTextColor(UiKit.TEXT); daily.setHintTextColor(UiKit.TEXT_MUTED);
        l.addView(daily);
        new CyberBuilder(this).setTitle("钱包安全")
                .setMessage("口令由 PBKDF2-HMAC-SHA256 保护，只存哈希；5 次错误锁定 60 秒。")
                .setView(l)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String p = pin.getText().toString().trim();
                        if (!p.isEmpty() && !com.yuegchat.app.utils.WalletSecurity.setupPin(WalletActivity.this, p)) {
                            UiKit.toast(WalletActivity.this, "口令必须是 6 位数字"); return;
                        }
                        long s = WalletStore.parseYuan(single.getText().toString());
                        long dd = WalletStore.parseYuan(daily.getText().toString());
                        if (s > 0 && dd > 0) com.yuegchat.app.utils.WalletSecurity.setLimits(WalletActivity.this, s, dd);
                        UiKit.toast(WalletActivity.this, "钱包安全设置已保存");
                        // 1.0.34：不 recreate（整页重建必然闪一下，且曾触发退出路径）
                        lastFingerprint = "";
                        requestRefresh();
                    }
                })
                .setNegativeButton("取消", null).show();
    }

    private void askRecharge() {
        final EditText a = amountEdit("充值金额（元）");
        final EditText ch = textEdit("渠道备注（如：兑换码 / 本地记账）");
        ch.setText("本地充值");
        new CyberBuilder(this).setTitle("充值（本地记账）").setMessage("不会产生真实扣费，仅记一笔本机流水。")
                .setView(form(a, ch))
                .setPositiveButton("确认充值", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        final long fen = WalletStore.parseYuan(a.getText().toString());
                        if (fen < 0) { UiKit.toast(WalletActivity.this, "金额无效"); return; }
                        final String c = ch.getText().toString().trim();
                        com.yuegchat.app.utils.WalletSecurity.authorize(WalletActivity.this, fen,
                                "充值确认", new Runnable() { @Override public void run() {
                            UiKit.toast(WalletActivity.this, ws.recharge(fen, c.isEmpty() ? "本地充值" : c)
                                    ? "已入账 ¥" + WalletStore.yuan(fen) : "充值失败");
                        }});
                    }
                }).setNegativeButton("取消", null).show();
    }

    /** 1.0.45：好友选择器（真机反馈「转账界面不能选择好友，只能输入账号」） */
    private void pickFriend(final EditText target) {
        final java.util.List<String[]> friends = new java.util.ArrayList<String[]>();
        Cursor c = null;
        try {
            c = com.yuegchat.app.data.DataHub.get(this).friends();
            if (c != null) {
                while (c.moveToNext()) {
                    String id = "", nm = "";
                    try { id = c.getString(c.getColumnIndex("friend_id")); } catch (Throwable ignored) {}
                    try { nm = c.getString(c.getColumnIndex("friend_name")); } catch (Throwable ignored) {}
                    if (id != null && !id.isEmpty() && !id.equals(ws.account()))
                        friends.add(new String[]{id, nm == null || nm.isEmpty() ? id : nm});
                }
            }
        } catch (Throwable ignored) {}
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
        if (friends.isEmpty()) { UiKit.toast(this, "暂无可选好友，可手动输入账号"); return; }
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(UiKit.dp(this, 18), UiKit.dp(this, 8), UiKit.dp(this, 18), 0);
        final com.yuegchat.app.ui.CyberBuilder.CyberAlert[] holder =
                new com.yuegchat.app.ui.CyberBuilder.CyberAlert[1];
        for (final String[] f : friends) {
            TextView row = UiKit.text(this, f[1] + "  (" + f[0] + ")", 13, UiKit.TEXT);
            row.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 12), UiKit.dp(this, 6), UiKit.dp(this, 12));
            row.setBackground(UiKit.round(UiKit.C_1C2333, 10, this));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = UiKit.dp(this, 6);
            row.setLayoutParams(lp);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    target.setText(f[0]);
                    target.setSelection(f[0].length());
                    try { if (holder[0] != null) holder[0].dismiss(); } catch (Throwable ignored) {}
                }
            });
            UiKit.press(row);
            l.addView(row);
        }
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(l);
        com.yuegchat.app.ui.CyberBuilder b = new com.yuegchat.app.ui.CyberBuilder(this)
                .setTitle("选择转账好友（" + friends.size() + "）")
                .setView(sv)
                .setNegativeButton("取消", null);
        holder[0] = b.show();
    }

    private void askTransfer() { askTransferTo(""); }

    /** preset 非空时预填对方账号（好友选择 / 付款码扫码复用） */
    private void askTransferTo(String preset) {
        final EditText p = textEdit("对方账号（yg…）");
        if (preset != null && !preset.isEmpty()) p.setText(preset);
        final EditText a = amountEdit("转账金额（元）");
        final EditText n = textEdit("备注（可选）");
        LinearLayout f = form(p, a, n);
        TextView pick = UiKit.text(this, "▸ 从好友列表选择", 13, UiKit.C_00E5FF);
        pick.setPadding(0, UiKit.dp(this, 10), 0, UiKit.dp(this, 10));
        pick.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickFriend(p); }
        });
        UiKit.press(pick);
        f.addView(pick, 1);   // 紧跟账号输入框
        new CyberBuilder(this).setTitle("转账（本地记账）")
                .setMessage("选好友或输入账号；扣款后通过到账通知投递给对方，本机不产生真实资金往来。")
                .setView(f)
                .setPositiveButton("确认转账", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        final long fen = WalletStore.parseYuan(a.getText().toString());
                        String peer = p.getText().toString().trim();
                        if (fen <= 0 || peer.isEmpty()) { UiKit.toast(WalletActivity.this, "请填写金额与对方账号"); return; }
                        if (peer.equals(ws.account())) { UiKit.toast(WalletActivity.this, "不能转给自己"); return; }
                        final String note = n.getText().toString().trim();
                        final String to = peer;
                        com.yuegchat.app.utils.WalletSecurity.authorizeOutgoing(WalletActivity.this, fen,
                                "转账确认", new Runnable() { @Override public void run() {
                            // 1.0.49：扣款 + 落「在途台账」+ 可重投的 YECT1 到账通知。
                            // 旧版即发即忘，对方离线/后台被滑时钱扣了却永远不到账。
                            String no = com.yuegchat.app.utils.TransferLedger.get(
                                    WalletActivity.this).submit(WalletActivity.this,
                                            ws.account(), to, fen, note);
                            if (no.isEmpty()) { UiKit.toast(WalletActivity.this, "余额不足或账号无效"); return; }
                            UiKit.toast(WalletActivity.this,
                                    "已扣款 ¥" + WalletStore.yuan(fen) + "（在途 · 等待 " + to
                                    + " 接收）；对方上线会自动补投到账通知，24h 未确认自动返还");
                        }});
                    }
                }).setNegativeButton("取消", null).show();
    }

    private void askScanReceive() {
        final EditText code = textEdit("粘贴对方 YEC1PAY:… 收款码内容");
        new CyberBuilder(this).setTitle("扫码 / 粘贴付款")
                .setMessage("对方收款码 = 你向对方付钱；解析后扣本机余额并投递到账通知，不结算。")
                .setView(form(code))
                .setPositiveButton("确认付款", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        applyScanCode(code.getText().toString().trim());
                    }
                }).setNegativeButton("取消", null).show();
    }

    /** 1.0.49：扫到对方「收款码」→ 我是付款方，按码上金额走标准在途转账 */
    private void applyScanCode(String raw) {
        WalletStore.PayInfo p = WalletStore.parsePayCode(raw == null ? "" : raw.trim());
        if (!p.valid()) { UiKit.toast(this, p.error.isEmpty() ? "收款码无效" : p.error); return; }
        if (p.account.equals(ws.account())) { UiKit.toast(this, "不能向自己付款"); return; }
        if (p.fen <= 0 && "付款码".equals(p.note)) {
            // 对方出示的是付款码：我是收款方，走收款请求而非扣自己钱
            askReceiveFrom(p.account);
            return;
        }
        if (p.fen <= 0) { UiKit.toast(this, "收款码未带金额，请改用转账"); return; }
        final WalletStore.PayInfo pi = p;
        com.yuegchat.app.utils.WalletSecurity.authorizeOutgoing(this, pi.fen,
                "付款确认", new Runnable() { @Override public void run() {
            String no = com.yuegchat.app.utils.TransferLedger.get(WalletActivity.this)
                    .submit(WalletActivity.this, ws.account(), pi.account, pi.fen, pi.note);
            UiKit.toast(WalletActivity.this, no.isEmpty()
                    ? "余额不足或付款失败"
                    : "已付款 ¥" + WalletStore.yuan(pi.fen) + "（在途 · 等待对方接收）");
        }});
    }

    /** 1.0.49：扫到对方「付款码」→ 我是收款方，填金额后发收款请求等 TA 确认 */
    private void askReceiveFrom(final String payer) {
        final EditText a = amountEdit("向 TA 收款金额（元）");
        final EditText n = textEdit("备注（可选）");
        new CyberBuilder(this).setTitle("发起收款")
                .setMessage(payer + " 出示了付款码（TA 向你付钱）。\n"
                        + "填写金额后向 TA 发出收款请求，TA 确认扣款后到账通知回传本机入账。")
                .setView(form(a, n))
                .setPositiveButton("发出收款请求", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        long fen = WalletStore.parseYuan(a.getText().toString());
                        if (fen <= 0) { UiKit.toast(WalletActivity.this, "请填写金额"); return; }
                        String me = ws.account();
                        String no = "REQR-" + System.currentTimeMillis();
                        String body = WalletStore.transferRequest(no, me, payer, fen,
                                n.getText().toString().trim());
                        com.yuegchat.app.utils.TransferLedger.get(WalletActivity.this)
                                .addRequest(payer, me, fen, n.getText().toString().trim(), body);
                        com.yuegchat.app.yec.YecSend.submitControl(
                                WalletActivity.this, payer, body);
                        UiKit.toast(WalletActivity.this,
                                "已向 " + payer + " 发出 ¥" + WalletStore.yuan(fen) + " 收款请求");
                    }
                }).setNegativeButton("取消", null).show();
    }

    /** 1.0.49：在途台账管理（补投 / 撤回 / 确认收款请求） */
    private void showPending(final com.yuegchat.app.utils.TransferLedger led) {
        java.util.List<com.yuegchat.app.utils.TransferLedger.Rec> pend =
                led.list(com.yuegchat.app.utils.TransferLedger.PENDING);
        final java.util.List<com.yuegchat.app.utils.TransferLedger.Rec> reqs =
                led.list(com.yuegchat.app.utils.TransferLedger.REQUEST);
        StringBuilder msg = new StringBuilder(led.status()).append("\n\n");
        if (pend.isEmpty()) msg.append("暂无在途转账\n");
        for (com.yuegchat.app.utils.TransferLedger.Rec r : pend)
            msg.append("· ").append(r.to).append(" ¥").append(WalletStore.yuan(r.fen))
               .append(" · 单号 ").append(r.no).append(" · 投递 ").append(r.tries).append(" 次\n");
        if (!reqs.isEmpty()) {
            msg.append("\n待确认收款请求（对方扫了你的付款码）：\n");
            for (com.yuegchat.app.utils.TransferLedger.Rec r : reqs)
                msg.append("· ").append(r.from).append(" 请你收款 ¥")
                   .append(WalletStore.yuan(r.fen)).append("\n");
        }
        android.content.DialogInterface.OnClickListener retry =
                new android.content.DialogInterface.OnClickListener() {
            @Override public void onClick(android.content.DialogInterface d, int w) {
                com.yuegchat.app.yec.MessageReliability.retry(WalletActivity.this);
                UiKit.toast(WalletActivity.this,
                        com.yuegchat.app.yec.MessageReliability.lastResult());
                lastFingerprint = ""; requestRefresh();
            }
        };
        CyberBuilder b = new CyberBuilder(this).setTitle("在途转账与收款请求")
                .setMessage(msg.toString())
                .setPositiveButton("立即补投", retry)
                .setNeutralButton("撤回最早一笔", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        java.util.List<com.yuegchat.app.utils.TransferLedger.Rec> ps =
                                led.list(com.yuegchat.app.utils.TransferLedger.PENDING);
                        if (ps.isEmpty()) { UiKit.toast(WalletActivity.this, "没有在途转账"); return; }
                        boolean ok = led.cancel(WalletActivity.this, ps.get(0).no);
                        UiKit.toast(WalletActivity.this, ok ? "已撤回并返还余额" : "撤回失败（可能已到账）");
                        lastFingerprint = ""; requestRefresh();
                    }
                });
        if (!reqs.isEmpty()) b.setNegativeButton("确认首笔付款", new android.content.DialogInterface.OnClickListener() {
            @Override public void onClick(android.content.DialogInterface d, int w) {
                final com.yuegchat.app.utils.TransferLedger.Rec r = reqs.get(0);
                com.yuegchat.app.utils.WalletSecurity.authorizeOutgoing(
                        WalletActivity.this, r.fen, "确认付款", new Runnable() {
                    @Override public void run() {
                        String no = com.yuegchat.app.utils.TransferLedger.get(WalletActivity.this)
                                .submit(WalletActivity.this, ws.account(), r.from, r.fen, r.note);
                        UiKit.toast(WalletActivity.this, no.isEmpty()
                                ? "余额不足或付款失败" : "已付款（在途 · 等待对方接收）");
                        com.yuegchat.app.utils.TransferLedger.get(WalletActivity.this)
                                .dismissRequest(r.no);
                    }
                });
            }
        });
        b.show();
    }

    @Override public void onRefresh(int type) {
        // 兼容老总线：也收敛到帧调度器，避免与 YEC 版本号事件重复整页重建
        if (type == RefreshBus.ALL || type == RefreshBus.MESSAGE) requestRefresh();
    }
}
