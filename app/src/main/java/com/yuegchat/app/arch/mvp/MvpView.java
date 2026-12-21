package com.yuegchat.app.arch.mvp;

/** MVP 的 View：纯被动接口，Presenter 通过它回推 UI */
public interface MvpView {
    void onPrefChanged(String key, String display);
    void onRepaintNeeded();
    void onMessage(String text);
}
