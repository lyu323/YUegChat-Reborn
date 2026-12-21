package com.yuegchat.app.yec;

/**
 * 1.0.47 · 后端接口预留（接口契约层）。
 *
 * 用户明确要求：这一版「暂时没有做后端功能，接口预留在 YEC」。
 * 因此本接口只定义 YEC 与未来服务端之间的能力边界，不含任何网络实现、
 * 不发起请求、不引入第三方依赖、不改变现有本机/近场通信行为。
 *
 * 未来接入后端时：实现本接口并替换 YecBackend.holder()，逐步打开
 * 结算核验、账号恢复、离线中转、媒体中继、设备目录等能力；
 * YEC 的加密域（seal/open/vault）与帧调度契约保持不变。
 */
public interface YecBackendApi {

    /** 后端功能是否已启用（预留阶段恒为 false） */
    boolean enabled();

    /** 跨设备收/付款码的签名核验（当前无共享密钥，靠本机结构+时效校验） */
    String verifyPayCode(String code);

    /** 结算 / 到账回执（本机记账，不结算） */
    String settle(String tradeNo, String from, String to, long fen);

    /** 账号恢复与多端资料目录 */
    String accountDirectory(String account);

    /** 离线消息中转与服务端补发 */
    String offlineRelay(String from, String to, String envelope);

    /** 媒体对象存储 / 中继 */
    String mediaRelay(String sha256);

    /** 推送与设备令牌登记 */
    String pushRegister(String account, String token);
}
