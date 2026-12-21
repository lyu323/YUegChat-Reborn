package com.yuegchat.app.yec;

/**
 * 1.0.47 · YEC 后端接口预留门面（第 16 组件，暂不启用）。
 *
 * 现状：本 App 的通信全部是本机即服务器 + 局域网/蓝牙/可选 TCP 隧道，
 * 没有结算服务、账号恢复服务、服务端离线存储与推送网关。用户要求本版
 * 「只预留接口，不做后端功能」，因此这里给出一个恒不启用的空实现，
 * 所有能力调用都返回明确的「后端接口预留，暂未启用」，绝不假装成功。
 *
 * 安全边界：YEC 加密与本机记账链路不依赖本类；将来替换 holder() 时，
 * 必须仍然满足「失败即拒绝，不降级明文」与「密文只转发不解密」两条契约。
 */
public final class YecBackend implements YecBackendApi {

    public static final String VERSION = "YEC-BACKEND-RESERVED/1";
    /** 只声明端点常量，不发起任何请求 */
    public static final String EP_MESSAGE = "/api/message";
    public static final String EP_PAY_VERIFY = "/api/pay/verify";
    public static final String EP_SETTLE = "/api/pay/settle";
    public static final String EP_ACCOUNT = "/api/account/directory";
    public static final String EP_OFFLINE = "/api/offline/relay";
    public static final String EP_MEDIA = "/api/media/";
    public static final String EP_PUSH = "/api/push/register";

    private static final YecBackend I = new YecBackend();
    private static volatile YecBackendApi holder = I;

    private YecBackend() {}
    public static YecBackendApi get() { return holder; }
    /** 未来接入真实后端时替换实现（本版不会调用） */
    public static void setHolder(YecBackendApi api) { if (api != null) holder = api; }
    public static YecBackendApi holder() { return holder; }

    public static final String NOT_ENABLED = "后端接口预留，暂未启用";

    @Override public boolean enabled() { return false; }
    @Override public String verifyPayCode(String code) { return NOT_ENABLED; }
    @Override public String settle(String tradeNo, String from, String to, long fen) { return NOT_ENABLED; }
    @Override public String accountDirectory(String account) { return NOT_ENABLED; }
    @Override public String offlineRelay(String from, String to, String envelope) { return NOT_ENABLED; }
    @Override public String mediaRelay(String sha256) { return NOT_ENABLED; }
    @Override public String pushRegister(String account, String token) { return NOT_ENABLED; }

    /** 端点清单（自检页可观测，纯本地字符串） */
    public static String endpoints() {
        return EP_MESSAGE + " · " + EP_PAY_VERIFY + " · " + EP_SETTLE + " · "
                + EP_ACCOUNT + " · " + EP_OFFLINE + " · " + EP_MEDIA + " · " + EP_PUSH;
    }

    public static String status() {
        return "YEC 后端接口预留 · " + VERSION + " · 状态 未启用 · 端点 "
                + (endpoints().split(" · ").length) + " 个 · 网络调用 0";
    }

    public static boolean selfTest() {
        return !I.enabled() && NOT_ENABLED.equals(I.verifyPayCode("YEC1PAY:x"))
                && NOT_ENABLED.equals(I.settle("t", "a", "b", 1))
                && NOT_ENABLED.equals(I.mediaRelay("sha"))
                && endpoints().contains(EP_PAY_VERIFY)
                && status().contains("未启用") && get() == holder();
    }
}
