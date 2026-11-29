package com.github.moyingshi.osc.tv.api.hk;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.text.TextUtils;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.github.catvod.crawler.SpiderDebug;
import com.github.moyingshi.osc.tv.App;
import com.github.moyingshi.osc.tv.theme.WebHtvAlertDialogBuilder;
import com.github.moyingshi.osc.tv.utils.Notify;
import com.github.moyingshi.osc.tv.utils.Task;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * 海阔规则导入 / 管理对话框的共享辅助类（main 源集）。
 * <p>
 * 从 HkListActivity 原样搬移（第 2 步的 showImportDialog / showManageDialog 及
 * 其全部私有辅助方法），供 HkListActivity 与 LabActivity 共用，不复制两份。
 * 宿主相关的三件事由调用方接线：filePicker（选文件 intent 怎么 launch）、
 * exportRequest（导出 intent 怎么 launch、待导出规则由宿主自己存）、
 * opener（打开一条规则时怎么进卡片页）；onImported / onChanged 可为 null，
 * 导入成功 / 开关切换 / 删除后由宿主刷新自己的列表。
 */
public final class HkRuleDialogs {

    /** 打开一条规则（进卡片页），由宿主实现。 */
    public interface Opener {
        void open(HkRule rule);
    }

    private HkRuleDialogs() {
    }

    // ---------- 导入规则（粘贴 / 选文件 / 云口令，三路并列） ----------

    /** 导入对话框：三路并列，不新增 Activity。耗时操作一律走后台线程，UI 只做弹窗与 Toast。 */
    public static void showImportDialog(Activity host, Consumer<Intent> filePicker, Opener opener, Runnable onImported) {
        int pad = dp(host, 16);
        LinearLayout container = new LinearLayout(host);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, pad, pad, pad);

        TextView pasteLabel = new TextView(host);
        pasteLabel.setText("粘贴规则文本（规则 JSON / rule:// 口令 / 云口令）");
        container.addView(pasteLabel);
        EditText pasteEdit = new EditText(host);
        pasteEdit.setMinLines(4);
        pasteEdit.setMaxLines(8);
        pasteEdit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        pasteEdit.setHint("{\"title\": \"...\", \"url\": \"...\", ...}");
        container.addView(pasteEdit);
        Button pasteButton = new Button(host);
        pasteButton.setText("导入粘贴的文本");
        pasteButton.setOnClickListener(v -> {
            String text = pasteEdit.getText().toString();
            if (TextUtils.isEmpty(text.trim())) {
                Notify.show("内容为空");
                return;
            }
            runImportInBackground(() -> HkRuleManager.get().importText(text), host, opener, onImported);
        });
        container.addView(pasteButton);

        TextView fileLabel = new TextView(host);
        fileLabel.setText("或从文件导入（.json / .hk / .hkzip）");
        fileLabel.setPadding(0, dp(host, 12), 0, 0);
        container.addView(fileLabel);
        Button fileButton = new Button(host);
        fileButton.setText("选择文件…");
        fileButton.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            filePicker.accept(intent);
        });
        container.addView(fileButton);

        TextView cloudLabel = new TextView(host);
        cloudLabel.setText("或输入云口令（云1~云10oooole/…）");
        cloudLabel.setPadding(0, dp(host, 12), 0, 0);
        container.addView(cloudLabel);
        EditText cloudEdit = new EditText(host);
        cloudEdit.setSingleLine(true);
        cloudEdit.setInputType(InputType.TYPE_CLASS_TEXT);
        cloudEdit.setHint("云1oooole/…");
        container.addView(cloudEdit);
        Button cloudButton = new Button(host);
        cloudButton.setText("导入云口令");
        cloudButton.setOnClickListener(v -> {
            String password = cloudEdit.getText().toString();
            if (TextUtils.isEmpty(password.trim())) {
                Notify.show("口令为空");
                return;
            }
            runImportInBackground(() -> HkRuleManager.get().resolveCloudPassword(password), host, opener, onImported);
        });
        container.addView(cloudButton);

        ScrollView scroll = new ScrollView(host);
        scroll.addView(container);
        new WebHtvAlertDialogBuilder(host)
                .setTitle("导入规则")
                .setView(scroll)
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** 后台跑导入，成功先调 onImported（宿主刷新列表），再弹“导入成功，是否打开？”（APK 的 q1 行为），失败 Toast + 记日志，不闪退。 */
    private static void runImportInBackground(ImportTask task, Activity host, Opener opener, Runnable onImported) {
        Task.execute(() -> {
            HkRule imported;
            try {
                imported = task.run();
            } catch (Throwable e) {
                SpiderDebug.log("hk", "import rule failed: %s", e.toString());
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                App.post(() -> Notify.show("导入失败：" + message));
                return;
            }
            App.post(() -> {
                if (onImported != null) onImported.run();
                showImportSuccessDialog(host, imported, opener);
            });
        });
    }

    private static void showImportSuccessDialog(Activity host, HkRule imported, Opener opener) {
        if (host.isFinishing() || host.isDestroyed()) return;
        new WebHtvAlertDialogBuilder(host)
                .setTitle("导入成功")
                .setMessage("已导入规则“" + imported.title() + "”，是否打开？")
                .setPositiveButton("打开", (dialog, which) -> opener.open(imported))
                .setNegativeButton("关闭", null)
                .show();
    }

    /** 文件选择器回调：.hkzip（按文件名或 PK 魔数认）走 importHkZip，其余当规则文本走 importText。 */
    public static void importPickedFile(Activity host, Uri uri, Opener opener, Runnable onImported) {
        Task.execute(() -> {
            try {
                String name = displayNameOf(host, uri);
                byte[] bytes = readUriBytes(host, uri);
                HkRule imported;
                if ((name != null && name.toLowerCase().endsWith(".hkzip")) || isZipBytes(bytes)) {
                    File cache = new File(host.getCacheDir(), "hk_import_" + System.currentTimeMillis() + ".hkzip");
                    try (FileOutputStream out = new FileOutputStream(cache)) {
                        out.write(bytes);
                    }
                    try {
                        imported = HkRuleManager.get().importHkZip(cache);
                    } finally {
                        cache.delete();
                    }
                } else {
                    imported = HkRuleManager.get().importText(new String(bytes, StandardCharsets.UTF_8));
                }
                App.post(() -> {
                    if (onImported != null) onImported.run();
                    showImportSuccessDialog(host, imported, opener);
                });
            } catch (Throwable e) {
                SpiderDebug.log("hk", "import file failed: %s", e.toString());
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                App.post(() -> Notify.show("导入失败：" + message));
            }
        });
    }

    /** 导出选择器回调：先在缓存里写好 .hkzip，再拷到用户选的位置。 */
    public static void exportPickedFile(Activity host, HkRule exportRule, Uri uri) {
        if (exportRule == null) return;
        Task.execute(() -> {
            try {
                File cache = new File(host.getCacheDir(), "hk_export_" + System.currentTimeMillis() + ".hkzip");
                HkRuleManager.get().exportHkZip(exportRule, cache);
                try (InputStream in = new java.io.FileInputStream(cache);
                     OutputStream out = host.getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new java.io.IOException("无法写入目标文件");
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                } finally {
                    cache.delete();
                }
                App.post(() -> Notify.show("已导出“" + exportRule.title() + "”"));
            } catch (Throwable e) {
                SpiderDebug.log("hk", "export rule failed: %s", e.toString());
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                App.post(() -> Notify.show("导出失败：" + message));
            }
        });
    }

    private static String displayNameOf(Activity host, Uri uri) {
        try (Cursor cursor = host.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) return cursor.getString(index);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static byte[] readUriBytes(Activity host, Uri uri) throws Exception {
        try (InputStream in = host.getContentResolver().openInputStream(uri);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (in == null) throw new java.io.IOException("无法读取文件");
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private static boolean isZipBytes(byte[] bytes) {
        return bytes != null && bytes.length >= 4
                && bytes[0] == 'P' && bytes[1] == 'K' && bytes[2] == 3 && bytes[3] == 4;
    }

    /** 后台导入任务（粘贴文本 / 云口令共用 runImportInBackground）。 */
    private interface ImportTask {
        HkRule run() throws Exception;
    }

    // ---------- 管理规则（打开 / 启用开关 / 导出 / 删除） ----------

    /** 管理规则对话框：点标题打开，开关切启用/禁用，行内按钮导出或删除。 */
    public static void showManageDialog(Activity host, BiConsumer<HkRule, Intent> exportRequest, Opener opener, Runnable onChanged) {
        LinearLayout container = new LinearLayout(host);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(host, 16);
        container.setPadding(pad, dp(host, 8), pad, dp(host, 8));
        AlertDialog dialog = new WebHtvAlertDialogBuilder(host)
                .setTitle("管理规则")
                .setView(new ScrollView(host) {{
                    addView(container);
                }})
                .setPositiveButton("关闭", null)
                .create();
        refreshManageList(host, dialog, container, exportRequest, opener, onChanged);
        dialog.show();
    }

    /** 重建管理列表行（删规则后调这里刷新，不重建整个弹窗）。 */
    private static void refreshManageList(Activity host, AlertDialog dialog, LinearLayout container,
                                          BiConsumer<HkRule, Intent> exportRequest, Opener opener, Runnable onChanged) {
        container.removeAllViews();
        List<HkRule> rules = HkRuleManager.get().list();
        if (rules.isEmpty()) {
            TextView empty = new TextView(host);
            empty.setText("暂无已安装规则");
            empty.setPadding(0, dp(host, 8), 0, dp(host, 8));
            container.addView(empty);
            return;
        }
        for (HkRule ruleItem : rules) {
            LinearLayout row = new LinearLayout(host);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(host, 6), 0, dp(host, 6));

            TextView titleView = new TextView(host);
            titleView.setText(ruleItem.title());
            titleView.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            titleView.setOnClickListener(v -> {
                dialog.dismiss();
                opener.open(ruleItem);
            });
            row.addView(titleView);

            Switch enabledSwitch = new Switch(host);
            enabledSwitch.setChecked(HkRuleManager.get().isEnabled(ruleItem.title()));
            enabledSwitch.setOnCheckedChangeListener((button, checked) -> {
                HkRuleManager.get().setEnabled(ruleItem.title(), checked);
                Notify.show(checked ? "已启用“" + ruleItem.title() + "”" : "已禁用“" + ruleItem.title() + "”");
                if (onChanged != null) onChanged.run();
            });
            row.addView(enabledSwitch);

            Button exportButton = new Button(host);
            exportButton.setText("导出");
            exportButton.setOnClickListener(v -> {
                Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("application/zip");
                String name = HkRuleStore.fileNameFor(ruleItem.title());
                if (name.endsWith(".json")) name = name.substring(0, name.length() - ".json".length());
                intent.putExtra(Intent.EXTRA_TITLE, name + ".hkzip");
                exportRequest.accept(ruleItem, intent);
            });
            row.addView(exportButton);

            Button deleteButton = new Button(host);
            deleteButton.setText("删除");
            deleteButton.setOnClickListener(v -> {
                boolean ok = HkRuleManager.get().deleteRule(ruleItem.title());
                Notify.show(ok ? "已删除“" + ruleItem.title() + "”" : "删除失败");
                refreshManageList(host, dialog, container, exportRequest, opener, onChanged);
                if (onChanged != null) onChanged.run();
            });
            row.addView(deleteButton);

            container.addView(row);
        }
    }

    private static int dp(Activity host, int value) {
        return (int) (value * host.getResources().getDisplayMetrics().density);
    }
}
