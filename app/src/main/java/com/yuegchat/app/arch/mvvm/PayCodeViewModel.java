package com.yuegchat.app.arch.mvvm;

import android.app.Activity;

import com.yuegchat.app.utils.ProfileStore;
import com.yuegchat.app.utils.WalletStore;

/**
 * 真实接入点③：收付款页走 MVVM。
 * View 只 observe 三个 LiveState（码内容 / 标题 / 金额备注），
 * 生成签名码的业务逻辑全在 ViewModel；MVP 改主题时也能通过 ArchBus 同步。
 */
public final class PayCodeViewModel extends ArchViewModel {

    public final LiveState<String> code = new LiveState<String>("");
    public final LiveState<String> caption = new LiveState<String>("");
    public final LiveState<String> amount = new LiveState<String>("0");

    private String account = "";

    @Override protected void onStart(Activity a) {
        account = repo.account(a);
        generate("0", "收款");
    }

    public void generate(String amountYuan, String note) {
        Activity a = activity;
        if (a == null) return;
        String amt = amountYuan == null || amountYuan.isEmpty() ? "0" : amountYuan;
        String n = note == null || note.isEmpty() ? "收款" : note;
        long fen = WalletStore.parseYuan(amt);
        String payload = WalletStore.payCode3(account, fen > 0 ? fen : 0, n);
        amount.setValue(amt);
        caption.setValue(ProfileStore.displayName(a, account) + " 收款 ¥" + amt + " · " + n
                + "\n· 签名码 · 10 分钟内有效");
        code.setValue(payload);
    }

    public String currentCode() { return code.value(); }

    @Override public void onArchEvent(String topic) {
        if (topic.startsWith("pref:")) {
            // 主题/账号变更时重算标题，二维码内容保持不变（签名码不随外观变化）
            if (activity != null) generate(amount.value(), "收款");
        }
    }
}
