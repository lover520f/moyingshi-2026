# hk-play-probe（#43 播放探测，诊断版）

## 背景

- #42（pushPlayer 剥 `;{...}` + 真 Referer 头）后播放仍 0 KB/s（2026-12-07 13:44，主人 3 截图：《赤裸裸的人们》02）。
- 但主人按要求把 toast 里的 m3u8 贴进手机浏览器：**浏览器可以播**（截图：正常出画面，字幕“真实的爱”）。
- 结论：链接本身没问题，手机网络也通。差在应用发出的请求上——浏览器与应用只差两样：
  1. 浏览器发 Chrome UA、无 Referer；应用发 OkHttp 默认 UA（`okhttp/4.x`，RequestInterceptor 不注 UA，OkHttpDataSource 也没设 UA）+ `Referer: https://www.stcyf.com/`。
  2. 应用内还有 Exo 的 HLS 清单改写（ExoHlsAdblockDataSource，adblock 默认开）等环节，但先验请求本身是最可能的断点。
- 本机无法复现：ffzy 对本机出口 IP 地域封（换 Referer/UA 一律 403），云端浏览器同样 403。只能在主人手机上实测。

## 做法（诊断版，修好后删除）

- `SiteApi.pushPlayer` 里，算出干净地址 + 请求头后，起后台线程对同一条 m3u8 各 GET 一次，共三种发法：
  - A 有头：带播放器将发的请求头（Referer）。
  - B 无头：不带任何附加头。
  - C 仿浏览器：手机 Chrome UA，不带 Referer。
- 每次只读响应体开头判是否 `#EXTM3U` 清单；超时 4s；异常记“超时/异常”，不阻塞播放。
- 主线程 toast 一行：`播放探测 有头:200/清单 无头:200/清单 仿浏览器:200/清单`。
- 每次点播 m3u8 都探测一次（可重复触发，错过 toast 再点一集就有），只改 `SiteApi.java` 一个文件。

## 读数 → 下一步

- A=403、B=200 → Referer 是毒：下一版 `HkDetailBridge.resolveEpisode` 不再附 `;{Referer@…}`（ffzy 本就不要 Referer）。
- A=403、B=403、C=200 → OkHttp UA 是毒：下一版播放请求改发浏览器 UA。
- 三组都 200/清单 → 请求本身没问题，断点在 Exo 内（清单改写/缓存/内核），下一版改在播放器侧查（先看 adblock 清单改写）。
- 三组都 403/超时 → 应用出口被拦（与浏览器不同路），再议。

## 不碰

- 播放本身一行不改；不改海报逻辑（图1 歧义另案：分类 dt 求值也弹同一 toast，分类无图，故“图1：空”不能证明列表图为空——列表图已实取 class/12 页验证为真地址，两图床本机 curl 均 200）。
