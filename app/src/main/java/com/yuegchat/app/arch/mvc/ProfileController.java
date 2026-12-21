package com.yuegchat.app.arch.mvc;

import android.app.Activity;

/** 真实接入点①：主页抽屉资料区走 MVC（Model=资料 / Controller=本类 / View=抽屉 TextView） */
public final class ProfileController extends MvcController {

    /** 内容指纹未变时不通知重绘：避免 onResume 每次重建头像造成「闪一下」 */
    private String lastFingerprint = "";

    @Override public void load(Activity a) {
        super.load(a);
    }

    @Override public void onModelChanged(MvcModel m) {
        String fp = m.fingerprint();
        if (fp.equals(lastFingerprint)) return;
        lastFingerprint = fp;
        super.onModelChanged(m);
    }

    public void invalidate() { lastFingerprint = ""; }
}
