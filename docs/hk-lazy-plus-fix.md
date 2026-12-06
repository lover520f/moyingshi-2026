# 懒解析 `+` 号修复（海阔播放 0 KB/s 根因）

## 完成句

修好星辰规则详情懒解析在 `lazyRule#12` 报“缺少 ';'”导致回退播 HTML 页（0 KB/s）的问题：
`HkSession.lazyParse` 的 `@lazyRule=` 分支改用保 `+` 解码，下一版一次修好并由主人点 01 验播。

## 诊断（2026-12-06 21:09，主人 #38 诊断版三张截图）

- 三张截图（《我的甜蜜家园》01、《天赋》01、《天赋》）同款提示：
  `海阔诊断 懒解析失败：org.mozilla.javascript.EvaluatorException: 在语句前面缺少 ";" (lazyRule#12)`，
  播放仍 8 KB/s / 2 KB/s 转圈（回退播了 .html 页）。诊断版的目的达到了：原因已命名。
- 根因（Node 复现 `/tmp/hk37-repro.js`，规则文本静态读取，未执行规则、未取数）：
  星辰 dt 的懒回调第 12 行是 `return 'video://'+input`，是整个回调里唯一带 `+` 的一行。
  `URLDecoder.decode` 是表单口径，会把字面 `+` 解成空格；标记体在到达 `lazyParse` 前
  已被解过一次（`%2B`→`+`），`lazyParse` 再经 `unescape`（`URLDecoder.decode`）解第
  二次，`+` 变空格 → 第 12 行变成 `return 'video://' input` → Rhino 报“缺少 ';'”。
  单解复现：解码后与原码逐字节相同、可正常解析；双解复现：第 12 行恰为
  `return 'video://' input`，解析失败，报错位置与真机一致。
- 第一次解码的发生位置未在代码里定位：整条详情链（dt 求值→setResult→detail→toVod→
  resolveEpisode→resolveSync→lazyParse）里没有第二个 `URLDecoder.decode`；垫片只做
  一次 `encodeURIComponent`。两种可能：Rhino 的 `encodeURIComponent` 未把 `+` 编成
  `%2B`（则标记出 dt 时已带字面 `+`，`lazyParse` 的一次解码即致错），或详情链外某处
  先解了一次。无论哪种，下面的修法都正确（见“修法”），无需再定位。

## 修法（HkSession.java 一处）

- `lazyParse` 的 `@lazyRule=` 分支：`unescape(...)` 改为新增的 `decodeLazyBody(...)`：
  先把字面 `+` 护成 `%2B` 再 `URLDecoder.decode`。标记单编码到达时（无字面 `+`）
  护码是空操作，解码结果正确；标记已解过一次到达时（带字面 `+`），护码保住 `+`，
  解码结果同样正确。两种到达状态收敛到同一正确结果。
- 不动 `unescape`（它是 n52.e() 的通用口径，别处可能依赖表单语义）；
  不动垫片（标记格式是 lazyParse / HkRouter.play / 干跑分类器三方共识，改一处要动三处）。

## 已知遗留（本次不动）

- 干跑分类器（`HkEpisodeDryClassifier.classifyLazyItem`）对懒标记体只做
  `decodeConflict`（全角还原），不做 URL 解码：它拿到的仍是百分号编码的码体，
  `evalLazyDry` 求值必在首行失败，恒回 UNKNOWN。只影响分类标（干跑不删条目、
  集数已正常显示），与本次播放故障无关，另开任务再修。

## 验收（真机，诊断版 #38 同款操作）

- 装本版后开星辰详情，提示应为 `海阔诊断 懒解析OK→https://…m3u8`（或 mp4 直链），
  点 01 应出画面、不再 0 KB/s；海报另看（#37 的 Referer 默认值已在 #38 里）。
- 若仍失败，以新提示文本为准再定修法，不猜修。

## 执行信息

- 任务：hk-lazy-plus-fix，quick-fix；作用域：`app/src/main/java/com/github/moyingshi/osc/tv/api/hk/HkSession.java`、`docs/hk-lazy-plus-fix.md`。
- 时间：2026-12-06 21:09 CST 起；预计：改码+Node 验证+提交约 10 分钟，上传约 5 分钟，构建约 12 分钟，约 21:40 前交付验收包。
- 最省验证：Node 模拟两种到达状态（单编码 / 已解一次）经新解码后与原 IIFE 逐字节相同且可解析；CI beta 构建通过；主人真机点 01 出画面。
- 基线：本地 `test/hk-replicate-1` @ `f6c8d43`（远端头，与 #38 一致；本地提交 35ce9935 的内容已在远端）。

## 验证（Node，2026-12-06 21:16）

`/tmp/hk38-fix-test.js`，5/5 通过：新解码在单编码到达、已解一次到达两种状态下
结果都与原 IIFE 逐字节相同且可解析；对照组（旧 `unescape` 处理已解一次的标记）
复现真机错误 `Unexpected identifier 'input'`（即 Rhino 的“缺少 ';'”）。

## 恢复锚点

- 目标：懒解析不再因 `+` 被吃掉而在 `lazyRule#12` 失败；主人点 01 出画面。
- 状态：诊断已完成（根因命名，Node 复现）；修法已实施（`decodeLazyBody`，Node 5/5 通过）。
- 下一步：提交，打恢复 tag，上传，触发 beta 构建，验包交付。
