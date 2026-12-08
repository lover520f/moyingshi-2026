# #49 海阔播放照浏览器样子来（修复版）

## Recovery anchor

- 目标：星辰点 01 能播出来。验收：装 mobile arm64，打开星辰点 01，看能不能播。
- 当前文件：SiteApi.java、M3u8.java（已改，未提交）；本文档（新建）。
- 已完成：代码改完、diff 复核（两文件括号平衡）；待做：guard finish 提交打标 → 浏览器上传 → beta 构建 → 验包 → 发主人。
- **编译失败 00:06**：#49 首次构建失败（run 48091008454）：M3u8.java `clean` 变量只在 `if (!raw)` 块内声明，块外的日志行引用它，编译报错 cannot find symbol。修复（hk-49-compile-fix）：`clean` 提到 if 之前声明（初始 null），日志行加 null 保护；raw 时不清洗也不记数。重编中。
- 风险：见“未解决”。回滚：revert 本提交即可。
- 期限：主人 12-08 19:27 给了两天，至 12-10 晚；播不出来按他说的办（删库）。

## 证据：#48 失败

- #48  verdict 23:09（主人 2 截图）：《第二个信号》01 仍 0 KB/s 转圈；《女帝座下第一权臣》快报错“网络读取失败，请检查网络、请求头或更换线路”。
- #48 排除的是清单获取层（清单改走本地代理仍不行）。剩余嫌疑：清洗器（代理与 Exo 共用）、分片重代理、Referer。
- 浏览器对照（12-07 已证）：同一条 ffzy 链在手机浏览器（Chrome UA、无 Referer）能播。本版把应用侧能去掉的都去掉，只留浏览器 UA。

## 改动

- `SiteApi.pushPlayer`：代理模式下先去掉 Referer（`removeHeader`），再进代理；Result 头只剩 UA，分片直连后 Exo 的分片请求也只带 UA。Nano 未启动走直连时同样无 Referer（浏览器同款请求，可接受）。
- `SiteApi.toLocalM3u8Proxy`：代理地址再加 `&raw=1`。
- `M3u8.java`：`doResponse` 读 `raw` 参数；`playlist(raw=true)` 跳过 `HlsAdblockPipeline` 清洗，直接用原始清单；`rewrite(raw=true)` 分片只转绝对地址、不包一层本代理（URI 属性同理）。`raw` 为空时保持原行为，直播源不动。
- HkDetailBridge 不动：`#36` 的 Referer 追加仍在，pushPlayer 里拆出来再去掉（追加是携带站点 origin 的机制）。

## 验证

- 本地无 Android SDK，无法编译；以 CI 构建为准。
- 代码复核：两文件 diff 已读；SiteApi/M3u8 括号平衡；`raw` 只影响带 `raw=1` 的代理请求；`removeHeader` 只动本次 pushPlayer 新建的 headers。
- 构建后核对：tag 含 -beta 且为预发布；mobile arm64 APK 大小与 SHA 与发布页一致；SHA 与 #48（aab1085e…）不同。

## 未解决 / 下一步

- 若 #49 仍不行：头、清洗、分片代理三层都已排除，剩下的是播放器本身（Exo HLS 配置 / 清单处理）或 URL 交接问题。届时不再改头，改从播放器侧查（例如给 Exo 换内核试播同一条链，或对同一条链做最小复现）。
- 若 #49 播了：三处改动混在一起，事后分不清是哪一处起效；先保能播，拆分验证以后再说（不耽误期限）。
- 海阔分支仍不合 main；合 main 仍等主人点头。
