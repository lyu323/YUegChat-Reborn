package com.yuegchat.app.arch;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * 架构事件桥：让 MVC Controller、MVP Presenter、MVVM ViewModel 之间可以互相同步，
 * 而不用互相持有引用。三种模式「结合起来」的粘合层。
 */
public final class ArchBus {

    public interface Observer { void onArchEvent(String topic); }

    private static final ArchBus I = new ArchBus();
    public static ArchBus get() { return I; }

    private final List<WeakReference<Observer>> obs = new ArrayList<WeakReference<Observer>>();

    private ArchBus() {}

    public void register(Observer o) {
        if (o == null) return;
        synchronized (obs) {
            for (WeakReference<Observer> w : obs) if (w.get() == o) return;
            obs.add(new WeakReference<Observer>(o));
        }
    }

    public void unregister(Observer o) {
        if (o == null) return;
        synchronized (obs) {
            java.util.Iterator<WeakReference<Observer>> it = obs.iterator();
            while (it.hasNext()) { Observer x = it.next().get(); if (x == null || x == o) it.remove(); }
        }
    }

    public void emit(String topic) {
        if (topic == null) return;
        // 1.0.36：架构事件统一推进 YEC 版本号（YecStore.commit 回桥的 yec: 前缀不再回流）
        if (!topic.startsWith(com.yuegchat.app.yec.YecArch.TOPIC_PREFIX)
                && !topic.startsWith("yec:"))
            try { com.yuegchat.app.yec.YecArch.get().emit(topic); } catch (Throwable ignored) {}
        List<Observer> copy = new ArrayList<Observer>();
        synchronized (obs) {
            java.util.Iterator<WeakReference<Observer>> it = obs.iterator();
            while (it.hasNext()) { Observer x = it.next().get(); if (x == null) it.remove(); else copy.add(x); }
        }
        for (Observer o : copy) {
            try { o.onArchEvent(topic); } catch (Throwable ignored) {}
        }
    }

    public int size() { synchronized (obs) { return obs.size(); } }
}
