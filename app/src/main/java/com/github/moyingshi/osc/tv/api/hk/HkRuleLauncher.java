package com.github.moyingshi.osc.tv.api.hk;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;

import com.github.catvod.crawler.SpiderDebug;
import com.github.moyingshi.osc.tv.App;
import com.github.moyingshi.osc.tv.utils.Notify;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 从 main 源集打开 HkListActivity 的唯一入口。
 * <p>
 * LabActivity 在 main 源集，不能直接引用 mobile 源集的 HkListActivity；
 * HkListActivity 在 mobile AndroidManifest 里没有 intent-filter，这里用显式类名
 * Intent（setClassName）打开，不给它加 intent-filter、也不把它 export 出去。
 * <p>
 * 这是 HkListActivity.start() 的 main 侧镜像：extras（title / listHost / data 或
 * ruleKey）与大规则临时文件协议（&gt;200KB 写 hk_temp_rule.txt，内容 md5\njson）
 * 都与 start() / readRuleJson() 完全相同。改动任一侧的 extras / 临时文件协议
 * 必须同步另一侧；不要动 HkListActivity.start() 本身（#12 已验证的路径不动）。
 */
public final class HkRuleLauncher {

    /** HkListActivity 的完整类名（显式 Intent 用，不直接引用该类）。 */
    private static final String HK_LIST_ACTIVITY_CLASS = "com.github.moyingshi.osc.tv.ui.hk.HkListActivity";
    /** 大规则临时文件（与 HkListActivity.TEMP_RULE_FILE 同名同内容格式）。 */
    private static final String TEMP_RULE_FILE = "hk_temp_rule.txt";
    /** 200KB 上限（与 HkListActivity.MAX_INLINE_RULE_BYTES 相同）。 */
    private static final int MAX_INLINE_RULE_BYTES = 200 * 1024;

    private HkRuleLauncher() {
    }

    public static void start(Context context, HkRule rule, String title) {
        start(context, rule, title, false);
    }

    public static void start(Context context, HkRule rule, String title, boolean listHost) {
        if (context == null || rule == null) return;
        String json = rule.toJson();
        Intent intent = new Intent();
        intent.setClassName(context.getPackageName(), HK_LIST_ACTIVITY_CLASS);
        if (TextUtils.isEmpty(title)) title = rule.title();
        intent.putExtra("title", title);
        intent.putExtra("listHost", listHost);
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_INLINE_RULE_BYTES) {
            String md5 = md5(json);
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
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Notify.show("打不开小程序页面");
        }
    }

    /** md5 小写 hex（与 HkListActivity.md5 同款算法）。 */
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
