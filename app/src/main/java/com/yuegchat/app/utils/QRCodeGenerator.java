package com.yuegchat.app.utils;

import android.graphics.Bitmap;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * 二维码生成 / 解码：改用 ZXing 工业级 QR Code 编码器。
 *
 * 旧版自研 QRCode.java 只覆盖版本 1-10、手写 RS 与掩码选优，高版本/中文混合内容
 * 在 vivo 系统扫码器、微信、ZXing 相册识别上全部解不出 —— 这是「扫不出来」的根因。
 * 现由 QRCodeWriter 负责分块、RS 纠错、掩码选优、版本信息与格式信息，
 * UTF-8 编码、M 级纠错（容量大→版本低→模块更大更好扫）、4 模块静区、纯黑白不抗锯齿。
 */
public final class QRCodeGenerator {

    private static final int DEFAULT_SIZE = 720;

    private QRCodeGenerator() {}

    public static Bitmap generateQRCode(String text, int size) {
        if (size < 256) size = DEFAULT_SIZE;
        if (text == null || text.isEmpty()) text = " ";
        try {
            Map<EncodeHintType, Object> hints = new EnumMap<EncodeHintType, Object>(EncodeHintType.class);
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.MARGIN, Integer.valueOf(4));
            BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints);
            int w = m.getWidth(), h = m.getHeight();
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            int[] px = new int[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) px[y * w + x] = m.get(x, y) ? 0xFF000000 : 0xFFFFFFFF;
            }
            bmp.setPixels(px, 0, w, 0, 0, w, h);
            return bmp;
        } catch (Throwable t) {
            com.yuegchat.app.core.AppLog.e("QRCodeGenerator.generate", t);
            return null;
        }
    }

    /** 兼容旧签名：一律纯净码，不再用中心 logo 遮挡数据区 */
    public static Bitmap generateQRCode(String text, int size, boolean withLogo) {
        return generateQRCode(text, size);
    }

    /**
     * 标准解码器往返校验：生成后立刻用 ZXing 解一次，确保任何扫码器都能读。
     * 自检页与二维码中心都用它给出可见结论，而不是让用户拿另一台手机试。
     */
    public static String decode(Bitmap bmp) {
        if (bmp == null) return null;
        int w = bmp.getWidth(), h = bmp.getHeight();
        if (w <= 0 || h <= 0) return null;
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        String r = tryDecode(px, w, h, false);
        if (r != null) return r;
        r = tryDecode(px, w, h, true);          // 纯条码提示，跳过定位符搜索
        if (r != null) return r;
        return tryDecode(rotate(px, w, h), h, w, false);   // 旋转 90°
    }

    private static String tryDecode(int[] px, int w, int h, boolean pure) {
        try {
            Map<DecodeHintType, Object> hints = new EnumMap<DecodeHintType, Object>(DecodeHintType.class);
            hints.put(DecodeHintType.POSSIBLE_FORMATS, Collections.singletonList(BarcodeFormat.QR_CODE));
            hints.put(DecodeHintType.CHARACTER_SET, "UTF-8");
            hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
            if (pure) hints.put(DecodeHintType.PURE_BARCODE, Boolean.TRUE);
            MultiFormatReader reader = new MultiFormatReader();
            reader.setHints(hints);
            Result res = reader.decodeWithState(new BinaryBitmap(
                    new HybridBinarizer(new RGBLuminanceSource(w, h, px))));
            return res == null ? null : res.getText();
        } catch (Throwable ignored) { return null; }
    }

    private static int[] rotate(int[] px, int w, int h) {
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++)
            out[x * h + (h - y - 1)] = px[y * w + x];
        return out;
    }
}
