package com.github.moyingshi.osc.tv.chaquo;

import android.text.TextUtils;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Asset;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.Util;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.List;

import okhttp3.Response;

public class Loader {

    private final PyObject app;
    private final java.util.Map<Spider, String> versions = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    public Loader() {
        startPythonOnce();
        try {
            Python.getInstance().getModule("webhtv_logging").callAttr("install");
        } catch (RuntimeException error) {
            SpiderDebug.log("python-spider", error);
        }
        app = Python.getInstance().getModule("app");
    }

    /**
     * Starts CPython at most once per process.
     *
     * <p>{@code Python.start()} throws {@code IllegalStateException("Python already started")}
     * on a second call, and the previous bare {@code if (!Python.isStarted()) Python.start()}
     * was a check-then-act race: PyLoader, JsLoader and PythonSubtitleScriptRuntime can all
     * construct a Loader concurrently (the subtitle registry is warmed up on a background
     * thread at app start, while the vod config loader may already be starting CPython).
     * When the race was lost the {@code BaseLoader$Loader} static initializer threw, and every
     * later {@code BaseLoader.get()} failed with {@code NoClassDefFoundError} — restoring a
     * backup then crashed the process.
     *
     * <p>The lock is on this class rather than on {@code Python} because chaquo owns that type.
     * Losing the race is harmless either way: the loser re-checks under the lock and returns.
     */
    private static synchronized void startPythonOnce() {
        if (Python.isStarted()) return;
        try {
            Python.start(Platform.create());
        } catch (IllegalStateException alreadyStarted) {
            // Another thread won between the check and the call; the runtime is up either way.
            if (!Python.isStarted()) throw alreadyStarted;
        }
    }

    public Spider spider(String api) {
        return spider(api, false);
    }

    public Spider spider(String api, boolean trackVersion) {
        String name = scriptName(api);
        String source = source(api, name);
        if (!trackVersion) {
            try (PyObject opened = app.callAttr("spider", Path.py().getAbsolutePath(), source, name)) {
                List<PyObject> entry = opened.asList();
                return new Spider(app, entry.get(0), api, entry.get(1));
            }
        }
        var loaded = app.callAttr("spider_with_version", Path.py().getAbsolutePath(), source, name).asList();
        PyObject obj = loaded.get(0);
        PyObject owner = app.callAttr("spider_entry_owner", obj);
        Spider spider = new Spider(app, obj, api, owner);
        versions.put(spider, loaded.get(1).toString());
        return spider;
    }

    public byte[] verifiedPreloadScript(Spider active, String api) {
        int limit = 128 * 1024;
        String expected = versions.get(active);
        File snapshot = Path.py(scriptName(api));
        if (expected == null || !snapshot.isFile() || snapshot.length() == 0 || snapshot.length() > limit) return null;
        try (var input = new java.io.FileInputStream(snapshot);
             var output = new java.io.ByteArrayOutputStream((int) snapshot.length())) {
            byte[] buffer = new byte[8192];
            for (int count; (count = input.read(buffer)) != -1; ) {
                if (count > limit - output.size()) return null;
                output.write(buffer, 0, count);
            }
            byte[] bytes = output.toByteArray();
            return expected.equals(digest(bytes)) ? bytes : null;
        } catch (java.io.IOException unreadable) {
            return null;
        }
    }

    public Spider initSnapshot(byte[] script, String site, String extend, java.util.function.Consumer<Spider> beforeInit) {
        String name = "worker_" + java.util.UUID.randomUUID().toString().replace("-", "") + ".py";
        var obj = app.callAttr("spider_from_snapshot", Path.py().getAbsolutePath(), script, name);
        var owner = app.callAttr("spider_entry_owner", obj);
        var dependency = app.callAttr("getDependence", obj);
        if (dependency != null && !dependency.asList().isEmpty()) throw new IllegalStateException("unverified worker dependency");
        var spider = new Spider(app, obj, name, owner);
        spider.siteKey = site;
        obj.put("siteKey", site);
        beforeInit.accept(spider);
        app.callAttr("init", obj, extend);
        return spider;
    }

    private static String digest(byte[] bytes) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(Character.forDigit((b >>> 4) & 15, 16));
                hex.append(Character.forDigit(b & 15, 16));
            }
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private String source(String api, String name) {
        if (api.startsWith("assets://")) {
            String source = Asset.read(api);
            if (TextUtils.isEmpty(source)) throw new IllegalStateException("Empty asset python script: " + api);
            return source;
        }
        if (!api.startsWith("http")) return api;
        // 本机服务地址（http://127.0.0.1:端口/file/... 或 localhost）先直接读盘：
        // 调试日志已证实这条 HTTP 回环下载会失败（"Unable to download python script"，
        // 服务没起 / 端口被占 / /file/ 解析失败都会走到这里），读盘失败再回落 HTTP 下载。
        // 只对本机 /file/ 地址做还原，远程 http 地址保持原样走下载。
        File local = localFile(api);
        if (local != null && local.isFile()) {
            String direct = Path.read(local);
            if (!TextUtils.isEmpty(direct)) {
                Path.write(Path.py(name), direct.getBytes(StandardCharsets.UTF_8));
                SpiderDebug.log("python-spider", "load local file directly api=%s file=%s", api, local.getAbsolutePath());
                return direct;
            }
        }
        File cache = Path.py(name);
        try (Response response = OkHttp.newCall(OkHttp.client(15000), api).execute()) {
            if (!response.isSuccessful()) throw new IllegalStateException("HTTP " + response.code());
            String source = response.body().string();
            if (TextUtils.isEmpty(source)) throw new IllegalStateException("Empty python script");
            return source;
        } catch (Exception e) {
            String cached = Path.read(cache);
            if (!TextUtils.isEmpty(cached)) return cached;
            throw new IllegalStateException("Unable to download python script: " + api, e);
        }
    }

    /**
     * 把本机服务地址 {@code http://127.0.0.1:端口/file/<绝对路径>}（或 localhost）还原成本地文件。
     * 端口不校验具体数值：服务没起时 Proxy.getPort() 是 -1，地址会是 {@code http://127.0.0.1:-1/file/...}，
     * 还原只取 /file/ 后的路径，端口多少都能读到盘。非本机 /file/ 地址返回 null。
     */
    private static File localFile(String api) {
        String rest;
        if (api.startsWith("http://127.0.0.1:")) rest = api.substring("http://127.0.0.1:".length());
        else if (api.startsWith("http://localhost:")) rest = api.substring("http://localhost:".length());
        else return null;
        int slash = rest.indexOf('/');
        if (slash <= 0) return null;
        String path = rest.substring(slash);
        if (!path.startsWith("/file/")) return null;
        return Path.local(path.substring(5));
    }

    private String scriptName(String api) {
        String lower = api.toLowerCase();
        String suffix = lower.contains(".py") ? ".py" : ".script";
        return Util.md5(api) + suffix;
    }
}
