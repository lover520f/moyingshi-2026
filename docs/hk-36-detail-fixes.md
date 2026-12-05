# hk-36-detail-fixes — 海阔详情页三件修（#35 验收后）

## Recovery anchor

- 目标：一次修好 #35 真机验收报出的三件毛病，编一版 beta（#36）发主人验收。
  验收：星辰规则点视频卡进详情页，集名是干净的 01/02…（不再是 `<a href=…>` 原始 HTML）；
  点一集能播出画面（不再 0 KB/s）；列表卡片与详情海报有图（不再是字母块）。
- 分支/HEAD：`test/hk-replicate-1` @ `9edc14e3`（#35 代码）。guard：`hk-36-detail-fixes`（quick-fix）。
- 完成态：本地 commit + recovery tag；两文件经浏览器上传到 `test/hk-replicate-1`；
  beta 构建成功（tag 含 `-beta`），mobile arm64 APK 校验后交付主人验收。
- 未完成：本地 commit、上传、构建、交付。

## 根因（均已在代码里定位，2026-12-05 20:31 主人 #35 验收：能进详情页，但播不出、无海报、集名乱码）

1. 集名乱码 — `HkJsRuntime.doParseDomForHtml` 无条件返回首个元素的 `outerHtml()`，
   忽略选择器链的提取后缀。星辰详情规则 `parseDomForHtml(list[j], 'a&&Text')` 拿到的
   是整段 `<a href="/play/250915-1-1.html">01</a>`。修：有 extraction 时走 `extractFirst`，
   无提取才回 outerHtml（保住无后缀时取 HTML 的旧行为）。
2. 播不出 0 KB/s — `BOOTSTRAP_SHIM` 里 `$().lazyRule(f)` 的垫片实现是 `return u`，
   直接把规则的懒解析函数扔了。星辰 dt 里 `lazy = $('').lazyRule(fn)` 得 `''`，
   集地址 `parseDom(list[j],'a&&href') + lazy` 只有相对 `.html` 播放页地址、没有
   `@lazyRule=` 标记，`lazyParse` 从不跑取直链；`isPlayable` 只看协议头，`.html`
   地址照样放行，播放器拿到播放页当视频播 → 0 KB/s。修：垫片把函数序列化成
   `u + '@lazyRule=.js:' + encodeURIComponent('(' + f.toString() + ')()')`，
   与 `lazyParse` 的 `@lazyRule=` 分支 + `evalLazyRuleJs` 的 `.js:` 剥前缀对上；
   函数体里的 `+`/`;`/`{}` 经 encodeURIComponent 后不再被 `unescape`（URLDecoder，
   `+`→空格）或 `stripLazyMarkers`（遇 `;` 截断）破坏。
3. 没海报 — 规则 JS 经 `setResult` 回填的卡片（`HkItem.fromJs`）pic 原样取用，
   相对地址（`/uploads/…`）从不拼成绝对地址，Glide 加载失败变字母块（2026-12-04
   海报审计的最可能成因）。修：`setResultFromJs` 里按当前页地址
   （`currentDocUrl`，回退 `currentUrl`）把相对 pic 拼成绝对地址；非地址纯文本
   不拼；既有日志（前 3 条 title/pic）现打的是拼完后的地址，直接可判。
   详情头图同路：详情条目经 `runtime.getResults()` → `HkDetailItem.fromHkItem`，
   一处修、列表+详情同好。
4. 保险 — `HkDetailBridge.resolveEpisode` 解析出的视频直链后附
   `;{Referer@<详情页 origin>}`（`splitEnhancement` 的 `;{Key@Value}` 请求头块口径，
   播放链认）；这类 MacCMS 站常拦无 Referer 的直链。已有 `;{` 块或非 http(s) 地址不追加。

## 改动文件

- `app/src/main/java/com/github/moyingshi/osc/tv/api/hk/HkJsRuntime.java`
  （BOOTSTRAP_SHIM lazyRule、doParseDomForHtml、setResultFromJs + resolvePic）
- `app/src/main/java/com/github/moyingshi/osc/tv/api/hk/HkDetailBridge.java`
  （resolveEpisode 加 Referer，toVod 传 pageUrl 的 origin）

## 验证

- 最便宜的决定性检查：Node 模拟垫片往返（encodeURIComponent → Java URLDecoder 语义解码
  → IIFE 求值，桩 `request`/`input`，断言返回直链 m3u8/mp4）；本地无 Java SDK，
  编译由 CI beta 构建把关；真机验收由主人做（集名、播放、海报三项）。
- 不碰：`isPlayable` 的协议头口径（改它会波及其他规则的嗅探/直链）；图片 Referer
  （Glide 侧，待 #36 的 pic 日志证明绝对地址仍失败时再做）；合并到 main（等主人点头）。

## 风险

- `f.toString()` 在 Rhino 里应返回函数源码；若某规则传的不是函数，垫片按字符串原样包
  `encodeURIComponent`（`typeof` 分支）。CI 编过、真机播出即证实。
- Referer 追加只影响海阔详情解析出的直链；普通 VOD/推送路径不动。
