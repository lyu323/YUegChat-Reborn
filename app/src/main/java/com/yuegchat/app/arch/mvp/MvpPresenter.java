package com.yuegchat.app.arch.mvp;

import android.app.Activity;

import com.yuegchat.app.arch.ArchBus;
import com.yuegchat.app.arch.ArchRegistry;
import com.yuegchat.app.arch.ArchRepository;

/** MVP Presenter 基类：统一 attach/detach、共享 Repository、接收 ArchBus 事件 */
public abstract class MvpPresenter<V extends MvpView> implements ArchRegistry.Bound, ArchBus.Observer {

    protected V view;
    protected Activity activity;
    protected final ArchRepository repo = ArchRepository.get();

    public void attach(V v) { view = v; }
    public void detach() { view = null; }

    @Override public void onBind(Activity a) {
        activity = a;
        ArchBus.get().register(this);
        // 1.0.36：MVP Presenter 经 YEC 版本号接收变更，不再全量遍历观察者
        com.yuegchat.app.yec.YecArch.get().bind(a, com.yuegchat.app.yec.YecArch.MODE_MVP,
                new com.yuegchat.app.yec.YecArch.Sink() {
                    @Override public void onArchVersion(String topic, long version) {
                        onArchEvent(topic);
                    }
                });
    }

    @Override public void onUnbind() {
        ArchBus.get().unregister(this);
        try { com.yuegchat.app.yec.YecArch.get().unbind(activity); } catch (Throwable ignored) {}
        detach(); activity = null;
    }

    @Override public void onArchEvent(String topic) {}

    protected void message(String s) { if (view != null) view.onMessage(s); }
    protected void repaint() { if (view != null) view.onRepaintNeeded(); }
}
