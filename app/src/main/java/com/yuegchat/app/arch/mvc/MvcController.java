package com.yuegchat.app.arch.mvc;

import android.app.Activity;

import com.yuegchat.app.arch.ArchBus;
import com.yuegchat.app.arch.ArchRegistry;
import com.yuegchat.app.arch.ArchRepository;

/**
 * MVC 的 Controller：接收用户动作 → 改 Model → 让 View 重绘。
 * Model 与 View 不直接绑定，但共享 ArchRepository，并监听 ArchBus 接收其它模式的变更。
 */
public class MvcController implements ArchRegistry.Bound, ArchBus.Observer, MvcModel.Listener {
    /** 1.0.36：MVC 组件登记为 YEC 架构订阅者，版本号变化才刷新 */
    protected com.yuegchat.app.yec.YecArch.Sink yecSink;

    protected final MvcModel model = new MvcModel();
    protected MvcView view;
    protected Activity activity;

    public MvcController() { model.setListener(this); }

    public void attachView(MvcView v) { view = v; }

    /** 从统一数据源加载，页面 onCreate/onResume 调用 */
    public void load(Activity a) {
        ArchRepository r = ArchRepository.get();
        String acc = r.account(a);
        com.yuegchat.app.utils.ProfileStore.Profile p = r.profile(a, acc);
        model.account = acc;
        model.name = p.name.isEmpty() ? r.displayName(a, acc) : p.name;
        model.signature = p.signature.isEmpty() ? "这个人很懒，什么都没写" : p.signature;
        model.avatar = p.avatar;
        model.notifyChanged();
    }

    @Override public void onModelChanged(MvcModel m) {
        if (view != null) try { view.render(m); } catch (Throwable ignored) {}
    }

    @Override public void onArchEvent(String topic) {
        // MVP 改了主题 / MVVM 改了资料后，MVC 侧同步刷新
        if (topic.startsWith("pref:") || "profile".equals(topic)) {
            if (activity != null) load(activity);
        }
    }

    @Override public void onBind(Activity a) {
        activity = a;
        ArchBus.get().register(this);
        yecSink = new com.yuegchat.app.yec.YecArch.Sink() {
            @Override public void onArchVersion(String topic, long version) {
                if (activity != null) load(activity);
            }
        };
        com.yuegchat.app.yec.YecArch.get().bind(a, com.yuegchat.app.yec.YecArch.MODE_MVC, yecSink);
        load(a);
    }

    @Override public void onUnbind() {
        ArchBus.get().unregister(this);
        try { com.yuegchat.app.yec.YecArch.get().unbind(activity); } catch (Throwable ignored) {}
        view = null; activity = null;
    }

    public MvcModel model() { return model; }
}
