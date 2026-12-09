package com.github.moyingshi.osc.tv.api;

import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.collection.ArrayMap;

import com.github.moyingshi.osc.tv.App;
import com.github.moyingshi.osc.tv.R;
import com.github.moyingshi.osc.tv.api.config.VodConfig;
import com.github.moyingshi.osc.tv.bean.Class;
import com.github.moyingshi.osc.tv.bean.Episode;
import com.github.moyingshi.osc.tv.bean.Flag;
import com.github.moyingshi.osc.tv.bean.Result;
import com.github.moyingshi.osc.tv.bean.Site;
import com.github.moyingshi.osc.tv.bean.Vod;
import com.github.moyingshi.osc.tv.download.DownloadStore;
import com.github.moyingshi.osc.tv.download.DownloadTask;
import com.github.moyingshi.osc.tv.event.CatWebEvent;
import com.github.moyingshi.osc.tv.player.Source;
import com.github.moyingshi.osc.tv.setting.PlayerSetting;
import com.github.moyingshi.osc.tv.setting.SiteHealthStore;
import com.github.moyingshi.osc.tv.utils.PushParser;
import com.github.moyingshi.osc.tv.utils.ResUtil;
import com.github.moyingshi.osc.tv.utils.Sniffer;
import com.github.moyingshi.osc.tv.utils.VodDetailCache;
import com.github.moyingshi.osc.tv.web.WebHomeInlineVodStore;
import com.github.catvod.Proxy;
import com.github.catvod.crawler.Spider;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Prefers;
import com.github.catvod.utils.Util;

import java.io.File;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import okhttp3.Call;
import okhttp3.Response;

public class SiteApi {

    public static final String PUSH = "push_agent";

    public static String call(@NonNull Site site, @NonNull ArrayMap<String, String> params) throws IOException {
        if (!site.getExt().isEmpty()) params.put("extend", site.getExt());
        Call call = site.getExt().length() <= 1000 ? OkHttp.newCall(site.getApi(), site.getHeader(), params) : OkHttp.newCall(site.getApi(), site.getHeader(), OkHttp.toBody(params));
        try (Response response = call.execute()) {
            return response.body().string();
        }
    }

    private static boolean isSpider(@NonNull Site site) {
        return site.getType() == 3;
    }

    private static String ac(int type) {
        return type == 0 ? "videolist" : "detail";
    }

    @NonNull
    public static Result homeContent(@NonNull Site site) throws Exception {
        long start = System.currentTimeMillis();
        try {
            Result result = homeContentRaw(site);
            SiteHealthStore.recordHome(site, true, result.getList().size(), System.currentTimeMillis() - start, "");
            return result;
        } catch (Exception e) {
            SiteHealthStore.recordHome(site, false, 0, System.currentTimeMillis() - start, e.getMessage());
            throw e;
        }
    }

    @NonNull
    private static Result homeContentRaw(@NonNull Site site) throws Exception {
        if (isSpider(site)) {
            Spider spider = site.recent().spider();
            boolean crash = Prefers.getBoolean("crash");
            String home = crash ? "" : spider.homeContent(true);
            String video = crash ? "" : spider.homeVideoContent();
            Prefers.put("crash", false);
            SpiderDebug.log("home", home);
            SpiderDebug.log("homeVideo", video);
            Result result = Result.fromJson(home);
            List<Vod> list = Result.fromJson(video).getList();
            if (!list.isEmpty()) result.setList(list);
            setTypes(site, result);
            return result;
        } else if (site.getType() == 4) {
            ArrayMap<String, String> params = new ArrayMap<>();
            params.put("filter", "true");
            String homeContent = call(site.fetchExt(), params);
            SpiderDebug.log("home", homeContent);
            Result result = Result.fromJson(homeContent);
            setTypes(site, result);
            return result;
        } else {
            try (Response response = OkHttp.newCall(site.getApi(), site.getHeader()).execute()) {
                String homeContent = response.body().string();
                SpiderDebug.log("home", homeContent);
                Result result = Result.fromType(site.getType(), homeContent);
                fetchPic(site, result);
                setTypes(site, result);
                return result;
            }
        }
    }

    @NonNull
    public static Result categoryContent(@NonNull String key, @NonNull String tid, @NonNull String page, boolean filter, @NonNull HashMap<String, String> extend) throws Exception {
        long start = System.currentTimeMillis();
        try {
            Result result = categoryContentRaw(key, tid, page, filter, extend);
            SiteHealthStore.recordCategory(key, true, result.getList().size(), System.currentTimeMillis() - start, "");
            return result;
        } catch (Exception e) {
            SiteHealthStore.recordCategory(key, false, 0, System.currentTimeMillis() - start, e.getMessage());
            throw e;
        }
    }

    @NonNull
    private static Result categoryContentRaw(@NonNull String key, @NonNull String tid, @NonNull String page, boolean filter, @NonNull HashMap<String, String> extend) throws Exception {
        SpiderDebug.log("category", "key=%s,tid=%s,page=%s,filter=%s,extend=%s", key, tid, page, filter, extend);
        Site site = VodConfig.get().getSite(key);
        if (isSpider(site)) {
            String categoryContent = site.recent().spider().categoryContent(tid, page, filter, extend);
            SpiderDebug.log("category", categoryContent);
            return Result.fromJson(categoryContent);
        } else {
            ArrayMap<String, String> params = new ArrayMap<>();
            if (site.getType() == 1 && !extend.isEmpty()) params.put("f", App.gson().toJson(extend));
            if (site.getType() == 4) params.put("ext", Util.base64(App.gson().toJson(extend), Util.URL_SAFE));
            params.put("ac", ac(site.getType()));
            params.put("t", tid);
            params.put("pg", page);
            String categoryContent = call(site, params);
            SpiderDebug.log("category", categoryContent);
            return Result.fromType(site.getType(), categoryContent);
        }
    }

    @NonNull
    public static Result detailContent(@NonNull String key, @NonNull String id) throws Exception {
        return detailContent(key, id, false);
    }

    @NonNull
    public static Result detailContent(@NonNull String key, @NonNull String id, boolean refresh) throws Exception {
        SpiderDebug.log("detail", "key=%s,id=%s,refresh=%s", key, id, refresh);
        if (WebHomeInlineVodStore.KEY.equals(key)) return WebHomeInlineVodStore.detail(id);
        Site site = VodConfig.get().getSite(key);
        PushParser.Parsed push = PUSH.equals(key) ? PushParser.fromId(id) : null;
        String requestId = push == null ? id : push.getUrl();
        if (push != null && (site.isEmpty() || isLocalFileUrl(requestId))) return pushDetail(id, push);

        String sourceKey = detailCacheSourceKey(key, site);
        if (refresh) VodDetailCache.invalidateContent(sourceKey, id);
        String cached = refresh ? null : VodDetailCache.getContent(sourceKey, id);
        if (!TextUtils.isEmpty(cached)) {
            Result result = Result.fromJson(cached);
            if (!result.getList().isEmpty()) {
                SpiderDebug.log("detail-cache", "hit key=%s,id=%s,size=%d", key, id, cached.length());
                return result;
            }
            VodDetailCache.invalidateContent(sourceKey, id);
        }

        Result result;
        // 取一次时刻，隔着 spider 调用；调用后若最近一次开页请求落在这之后，就是这次调用开的页。
        // 那是个副作用，缓存会吞掉它，见 cacheDetail 的说明。
        long beforeSpider = System.currentTimeMillis();
        if (isSpider(site)) {
            String detailContent = site.recent().spider().detailContent(Arrays.asList(requestId));
            TmdbSourceCredentialIngress.Ingress ingress = TmdbSourceCredentialIngress.extractRootAndStrip(detailContent);
            SpiderDebug.log("detail", ingress.getSanitizedJson());
            result = Result.fromJson(ingress.getSanitizedJson());
        } else {
            ArrayMap<String, String> params = new ArrayMap<>();
            params.put("ac", ac(site.getType()));
            params.put("ids", requestId);
            String detailContent = call(site, params);
            TmdbSourceCredentialIngress.Ingress ingress = TmdbSourceCredentialIngress.extractRootAndStrip(detailContent);
            SpiderDebug.log("detail", ingress.getSanitizedJson());
            result = Result.fromType(site.getType(), ingress.getSanitizedJson());
        }
        Source.get().parse(result.getVod().setFlags());
        result = applyPushTitle(push, result);
        cacheDetail(key, sourceKey, id, result, beforeSpider);
        return result;
    }


    /**
     * 把详情结果写进缓存，除非这条不该缓存。
     *
     * <p>设置类入口的实际工作发生在 {@code detailContent} <b>里面</b>——弹输入框、写配置、扫码、
     * 请求宿主开网页。缓存命中时压根不调 spider，那些副作用就再也不发生：第二次点击弹窗不出、
     * 网页不开，宿主还会拿着占位结果直奔播放页。这正是「设置类入口只有第一次点击生效，
     * 第二次进播放页；过 5 分钟又能点一次」的由来。
     *
     * <p>三道挡板，各挡一种形态：
     * <ul>
     *   <li>{@link CatAction#blank}：什么都没有的条目（猫源老式动作项），缓存它也没意义
     *   <li>{@link #hasMetadata}：只有占位线路、没有元数据的条目（设置类站点的签名）
     *   <li>{@link CatWebEvent#requestedAfter}：这次调用顺带开过网页，那是副作用
     * </ul>
     * 前两道看结果形状，第三道看副作用——形状千变万化，副作用是确凿的，两类都要。
     *
     * @param beforeSpider 调 spider 之前的时刻。判定用 {@code >=}，所以同一毫秒内的陈旧开页
     *                     记录会让这条详情也躲过缓存——那个方向是安全的，代价只是下次点击
     *                     多走一次 spider。并发的另一次开页同理。
     */
    private static void cacheDetail(String key, String sourceKey, String id, Result result, long beforeSpider) {
        if (result.getList().isEmpty() || CatAction.blank(result.getVod())) return;
        if (!hasMetadata(result.getVod())) {
            SpiderDebug.log("detail-cache", "skip key=%s,id=%s reason=noMetadata", key, id);
            return;
        }
        if (result.getVod().getFlags().isEmpty()) {
            SpiderDebug.log("detail-cache", "skip key=%s,id=%s reason=noPlayableContent", key, id);
            return;
        }
        if (CatWebEvent.requestedAfter(beforeSpider)) {
            SpiderDebug.log("detail-cache", "skip key=%s,id=%s reason=webOpened", key, id);
            return;
        }
        String content = result.toString();
        VodDetailCache.putContent(sourceKey, id, content);
        SpiderDebug.log("detail-cache", "store key=%s,id=%s,size=%d", key, id, content.length());
    }

    /**
     * 这份详情带没带元数据——名字、封面、简介，有一项就算。
     *
     * <p>「只有线路、没有元数据」是<b>设置类站点</b>的签名。那类站点把每个设置项做成一个条目，
     * 真正的工作发生在 {@code detailContent} 里——弹输入框、写配置、扫码；返回值只是个占位的
     * 假线路，好让宿主别报错。实测某网盘配置源返回的就是：
     * <pre>{"list":[{"vod_play_from":"Config","vod_play_url":"Config$Config"}],"parse":0,"jx":0}</pre>
     *
     * <p>缓存住这种条目就等于把那个动作阉掉：命中缓存时 {@code detailContent} 压根不被调用，
     * 弹窗再也不出现，宿主还会拿着那个叫 {@code Config} 的假地址直奔播放页——这正是
     * 「设置类入口只有第一次点击生效，第二次进播放页」的由来。
     *
     * <p>{@link CatAction#blank} 挡不住它：{@code vod_play_from}/{@code vod_play_url} 会生成一条
     * Flag，{@code getFlags()} 非空，{@code blank} 就不成立。所以这里<b>刻意不看线路</b>——线路是
     * 占位结果也能轻易凑出来的东西，而元数据不是。
     *
     * <p>代价：真把元数据全放在列表项、detail 只回线路的源，每次进详情都要重新调一次 spider。
     * 那是缓存引入之前的原有行为，不是退步；而反过来把动作缓存掉是功能损坏。
     */
    private static boolean hasMetadata(Vod vod) {
        if (vod == null) return false;
        return !vod.getName().isEmpty()
                || !TextUtils.isEmpty(vod.getPic())
                || !TextUtils.isEmpty(vod.getContent());
    }

    private static String detailCacheSourceKey(String key, Site site) {
        if (site == null) return key;
        int signature = Objects.hash(site.getType(), site.getApi(), site.getExt(), site.getHeader());
        return key + "#" + Integer.toHexString(signature);
    }

    private static Result applyPushTitle(PushParser.Parsed push, Result result) {
        if (push == null || TextUtils.isEmpty(push.getTitle()) || result.getList().isEmpty()) return result;
        result.getVod().setName(push.getTitle());
        return result;
    }

    @NonNull
    public static Result playerContent(@NonNull String key, @NonNull String flag, @NonNull String id) throws Exception {
        return playerContent(key, flag, id, PlayerSetting.getActivePlayer());
    }

    @NonNull
    public static Result playerContent(@NonNull String key, @NonNull String flag, @NonNull String id, int playerType) throws Exception {
        return playerContent(key, flag, id, playerType, Source.get(), true);
    }

    @NonNull
    public static Result playerContentIsolated(@NonNull String key, @NonNull String flag, @NonNull String id) throws Exception {
        return playerContentIsolated(key, flag, id, PlayerSetting.getActivePlayer());
    }

    @NonNull
    public static Result playerContentIsolated(@NonNull String key, @NonNull String flag, @NonNull String id, int playerType) throws Exception {
        return playerContent(key, flag, id, playerType, new Source(), false);
    }

    @NonNull
    private static Result playerContent(@NonNull String key, @NonNull String flag, @NonNull String id, int playerType, @NonNull Source source, boolean stopSource) throws Exception {
        SpiderDebug.log("player", "key=%s,flag=%s,id=%s", key, flag, id);
        if (stopSource) source.stop();
        if (WebHomeInlineVodStore.KEY.equals(key)) return WebHomeInlineVodStore.player(flag, id);
        Site site = VodConfig.get().getSite(key);
        String requestId = PUSH.equals(key) ? resolvePushPlayerUrl(id) : id;
        if (PUSH.equals(key) && (site.isEmpty() || isLocalFileUrl(requestId))) return pushPlayer(flag, requestId, playerType, source);
        if (site.getType() == 3) {
            String fallbackReason;
            try {
                String playerContent = site.recent().spider().playerContent(flag, requestId, VodConfig.get().getFlags());
                SpiderDebug.log("player", playerContent);
                Result result = Result.fromJson(playerContent);
                if (shouldFallbackPushSiteResult(key, result)) {
                    fallbackReason = result == null ? "" : result.getMsg();
                } else {
                    if (result.getFlag().isEmpty()) result.setFlag(flag);
                    result.setUrl(source.fetch(result, playerType));
                    result.setHeader(site.getHeader());
                    result.setKey(key);
                    return result;
                }
            } catch (Exception e) {
                if (PUSH.equals(key)) fallbackReason = e.getMessage();
                else throw e;
            }
            return fallbackPushPlayer(flag, requestId, playerType, fallbackReason, source);
        } else if (site.getType() == 4) {
            String fallbackReason;
            try {
                ArrayMap<String, String> params = new ArrayMap<>();
                params.put("play", requestId);
                params.put("flag", flag);
                String playerContent = call(site, params);
                SpiderDebug.log("player", playerContent);
                Result result = Result.fromJson(playerContent);
                if (shouldFallbackPushSiteResult(key, result)) {
                    fallbackReason = result == null ? "" : result.getMsg();
                } else {
                    if (result.getFlag().isEmpty()) result.setFlag(flag);
                    result.setUrl(source.fetch(result, playerType));
                    result.setHeader(site.getHeader());
                    return result;
                }
            } catch (Exception e) {
                if (PUSH.equals(key)) fallbackReason = e.getMessage();
                else throw e;
            }
            return fallbackPushPlayer(flag, requestId, playerType, fallbackReason, source);
        } else {
            Result result = new Result();
            result.setUrl(requestId);
            result.setFlag(flag);
            result.setHeader(site.getHeader());
            result.setPlayUrl(site.getPlayUrl());
            result.setParse(Sniffer.isVideoFormat(requestId) && result.getPlayUrl().isEmpty() ? 0 : 1);
            result.setUrl(source.fetch(result, playerType));
            SpiderDebug.log("player", result.toString());
            return result;
        }
    }

    static String resolvePushPlayerUrl(String id) {
        return PushParser.fromId(id).getUrl();
    }

    static boolean isLocalFileUrl(String url) {
        return url.regionMatches(true, 0, "file:", 0, 5);
    }

    static boolean shouldSniffPushUrl(String url) {
        if (!shouldSniffPushUrl(url, false)) return false;
        return !Sniffer.isVideoFormat(url);
    }

    static boolean shouldSniffPushUrl(String url, boolean videoFormat) {
        if (url == null || url.isEmpty() || isLocalFileUrl(url)) return false;
        boolean webUrl = url.regionMatches(true, 0, "http://", 0, 7) || url.regionMatches(true, 0, "https://", 0, 8);
        return webUrl && !videoFormat;
    }

    static boolean shouldFallbackPushSiteResult(String key, Result result) {
        return PUSH.equals(key) && (result == null || result.hasMsg() || result.getUrl().isEmpty());
    }

    private static Result fallbackPushPlayer(String flag, String url, int playerType, String reason, Source source) throws Exception {
        SpiderDebug.log("player", "push site fallback reason=%s", TextUtils.isEmpty(reason) ? "empty result" : reason);
        return pushPlayer(flag, url, playerType, source);
    }

    private static Result pushPlayer(String flag, String url, int playerType, Source source) throws Exception {
        // #41：先拆 ;{请求头} 块（与 HkRouter.splitEnhancement 同口径）再算 parse：
        // SNIFFER 正则是子串 find，带块的地址仍判为视频格式（parse=0），于是播放器直接请求
        // 字面含 ;{...} 的地址、服务端 404 → 0 KB/s；干净地址 + 真请求头才进播放器。
        Map<String, String> headers = new ArrayMap<>();
        String cleanUrl = stripPlayHeaders(url, headers);
        // #45：播放请求改发浏览器 UA。浏览器能播（Chrome UA）、应用 0 KB/s/涓流（OkHttp
        // 默认 UA okhttp/4.x）：不少 CDN 把非浏览器 UA 限速或拦掉。Referer 保留（防盗链
        // 要的就是本站 Referer）；已有 UA 时不覆盖。Exo 侧 MediaSourceFactory.applyHeaders
        // 会把 User-Agent 取出设为 setUserAgent，其余头进默认请求头。
        putBrowserUserAgent(headers);
        // #48：带头块的 m3u8（海阔直链）走本地清单代理：清单改由应用自己的 OkHttp
        //（浏览器 UA + 站点 Referer）取下来、相对分片转绝对、再喂给 ExoPlayer；
        // 分片仍经本代理转发（头一致）。这是海阔原版的做法（本地 AndServer
        // /clearM3u8），与 Exo 直接取清单只差取清单这一层。无头块或非 m3u8 不动。
        // 本地代理地址不嗅探（parse=0）：它是本机服务，返回的就是清单。
        String playUrl = cleanUrl;
        int parse = shouldSniffPushUrl(cleanUrl) ? 1 : 0;
        if (!cleanUrl.equals(url) && isM3u8Url(cleanUrl)) {
            // #49：代理模式下不发 Referer。浏览器对照：同一条 ffzy 链在手机浏览器
            //（Chrome UA、无 Referer）能播；#48（UA + Referer + 清洗 + 分片重代理）
            // 仍 0 KB/s / 网络读取失败。本版把能去掉的都去掉：不发 Referer、不清洗、
            // 分片直连 CDN，只留浏览器 UA。分片直连后 Exo 的分片请求也只带 UA。
            removeHeader(headers, "Referer");
            String proxyUrl = toLocalM3u8Proxy(cleanUrl, headers);
            if (proxyUrl != null) {
                playUrl = proxyUrl;
                parse = 0;
            }
        }
        Result result = new Result();
        result.setUrl(playUrl);
        result.setParse(parse);
        result.setFlag(flag);
        if (!headers.isEmpty()) result.setHeader(headers);
        result.setUrl(source.fetch(result, playerType));
        SpiderDebug.log("player", result.toString());
        return result;
    }

    /**
     * 拆播放地址里的 ;{请求头} 块：{@code url;{K@V&&K2@V2}} → 纯 url + headers。
     * 与 {@code HkRouter.splitEnhancement} 同口径（块内 K@V 以 && 分隔），但只拆 ;{...} 段，
     * 不动其它 ;（直链 query 里可能有 ;）。无块时原样返回。
     */
    static String stripPlayHeaders(String url, Map<String, String> headers) {
        if (url == null) return "";
        int brace = url.indexOf(";{");
        int braceEnd = brace >= 0 ? url.lastIndexOf('}') : -1;
        if (brace < 0 || braceEnd <= brace + 2) return url;
        if (headers != null) {
            String inner = url.substring(brace + 2, braceEnd);
            for (String kv : inner.split("&&")) {
                int at = kv.indexOf('@');
                if (at > 0) headers.put(kv.substring(0, at).trim(), kv.substring(at + 1).trim());
            }
        }
        return (url.substring(0, brace) + url.substring(braceEnd + 1)).trim();
    }

    // #45：与手机浏览器一致的 UA（RMX3800 真机型号），推送播放用它代替 OkHttp 默认 UA。
    private static final String BROWSER_UA = "Mozilla/5.0 (Linux; Android 14; RMX3800) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36";

    private static void putBrowserUserAgent(Map<String, String> headers) {
        if (headers == null) return;
        for (String key : headers.keySet()) {
            if ("User-Agent".equalsIgnoreCase(key)) return;
        }
        headers.put("User-Agent", BROWSER_UA);
    }

    // #48/#49：m3u8 直链走本地清单代理（M3u8.java），头随参数带过去；Nano 未启动时返回 null 走直连。
    // #49：再加 raw=1（不清洗、分片直连 CDN，见 M3u8.java）；Referer 由调用方在进代理前去掉。
    private static String toLocalM3u8Proxy(String cleanUrl, Map<String, String> headers) {
        int port = Proxy.getPort();
        if (port <= 0) return null;
        StringBuilder sb = new StringBuilder("http://127.0.0.1:")
                .append(port)
                .append("/m3u8?url=").append(URLEncoder.encode(cleanUrl, StandardCharsets.UTF_8))
                .append("&raw=1");
        String ua = headerValue(headers, "User-Agent");
        String referer = headerValue(headers, "Referer");
        if (ua != null) sb.append("&ua=").append(URLEncoder.encode(ua, StandardCharsets.UTF_8));
        // #50：referer 永远带上（为空表示“不发 Referer”，见 M3u8.java）；
        // 不带参数时 M3u8 会回落到 4gtv 默认值，#49 就是这么漏的。
        sb.append("&referer=").append(referer == null ? "" : URLEncoder.encode(referer, StandardCharsets.UTF_8));
        return sb.toString();
    }

    private static String headerValue(Map<String, String> headers, String name) {
        if (headers == null) return null;
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (name.equalsIgnoreCase(e.getKey())) return e.getValue();
        }
        return null;
    }

    private static void removeHeader(Map<String, String> headers, String name) {
        if (headers == null) return;
        String found = null;
        for (String key : headers.keySet()) {
            if (name.equalsIgnoreCase(key)) { found = key; break; }
        }
        if (found != null) headers.remove(found);
    }

    private static boolean isM3u8Url(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase(java.util.Locale.US);
        int cut = lower.indexOf('?');
        if (cut >= 0) lower = lower.substring(0, cut);
        int hash = lower.indexOf('#');
        if (hash >= 0) lower = lower.substring(0, hash);
        return lower.endsWith(".m3u8") || lower.endsWith(".m3u");
    }

    private static Result pushDetail(@NonNull String id, PushParser.Parsed push) throws Exception {
        Vod vod = new Vod();
        vod.setId(id);
        vod.setName(push.getName());
        vod.setPlayUrl(push.getUrl());
        vod.setPlayFrom(ResUtil.getString(R.string.push));
        vod.setPic(ResUtil.getString(R.string.push_image));
        Source.get().parse(vod.setFlags());
        expandDownloadedEpisodes(vod, push.getUrl());
        return Result.vod(vod);
    }

    /**
     * 播的是已下载的本地文件时，把同剧已下载完的集全列进选集行（按集数顺序），
     * 当前播的那集保持选中；不是下载文件、或同剧只有一集已下载时不动。
     * 点选集行切集走现有 onItemClick(Episode) → playerContent(PUSH) 直播本地文件。
     */
    private static void expandDownloadedEpisodes(Vod vod, String pushUrl) {
        if (vod == null || TextUtils.isEmpty(pushUrl) || vod.getFlags().isEmpty()) return;
        if (!pushUrl.regionMatches(true, 0, "file://", 0, 7)) return;
        String filePath = pushUrl.substring("file://".length());
        List<DownloadTask> tasks = DownloadStore.load();
        DownloadTask played = null;
        String dramaName = null;
        for (DownloadTask task : tasks) {
            if (task.isDone() && filePath.equals(task.filePath)) {
                played = task;
                dramaName = task.dramaName;
                break;
            }
        }
        if (dramaName == null) return;
        // 下载点播：详情与历史用真剧名、真海报，不再拿 file:// 地址当片名、纸飞机占位图当海报。
        // 老任务没有海报时不覆盖，仍留占位图。
        vod.setName(dramaName);
        if (played != null && !TextUtils.isEmpty(played.poster)) vod.setPic(played.poster);
        List<DownloadTask> done = new ArrayList<>();
        for (DownloadTask task : tasks) {
            if (task.isDone() && dramaName.equals(task.dramaName)
                    && !TextUtils.isEmpty(task.filePath) && new File(task.filePath).exists()) {
                done.add(task);
            }
        }
        if (done.size() < 2) return;
        done.sort((a, b) -> {
            int na = com.github.moyingshi.osc.tv.utils.Util.getEpisodeNumber(a.episodeName);
            int nb = com.github.moyingshi.osc.tv.utils.Util.getEpisodeNumber(b.episodeName);
            if (na != nb) return Integer.compare(na, nb);
            return Long.compare(a.createdAt, b.createdAt);
        });
        Flag flag = vod.getFlags().get(0);
        List<Episode> episodes = new ArrayList<>();
        Episode current = null;
        for (DownloadTask task : done) {
            Episode episode = Episode.create(task.episodeName, "file://" + task.filePath);
            episodes.add(episode);
            if (("file://" + task.filePath).equals(pushUrl)) current = episode;
        }
        flag.getEpisodes().clear();
        flag.getEpisodes().addAll(episodes);
        if (current != null) flag.toggle(true, current);
    }

    @NonNull
    public static Result searchContent(@NonNull Site site, @NonNull String keyword, boolean quick, @NonNull String page) throws Exception {
        SpiderDebug.log("search", "site=%s,keyword=%s,quick=%s,page=%s", site.getName(), keyword, quick, page);
        boolean hasPage = !page.equals("1");
        if (isSpider(site)) {
            String searchContent = hasPage ? site.spider().searchContent(keyword, quick, page) : site.spider().searchContent(keyword, quick);
            SpiderDebug.log("search", searchContent);
            Result result = Result.fromJson(searchContent);
            for (Vod vod : result.getList()) vod.setSite(site);
            return result;
        } else {
            ArrayMap<String, String> params = new ArrayMap<>();
            params.put("wd", keyword);
            params.put("quick", String.valueOf(quick));
            params.put("extend", "");
            if (hasPage) params.put("pg", page);
            String searchContent = call(site, params);
            SpiderDebug.log("search", searchContent);
            Result result = fetchPic(site, Result.fromType(site.getType(), searchContent));
            for (Vod vod : result.getList()) vod.setSite(site);
            return result;
        }
    }

    @NonNull
    public static Result action(@NonNull String key, @NonNull String action) throws Exception {
        Site site = VodConfig.get().getSite(key);
        SpiderDebug.log("action", "key=%s,action=%s", key, action);
        if (site.getType() == 3) return Result.fromJson(site.recent().spider().action(action));
        if (site.getType() == 4) return Result.fromJson(OkHttp.string(action));
        return Result.empty();
    }

    @NonNull
    public static Result fetchPic(@NonNull Site site, @NonNull Result result) throws Exception {
        if (site.getType() > 2 || result.getList().isEmpty() || !result.getVod().getPic().isEmpty()) return result;
        ArrayList<String> ids = new ArrayList<>();
        boolean empty = site.getCategories().isEmpty();
        for (Vod item : result.getList()) if (empty || site.getCategories().contains(item.getTypeName())) ids.add(item.getId());
        if (ids.isEmpty()) return result.clear();
        ArrayMap<String, String> params = new ArrayMap<>();
        params.put("ac", ac(site.getType()));
        params.put("ids", TextUtils.join(",", ids));
        try (Response response = OkHttp.newCall(site.getApi(), site.getHeader(), params).execute()) {
            result.setList(Result.fromType(site.getType(), response.body().string()).getList());
            return result;
        }
    }

    private static void setTypes(@NonNull Site site, @NonNull Result result) {
        result.getTypes().stream().filter(type -> result.getFilters().containsKey(type.getTypeId())).forEach(type -> type.setFilters(result.getFilters().get(type.getTypeId())));
        if (site.getCategories().isEmpty()) return;
        Map<String, Class> typeByName = new HashMap<>();
        result.getTypes().forEach(type -> typeByName.put(type.getTypeName(), type));
        List<Class> types = site.getCategories().stream().map(typeByName::get).filter(Objects::nonNull).toList();
        if (!types.isEmpty()) result.setTypes(types);
    }
}
