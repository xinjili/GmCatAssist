package com.gmcat.assist;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScannerOptions;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.common.InputImage;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 扫光猫零配置二维码，解析成 {@link VisionClient.Result} 回传给 MainActivity。
 *
 * <p>扫到之后把结果通过 setResult 回传（EXTRA_RESULT 里放的是序列化字段），
 * MainActivity 收到就直接走展示流程，和拍照识别完全一致。
 */
public class QrScanActivity extends AppCompatActivity {

    private static final int REQ_CAMERA = 301;

    public static final String EXTRA_SSID = "ssid";
    public static final String EXTRA_PWD = "pwd";
    public static final String EXTRA_USER = "user";
    public static final String EXTRA_USERPWD = "userpwd";
    public static final String EXTRA_SN = "sn";
    public static final String EXTRA_IP = "ip";
    public static final String EXTRA_MODEL = "model";
    public static final String EXTRA_MAC = "mac";
    public static final String EXTRA_EXTRA = "extra";

    private PreviewView preview;
    private TextView tvHint;
    private TextView tvResult;

    private ProcessCameraProvider cameraProvider;
    private BarcodeScanner scanner;
    private ExecutorService analyzer;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean handled = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_qr_scan);

        findViewById(R.id.btnQrBack).setOnClickListener(v -> finish());
        preview = findViewById(R.id.qrPreview);
        tvHint = findViewById(R.id.tvQrHint);
        tvResult = findViewById(R.id.tvQrResult);

        View box = findViewById(R.id.qrPreviewBox);
        if (box != null) {
            box.setClipToOutline(true);
        }

        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            tvHint.setText("需要相机权限才能扫码");
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
        }
    }

    private void startCamera() {
        BarcodeScannerOptions opts = new BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build();
        scanner = BarcodeScanning.getClient(opts);
        analyzer = Executors.newSingleThreadExecutor();

        final ListenableFuture<ProcessCameraProvider> future =
                ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                cameraProvider = future.get();
                Preview p = new Preview.Builder().build();
                p.setSurfaceProvider(preview.getSurfaceProvider());
                ImageAnalysis analysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setTargetResolution(new android.util.Size(1280, 720))
                        .build();
                analysis.setAnalyzer(analyzer, this::analyze);

                cameraProvider.unbindAll();
                cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA,
                        p, analysis);
                tvHint.setText("对准标签上的零配置二维码");
                ui.postDelayed(() -> {
                    if (tvHint != null && !handled
                            && "对准标签上的零配置二维码".contentEquals(tvHint.getText())) {
                        tvHint.setVisibility(View.GONE);
                    }
                }, 2000);
            } catch (Exception e) {
                tvHint.setText("相机启动失败：" + e.getMessage());
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void analyze(@NonNull ImageProxy proxy) {
        if (proxy.getImage() == null || scanner == null || handled) {
            proxy.close();
            return;
        }
        InputImage image;
        try {
            image = InputImage.fromMediaImage(proxy.getImage(),
                    proxy.getImageInfo().getRotationDegrees());
        } catch (Exception e) {
            proxy.close();
            return;
        }

        scanner.process(image)
                .addOnSuccessListener(barcodes -> {
                    if (handled) {
                        return;
                    }
                    for (Barcode b : barcodes) {
                        String v = b.getRawValue();
                        if (v == null || v.trim().isEmpty()) {
                            continue;
                        }
                        ZeroConfigQr q = ZeroConfigQr.parse(v);
                        if (q != null) {
                            onParsed(q);
                            return;
                        }
                        // 解出来了但不是零配置码（比如普通网址/说明码）
                        showNotZero(v);
                    }
                })
                .addOnCompleteListener(t -> proxy.close());
    }

    private void showNotZero(final String raw) {
        ui.post(() -> {
            if (handled) {
                return;
            }
            tvResult.setVisibility(View.VISIBLE);
            tvResult.setText("扫到的不是零配置二维码：\n" + shorten(raw));
        });
    }

    private static String shorten(String s) {
        return s.length() > 80 ? s.substring(0, 80) + "…" : s;
    }

    private void onParsed(ZeroConfigQr q) {
        if (handled) {
            return;
        }
        handled = true;
        if (!q.usable()) {
            // 有内容但缺 wifi 名/密码：仍回传，界面会按实际情况展示
        }

        VisionClient.Result r = q.toResult();

        Intent data = new Intent();
        data.putExtra(EXTRA_SSID, r.ssid24g);
        data.putExtra(EXTRA_PWD, r.pwd24g);
        data.putExtra(EXTRA_USER, r.adminUser);
        data.putExtra(EXTRA_USERPWD, r.adminPassword);
        data.putExtra(EXTRA_SN, r.sn);
        data.putExtra(EXTRA_IP, r.adminUrl);
        data.putExtra(EXTRA_MODEL, r.model);
        data.putExtra(EXTRA_MAC, r.mac);
        data.putExtra(EXTRA_EXTRA, r.extra);

        ui.post(() -> {
            Toast.makeText(this, "扫到了，正在读取信息", Toast.LENGTH_SHORT).show();
            setResult(RESULT_OK, data);
            finish();
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_CAMERA) {
            return;
        }
        if (grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            tvHint.setVisibility(View.VISIBLE);
            tvHint.setText("没有相机权限，可以返回后点拍照识别");
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
        }
        if (scanner != null) {
            scanner.close();
            scanner = null;
        }
        if (analyzer != null) {
            analyzer.shutdownNow();
            analyzer = null;
        }
    }
}
