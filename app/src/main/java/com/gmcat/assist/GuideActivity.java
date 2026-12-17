package com.gmcat.assist;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 功能板块独立引导：只在第一次进入该板块时展示。
 *
 * <p>通过 {@link #EXTRA_KEY} 区分板块（shoot / scan）。
 * 内容主要是「这个功能怎么用」，拍照识别板块顺带引导填 API Key。
 */
public class GuideActivity extends Activity {

    public static final String EXTRA_KEY = "guide_key";
    public static final String KEY_SHOOT = "shoot";
    public static final String KEY_SCAN = "scan";

    private String key;
    private int step;

    private TextView tvTitle;
    private TextView tvCount;
    private TextView tvBig;
    private TextView tvBody;
    private LinearLayout boxApiKey;
    private EditText etBaseUrl;
    private EditText etApiKey;
    private EditText etModel;
    private TextView tvDeepseekLink;
    private Button btnPrev;
    private Button btnNext;

    private String[] titles;
    private String[] bigs;
    private String[] bodies;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_guide);

        key = getIntent().getStringExtra(EXTRA_KEY);
        if (key == null) {
            key = KEY_SHOOT;
        }

        bindViews();
        setupContent();
        bindClicks();
        render();
    }

    private void bindViews() {
        tvTitle = findViewById(R.id.tvGuideTitle);
        tvCount = findViewById(R.id.tvGuideCount);
        tvBig = findViewById(R.id.tvGuideBig);
        tvBody = findViewById(R.id.tvGuideBody);
        boxApiKey = findViewById(R.id.boxApiKey);
        etBaseUrl = findViewById(R.id.etGuideBaseUrl);
        etApiKey = findViewById(R.id.etGuideApiKey);
        etModel = findViewById(R.id.etGuideModel);
        tvDeepseekLink = findViewById(R.id.tvDeepseekLink);
        btnPrev = findViewById(R.id.btnGuidePrev);
        btnNext = findViewById(R.id.btnGuideNext);

        // 没配过 Key 时，预填 DeepSeek 的地址（引导里给的也是它的申请链接）
        if (Prefs.apiKey(this).isEmpty()) {
            etBaseUrl.setText("https://api.deepseek.com/v1");
        } else {
            etBaseUrl.setText(Prefs.baseUrl(this));
        }
        etApiKey.setText(Prefs.apiKey(this));
        etModel.setText(Prefs.model(this));
    }

    private void setupContent() {
        if (KEY_SCAN.equals(key)) {
            titles = new String[]{"扫码录 SN · 怎么用"};
            bigs = new String[]{
                    "连续扫码，按设备类型分组",
                    "扫到就存，不会重复",
                    "攒够了再复制，还能按类型分",
            };
            bodies = new String[]{
                    "1. 顶部选设备类型：光猫 / FTTR / 机顶盒 / 摄像头……\n"
                            + "2. 把镜头对准标签上的二维码或条形码，扫到自动加入\n"
                            + "3. 扫到的 SN 会归到你选中的那个类型下面",
                    "· 同一条 1.2 秒内只记一次，镜头怼着标签也不会狂加\n"
                            + "· 已经在列表里的会提示「重复，已跳过」\n"
                            + "· 条形码扫不出来的，在下方输入框手打，按键盘上的完成/回车保存\n"
                            + "· 扫到会震动一下，不用一直盯着屏幕",
                    "· 右边「复制本类」只复制所选的这一类（纯 SN，一行一个）\n"
                            + "· 底部「复制全部」会把类型名当分割线，把所有类拼在一起\n"
                            + "· 每条右侧可以单独删除；交完货可以点「清空」\n"
                            + "· 记录会保存，切出去接个电话回来还在",
            };
        } else {
            titles = new String[]{"光猫拍照识别 · 怎么用"};
            bigs = new String[]{
                    "拍一张标签，读出路数",
                    "先配好识别接口",
                    "读出来之后能干什么",
            };
            bodies = new String[]{
                    "1. 点首页左上的「光猫拍照识别」\n"
                            + "2. 把光猫背面或侧面的标签拍满画面，字要清楚\n"
                            + "3. 自动读出：5G / 2.4G 无线名称和密码、后台地址/账号/密码、SN、型号\n"
                            + "· 读出来的字段都能直接改，改完可以一键复制或直接连接 WiFi",
                    "第一次用会需要填写 API Key 和模型名。\n"
                            + "下面填好就能用（也可以稍后点右上角「设置」补）。",
                    "· 5G / 2.4G 卡片显示名称和密码，点「连接」直接连 WiFi\n"
                            + "· 顶部「进后台」和「测试网速」：唤起浏览器打开后台与测速页\n"
                            + "· 设备信息卡：SN、MAC、型号，以及三家运营商默认超级密码（可复制）\n"
                            + "· 5.8G / 2.4G 两个频段都能切换，默认选没见过的那个",
            };
        }
    }

    private void bindClicks() {
        btnPrev.setOnClickListener(v -> {
            if (step > 0) {
                step--;
                render();
            }
        });

        btnNext.setOnClickListener(v -> {
            if (step >= titles.length - 1) {
                // 引导看完，标记已看过，把结果回传给调用方继续执行
                Prefs.setGuideSeen(this, key);
                setResult(RESULT_OK);
                finish();
                return;
            }
            if (KEY_SHOOT.equals(key) && step == 1) {
                if (!saveApiForm()) {
                    return;
                }
            }
            step++;
            render();
        });

        tvDeepseekLink.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://platform.deepseek.com")));
            } catch (Exception e) {
                Toast.makeText(this, "没有可用浏览器，请手动访问 platform.deepseek.com",
                        Toast.LENGTH_LONG).show();
            }
        });
        tvDeepseekLink.setPaintFlags(tvDeepseekLink.getPaintFlags()
                | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
    }

    /** 拍照引导第二步填接口，保存成功返回 true。 */
    private boolean saveApiForm() {
        String base = etBaseUrl.getText().toString().trim();
        String apiKey = etApiKey.getText().toString().trim();
        String model = etModel.getText().toString().trim();

        if (base.isEmpty()) {
            base = "https://api.deepseek.com/v1";
        }
        if (apiKey.isEmpty() || model.isEmpty()) {
            // 没填就跳过，不强制
            return true;
        }
        if (!base.startsWith("http")) {
            base = "https://" + base;
        }
        Prefs.save(this, base, apiKey, model, Prefs.speedUrl(this));
        Toast.makeText(this, "已保存，可以开始拍照了", Toast.LENGTH_SHORT).show();
        return true;
    }

    private void render() {
        tvTitle.setText(titles[0]);
        tvCount.setText((step + 1) + " / " + titles.length);
        tvBig.setText(bigs[step]);
        tvBody.setText(bodies[step]);

        // 只有「拍照识别」第 2 步（接口配置）才显示配置区
        boolean showApi = KEY_SHOOT.equals(key) && step == 1;
        boxApiKey.setVisibility(showApi ? View.VISIBLE : View.GONE);

        btnPrev.setVisibility(step == 0 ? View.INVISIBLE : View.VISIBLE);
        btnNext.setText(step >= titles.length - 1 ? "知道了，开始用" : "下一步");
    }
}
