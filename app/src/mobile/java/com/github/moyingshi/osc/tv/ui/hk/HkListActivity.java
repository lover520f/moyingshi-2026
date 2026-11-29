package com.github.moyingshi.osc.tv.ui.hk;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuItem;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.viewbinding.ViewBinding;

import com.github.catvod.crawler.SpiderDebug;
import com.github.moyingshi.osc.tv.App;
import com.github.moyingshi.osc.tv.R;
import com.github.moyingshi.osc.tv.api.hk.HkJsRuntime;
import com.github.moyingshi.osc.tv.api.hk.HkRule;
import com.github.moyingshi.osc.tv.api.hk.HkRuleDialogs;
import com.github.moyingshi.osc.tv.databinding.ActivityHkListBinding;
import com.github.moyingshi.osc.tv.ui.base.BaseActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 海阔小程序列表宿主，第 1 步。
 * <p>
 * 等价于 APK 的 HkListActivity（未混淆，1,660+ 行）的宿主部分：
 * 静态 starter C1（本类写作 start）+ onCreate 读规则 JSON + 挂列表 Fragment。
 * 列表渲染/分类 Tab/分页/卡片点击/长按菜单的本体在 APK 里是 fy1 Fragment；
 * 本步只做其最小等价 HkListFragment（列表 + 分页 + 卡片点击分流）。
 * <p>
 * &gt;200KB 的规则走 MD5 + hk_temp_rule.txt（大规则不直接放 Intent extra），
 * 与 APK 的 C1/onCreate 逻辑一致；进程内另有静态 S/RULE_JSON 做同 MD5 的快速交接。
 */
public class HkListActivity extends BaseActivity {

    private static final String TEMP_RULE_FILE = "hk_temp_rule.txt";
    /** 200KB 上限（APK 的 C1 阈值）。 */
    private static final int MAX_INLINE_RULE_BYTES = 200 * 1024;

    /** 静态交接：最近一次大规则的 MD5 与 JSON（进程内快速通道）。 */
    private static String S;
    private static String RULE_JSON;

    private ActivityHkListBinding mBinding;
    private HkRule rule;
    private String ruleJson;
    private String title;
    private boolean listHost;

    /** 工具栏菜单项（第 2 步：导入/管理规则入口，程序化加项，不新增 menu 资源）。 */
    private static final int MENU_IMPORT_RULE = 1001;
    private static final int MENU_MANAGE_RULES = 1002;
    /** 第 2 步第 3 件：规则内搜索入口（仅当前规则 hasSearch() 为真时显示）。 */
    private static final int MENU_SEARCH = 1003;

    /** 待导出的规则（导出文件选择器回调用）。 */
    private HkRule pendingExportRule;

    /** 打开一条规则进卡片页（对话框的 opener，复用本类 start）。 */
    private final HkRuleDialogs.Opener hkOpener = rule -> start(this, rule, rule.title());

    /** 导入文件选择器（ModuleActivity 的 launcher 写法）：.json/.hk 当文本，.hkzip 当压缩包。 */
    private final ActivityResultLauncher<Intent> importFileLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getData() == null || result.getData().getData() == null) return;
                HkRuleDialogs.importPickedFile(this, result.getData().getData(), hkOpener, null);
            });

    /** 导出文件选择器：ACTION_CREATE_DOCUMENT，写 .hkzip。 */
    private final ActivityResultLauncher<Intent> exportFileLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getData() == null || result.getData().getData() == null) return;
                if (pendingExportRule == null) return;
                HkRuleDialogs.exportPickedFile(this, pendingExportRule, result.getData().getData());
                pendingExportRule = null;
            });

    /** C1 等价：规则 JSON + title / listHost / hkAutoPage extras。 */
    public static void start(Context context, HkRule rule, String title) {
        start(context, rule, title, false);
    }

    public static void start(Context context, HkRule rule, String title, boolean listHost) {
        if (context == null || rule == null) return;
        String json = rule.toJson();
        Intent intent = new Intent(context, HkListActivity.class);
        if (TextUtils.isEmpty(title)) title = rule.title();
        intent.putExtra("title", title);
        intent.putExtra("listHost", listHost);
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_INLINE_RULE_BYTES) {
            String md5 = md5(json);
            S = md5;
            RULE_JSON = json;
            try {
                File temp = new File(App.get().getCacheDir(), TEMP_RULE_FILE);
                try (FileOutputStream out = new FileOutputStream(temp)) {
                    out.write((md5 + "\n" + json).getBytes(StandardCharsets.UTF_8));
                }
            } catch (Throwable e) {
                SpiderDebug.log("hk", "write temp rule failed: %s", e.toString());
            }
            intent.putExtra("ruleKey", md5);
        } else {
            intent.putExtra("data", json);
        }
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityHkListBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        setSupportActionBar(mBinding.toolbar);
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        ruleJson = readRuleJson(getIntent());
        if (TextUtils.isEmpty(ruleJson)) {
            finish();
            return;
        }
        rule = HkRule.fromJson(ruleJson);
        if (rule == null) {
            finish();
            return;
        }
        title = getIntent().getStringExtra("title");
        if (TextUtils.isEmpty(title)) title = rule.title();
        listHost = getIntent().getBooleanExtra("listHost", false);
        setTitle(title);
        HkListFragment fragment = HkListFragment.newInstance(ruleJson, title, listHost);
        getSupportFragmentManager().beginTransaction().replace(R.id.container, fragment, "0").commit();
    }

    @Override
    protected void initEvent() {
    }

    /** 第 2 步第 5 件：前台时登记为 showSelectOptions 弹窗的宿主 Activity。 */
    @Override
    protected void onResume() {
        super.onResume();
        HkJsRuntime.setCurrentActivity(this);
    }

    @Override
    protected void onPause() {
        HkJsRuntime.clearCurrentActivity(this);
        super.onPause();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(Menu.NONE, MENU_IMPORT_RULE, Menu.NONE, "导入规则");
        menu.add(Menu.NONE, MENU_MANAGE_RULES, Menu.NONE, "管理规则");
        if (rule != null && rule.hasSearch()) menu.add(Menu.NONE, MENU_SEARCH, Menu.NONE, "搜索");
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) onBackInvoked();
        else if (item.getItemId() == MENU_IMPORT_RULE) HkRuleDialogs.showImportDialog(this, intent -> importFileLauncher.launch(intent), hkOpener, null);
        else if (item.getItemId() == MENU_MANAGE_RULES) HkRuleDialogs.showManageDialog(this, (rule, intent) -> {
            pendingExportRule = rule;
            exportFileLauncher.launch(intent);
        }, hkOpener, null);
        else if (item.getItemId() == MENU_SEARCH) HkSearchActivity.start(this, rule);
        return super.onOptionsItemSelected(item);
    }

    /** onCreate 读规则 JSON：先 "data"，再 "ruleKey"（静态 S/RULE_JSON → hk_temp_rule.txt）。 */
    private static String readRuleJson(Intent intent) {
        if (intent == null) return null;
        String data = intent.getStringExtra("data");
        if (!TextUtils.isEmpty(data)) return data;
        String ruleKey = intent.getStringExtra("ruleKey");
        if (ruleKey != null && ruleKey.equals(S)) return RULE_JSON;
        if (ruleKey == null) return null;
        try {
            File file = new File(App.get().getCacheDir(), TEMP_RULE_FILE);
            if (!file.exists()) return null;
            String content = readFile(file);
            int newline = content.indexOf('\n');
            if (newline >= 0 && ruleKey.equals(content.substring(0, newline).trim())) {
                return content.substring(newline + 1);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String readFile(File file) throws Exception {
        try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static String md5(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] bytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Throwable e) {
            return "";
        }
    }
}
