# #47 海阔播放去掉 Referer（修复版）

## Recovery anchor

- 目标：让海阔播放请求与手机浏览器一模一样（Chrome UA、无 Referer），解决 0 KB/s。
- 验收：装 mobile arm64，打开星辰点 01，看能不能播出来。播了就算过；还是 0 KB/s 则请求头已排除，下一手查播放器层/分片层。
- 当前文件：`app/src/main/java/com/github/moyingshi/osc/tv/api/hk/HkDetailBridge.java`（已改，未提交）；本文档（新建）。
- 已完成：代码改完、diff 复核（无 siteOrigin/originOf 残留）；待做：guard finish 提交打标 → 浏览器上传 → beta 构建 → 验包 → 发主人。
- 风险：无新风险。改动只删海阔直链的 Referer 追加，不动 pushPlayer、UA、懒解析、线路选择。
- 回滚：revert 本提交即可；Referer 追加逻辑在 git 历史里。

## 证据：#45 的 UA 不是病因

- 2026-12-08 19:17 主人发截图：《非常律师南田南》01 在 #45 上仍 0 KB/s，并问“你到底能不能行啊？”
- #45 已把播放 UA 改成 Chrome（RMX3800），仍 0 KB/s → UA 假设被证伪。
- 浏览器对照（12-07，主人实测“浏览器可以”）：同一条 ffzy 直链在手机浏览器能播。浏览器请求 = Chrome UA + 无 Referer。
- 应用请求（#45 之后）= Chrome UA + 本站 Referer。Referer 是与浏览器请求的最后一个差别。
- #36 追加 Referer 的理由（“MacCMS 站常拦无 Referer 直链”）被浏览器对照推翻：无 Referer 反而能播。

## 改动（仅 HkDetailBridge.java，-27/+11 行）

- `resolveEpisode` 不再给解析出的视频直链追加 `;{Referer@siteOrigin}`。
- 删掉因此无用的 `siteOrigin` 变量、两处调用参数、方法参数、以及 `originOf` 辅助方法。
- `pushPlayer` 的 UA 逻辑不变（#45 的 `putBrowserUserAgent` 仍在）；懒解析、线路、诊断 toast 不变。
- 诊断 toast 的 `;{` 截断留作防线（直链不再带后缀时不触发）。

## 验证

- 本地无 Android SDK，无法编译；以 CI 构建为准。
- 代码复核：grep 确认 `siteOrigin`/`originOf` 无残留；`Referer` 只剩 #47 注释；diff 仅删追加逻辑与死代码。
- 构建后核对：tag 含 -beta 且为预发布；mobile arm64 APK 大小与 SHA 与发布页一致；SHA 与 #45（18293061…）不同。

## 备注

- 若 #47 仍 0 KB/s：请求头已全部排除，下一手不再改头。候选：Exo HLS 清单改写（`ExoHlsAdblockDataSource`，默认开）或分片层问题；不再盲建诊断版，先想一个能在屏幕上一次说清的办法。
- 海阔分支仍不合 main；合 main 仍等主人点头。
