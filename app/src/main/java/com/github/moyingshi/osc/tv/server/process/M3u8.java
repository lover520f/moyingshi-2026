package com.github.moyingshi.osc.tv.server.process;

import android.text.TextUtils;

import com.github.moyingshi.osc.tv.App;
import com.github.moyingshi.osc.tv.api.config.AdBlockStatsStore;
import com.github.moyingshi.osc.tv.server.Nano;
import com.github.moyingshi.osc.tv.server.impl.Process;
import com.github.moyingshi.osc.tv.api.config.HlsRuleConfig;
import com.github.moyingshi.osc.tv.setting.Setting;
import com.github.moyingshi.osc.tv.utils.HlsManifestCleaner;
import com.github.moyingshi.osc.tv.utils.HlsAdblockPipeline;
import com.github.moyingshi.osc.tv.utils.HlsAdblockNotice;
import com.github.moyingshi.osc.tv.utils.Notify;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.net.OkHttp;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import fi.iki.elonen.NanoHTTPD;
import fi.iki.elonen.NanoHTTPD.IHTTPSession;
import fi.iki.elonen.NanoHTTPD.Response;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.ResponseBody;

/** Compatibility proxy for Python live sources which emit 127.0.0.1:9978/m3u8 links. */
public class M3u8 implements Process {

    private static final String TAG = "live-m3u8";
    private static final String MIME_M3U8 = "application/vnd.apple.mpegurl; charset=utf-8";
    private static final String DEFAULT_UA = "okhttp/4.9.2";
    private static final String DEFAULT_REFERER = "https://www.4gtv.tv/";
    private static final String DEFAULT_ORIGIN = "https://www.4gtv.tv";
    private static final Pattern URI_ATTR = Pattern.compile("URI=\"([^\"]+)\"");

    @Override
    public boolean isRequest(IHTTPSession session, String url) {
        return "/m3u8".equals(url);
    }

    @Override
    public Response doResponse(IHTTPSession session, String url, Map<String, String> files) {
        String target = session.getParms().get("url");
        if (!isHttp(target)) return Nano.error(Response.Status.BAD_REQUEST, "Missing or invalid url");
        // #48：调用方可传 ua/referer（pushPlayer 经本地代理时带浏览器 UA + 站点 Referer）；
        // 不传时 request() 用 4gtv 默认值，直播源行为不变。NanoHTTPD 已对参数做 URL 解码。
        String ua = session.getParms().get("ua");
        String referer = session.getParms().get("referer");
        // #49：raw=1 时不清洗、分片直连 CDN（见 playlist/rewrite）。
        boolean raw = "1".equals(session.getParms().get("raw"));
        okhttp3.Response upstream = null;
        try {
            Request request = request(session, target, ua, referer);
            long start = System.currentTimeMillis();
            upstream = OkHttp.player().newCall(request).execute();
            SpiderDebug.log(TAG, "%s %s -> %s in %sms", request.method(), shortUrl(target), upstream.code(), System.currentTimeMillis() - start);
            ResponseBody body = upstream.body();
            if (body == null) {
                upstream.close();
                return Nano.error(Response.Status.INTERNAL_ERROR, "Empty upstream body");
            }
            if (isPlaylist(upstream.request().url().toString(), body.contentType())) return playlist(upstream, body, ua, referer, raw);
            return stream(upstream, body);
        } catch (Throwable e) {
            if (upstream != null) upstream.close();
            SpiderDebug.log(TAG, e);
            return Nano.error(Response.Status.INTERNAL_ERROR, TextUtils.isEmpty(e.getMessage()) ? e.toString() : e.getMessage());
        }
    }

    private Request request(IHTTPSession session, String target, String ua, String referer) {
        // #48/#50：referer 三态——null（无参数，直播源）用 4gtv 默认值；空串（调用方
        // 显式“不发 Referer”，如 #50 的海阔代理）不发 Referer 也不发 Origin（浏览器
        // GET 的样子）；非空用给定值。ua：null/空用默认值，非空用给定值。
        // #49 的教训：空串与 null 在此必须区分，否则“不发”会悄悄变成发 4gtv。
        Request.Builder builder = new Request.Builder().url(target);
        builder.header("User-Agent", TextUtils.isEmpty(ua) ? DEFAULT_UA : ua);
        if (referer == null) {
            builder.header("Referer", DEFAULT_REFERER).header("Origin", DEFAULT_ORIGIN);
        } else if (!referer.isEmpty()) {
            builder.header("Referer", referer);
        }
        String range = session.getHeaders().get("range");
        if (!TextUtils.isEmpty(range)) builder.header("Range", range);
        if (session.getMethod() == NanoHTTPD.Method.HEAD) builder.head();
        return builder.build();
    }

    private Response playlist(okhttp3.Response upstream, ResponseBody body, String ua, String referer, boolean raw) throws IOException {
        try (upstream; body) {
            if (!upstream.isSuccessful()) return error(status(upstream.code()), "Playlist HTTP " + upstream.code());
            String text = body.string();
            if (!looksLikePlaylist(text)) return Nano.error(Response.Status.BAD_REQUEST, "Invalid playlist");
            // #49：raw 时不清洗（浏览器不清洗；#48 与 Exo 共用清洗器仍失败，清洗器是嫌疑之一），
            // 直接用原始清单；分片也不重代理，见 rewrite()。
            String manifest = text;
            HlsAdblockPipeline.Outcome clean = null;
            if (!raw) {
                List<HlsManifestCleaner.Rule> rules = List.of();
                boolean legacyFallback = false;
                if (Setting.isAdblock()) {
                    rules = hlsRules();
                    legacyFallback = HlsRuleConfig.isLegacyFallbackEnabled();
                }
                clean = Setting.isAdblock()
                        ? HlsAdblockPipeline.apply(upstream.request().url().toString(), text, rules, legacyFallback)
                        : new HlsAdblockPipeline.Outcome(text, false, false, 0, 0);
                recordAndNotify(upstream.request().url(), clean);
                manifest = clean.manifest();
            }
            String rewritten = rewrite(upstream.request().url(), manifest, ua, referer, raw);
            byte[] bytes = rewritten.getBytes(StandardCharsets.UTF_8);
            SpiderDebug.log(TAG, "playlist bytes=%s rewritten=%s removed=%s structured=%s legacy=%s url=%s",
                    text.length(), bytes.length,
                    clean == null ? 0 : clean.removedSegments(),
                    clean == null ? false : clean.structured(),
                    clean == null ? false : clean.legacy(),
                    shortUrl(upstream.request().url().toString()));
            return noCache(NanoHTTPD.newFixedLengthResponse(Response.Status.OK, MIME_M3U8, new ByteArrayInputStream(bytes), bytes.length));
        }
    }

    private void recordAndNotify(HttpUrl url, HlsAdblockPipeline.Outcome clean) {
        if (!clean.structured() && !clean.legacy()) return;
        long fallbackCount = clean.legacy() ? Math.max(1, clean.removedSegments()) : 0;
        AdBlockStatsStore.recordBlocks(url.host(), "HLS", clean.ruleCounts(), fallbackCount,
                url.host(), clean.removedDurationSec(), clean.removedSegmentDetails());
        if (!HlsAdblockNotice.shouldNotify(url.toString(), System.currentTimeMillis())) return;
        int removed = clean.removedSegments() > 0 ? clean.removedSegments() : (int) fallbackCount;
        String message = HlsAdblockNotice.message(removed, clean.removedDurationSec());
        App.post(() -> Notify.show(message));
    }

    private List<HlsManifestCleaner.Rule> hlsRules() {
        return HlsRuleConfig.getRules();
    }

    private Response stream(okhttp3.Response upstream, ResponseBody body) {
        long length = body.contentLength();
        String mime = body.contentType() == null ? "application/octet-stream" : body.contentType().toString();
        InputStream input = new CloseResponseInputStream(body.byteStream(), upstream);
        Response response = length >= 0
                ? NanoHTTPD.newFixedLengthResponse(status(upstream.code()), mime, input, length)
                : NanoHTTPD.newChunkedResponse(status(upstream.code()), mime, input);
        copyHeader(upstream, response, "Accept-Ranges");
        copyHeader(upstream, response, "Content-Range");
        copyHeader(upstream, response, "Cache-Control");
        return response;
    }

    private String rewrite(HttpUrl base, String text, String ua, String referer, boolean raw) {
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        StringBuilder output = new StringBuilder(text.length() + 512);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                // #49：raw 时分片直连 CDN（只转绝对地址，不包一层本代理）；否则沿用重代理。
                line = raw ? resolve(base, trimmed) : proxy(resolve(base, trimmed), ua, referer);
            } else if (trimmed.startsWith("#") && trimmed.contains("URI=\"")) {
                line = rewriteUriAttributes(base, line, ua, referer, raw);
            }
            output.append(line);
            if (i + 1 < lines.length) output.append('\n');
        }
        return output.toString();
    }

    private String rewriteUriAttributes(HttpUrl base, String line, String ua, String referer, boolean raw) {
        Matcher matcher = URI_ATTR.matcher(line);
        StringBuffer output = new StringBuffer();
        while (matcher.find()) {
            String target = resolve(base, matcher.group(1));
            String replacement = "URI=\"" + (raw ? target : proxy(target, ua, referer)) + "\"";
            matcher.appendReplacement(output, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(output);
        return output.toString();
    }

    private String resolve(HttpUrl base, String value) {
        HttpUrl resolved = base.resolve(value);
        return resolved == null ? value : resolved.toString();
    }

    private String proxy(String target, String ua, String referer) {
        // #48：分片也走本代理时把头带上（与海阔不同：它分片直连；本代理只转发字节，
        // 头一致即可）；端口取实际 Nano 端口，不写死 9978（Server 在 9978 被占时会顺延）。
        // 注意：本包内已有 server.process.Proxy，故用全限定名取 catvod 的端口。
        int port = com.github.catvod.Proxy.getPort();
        if (port <= 0) port = 9978;
        StringBuilder sb = new StringBuilder("http://127.0.0.1:")
                .append(port)
                .append("/m3u8?url=").append(URLEncoder.encode(target, StandardCharsets.UTF_8));
        if (!TextUtils.isEmpty(ua)) sb.append("&ua=").append(URLEncoder.encode(ua, StandardCharsets.UTF_8));
        if (!TextUtils.isEmpty(referer)) sb.append("&referer=").append(URLEncoder.encode(referer, StandardCharsets.UTF_8));
        return sb.toString();
    }

    private boolean isPlaylist(String url, MediaType type) {
        String mime = type == null ? "" : type.toString().toLowerCase(Locale.US);
        if (mime.contains("mpegurl") || mime.contains("m3u8")) return true;
        String lower = url.toLowerCase(Locale.US);
        int query = lower.indexOf('?');
        if (query >= 0) lower = lower.substring(0, query);
        return lower.endsWith(".m3u8") || lower.endsWith(".m3u");
    }

    private boolean looksLikePlaylist(String text) {
        return !TextUtils.isEmpty(text) && text.trim().startsWith("#EXTM3U");
    }

    private boolean isHttp(String url) {
        return !TextUtils.isEmpty(url) && (url.startsWith("http://") || url.startsWith("https://"));
    }

    private Response noCache(Response response) {
        response.addHeader("Cache-Control", "no-store, no-cache, must-revalidate");
        response.addHeader("Pragma", "no-cache");
        return response;
    }

    private Response error(Response.IStatus status, String message) {
        return NanoHTTPD.newFixedLengthResponse(status, NanoHTTPD.MIME_PLAINTEXT, message);
    }

    private void copyHeader(okhttp3.Response source, Response target, String name) {
        String value = source.header(name);
        if (!TextUtils.isEmpty(value)) target.addHeader(name, value);
    }

    private Response.IStatus status(int code) {
        Response.Status status = Response.Status.lookup(code);
        return status == null ? Response.Status.INTERNAL_ERROR : status;
    }

    private String shortUrl(String url) {
        return url.length() <= 180 ? url : url.substring(0, 180) + "...";
    }

    private static class CloseResponseInputStream extends FilterInputStream {

        private final okhttp3.Response response;

        private CloseResponseInputStream(InputStream input, okhttp3.Response response) {
            super(input);
            this.response = response;
        }

        @Override
        public void close() throws IOException {
            try {
                super.close();
            } finally {
                response.close();
            }
        }
    }
}
