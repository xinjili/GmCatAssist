package com.gmcat.assist;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 连续扫码录 SN。
 *
 * <p>扫到即存，同一条不会重复入列；条形码扫不出的可以手输，回车保存。
 * 攒够后一次性复制成每行一个的纯文本。
 */
public class ScanActivity extends AppCompatActivity {

    private static final int REQ_CAMERA = 201;
    /** 同一个码在几毫秒内不重复入列，防止镜头对着标签时疯狂连加。 */
    private static final long DEDUP_MS = 1200;

    private PreviewView previewView;
    private TextView tvScanHint;
    private TextView tvLastHit;
    private TextView tvCount;
    private TextView btnBack;
    private EditText etManual;
    private Button btnAddManual;
    private Button btnClear;
    private Button btnCopyAll;
    private ListView list;

    private final List<String> items = new ArrayList<>();
    private ItemAdapter adapter;

    private ProcessCameraProvider cameraProvider;
    private BarcodeScanner scanner;
    private ExecutorService analyzer;

    private String lastValue = "";
    private long lastHitAt = 0;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_scan);

        bindViews();
        bindClicks();

        adapter = new ItemAdapter();
        list.setAdapter(adapter);
        refreshCount();

        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            tvScanHint.setText("需要相机权限才能扫码");
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
        }
    }

    private void bindViews() {
        previewView = findViewById(R.id.previewView);
        tvScanHint = findViewById(R.id.tvScanHint);
        tvLastHit = findViewById(R.id.tvLastHit);
        tvCount = findViewById(R.id.tvCount);
        btnBack = findViewById(R.id.btnBack);
        etManual = findViewById(R.id.etManual);
        btnAddManual = findViewById(R.id.btnAddManual);
        btnClear = findViewById(R.id.btnClear);
        btnCopyAll = findViewById(R.id.btnCopyAll);
        list = findViewById(R.id.list);
    }

    private void bindClicks() {
        btnBack.setOnClickListener(v -> finish());
        btnAddManual.setOnClickListener(v -> addManual());
        btnClear.setOnClickListener(v -> confirmClear());
        btnCopyAll.setOnClickListener(v -> copyAll());

        // 手输框回车即保存，方便连打
        etManual.setOnEditorActionListener((v, actionId, event) -> {
            boolean enter = actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN);
            if (enter) {
                addManual();
                return true;
            }
            return false;
        });
    }

    // ---------------- 相机与识别 ----------------

    private void startCamera() {
        BarcodeScannerOptions opts = new BarcodeScannerOptions.Builder()
                .setBarcodeFormats(
                        Barcode.FORMAT_QR_CODE,
                        Barcode.FORMAT_CODE_128,
                        Barcode.FORMAT_CODE_39,
                        Barcode.FORMAT_CODE_93,
                        Barcode.FORMAT_EAN_13,
                        Barcode.FORMAT_EAN_8,
                        Barcode.FORMAT_UPC_A,
                        Barcode.FORMAT_UPC_E,
                        Barcode.FORMAT_ITF,
                        Barcode.FORMAT_CODABAR,
                        Barcode.FORMAT_DATA_MATRIX,
                        Barcode.FORMAT_PDF417,
                        Barcode.FORMAT_AZTEC)
                .build();
        scanner = BarcodeScanning.getClient(opts);
        analyzer = Executors.newSingleThreadExecutor();

        final ListenableFuture<ProcessCameraProvider> future =
                ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                cameraProvider = future.get();
                bindUseCases();
            } catch (Exception e) {
                tvScanHint.setText("相机启动失败：" + e.getMessage()
                        + "\n可以先用下方输入框手动录入");
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void bindUseCases() {
        if (cameraProvider == null) {
            return;
        }
        Preview preview = new Preview.Builder().build();
        preview.setSurfaceProvider(previewView.getSurfaceProvider());

        ImageAnalysis analysis = new ImageAnalysis.Builder()
                // 只取最新帧，识别跟不上时丢旧帧，不会越积越卡
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build();
        analysis.setAnalyzer(analyzer, this::analyzeFrame);

        try {
            cameraProvider.unbindAll();
            cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA,
                    preview, analysis);
            tvScanHint.setText("对准二维码或条形码");
            ui.postDelayed(() -> {
                if (tvScanHint != null && "对准二维码或条形码".contentEquals(tvScanHint.getText())) {
                    tvScanHint.setVisibility(View.GONE);
                }
            }, 2000);
        } catch (Exception e) {
            tvScanHint.setText("相机不可用：" + e.getMessage()
                    + "\n可以先用下方输入框手动录入");
        }
    }

    private void analyzeFrame(@NonNull ImageProxy proxy) {
        if (proxy.getImage() == null || scanner == null) {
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
                    for (Barcode b : barcodes) {
                        String v = b.getRawValue();
                        if (v != null && !v.trim().isEmpty()) {
                            onBarcodeRead(v);
                            break;
                        }
                    }
                })
                .addOnCompleteListener(t -> proxy.close());
    }

    /** 识别回调可能在后台线程，统一切回主线程处理。 */
    private void onBarcodeRead(String raw) {
        final String value = raw.trim();
        ui.post(() -> {
            long now = System.currentTimeMillis();
            if (value.equals(lastValue) && now - lastHitAt < DEDUP_MS) {
                return;
            }
            lastValue = value;
            lastHitAt = now;
            addValue(value, true);
        });
    }

    // ---------------- 录入 ----------------

    private void addManual() {
        String v = etManual.getText().toString().trim();
        if (v.isEmpty()) {
            return;
        }
        addValue(v, false);
        etManual.setText("");
        etManual.requestFocus();
    }

    private void addValue(String value, boolean fromCamera) {
        if (TextUtils.isEmpty(value)) {
            return;
        }
        if (items.contains(value)) {
            toast("已在列表里，跳过");
            showHit(value, "重复，已跳过");
            return;
        }
        items.add(value);
        adapter.notifyDataSetChanged();
        list.setSelection(items.size() - 1);
        refreshCount();
        showHit(value, fromCamera ? "已加入" : "已手动加入");
        if (fromCamera) {
            haptic();
        }
    }

    private void showHit(String value, String tag) {
        tvLastHit.setVisibility(View.VISIBLE);
        tvLastHit.setText(tag + "：" + value);
        ui.removeCallbacks(hideHit);
        ui.postDelayed(hideHit, 1800);
    }

    private final Runnable hideHit = () -> {
        if (tvLastHit != null) {
            tvLastHit.setVisibility(View.GONE);
        }
    };

    private void refreshCount() {
        tvCount.setText(items.size() + " 条");
        btnClear.setEnabled(!items.isEmpty());
        btnCopyAll.setEnabled(!items.isEmpty());
        btnCopyAll.setText(items.isEmpty() ? "复制全部" : "复制全部（" + items.size() + "）");
    }

    private void removeAt(int index) {
        if (index < 0 || index >= items.size()) {
            return;
        }
        items.remove(index);
        adapter.notifyDataSetChanged();
        refreshCount();
    }

    // ---------------- 复制与清空 ----------------

    private void copyAll() {
        if (items.isEmpty()) {
            toast("还没有录入");
            return;
        }
        // 需求就是每行一个，末尾不加空行
        String text = TextUtils.join("\n", items);
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("sn", text));
        }
        toast("已复制 " + items.size() + " 条，去微信粘贴吧");
    }

    private void confirmClear() {
        if (items.isEmpty()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("清空列表")
                .setMessage("会清掉已录入的 " + items.size() + " 条。如果还没复制，先复制一下。")
                .setPositiveButton("清空", (d, w) -> {
                    items.clear();
                    adapter.notifyDataSetChanged();
                    refreshCount();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------------- 权限 ----------------

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_CAMERA) {
            return;
        }
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (granted) {
            startCamera();
        } else {
            tvScanHint.setVisibility(View.VISIBLE);
            tvScanHint.setText("没有相机权限，扫码不可用\n下方输入框仍可手动录入");
            toast("可以手动录入 SN");
        }
    }

    // ---------------- 其他 ----------------

    private void haptic() {
        try {
            android.os.Vibrator vib = (android.os.Vibrator)
                    getSystemService(Context.VIBRATOR_SERVICE);
            if (vib != null && vib.hasVibrator()) {
                vib.vibrate(35);
            }
        } catch (Exception ignore) {
            // 没有振动就算了
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacks(hideHit);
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

    private class ItemAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, android.view.ViewGroup parent) {
            View v = convertView;
            if (v == null) {
                v = getLayoutInflater().inflate(R.layout.item_scan, parent, false);
            }
            TextView tvIndex = v.findViewById(R.id.tvIndex);
            TextView tvValue = v.findViewById(R.id.tvValue);
            TextView tvDel = v.findViewById(R.id.tvDel);

            tvIndex.setText(String.valueOf(position + 1));
            tvValue.setText(items.get(position));
            final int idx = position;
            tvDel.setOnClickListener(x -> removeAt(idx));
            return v;
        }
    }
}
