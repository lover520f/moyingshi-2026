package com.github.moyingshi.osc.tv.api.hk;

import android.text.TextUtils;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 列表空页可见报错：最近一次列表求值的结果备注，按规则 key 存取。
 * <p>
 * 只记，不改求值/取数/超时行为：求值失败时记异常的简短信息；求值完成但无结果时记
 * “完成无结果（url=…）”，与失败区分开。{@code HkListFragment} 空页读它显示原因；
 * 无备注时空页保持原来的“暂无内容”。
 */
public final class HkLastError {
    private HkLastError() {
    }

    private static final ConcurrentHashMap<String, String> NOTES = new ConcurrentHashMap<>();

    /** 记一次失败原因（异常的简短信息，如 ReferenceError: $ is not defined）。 */
    public static void record(String key, String reason) {
        if (TextUtils.isEmpty(key) || TextUtils.isEmpty(reason)) return;
        NOTES.put(key, reason);
    }

    /** 记“求值完成但无结果”，与失败区分开。 */
    public static void recordEmpty(String key, String url) {
        if (TextUtils.isEmpty(key)) return;
        NOTES.put(key, "完成无结果（url=" + (url == null ? "" : url) + "）");
    }

    /** 取最近一次备注；没有时返回 null。 */
    public static String note(String key) {
        if (TextUtils.isEmpty(key)) return null;
        return NOTES.get(key);
    }

    /** 新一轮第 1 页加载开始时清掉旧备注，避免过期原因留在空页上。 */
    public static void clear(String key) {
        if (TextUtils.isEmpty(key)) return;
        NOTES.remove(key);
    }
}
