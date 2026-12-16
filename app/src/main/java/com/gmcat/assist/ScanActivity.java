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
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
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
 * 连续扫码录 SN，按设备类型分组。
 *
 * <p>顶部选类型，扫到的 SN 归到该类型下；列表按类型分组显示，每组可单独复制，
 * 底部「复制全部」按类型拼接，类型名就是分割线。
 */
public class ScanActivity extends AppCompatActivity {

    private static final int REQ_CAMERA = 201;
    /** 同一个码在几毫秒内不重复入列，防止镜头对着标签时疯狂连加。 */
    private static final long DEDUP_MS = 1200;

    private PreviewView previewView;
    private TextView tvScanHint;
    private TextView tvLastHit;
    private TextView tvCount;
    private TextView tvTitle;
    private TextView tvModeHint;
    private TextView btnBack;
    private EditText etManual;
    private Button btnAddManual;
    private Button btnClear;
    private Button btnCopyAll;
    private ListView list;
    private LinearLayout chipBox;

    private final List<SnStore.Group> groups = new ArrayList<>();
    private String activeGroup;
    private RowAdapter adapter;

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

        groups.addAll(SnStore.load(this));
        activeGroup = SnStore.activeGroup(this);

        buildChips();
        adapter = new RowAdapter();
        list.setAdapter(adapter);
        refreshAll();
        updateModeHint();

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
        tvTitle = findViewById(R.id.tvTitle);
        tvModeHint = findViewById(R.id.tvModeHint);
        btnBack = findViewById(R.id.btnBack);
        etManual = findViewById(R.id.etManual);
        btnAddManual = findViewById(R.id.btnAddManual);
        btnClear = findViewById(R.id.btnClear);
        btnCopyAll = findViewById(R.id.btnCopyAll);
        list = findViewById(R.id.list);
        chipBox = findViewById(R.id.chipBox);
    }

    private void bindClicks() {
        btnBack.setOnClickListener(v -> finish());
        btnAddManual.setOnClickListener(v -> addManual());
        btnClear.setOnClickListener(v -> confirmClear());
        btnCopyAll.setOnClickListener(v -> copyAll());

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

    // ---------------- 类型选择 ----------------

    private void buildChips() {
        chipBox.removeAllViews();

        List<String> names = SnStore.defaultGroupNames();
        for (SnStore.Group g : groups) {
            if (!names.contains(g.name)) {
                names.add(g.name);
            }
        }

        for (final String name : names) {
            TextView chip = new TextView(this);
            int count = countOf(name);
            chip.setText(count > 0 ? name + " " + count : name);
            chip.setTextSize(13);
            chip.setPadding(dp(13), dp(7), dp(13), dp(7));
            chip.setOnClickListener(v -> selectGroup(name));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(7);
            chip.setLayoutParams(lp);
            chipBox.addView(chip);
            applyChipStyle(chip, name.equals(activeGroup));
        }

        // 「＋」自定义类型
        TextView add = new TextView(this);
        add.setText("＋");
        add.setTextSize(15);
        add.setPadding(dp(13), dp(5), dp(13), dp(5));
        add.setBackgroundResource(R.drawable.bg_chip_off);
        add.setTextColor(getColor(R.color.brand));
        add.setOnClickListener(v -> promptNewGroup());
        chipBox.addView(add);
    }

    private void applyChipStyle(TextView chip, boolean on) {
        chip.setBackgroundResource(on ? R.drawable.bg_chip_on : R.drawable.bg_chip_off);
        chip.setTextColor(getColor(on ? R.color.brand : R.color.text_secondary));
        chip.setTypeface(null, on ? android.graphics.Typeface.BOLD
                : android.graphics.Typeface.NORMAL);
    }

    private void selectGroup(String name) {
        activeGroup = name;
        SnStore.setActiveGroup(this, name);
        buildChips();
        updateModeHint();
    }

    /** 提示当前类型采用哪种筛选模式，避免用户困惑于行为差异。 */
    private void updateModeHint() {
        if (tvModeHint == null) {
            return;
        }
        if (SnRules.needsStbFilter(activeGroup)) {
            tvModeHint.setText("「" + activeGroup + "」：只录 STB ID，标签上其他码自动忽略");
        } else if (SnRules.needsOntSnFilter(activeGroup)) {
            tvModeHint.setText("「" + activeGroup + "」：只录 SN（HWTC / ZTEG / FHTT 等厂商前缀）");
        } else {
            tvModeHint.setText("「" + activeGroup + "」：新扫到的会归到这个类型");
        }
    }

    private void promptNewGroup() {
        final EditText input = new EditText(this);
        input.setHint("例如：智能音箱");
        input.setTextSize(15);
        input.setPadding(dp(16), dp(12), dp(16), dp(12));
        new AlertDialog.Builder(this)
                .setTitle("新增设备类型")
                .setView(input)
                .setPositiveButton("添加", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (TextUtils.isEmpty(name)) {
                        return;
                    }
                    SnStore.findOrCreate(groups, name);
                    SnStore.save(this, groups);
                    selectGroup(name);
                    adapter.notifyDataSetChanged();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private int countOf(String name) {
        for (SnStore.Group g : groups) {
            if (g.name.equals(name)) {
                return g.items.size();
            }
        }
        return 0;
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

        // 相机默认给的分辨率可能偏低，细长的一维码（如 33 位 STB ID）会解不出来。
        // ML Kit 要求条码最小单元至少 2 像素宽，所以往高分辨率要。
        ImageAnalysis analysis = new ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setTargetResolution(new android.util.Size(1280, 720))
                .build();
        analysis.setAnalyzer(analyzer, this::analyzeFrame);

        try {
            cameraProvider.unbindAll();
            cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA,
                    preview, analysis);
            tvScanHint.setText("对准二维码或条形码");
            ui.postDelayed(() -> {
                if (tvScanHint != null
                        && "对准二维码或条形码".contentEquals(tvScanHint.getText())) {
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
                    if (barcodes.isEmpty()) {
                        return;
                    }
                    // 机顶盒标签上并排四个条码，全部都会被解出来。
                    // 不能取第一个（顺序不保证），要收集全部再按格式挑。
                    String[] all = new String[barcodes.size()];
                    for (int i = 0; i < barcodes.size(); i++) {
                        String v = barcodes.get(i).getRawValue();
                        all[i] = v == null ? "" : v.trim();
                    }
                    onBarcodesRead(all);
                })
                .addOnCompleteListener(t -> proxy.close());
    }

    /**
     * 一批候选里挑出该录的那个。
     *
     * <p>三种模式，按当前选中的类型决定：
     * <ul>
     *   <li>机顶盒类：只认 STB ID（33 位、0033 开头）；</li>
     *   <li>光猫 / FTTR：只认光猫 SN（HWTC / 48575443 开头）；</li>
     *   <li>其他：取第一个非空码（标签通常只有一个）。</li>
     * </ul>
     */
    private void onBarcodesRead(final String[] candidates) {
        ui.post(() -> {
            boolean stbMode = SnRules.needsStbFilter(activeGroup);
            boolean ontMode = SnRules.needsOntSnFilter(activeGroup);

            String picked;
            int ignored = 0;
            if (stbMode) {
                picked = SnRules.pickBest(candidates);
                if (picked == null) {
                    notifyNoMatch(candidates, "STB ID");
                    return;
                }
                for (String c : candidates) {
                    if (!c.isEmpty() && !c.equals(picked)) {
                        ignored++;
                    }
                }
            } else if (ontMode) {
                picked = SnRules.pickOntSn(candidates);
                boolean unverified = false;
                if (picked == null) {
                    // 没有命中已知厂商前缀。可能是新厂商，也可能扫到了别的码。
                    // 兜底收一个「最像 SN」的，并明确告诉用户这个没经过校验。
                    picked = SnRules.pickUnknownLikeSn(candidates);
                    if (picked == null) {
                        notifyNoMatch(candidates, "光猫 SN");
                        return;
                    }
                    unverified = true;
                }
                for (String c : candidates) {
                    if (!c.isEmpty() && !c.equals(picked)) {
                        ignored++;
                    }
                }
                if (unverified) {
                    showHit(picked, "未识别的厂商前缀，已先收下，请确认标签");
                }
            } else {
                picked = "";
                for (String c : candidates) {
                    if (!c.isEmpty()) {
                        picked = c;
                        break;
                    }
                }
                if (picked.isEmpty()) {
                    return;
                }
            }

            long now = System.currentTimeMillis();
            if (picked.equals(lastValue) && now - lastHitAt < DEDUP_MS) {
                return;
            }
            lastValue = picked;
            lastHitAt = now;

            addValue(picked, true, ignored);
        });
    }

    /** 画面里有码但都不符合当前类型的规则时，告诉用户看到了什么、该对准哪个。 */
    private void notifyNoMatch(String[] candidates, String want) {
        String first = "";
        int seen = 0;
        for (String c : candidates) {
            if (c.isEmpty()) {
                continue;
            }
            if (first.isEmpty()) {
                first = c;
            }
            seen++;
        }
        if (first.isEmpty()) {
            return;
        }
        SnRules.Kind k = SnRules.classify(first);
        showHit("已忽略 " + seen + " 个码（" + SnRules.label(k) + "）",
                "不是" + want + "，请对准对应的条码");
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
        addValue(value, fromCamera, 0);
    }

    private void addValue(String value, boolean fromCamera, int ignoredOthers) {
        if (TextUtils.isEmpty(value)) {
            return;
        }
        String existsIn = SnStore.groupOf(groups, value);
        if (existsIn != null) {
            toast("已在「" + existsIn + "」里，跳过");
            showHit(value, "重复，已跳过");
            return;
        }

        SnStore.Group g = SnStore.findOrCreate(groups, activeGroup);
        g.items.add(value);
        SnStore.save(this, groups);

        adapter.notifyDataSetChanged();
        scrollToGroup(activeGroup);
        refreshAll();

        String tag = "已加入「" + activeGroup + "」";
        if (ignoredOthers > 0) {
            tag += "，忽略另外 " + ignoredOthers + " 个码";
        }
        showHit(value, tag);

        if (fromCamera) {
            haptic();
        }
    }

    private void scrollToGroup(String name) {
        int pos = adapter.positionOfGroup(name);
        if (pos >= 0) {
            list.setSelection(pos);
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

    private void refreshAll() {
        int total = SnStore.totalCount(groups);
        tvCount.setText(total + " 条");
        btnClear.setEnabled(total > 0);
        btnCopyAll.setEnabled(total > 0);
        btnCopyAll.setText(total > 0 ? "复制全部（" + total + "）" : "复制全部");
    }

    private void removeAt(SnStore.Group g, int index) {
        if (index < 0 || index >= g.items.size()) {
            return;
        }
        g.items.remove(index);
        SnStore.save(this, groups);
        adapter.notifyDataSetChanged();
        refreshAll();
        buildChips();
    }

    // ---------------- 复制与清空 ----------------

    private void copyGroup(SnStore.Group g) {
        if (g.items.isEmpty()) {
            toast("「" + g.name + "」还没有 SN");
            return;
        }
        copy(SnStore.textOf(g));
        toast("已复制「" + g.name + "」" + g.items.size() + " 条");
    }

    private void copyAll() {
        int total = SnStore.totalCount(groups);
        if (total == 0) {
            toast("还没有录入");
            return;
        }
        copy(SnStore.textAll(groups));
        toast("已复制 " + total + " 条，去微信粘贴吧");
    }

    private void copy(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("sn", text));
        }
    }

    private void confirmClear() {
        int total = SnStore.totalCount(groups);
        if (total == 0) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("清空列表")
                .setMessage("会清掉全部 " + total + " 条。如果还没复制，先复制一下。")
                .setPositiveButton("清空", (d, w) -> {
                    for (SnStore.Group g : groups) {
                        g.items.clear();
                    }
                    SnStore.save(this, groups);
                    adapter.notifyDataSetChanged();
                    refreshAll();
                    buildChips();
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

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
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

    // ---------------- 列表适配 ----------------

    private static final int TYPE_HEADER = 0;
    private static final int TYPE_ITEM = 1;

    /** 扁平的「组标题 / SN 行」序列，空组不显示。 */
    private static class Row {
        SnStore.Group group;
        int index;   // >=0 表示 SN 行，-1 表示组标题
    }

    private class RowAdapter extends BaseAdapter {

        private final List<Row> rows = new ArrayList<>();

        RowAdapter() {
            rebuild();
        }

        void rebuild() {
            rows.clear();
            for (SnStore.Group g : groups) {
                if (g.items.isEmpty()) {
                    continue;
                }
                Row h = new Row();
                h.group = g;
                h.index = -1;
                rows.add(h);
                for (int i = 0; i < g.items.size(); i++) {
                    Row r = new Row();
                    r.group = g;
                    r.index = i;
                    rows.add(r);
                }
            }
        }

        @Override
        public void notifyDataSetChanged() {
            rebuild();
            super.notifyDataSetChanged();
        }

        int positionOfGroup(String name) {
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i).index == -1 && rows.get(i).group.name.equals(name)) {
                    return i;
                }
            }
            return -1;
        }

        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Object getItem(int position) {
            return rows.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position).index == -1 ? TYPE_HEADER : TYPE_ITEM;
        }

        @Override
        public boolean isEnabled(int position) {
            return false;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Row row = rows.get(position);
            if (row.index == -1) {
                View v = convertView;
                if (v == null || v.findViewById(R.id.tvGroupName) == null) {
                    v = getLayoutInflater().inflate(R.layout.item_group_header, parent, false);
                }
                TextView name = v.findViewById(R.id.tvGroupName);
                TextView count = v.findViewById(R.id.tvGroupCount);
                TextView copy = v.findViewById(R.id.tvCopyGroup);

                name.setText(row.group.name);
                count.setText("共 " + row.group.items.size() + " 条");
                copy.setOnClickListener(x -> copyGroup(row.group));
                return v;
            }

            View v = convertView;
            if (v == null || v.findViewById(R.id.tvValue) == null) {
                v = getLayoutInflater().inflate(R.layout.item_scan, parent, false);
            }
            TextView idx = v.findViewById(R.id.tvIndex);
            TextView value = v.findViewById(R.id.tvValue);
            TextView del = v.findViewById(R.id.tvDel);

            idx.setText(String.valueOf(row.index + 1));
            value.setText(row.group.items.get(row.index));
            final SnStore.Group g = row.group;
            final int i = row.index;
            del.setOnClickListener(x -> removeAt(g, i));
            return v;
        }
    }
}
