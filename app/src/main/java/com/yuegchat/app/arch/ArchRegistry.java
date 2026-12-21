package com.yuegchat.app.arch;

import android.app.Activity;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/**
 * 三架构统一生命周期托管（1.0.33）。
 * 每个 Activity 可以混用多种模式（如主页抽屉用 MVC、设置页用 MVP、收款码用 MVVM），
 * 但 Presenter/ViewModel/Controller 的 attach·detach 全由这里统一收口，
 * BaseActivity 只需在 onCreate/onDestroy 调 bind/unbind，不会漏解绑造成内存泄漏。
 */
public final class ArchRegistry {

    public interface Bound {
        void onBind(Activity a);
        void onUnbind();
    }

    private static final ArchRegistry I = new ArchRegistry();
    public static ArchRegistry get() { return I; }

    private final WeakHashMap<Activity, List<Bound>> map = new WeakHashMap<Activity, List<Bound>>();

    private ArchRegistry() {}

    public void bind(Activity a, Bound b) {
        if (a == null || b == null) return;
        synchronized (map) {
            List<Bound> l = map.get(a);
            if (l == null) { l = new ArrayList<Bound>(); map.put(a, l); }
            if (l.contains(b)) return;
            l.add(b);
        }
        try { b.onBind(a); } catch (Throwable t) { com.yuegchat.app.core.AppLog.e("ArchRegistry.bind", t); }
    }

    public void unbind(Activity a) {
        if (a == null) return;
        List<Bound> l;
        synchronized (map) { l = map.remove(a); }
        if (l == null) return;
        for (Bound b : l) {
            try { b.onUnbind(); } catch (Throwable ignored) {}
        }
    }

    public int boundCount(Activity a) {
        synchronized (map) { List<Bound> l = map.get(a); return l == null ? 0 : l.size(); }
    }

    public String summary(Activity a) {
        return "宿主绑定 " + boundCount(a) + " 个架构组件 · 事件桥 " + ArchBus.get().size() + " 个观察者";
    }
}
