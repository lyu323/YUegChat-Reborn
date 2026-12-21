package com.yuegchat.app.yec;

import java.util.HashMap;
import java.util.Map;

/**
 * YEC 1.0.37 · 类型化 Topic（评审 P1-6 修复）。
 *
 * 旧版全用裸字符串："msg"、"yec.selftest"、"arch:mvvm"……
 * 拼错时编译期发现不了，也不会有类型检查，总线悄无声息地多出一路版本号。
 *
 * 现在所有内置 topic 都是编译期常量，commit / version / subscribe 提供强类型重载；
 * 动态 topic（如 im.<账号>）走 dynamic() 并显式标注，仍保留字符串重载做兼容层。
 *
 * 1.0.40 两处真机级修复：
 *  【静态初始化顺序】旧版 BY_KEY 声明在所有常量之后，而 of() 里直接 BY_KEY.put(...)，
 *  Java 静态字段按文本顺序初始化 → 第一个常量触发 of() 时 BY_KEY 还是 null，
 *  抛 ExceptionInInitializerError；后续任何触碰 YecTopic 的代码都是 NoClassDefFoundError。
 *  这正是真机自检「架构流水线版本号 ✘ / 架构自检执行完整性 ✘」与多项连锁异常的根因。
 *  现改为静态内部类 Holder 懒初始化，彻底消除顺序依赖。
 *  【SECURE_LOCAL 重复 key】旧版与 SECURE 同为 "secure"，BY_KEY 互相覆盖，
 *  lookup("secure") 拿到错误 topic；现改为 "secure.local"。
 */
public final class YecTopic {

    public enum Id {
        WALLET, PROFILE, SECURE, NETWORK, APPEARANCE, MESSAGE, FRIEND,
        GROUP, TOPIC, FILE, SECURE_LOCAL, ALL, SELFTEST,
        IM_MESSAGE, IM_CONVERSATION, IM_DELIVERY, IM_PRESENCE, IM_OFFLINE, IM_PEER,
        SEND_MEDIA, ARCH_MVC, ARCH_MVP, ARCH_MVVM, ARCH_ALL
    }

    /** 1.0.40：Holder 保证 BY_KEY 在任何常量初始化之前就已可用 */
    private static final class Holder {
        static final Map<String, YecTopic> BY_KEY = new HashMap<String, YecTopic>();
    }

    public static final YecTopic WALLET = of(Id.WALLET, "wallet");
    public static final YecTopic PROFILE = of(Id.PROFILE, "profile");
    public static final YecTopic SECURE = of(Id.SECURE, "secure");
    public static final YecTopic NETWORK = of(Id.NETWORK, "network");
    public static final YecTopic APPEARANCE = of(Id.APPEARANCE, "appearance");
    public static final YecTopic MESSAGE = of(Id.MESSAGE, "message");
    public static final YecTopic FRIEND = of(Id.FRIEND, "friend");
    public static final YecTopic GROUP = of(Id.GROUP, "group");
    public static final YecTopic TOPIC = of(Id.TOPIC, "topic");
    public static final YecTopic FILE = of(Id.FILE, "file");
    public static final YecTopic SECURE_LOCAL = of(Id.SECURE_LOCAL, "secure.local");
    public static final YecTopic ALL = of(Id.ALL, "all");
    public static final YecTopic SELFTEST = of(Id.SELFTEST, "yec.selftest");
    public static final YecTopic IM_MESSAGE = of(Id.IM_MESSAGE, "im.message");
    public static final YecTopic IM_CONVERSATION = of(Id.IM_CONVERSATION, "im.conversation");
    public static final YecTopic IM_DELIVERY = of(Id.IM_DELIVERY, "im.delivery");
    public static final YecTopic IM_PRESENCE = of(Id.IM_PRESENCE, "im.presence");
    public static final YecTopic IM_OFFLINE = of(Id.IM_OFFLINE, "im.offline");
    public static final YecTopic IM_PEER = of(Id.IM_PEER, "im.peer");
    /** 1.0.43：统一发送与媒体字节传输进度/完成事件 */
    public static final YecTopic SEND_MEDIA = of(Id.SEND_MEDIA, "send.media");
    public static final YecTopic ARCH_MVC = of(Id.ARCH_MVC, "arch:mvc");
    public static final YecTopic ARCH_MVP = of(Id.ARCH_MVP, "arch:mvp");
    public static final YecTopic ARCH_MVVM = of(Id.ARCH_MVVM, "arch:mvvm");
    public static final YecTopic ARCH_ALL = of(Id.ARCH_ALL, "arch:all");

    public final Id id;
    public final String key;
    public final boolean dynamic;

    private YecTopic(Id id, String key, boolean dynamic) {
        this.id = id; this.key = key; this.dynamic = dynamic;
    }

    private static YecTopic of(Id id, String key) {
        YecTopic t = new YecTopic(id, key, false);
        Holder.BY_KEY.put(key, t);
        return t;
    }

    /** 未登记的 topic：显式走动态构造，避免手写字符串静默拼错 */
    public static YecTopic dynamic(String key) {
        YecTopic known = Holder.BY_KEY.get(key);
        if (known != null) return known;
        return new YecTopic(null, key == null ? "" : key, true);
    }

    /** 按 key 查内置 topic；未知返回 null（调用方可决定是否 dynamic） */
    public static YecTopic lookup(String key) { return Holder.BY_KEY.get(key); }

    public static int registeredCount() { return Holder.BY_KEY.size(); }

    /** 1.0.40：检测重复 key（自检用），正常应为空 */
    public static String duplicateCheck() {
        return Holder.BY_KEY.size() == Id.values().length
                && Holder.BY_KEY.get("secure") == SECURE
                && Holder.BY_KEY.get("secure.local") == SECURE_LOCAL ? "" : "topic 表异常";
    }

    public String key() { return key; }

    @Override public String toString() { return key; }

    @Override public boolean equals(Object o) {
        return o instanceof YecTopic && key.equals(((YecTopic) o).key);
    }

    @Override public int hashCode() { return key.hashCode(); }
}
