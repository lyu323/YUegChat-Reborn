package com.yuegchat.app.activities;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Camera;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.core.Icons;
import com.yuegchat.app.core.Router;
import com.yuegchat.app.ui.CyberBuilder;
import com.yuegchat.app.ui.QRCenterActivity;
import com.yuegchat.app.ui.UiKit;

/**
 * 扫一扫（1.0.31 融合版）：
 * QQ 式蓝色网格扫描线 + 「轻触照亮」+ 底部模式栏（我的二维码 / 扫一扫 / 相册）；
 * 微信式左上 ✕、右上「我的 / 更多」、底部相册与翻转圆钮。
 * 相机仍是 Camera1 + ZXing core 解码，不依赖外部扫码应用；品牌专属功能（AR/转文字/AI 拍照）不照搬。
 */
public class CameraScanActivity extends BaseActivity implements SurfaceHolder.Callback, Camera.PreviewCallback {

    private static final int REQ_CAMERA = 4101;
    public static final String EXTRA_RESULT = "SCAN_RESULT";

    private SurfaceView surface;
    private Camera camera;
    private int cameraId = 0;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AtomicBoolean decoding = new AtomicBoolean(false);
    private final AtomicBoolean done = new AtomicBoolean(false);
    private volatile boolean surfaceReady = false;
    private boolean torch = false;
    private ValueAnimator scanAnimator;
    private TextView status, torchLabel;
    private GridScanView grid;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); } catch (Throwable ignored) {}
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF05070E);
        surface = new SurfaceView(this);
        root.addView(surface, new FrameLayout.LayoutParams(-1, -1));
        surface.getHolder().addCallback(this);

        int W = getResources().getDisplayMetrics().widthPixels;
        int H = getResources().getDisplayMetrics().heightPixels;
        int sz = (int) (W * 0.72);
        int accent = UiKit.accent(this);

        // 四周暗角遮罩，围出取景区
        int side = Math.max(0, (W - sz) / 2);
        int band = Math.max(0, (H - sz) / 2);
        addMask(root, Gravity.TOP, -1, band);
        addMask(root, Gravity.BOTTOM, -1, band);
        addMask(root, Gravity.LEFT | Gravity.CENTER_VERTICAL, side, sz);
        addMask(root, Gravity.RIGHT | Gravity.CENTER_VERTICAL, side, sz);

        FrameLayout frame = new FrameLayout(this);
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(sz, sz);
        flp.gravity = Gravity.CENTER;
        root.addView(frame, flp);
        int arm = dp(24), thick = dp(3);
        corner(frame, Gravity.TOP | Gravity.LEFT, arm, thick, true, accent);
        corner(frame, Gravity.TOP | Gravity.LEFT, arm, thick, false, accent);
        corner(frame, Gravity.TOP | Gravity.RIGHT, arm, thick, true, accent);
        corner(frame, Gravity.TOP | Gravity.RIGHT, arm, thick, false, accent);
        corner(frame, Gravity.BOTTOM | Gravity.LEFT, arm, thick, true, accent);
        corner(frame, Gravity.BOTTOM | Gravity.LEFT, arm, thick, false, accent);
        corner(frame, Gravity.BOTTOM | Gravity.RIGHT, arm, thick, true, accent);
        corner(frame, Gravity.BOTTOM | Gravity.RIGHT, arm, thick, false, accent);
        // QQ 式蓝色网格扫描面（低透明度，不遮挡取景）
        grid = new GridScanView(this, sz);
        frame.addView(grid, new FrameLayout.LayoutParams(sz, sz));
        if (UiKit.animation(this)) startScan(grid, sz);

        // 微信式左上 ✕ 圆钮
        TextView close = UiKit.text(this, "✕", 18, 0xFFFFFFFF);
        close.setGravity(Gravity.CENTER);
        close.setBackground(UiKit.round(0x33FFFFFF, 20, this));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(40), dp(40));
        clp.gravity = Gravity.TOP | Gravity.LEFT;
        clp.leftMargin = dp(18); clp.topMargin = dp(46);
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { UiKit.back(CameraScanActivity.this); }
        });
        UiKit.press(close);
        root.addView(close, clp);

        // 微信式右上「我的 / 更多」竖排
        LinearLayout topRight = new LinearLayout(this);
        topRight.setOrientation(LinearLayout.VERTICAL);
        topRight.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView mine = topText("我的");
        mine.setCompoundDrawablesWithIntrinsicBounds(null,
                com.yuegchat.app.core.BitmapGuard.drawable(getResources(),
                        Icons.bitmap(Icons.QR, 0xFFFFFFFF, dp(20))), null, null);
        mine.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Router.start(CameraScanActivity.this,
                        new Intent(CameraScanActivity.this, QRCenterActivity.class));
            }
        });
        topRight.addView(mine);
        TextView more = topText("更多");
        more.setText("···");
        more.setPadding(0, dp(12), 0, 0);
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMore(); }
        });
        topRight.addView(more);
        FrameLayout.LayoutParams trlp = new FrameLayout.LayoutParams(-2, -2);
        trlp.gravity = Gravity.TOP | Gravity.RIGHT;
        trlp.rightMargin = dp(18); trlp.topMargin = dp(44);
        root.addView(topRight, trlp);

        // QQ 式「轻触照亮」
        LinearLayout torchBox = new LinearLayout(this);
        torchBox.setOrientation(LinearLayout.VERTICAL);
        torchBox.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView torchIcon = new ImageView(this);
        torchIcon.setImageDrawable(com.yuegchat.app.core.BitmapGuard.drawable(getResources(),
                Icons.bitmap(Icons.EFFECT, 0xFFFFFFFF, dp(26))));
        torchBox.addView(torchIcon);
        torchLabel = UiKit.text(this, "轻触照亮", 13, 0xFFFFFFFF);
        torchLabel.setPadding(0, dp(8), 0, 0);
        torchBox.addView(torchLabel);
        torchBox.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { torchOn(); }
        });
        UiKit.press(torchBox);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-2, -2);
        tlp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM;
        tlp.bottomMargin = dp(190);
        root.addView(torchBox, tlp);

        // 状态文字
        status = UiKit.text(this, "将二维码放入框内，自动识别", 11, 0xFF9AA6BE);
        status.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(-1, -2);
        slp.gravity = Gravity.BOTTOM;
        slp.bottomMargin = dp(146);
        root.addView(status, slp);

        // 底部：QQ 模式栏 + 微信圆钮
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setPadding(dp(18), dp(10), dp(18), dp(30));
        bottom.addView(roundBtn(Icons.ALBUM, "相册", new View.OnClickListener() {
            @Override public void onClick(View v) { openGallery(); }
        }));
        LinearLayout modes = new LinearLayout(this);
        modes.setOrientation(LinearLayout.HORIZONTAL);
        modes.setGravity(Gravity.CENTER);
        TextView myQr = modeText("我的二维码");
        myQr.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Router.start(CameraScanActivity.this,
                        new Intent(CameraScanActivity.this, QRCenterActivity.class));
            }
        });
        modes.addView(myQr);
        TextView scanning = modeText("扫一扫");
        scanning.setTextColor(accent);
        scanning.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        scanning.setPadding(dp(22), 0, dp(22), 0);
        modes.addView(scanning);
        TextView albumMode = modeText("相册");
        albumMode.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openGallery(); }
        });
        modes.addView(albumMode);
        bottom.addView(modes, new LinearLayout.LayoutParams(0, -2, 1f));
        bottom.addView(roundBtn(Icons.CAMERA, "翻转", new View.OnClickListener() {
            @Override public void onClick(View v) { flipCamera(); }
        }));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-1, -2);
        blp.gravity = Gravity.BOTTOM;
        root.addView(bottom, blp);

        setContentView(root);

        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission("android.permission.CAMERA") != PackageManager.PERMISSION_GRANTED) {
            status.setText("需要相机权限，授权后自动开始扫码");
            requestPermissions(new String[]{"android.permission.CAMERA"}, REQ_CAMERA);
        }
    }

    private TextView topText(String s) {
        TextView t = UiKit.text(this, s, 11, 0xFFFFFFFF);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(dp(4), dp(2), dp(4), dp(2));
        UiKit.press(t);
        return t;
    }

    private TextView modeText(String s) {
        TextView t = UiKit.text(this, s, 14, 0xFF8A94A8);
        t.setGravity(Gravity.CENTER);
        UiKit.press(t);
        return t;
    }

    private LinearLayout roundBtn(String icon, String label, View.OnClickListener click) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView iv = Icons.view(this, Icons.has(icon) ? icon : Icons.QR, 20, 0xFFFFFFFF);
        iv.setBackground(UiKit.round(0x33FFFFFF, 24, this));
        iv.setPadding(dp(12), dp(12), dp(12), dp(12));
        l.addView(iv);
        TextView t = UiKit.text(this, label, 10, 0xFF9AA6BE);
        t.setPadding(0, dp(5), 0, 0);
        l.addView(t);
        l.setOnClickListener(click);
        UiKit.press(l);
        return l;
    }

    private void corner(FrameLayout f, int gravity, int arm, int thick, boolean horizontal, int color) {
        View v = new View(this);
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(2));
        v.setBackground(d);
        FrameLayout.LayoutParams lp = horizontal
                ? new FrameLayout.LayoutParams(arm, thick)
                : new FrameLayout.LayoutParams(thick, arm);
        lp.gravity = gravity;
        f.addView(v, lp);
    }

    private void addMask(FrameLayout root, int gravity, int w, int h) {
        if (w == 0 || h == 0) return;
        View v = new View(this);
        v.setBackgroundColor(0xA005070E);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w < 0 ? -1 : w, h);
        lp.gravity = gravity;
        root.addView(v, lp);
    }

    /** QQ 式蓝色网格扫描面：细网格 + 底部亮线，24fps 节流往返 */
    private static final class GridScanView extends View {
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bright = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int step;
        private float phase = 0f;

        GridScanView(Context c, int box) {
            super(c);
            step = UiKit.dp(c, 9);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(1f);
            line.setColor(0x2A4FA8FF);
            bright.setStyle(Paint.Style.FILL);
            bright.setColor(0xFF00E5FF);
            glow.setStyle(Paint.Style.FILL);
        }

        void setPhase(float p) { phase = p; invalidate(); }

        @Override protected void onDraw(Canvas cv) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float off = (step * phase) % step;
            for (int y = -step; y < h + step; y += step) {
                float yy = y + off;
                float a = 0.10f + 0.20f * (yy / h);
                line.setAlpha((int) (255 * a));
                cv.drawLine(0, yy, w, yy, line);
            }
            for (int x = 0; x < w + step; x += step) {
                line.setAlpha(38);
                cv.drawLine(x, 0, x, h, line);
            }
            float by = h * (0.25f + 0.5f * phase);
            glow.setShader(new LinearGradient(0, by - dp(14), 0, by + dp(14),
                    0x0000E5FF, 0x6600E5FF, Shader.TileMode.CLAMP));
            cv.drawRect(0, by - dp(14), w, by + dp(14), glow);
            bright.setAlpha(220);
            cv.drawRect(0, by, w, by + dp(2), bright);
        }

        private int dp(int v) { return UiKit.dp(getContext(), v); }
    }

    private void startScan(final GridScanView g, final int box) {
        try {
            scanAnimator = ValueAnimator.ofFloat(0f, 1f);
            scanAnimator.setDuration(3200L);
            scanAnimator.setRepeatCount(ValueAnimator.INFINITE);
            scanAnimator.setRepeatMode(ValueAnimator.REVERSE);
            scanAnimator.setInterpolator(new LinearInterpolator());
            scanAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                private long last = 0L;
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    long now = android.os.SystemClock.elapsedRealtime();
                    if (now - last < 41) return;   // 24fps
                    last = now;
                    try { g.setPhase((Float) a.getAnimatedValue()); } catch (Throwable ignored) {}
                }
            });
            scanAnimator.start();
        } catch (Throwable ignored) {}
    }

    private void showMore() {
        final CharSequence[] items = {"手动输入扫描结果", "从相册识别二维码", "扫码说明"};
        new CyberBuilder(this).setTitle("更多").setItems(items,
                new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        if (w == 0) manualInput();
                        else if (w == 1) openGallery();
                        else new CyberBuilder(CameraScanActivity.this).setTitle("扫码说明")
                                .setMessage("内置 ZXing 解码器，支持任意标准 QR Code。\n"
                                        + "加好友码/群邀请码/密钥码请用本 App 扫一扫直接执行；\n"
                                        + "权限被拒或相机打不开时可用「手动输入」或「相册识别」。")
                                .setPositiveButton("知道了", null).show();
                    }
                }).setNegativeButton("取消", null).show();
    }

    private void manualInput() {
        final android.widget.EditText e = new android.widget.EditText(this);
        e.setHint("粘贴扫码结果");
        e.setTextColor(UiKit.TEXT);
        e.setHintTextColor(UiKit.TEXT_MUTED);
        e.setPadding(dp(20), dp(16), dp(20), 0);
        new CyberBuilder(this).setTitle("手动输入").setView(e)
                .setPositiveButton("识别", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String s = e.getText().toString().trim();
                        if (!s.isEmpty()) success(s);
                        else UiKit.toast(CameraScanActivity.this, "内容不能为空");
                    }
                }).setNegativeButton("取消", null).show();
    }

    /** 1.0.33：相册识别在本页内完成，不再跳「启动扫码」中转页再 back（避免整页闪一下） */
    private void openGallery() {
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            startActivityForResult(Intent.createChooser(i, "选择二维码图片"), 9102);
        } catch (Throwable t) { status.setText("无法打开相册，可用「更多 → 手动输入」"); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != 9102 || res != RESULT_OK || data == null || data.getData() == null) return;
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            java.io.InputStream probe = getContentResolver().openInputStream(data.getData());
            android.graphics.BitmapFactory.decodeStream(probe, null, o);
            if (probe != null) probe.close();
            int sample = 1;
            while (o.outWidth / sample > 1600 || o.outHeight / sample > 1600) sample *= 2;
            android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
            o2.inSampleSize = sample;
            java.io.InputStream in = getContentResolver().openInputStream(data.getData());
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeStream(in, null, o2);
            if (in != null) in.close();
            String out = bmp == null ? null : com.yuegchat.app.utils.QRCodeGenerator.decode(bmp);
            if (bmp != null) bmp.recycle();
            if (out == null || out.isEmpty()) status.setText("图片里没有识别到二维码");
            else success(out);
        } catch (Throwable t) { status.setText("读取图片失败，可用「更多 → 手动输入」"); }
    }

    /** 翻转前后摄像头：Camera1 多摄像头枚举，失败给出可读状态 */
    private void flipCamera() {
        try {
            int n = Camera.getNumberOfCameras();
            if (n < 2) { status.setText("本机只有一个摄像头，无法翻转"); return; }
            releaseCamera();
            cameraId = (cameraId + 1) % n;
            if (surfaceReady) openCamera();
        } catch (Throwable t) { status.setText("翻转失败，可继续正常扫码"); }
    }

    private void torchOn() {
        if (camera == null) { status.setText("相机未就绪，暂时无法开启手电筒"); return; }
        try {
            Camera.Parameters p = camera.getParameters();
            java.util.List<String> modes = p.getSupportedFlashModes();
            if (modes == null || (!modes.contains(Camera.Parameters.FLASH_MODE_TORCH)
                    && !modes.contains(Camera.Parameters.FLASH_MODE_OFF))) {
                status.setText("本机相机不支持手电筒"); return;
            }
            torch = !torch;
            p.setFlashMode(torch ? Camera.Parameters.FLASH_MODE_TORCH : Camera.Parameters.FLASH_MODE_OFF);
            camera.setParameters(p);
            torchLabel.setText(torch ? "轻触关闭" : "轻触照亮");
            status.setText(torch ? "手电筒已开启" : "将二维码放入框内，自动识别");
        } catch (Throwable t) { status.setText("手电筒开启失败，可继续正常扫码"); }
    }

    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) {
        super.onRequestPermissionsResult(c, p, r);
        if (c == REQ_CAMERA) {
            if (r.length == 0 || r[0] != PackageManager.PERMISSION_GRANTED) {
                status.setText("相机权限被拒绝，可在「更多」里手动输入或从相册识别");
            } else if (surfaceReady) openCamera();
        }
    }

    @Override public void surfaceCreated(SurfaceHolder h) { surfaceReady = true; openCamera(); }
    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) {
        if (camera != null) { try { camera.stopPreview(); } catch (Throwable ignored) {} startPreview(); }
    }
    @Override public void surfaceDestroyed(SurfaceHolder h) { surfaceReady = false; releaseCamera(); }

    private void openCamera() {
        if (camera != null || !surfaceReady) return;
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission("android.permission.CAMERA") != PackageManager.PERMISSION_GRANTED) return;
        try {
            camera = Camera.open(cameraId);
            camera.setDisplayOrientation(90);
            camera.setPreviewDisplay(surface.getHolder());
            Camera.Parameters p = camera.getParameters();
            if (p.getSupportedFocusModes() != null && p.getSupportedFocusModes()
                    .contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            camera.setParameters(p);
            startPreview();
            status.setText("将二维码放入框内，自动识别");
        } catch (Throwable t) {
            status.setText("相机打开失败：" + t.getClass().getSimpleName() + "，可点「更多」");
            releaseCamera();
        }
    }

    private void startPreview() {
        if (camera == null) return;
        try {
            camera.setPreviewCallback(this);
            camera.startPreview();
            camera.setOneShotPreviewCallback(this);
        } catch (Throwable t) {
            status.setText("预览失败：" + t.getClass().getSimpleName());
        }
    }

    private void releaseCamera() {
        try {
            if (camera != null) { camera.setPreviewCallback(null); camera.stopPreview(); camera.release(); }
        } catch (Throwable ignored) {}
        camera = null;
    }

    @Override public void onPreviewFrame(final byte[] data, final Camera cam) {
        if (done.get() || !decoding.compareAndSet(false, true)) {
            try { if (cam != null) cam.setOneShotPreviewCallback(this); } catch (Throwable ignored) {}
            return;
        }
        final Camera.Size size;
        try { size = cam.getParameters().getPreviewSize(); }
        catch (Throwable t) { decoding.set(false); return; }
        final byte[] copy = data == null ? null : data.clone();
        new Thread(new Runnable() {
            @Override public void run() {
                String out = null;
                try {
                    if (copy != null && size != null) out = decode(copy, size.width, size.height);
                } catch (Throwable ignored) {}
                final String result = out;
                ui.post(new Runnable() {
                    @Override public void run() {
                        decoding.set(false);
                        if (result != null) { success(result); return; }
                        try { if (cam != null) cam.setOneShotPreviewCallback(CameraScanActivity.this); }
                        catch (Throwable ignored) {}
                    }
                });
            }
        }, "qr-decode").start();
    }

    private String decode(byte[] data, int w, int h) {
        Map<DecodeHintType, Object> hints = new EnumMap<DecodeHintType, Object>(DecodeHintType.class);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, java.util.Collections.singletonList(BarcodeFormat.QR_CODE));
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        MultiFormatReader reader = new MultiFormatReader();
        reader.setHints(hints);
        String r = tryDecode(reader, data, w, h);
        if (r != null) return r;
        byte[] rot = rotate90(data, w, h);
        if (rot != null) {
            try { reader.reset(); } catch (Throwable ignored) {}
            return tryDecode(reader, rot, h, w);
        }
        return null;
    }

    private String tryDecode(MultiFormatReader reader, byte[] data, int w, int h) {
        try {
            PlanarYUVLuminanceSource src = new PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false);
            Result res = reader.decodeWithState(new BinaryBitmap(new HybridBinarizer(src)));
            return res == null ? null : res.getText();
        } catch (Throwable t) { return null; }
    }

    private static byte[] rotate90(byte[] src, int w, int h) {
        if (src == null || w <= 0 || h <= 0) return null;
        try {
            byte[] out = new byte[src.length];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) out[x * h + (h - y - 1)] = src[y * w + x];
            }
            return out;
        } catch (Throwable t) { return null; }
    }

    private void success(String text) {
        if (!done.compareAndSet(false, true)) return;
        status.setText("已识别：" + text);
        try {
            Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) v.vibrate(80);
        } catch (Throwable ignored) {}
        Intent i = new Intent();
        i.putExtra(EXTRA_RESULT, text);
        setResult(RESULT_OK, i);
        // 1.0.47：旧版 releaseCamera() 后 done 永远为 true，弹窗关闭/返回后页面
        // 定格在最后一张二维码画面，再也不解码（用户截图四）。现在只暂停预览保留
        // 相机对象，结果弹窗关闭后由 resumeScanning() 回到 QQ/微信式连续扫码。
        pauseScanning();
        // 1.0.33：直接执行扫码结果（加好友/入群/导入密钥…），不再回落到中转页二次处理。
        // 结果是附着在本页的对话框，因此这里不能立刻 finish，否则弹窗跟着销毁看不到；
        // 用户点「去聊天/去群聊」跳走，或点左上 ✕ / 返回键离开扫码页。
        if (getCallingActivity() == null) {
            try {
                com.yuegchat.app.utils.QRIntent.Parsed p =
                        com.yuegchat.app.utils.QRIntent.parse(text.trim());
                com.yuegchat.app.utils.QRIntent.apply(this, p);
            } catch (Throwable t) { com.yuegchat.app.core.AppLog.e("CameraScan.apply", t); }
        } else {
            UiKit.back(CameraScanActivity.this);
        }
    }

    /** 识别成功：暂停预览保留相机，冻结最后一帧供结果弹窗展示 */
    private void pauseScanning() {
        try { if (camera != null) { camera.setPreviewCallback(null); camera.stopPreview(); } }
        catch (Throwable ignored) {}
    }

    /** 结果弹窗关闭后恢复连续扫码：重置 done/状态文字/预览回调/扫描线 */
    public void resumeScanning() {
        if (isFinishing() || isDestroyed()) return;
        done.set(false); decoding.set(false);
        try { if (status != null) status.setText("将二维码放入框内，自动识别"); }
        catch (Throwable ignored) {}
        try {
            if (camera != null) startPreview();
            else if (surfaceReady) openCamera();
        } catch (Throwable ignored) {}
        try {
            if (scanAnimator != null && !scanAnimator.isRunning()) scanAnimator.start();
        } catch (Throwable ignored) {}
    }

    /** 弹窗（独立 window）关闭后 Activity 重新获得焦点 → 回到扫码状态 */
    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && done.get()) {
            try {
                ui.postDelayed(new Runnable() { @Override public void run() {
                    if (done.get() && hasWindowFocus()) resumeScanning();
                }}, 350L);
            } catch (Throwable ignored) {}
        }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        releaseCamera();
        try { if (scanAnimator != null) scanAnimator.cancel(); } catch (Throwable ignored) {}
        scanAnimator = null;
        try { ui.removeCallbacksAndMessages(null); } catch (Throwable ignored) {}
    }

    private int dp(int v) { return UiKit.dp(this, v); }
}
