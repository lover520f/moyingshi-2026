# #45 播放改发浏览器 UA（修复版）

## Recovery anchor

- 目标：海阔播放 0 KB/s / 涓流（6–18 KB/s、播不出来）一次修好。#44 弹窗在已安装的真机上没弹出来，探测路线已死，不再追探测，改成直接修最可能的病因。
- 分支：test/hk-replicate-1（本地 HEAD 3bed562b，#44 弹窗版）。
- 本次改动：仅 `app/src/main/java/com/github/moyingshi/osc/tv/api/SiteApi.java` + 本文件。
- 保护的既有脏文件：`docs/hk-lazy-plus-fix.md`，不得纳入本次提交。
- 下一步：浏览器上传 2 文件 → 选 beta 构建 → 验包（mobile arm64 + SHA）→ 交付主人点 01 验收。

## 证据（2026-12-07 晚）

- 懒解析已通：详情 toast 多次 `懒解析OK→https://…m3u8`（ffzy / fengbao / feifei-play 三个 host 都出现过），图 URL 真实。链接本身没问题。
- 浏览器对照：主人把 toast 里的 ffzy m3u8 贴进手机浏览器，**浏览器可以**播。同一条链、同一部手机、同一网络，浏览器行、应用不行，差的只剩请求本身和播放器栈。
- 应用侧症状：樱笋 01/02 先是快失败 NETWORK_IO，后来疾风劲草 01/02 在 6–18 KB/s 涓流、00:00 播不出来。不是瞬间 403（否则会快失败），是被慢慢放水——像 CDN 对非浏览器 UA 限速。
- 探测已死：#43 toast 从没出现过（太慢、被顶掉）；#44 改成常驻弹窗后，主人 21:25 发 7 张截图、21:38 确认「装了没有弹」。弹窗机制本身没发出来（App.activity() 切换窗口期 / 弹窗被吞），不再修探测。
- 代码核实：`pushPlayer` 的请求头经 `Result.setHeader → PlaySpec → MediaSourceFactory.applyHeaders`，其中 `removeUserAgentHeader` 会把 `User-Agent` 取出调 `factory.setUserAgent`，其余头进默认请求头。所以在 `pushPlayer` 的 headers 里放 `User-Agent`，Exo 一定会按这个 UA 发请求。之前没放 UA 时，OkHttp 的 BridgeInterceptor 会补默认 UA `okhttp/4.x`。

## 改动

- `SiteApi.pushPlayer`：删掉 `probePlayHeaders(cleanUrl, headers)` 调用，改调 `putBrowserUserAgent(headers)`。
- 新增 `BROWSER_UA`（与 #43 探测用的仿浏览器 UA 同一串，含 RMX3800 真机型号）+ `putBrowserUserAgent`：headers 里已有 `User-Agent`（忽略大小写）时不覆盖；否则写入浏览器 UA。
- Referer 保留：`#36` 追加的 `;{Referer@本站}` 仍由 `stripPlayHeaders` 拆进 headers。防盗链要的就是本站 Referer；浏览器对照能播也只是证明 ffzy 不查 Referer，不能证明 Referer 有毒。UA 是已知机器人签名，Referer 是合法同站头，先只动 UA。
- 删除 #43/#44 全部探测代码：`PROBE_CHROME_UA`、`probePlayHeaders`、`showProbeDialog`、`probeGet`，以及随之无用的 import（Activity、Uri、Handler、Looper、WebHtvAlertDialogBuilder、Notify、TimeUnit、okhttp3.Request）。`SiteHealthStore` 的 import 误删后已恢复（该文件他处仍在用）。`okhttp3.Call` 原本就无引用，留着不动。
- 影响面：只改 `pushPlayer`（推送播放路径，海阔选集点播走的就是它）。其余站源、解析、播放器不变。

## 验证

- 本地无 Android SDK，无法编译；CI 是第一道编译检查。构建成功后核对 mobile arm64 APK 大小 + SHA-256 与发布页一致再交付。
- 真机验收（主人）：装 #45，打开星辰，点任意一集 01。能播 = 修好；仍涓流/失败 = 下一步再动 Referer（复刻浏览器无 Referer 的请求）或查分片层。

## 回滚

- 本次提交只改一个文件一个行为：删 `putBrowserUserAgent(headers)` 调用、恢复探测删除前的 `probePlayHeaders` 即可回滚（探测代码见 git 历史 3bed562b）。恢复 tag 见 finish 输出。
