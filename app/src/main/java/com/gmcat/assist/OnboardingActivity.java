package com.gmcat.assist;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 首次使用引导：填识别接口 → 填 Key 和模型 → 完成。
 *
 * <p>可以「跳过」，但跳过后主页会持续显示一条提醒，拍照时也会引导去补配置。
 */
public class OnboardingActivity extends Activity {

    private static final int PAGE_TOTAL = 3;

    private int step = 1;

    private TextView tvStep;
    private TextView btnSkip;
    private LinearLayout page1;
    private View page2;
    private LinearLayout page3;
    private EditText etBaseUrl;
    private EditText etApiKey;
    private EditText etModel;
    private TextView tvDoneTitle;
    private TextView tvDoneBody;
    private Button btnPrev;
    private Button btnNext;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_onboarding);

        tvStep = findViewById(R.id.tvStep);
        btnSkip = findViewById(R.id.btnSkip);
        page1 = findViewById(R.id.page1);
        page2 = findViewById(R.id.page2);
        page3 = findViewById(R.id.page3);
        etBaseUrl = findViewById(R.id.etBaseUrl);
        etApiKey = findViewById(R.id.etApiKey);
        etModel = findViewById(R.id.etModel);
        tvDoneTitle = findViewById(R.id.tvDoneTitle);
        tvDoneBody = findViewById(R.id.tvDoneBody);
        btnPrev = findViewById(R.id.btnPrev);
        btnNext = findViewById(R.id.btnNext);

        // 预填已有配置
        etBaseUrl.setText(Prefs.baseUrl(this));
        etApiKey.setText(Prefs.apiKey(this));
        etModel.setText(Prefs.model(this));

        btnPrev.setOnClickListener(v -> {
            if (step > 1) {
                step--;
                render();
            }
        });

        btnNext.setOnClickListener(v -> {
            if (step == 2) {
                if (!saveForm()) {
                    return;
                }
                Prefs.setOnboarded(this, true);
                step = 3;
                render();
            } else if (step == 3) {
                finish();
            } else {
                step = 2;
                render();
            }
        });

        btnSkip.setOnClickListener(v -> confirmSkip());

        render();
    }

    /** 校验并保存接口配置。成功返回 true。 */
    private boolean saveForm() {
        String base = etBaseUrl.getText().toString().trim();
        String key = etApiKey.getText().toString().trim();
        String model = etModel.getText().toString().trim();

        if (base.isEmpty()) {
            base = "https://ark.cn-beijing.volces.com/api/v3";
        }
        if (!base.startsWith("http")) {
            toast("接口地址要以 http:// 或 https:// 开头");
            etBaseUrl.requestFocus();
            return false;
        }
        if (key.isEmpty()) {
            toast("请填写 API Key");
            etApiKey.requestFocus();
            return false;
        }
        if (model.isEmpty()) {
            toast("请填写模型名");
            etModel.requestFocus();
            return false;
        }

        // 测速地址沿用已有值，没有就用默认
        Prefs.save(this, base, key, model, Prefs.speedUrl(this));
        return true;
    }

    private void confirmSkip() {
        new android.app.AlertDialog.Builder(this)
                .setTitle("跳过后能做什么")
                .setMessage("识别接口还没配置，以下功能暂时用不了：\n\n"
                        + "· 拍照识别光猫标签（读 SSID、密码、SN）\n\n"
                        + "已经能用的：\n"
                        + "· 扫码录 SN（不需要识别接口）\n"
                        + "· 测试网速\n"
                        + "· 进后台\n\n"
                        + "之后随时可以在主页右上角「设置」里补上。")
                .setPositiveButton("仍然跳过", (d, w) -> {
                    Prefs.setOnboarded(this, true);
                    finish();
                })
                .setNegativeButton("去填写", null)
                .show();
    }

    private void render() {
        tvStep.setText(step + " / " + PAGE_TOTAL);
        page1.setVisibility(step == 1 ? View.VISIBLE : View.GONE);
        page2.setVisibility(step == 2 ? View.VISIBLE : View.GONE);
        page3.setVisibility(step == 3 ? View.VISIBLE : View.GONE);

        btnPrev.setVisibility(step == 1 ? View.INVISIBLE : View.VISIBLE);
        btnSkip.setVisibility(step >= PAGE_TOTAL ? View.GONE : View.VISIBLE);

        if (step == 1) {
            btnNext.setText("开始配置");
        } else if (step == 2) {
            btnNext.setText("保存并继续");
        } else {
            btnNext.setText("开始使用");
            boolean ready = Prefs.ready(this);
            if (ready) {
                tvDoneTitle.setText("配置完成");
                tvDoneBody.setText("现在可以拍照识别了。\n点主页的「拍照识别」，对准光猫标签就行。");
            } else {
                tvDoneTitle.setText("已跳过配置");
                tvDoneBody.setText("拍照识别暂时用不了。\n需要时点主页右上角「设置」补上即可。\n\n"
                        + "扫码录 SN 和测试网速不受影响。");
            }
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
