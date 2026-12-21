package com.yuegchat.app.yec;

import java.util.ArrayList;
import java.util.List;

/**
 * YEC 1.0.36 · 架构统一层（MVC / MVP / MVVM 全部并入 YEC）。
 *
 * 1.0.35 之前：三架构各管各的 ArchBus 观察者，YEC 只通过 ArchBus 单向桥接，
 * 「架构事件」和「数据版本号」是两套并行口径，仍可能出现某一模式收不到、
 * 或后台组件被唤醒全量重绘。
 * 1.0.36：三架构的事件、生命周期、数据源读写全部收敛到 YEC 版本号契约：
 *
 *   ArchRepository 写入 → YecArch.emit(topic) → YecStore.commit("arch:"+topic)
 *     → YecBus 定向版本号 → YecDispatcher 合帧 → 三架构订阅者差异更新
 *   ArchRegistry.bind/unbind → YecArch.bind/unbind 统一注册 YEC 订阅与解绑
 *
 * 由 ArchBus 保留对外接口（老代码不改也能用），内部实现改走 YecArch。
 */
public final class YecArch {

    public static final String MODE_MVC = "mvc", MODE_MVP = "mvp", MODE_MVVM = "mvvm";
    public static final String TOPIC_PREFIX = "arch:";

    private static final YecArch I = new YecArch();
    public static YecArch get() { return I; }

    public interface Sink {
        /** 版本号驱动：只有 YEC 版本号变化才回调，且已由帧预算合帧 */
        void onArchVersion(String topic, long version);
    }

    private static final class Binding {
        final Object host;
        final String mode;
        final Sink sink;
        final YecBus.Subscriber sub;
        final com.yuegchat.app.arch.ArchBus.Observer legacy;
        Binding(Object h, String m, Sink s, YecBus.Subscriber b,
                com.yuegchat.app.arch.ArchBus.Observer l) {
            host = h; mode = m; sink = s; sub = b; legacy = l;
        }
    }

    private final List<Binding> bindings = new ArrayList<Binding>();
    private volatile int emitted = 0, delivered = 0;

    private YecArch() {}

    public static String topic(String mode) { return TOPIC_PREFIX + (mode == null ? "all" : mode); }

    /** 架构事件统一出口：任何 MVC/MVP/MVVM 事件都推进 YEC 版本号 */
    public void emit(String topic) {
        if (topic == null) return;
        emitted++;
        try { YecStore.get().commitQuiet(topic.startsWith(TOPIC_PREFIX) ? topic
                : TOPIC_PREFIX + topic); } catch (Throwable ignored) {}
    }

    /**
     * 把三架构组件登记为 YEC 订阅者：粘性版本号 + 帧预算合帧 + 宿主生命周期解绑。
     * 取代 ArchBus 里「每次 emit 遍历所有观察者、后台页也被唤醒」的旧模型。
     */
    public void bind(final Object host, String mode, final Sink sink) {
        if (host == null || sink == null) return;
        final String t = topic(mode);
        YecBus.Subscriber sub = new YecBus.Subscriber() {
            @Override public boolean onYecEvent(String topic, long version) {
                if (host instanceof android.app.Activity) {
                    android.app.Activity a = (android.app.Activity) host;
                    if (a.isFinishing() || a.isDestroyed()) return false;
                }
                delivered++;
                try { sink.onArchVersion(t, version); return true; }
                catch (Throwable t2) { YecMetrics.get().isolated(); return false; }
            }
        };
        // 兼容旧 ArchBus 观察者：三架构基类仍可接收 pref: 事件，生命周期由 Binding 持有
        com.yuegchat.app.arch.ArchBus.Observer legacy = new com.yuegchat.app.arch.ArchBus.Observer() {
            @Override public void onArchEvent(String topic) {
                if (topic != null && topic.startsWith(TOPIC_PREFIX)) return;  // 已由 YEC 版本号处理
                try { sink.onArchVersion(topic, YecStore.get().version(t)); } catch (Throwable ignored) {}
            }
        };
        synchronized (bindings) { bindings.add(new Binding(host, mode, sink, sub, legacy)); }
        try { YecStore.get().subscribe(host, t, sub); } catch (Throwable ignored) {}
        try { com.yuegchat.app.arch.ArchBus.get().register(legacy); } catch (Throwable ignored) {}
    }

    public void unbind(Object host) {
        if (host == null) return;
        synchronized (bindings) {
            java.util.Iterator<Binding> it = bindings.iterator();
            while (it.hasNext()) {
                Binding b = it.next();
                if (b.host == host) {
                    try { com.yuegchat.app.arch.ArchBus.get().unregister(b.legacy); } catch (Throwable ignored) {}
                    it.remove();
                }
            }
        }
        try { YecStore.get().unsubscribe(host); } catch (Throwable ignored) {}
    }

    public int bindings() { synchronized (bindings) { return bindings.size(); } }

    /** 三架构覆盖度摘要 */
    public String status() {
        int mvc = 0, mvp = 0, mvvm = 0;
        synchronized (bindings) {
            for (Binding b : bindings) {
                if (MODE_MVC.equals(b.mode)) mvc++;
                else if (MODE_MVP.equals(b.mode)) mvp++;
                else if (MODE_MVVM.equals(b.mode)) mvvm++;
            }
        }
        return "YEC 架构总线 · MVC " + mvc + " / MVP " + mvp + " / MVVM " + mvvm
                + " · 事件 " + emitted + " / 交付 " + delivered;
    }
}
