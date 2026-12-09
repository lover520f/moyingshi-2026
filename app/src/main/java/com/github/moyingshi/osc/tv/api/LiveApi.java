package com.github.moyingshi.osc.tv.api;

import okhttp3.HttpUrl;
import com.github.catvod.utils.Auth;
import androidx.annotation.NonNull;

import com.github.moyingshi.osc.tv.R;
import com.github.moyingshi.osc.tv.api.config.LiveConfig;
import com.github.moyingshi.osc.tv.api.parser.EpgParser;
import com.github.moyingshi.osc.tv.api.parser.LiveParser;
import com.github.moyingshi.osc.tv.bean.Channel;
import com.github.moyingshi.osc.tv.bean.Epg;
import com.github.moyingshi.osc.tv.bean.EpgData;
import com.github.moyingshi.osc.tv.bean.Group;
import com.github.moyingshi.osc.tv.bean.Live;
import com.github.moyingshi.osc.tv.bean.Result;
import com.github.moyingshi.osc.tv.player.Source;
import com.github.moyingshi.osc.tv.setting.LiveEpgSetting;
import com.github.moyingshi.osc.tv.utils.Formatters;
import com.github.catvod.net.OkHttp;

import java.time.LocalDate;
import java.time.ZoneId;

public class LiveApi {

    public static void parse(@NonNull Live item) throws Exception {
        LiveParser.start(item.recent());
        item.getGroups().removeIf(Group::isEmpty);
        if (item.getGroups().isEmpty() || item.getGroups().get(0).isKeep()) return;
        item.getGroups().add(0, Group.create(R.string.keep));
        LiveConfig.get().applyKeepsToGroups(item.getGroups());
    }

    public static boolean parseXml(@NonNull Live item) {
        return LiveEpgSetting.getXmlUrls(item).stream().map(url -> startXml(item, url)).reduce(false, Boolean::logicalOr);
    }

    @NonNull
    public static Epg getEpg(@NonNull Channel item, @NonNull ZoneId zoneId) {
        String today = LocalDate.now(zoneId).format(Formatters.DATE);
        for (int offset : new int[]{-1, 0, 1}) fetchEpgDay(item, zoneId, offset);
        return item.getDataList().stream().filter(epg -> epg.equal(today)).findFirst().orElseGet(Epg::new).selected();
    }

    @NonNull
    public static Result getUrl(@NonNull Channel item) throws Exception {
        return authorize(item, resolveUrl(item));
    }

    @NonNull
    public static Result getUrl(@NonNull Channel item, @NonNull EpgData data) throws Exception {
        Result result = resolveUrl(item);
        result.setUrl(item.getCatchup().format(result.getRealUrl(), data));
        if (item.isRtsp()) result.getHeader().put("rtsp_range", data.getRange());
        return authorize(item, result);
    }

    private static Result resolveUrl(Channel item) throws Exception {
        Source.get().stop();
        Result result = item.result();
        result.setUrl(Source.get().fetch(result));
        return result;
    }

    private static Result authorize(Channel item, Result result) {
        HttpUrl url = HttpUrl.parse(result.getRealUrl());
        if (url != null) result.setAuth(Auth.Context.forPlayback(url, Auth.authorization(result.getHeader()), item.getAuth()));
        return result;
    }

    private static boolean startXml(Live item, String url) {
        try {
            EpgParser.start(item, url);
            return true;
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    private static void fetchEpgDay(@NonNull Channel item, @NonNull ZoneId zoneId, int offset) {
        String date = LocalDate.now(zoneId).plusDays(offset).format(Formatters.DATE);
        String url = item.getEpg().replace("{date}", date);
        boolean need = url.startsWith("http") && item.getDataList().stream().noneMatch(epg -> epg.equal(date));
        if (need) item.setData(Epg.objectFrom(OkHttp.string(url), item.getTvgId(), zoneId));
    }
}
