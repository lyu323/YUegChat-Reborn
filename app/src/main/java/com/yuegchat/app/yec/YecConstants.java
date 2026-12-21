package com.yuegchat.app.yec;

/**
 * YEC 1.0.40 · 全局常量收敛（分析文档「工程可维护性」第 3 条）。
 *
 * 旧版窗口时间、冻结延迟、帧预算、节点上限、过期时间、域名称散落在
 * YecDispatcher / YecCrypto / YecDiscovery / UiEngine / YecCipher 各处硬编码，
 * 调整一处要翻五六个文件。现在统一到这里，各处只引用常量。
 *
 * 注意：协议线上的字节布局常量（55/51/16/12/16/64、300000ms 时间窗）
 * 属于《YEC/1 报文格式规范》，**改动即协议不兼容**，集中在 PROTOCOL 段并标注。
 */
public final class YecConstants {

    private YecConstants() {}

    // ---- 协议线上常量：改动即破坏跨版本兼容 ----
    public static final int HEAD_LEN = 55, AAD_HEAD = 51;
    public static final int SALT_LEN = 16, IV_LEN = 12, TAG_LEN = 16;
    public static final int REPLAY_WIDTH = 64;
    public static final long WINDOW_MS = 300000L;

    // ---- 调度 / 交互 ----
    public static final long FRAME_MS = 16L;
    public static final int MAX_PER_FRAME = 3;
    public static final long UNFREEZE_SCROLL_MS = 260L;   // 滑动松手后延迟解冻
    public static final long UNFREEZE_TAP_MS = 0L;        // 纯点击立即解冻（1.0.40 打字/点击优化）
    public static final int MAX_NODES = 1600;
    public static final long SCAN_THROTTLE_MS = 220L;

    // ---- 近场 / 发现 ----
    public static final long NEAR_WINDOW_MS = 30000L;
    public static final long EXPIRE_MS = 90000L;
    public static final int SEQ_CACHE_MAX = 256;
    public static final String NEAR_SEQ_PREF = "yec_near_seq_v1";

    // ---- 媒体管线（1.0.42） ----
    public static final long MEDIA_MAX_IMAGE = 20L * 1024 * 1024;
    public static final long MEDIA_MAX_VIDEO = 200L * 1024 * 1024;
    public static final long MEDIA_MAX_FILE = 100L * 1024 * 1024;
    public static final int MEDIA_INDEX_MAX = 500;
    // 1.0.43：跨设备分块传输与统一发送调度
    public static final int MEDIA_CHUNK = 64 * 1024;
    public static final long MEDIA_TRANSFER_TIMEOUT_MS = 20000L;
    public static final int MEDIA_CHUNK_MAX_RETRY = 2;
    public static final int SEND_TASK_MAX = 128;

    // ---- 用途域（purpose），进 HKDF info 与 AAD，不可随意增删 ----
    public static final String PURPOSE_MSG = "msg", PURPOSE_RATCHET = "ratchet",
            PURPOSE_VAULT = "vault", PURPOSE_PAY = "pay", PURPOSE_VOIP = "voip",
            PURPOSE_META = "meta", PURPOSE_IDENTITY = "identity", PURPOSE_NEAR = "near",
            PURPOSE_IM = "im", PURPOSE_ARCH = "arch", PURPOSE_MEDIA = "media";

    public static final String[] PURPOSES = {
            PURPOSE_MSG, PURPOSE_RATCHET, PURPOSE_VAULT, PURPOSE_PAY, PURPOSE_VOIP,
            PURPOSE_META, PURPOSE_IDENTITY, PURPOSE_NEAR, PURPOSE_IM, PURPOSE_ARCH,
            PURPOSE_MEDIA
    };

    /** 常量自检：布局与域数量锁死，防止后续改动静默破坏协议 */
    public static boolean consistent() {
        return HEAD_LEN == 55 && AAD_HEAD == 51 && REPLAY_WIDTH == 64
                && PURPOSES.length == 11 && WINDOW_MS == 300000L
                && MEDIA_MAX_IMAGE < MEDIA_MAX_FILE && MEDIA_MAX_FILE < MEDIA_MAX_VIDEO
                && MEDIA_CHUNK > 0 && MEDIA_CHUNK <= 1024 * 1024
                && SEND_TASK_MAX > 0 && MEDIA_TRANSFER_TIMEOUT_MS > 0;
    }

    public static String status() {
        return "YEC 常量 · " + PURPOSES.length + " 用途域 · 帧 " + FRAME_MS + "ms/"
                + MAX_PER_FRAME + " 任务 · 重放窗 " + REPLAY_WIDTH + " 位 · 近场 "
                + NEAR_WINDOW_MS / 1000 + "s · 媒体限额 " + (MEDIA_MAX_IMAGE / 1024L / 1024L)
                + "/" + (MEDIA_MAX_VIDEO / 1024L / 1024L) + "/"
                + (MEDIA_MAX_FILE / 1024L / 1024L) + "MB";
    }
}
