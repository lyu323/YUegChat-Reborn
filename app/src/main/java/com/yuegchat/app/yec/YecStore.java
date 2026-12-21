package com.yuegchat.app.yec;

/**
 * YEC 架构 · 单一可信数据源（版本号契约）。
 *
 * 所有写操作必须先经 Store 的 commit 边界：事务成功 → commit(topic) 产生新版本号 →
 * 总线合帧派发 → 订阅者只在版本号变化时做差异更新。
 * 禁止在数据库事务内部发通知、禁止写完后调用方再手动刷一次。
 */
public final class YecStore {

    public static final String WALLET = "wallet", PROFILE = "profile", SECURE = "secure",
            NETWORK = "network", APPEARANCE = "appearance", MESSAGE = "message",
            FRIEND = "friend", GROUP = "group", TOPIC = "topic", FILE = "file",
            SECURE_LOCAL = "secure", ALL = "all", SEND_MEDIA = "send.media";

    private static final YecStore I = new YecStore();
    public static YecStore get() { return I; }

    private YecStore() {}

    /** 1.0.37：强类型 topic 重载（编译期可查，拼错不再静默多出一路版本号） */
    public void commit(YecTopic topic) { if (topic != null) commit(topic.key); }
    public void commitCritical(YecTopic topic) { if (topic != null) commitCritical(topic.key); }
    public void commitQuiet(YecTopic topic) { if (topic != null) commitQuiet(topic.key); }
    public long version(YecTopic topic) { return topic == null ? 0L : version(topic.key); }
    public void subscribe(Object host, YecTopic topic, YecBus.Subscriber s) {
        if (topic != null) subscribe(host, topic.key, s);
    }

    /** 事务提交后的唯一通知出口：同时桥接三架构事件总线，让 MVC/MVP/MVVM 同步感知 */
    public void commit(String topic) {
        YecBus.get().commit(topic, YecDispatcher.NORMAL);
        try { com.yuegchat.app.arch.ArchBus.get().emit("yec:" + topic); } catch (Throwable ignored) {}
        rebaselineAsync();
    }

    public void commitCritical(String topic) {
        YecBus.get().commit(topic, YecDispatcher.CRITICAL);
        rebaselineAsync();
    }

    /** 只推进 YEC 版本号（供 RefreshBus 兼容层桥接，不再重复触发 ArchBus） */
    public void commitQuiet(String topic) {
        YecBus.get().commit(topic, YecDispatcher.NORMAL);
        rebaselineAsync();
    }

    /** 1.0.54：所有经 YEC 版本总线的合法写入，异步进入本地库校验的新一轮基线 */
    private void rebaselineAsync() {
        try { com.yuegchat.app.core.AppExecutors.io(new Runnable() {
            @Override public void run() {
                try { YecDbGuard.rebaseline(com.yuegchat.app.App.app(), "YecStore 写入"); }
                catch (Throwable ignored) {}
            }
        }); } catch (Throwable ignored) {}
    }

    /** RefreshBus 旧类型 → YEC topic，令全工程所有写入自动进入 YEC 版本号流水线 */
    public static String topicOf(int refreshType) {
        YecTopic t = topic(refreshType);
        return t == null ? ALL : t.key;
    }

    /** 1.0.37：RefreshBus 旧类型 → 强类型 YecTopic */
    public static YecTopic topic(int refreshType) {
        switch (refreshType) {
            case 1: return YecTopic.MESSAGE;   case 2: return YecTopic.FRIEND;
            case 3: return YecTopic.PROFILE;   case 4: return YecTopic.GROUP;
            case 5: return YecTopic.SECURE_LOCAL; case 6: return YecTopic.NETWORK;
            case 7: return YecTopic.TOPIC;     case 8: return YecTopic.FILE;
            case 9: return YecTopic.APPEARANCE;
            default: return YecTopic.ALL;
        }
    }

    public long version(String topic) { return YecBus.get().version(topic); }

    public void subscribe(Object host, String topic, YecBus.Subscriber s) {
        YecBus.get().subscribe(host, topic, s);
    }

    public void unsubscribe(Object host) { YecBus.get().unsubscribe(host); }
}
