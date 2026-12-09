# #50 海阔播放真正不发 Referer（修复版）

## Recovery anchor

- 目标：星辰点 01 能播出来。验收：装 mobile arm64，打开星辰点 01，看能不能播。
- 当前文件：SiteApi.java、M3u8.java、ExoHlsAdblockDataSource.java（已改，未提交）；本文档（新建）。
- 已完成：代码改完、diff 复核（三文件括号平衡）；待做：guard finish 提交打标 → 浏览器上传 → beta 构建 → 验包 → 发主人。
- 风险：见“未解决”。回滚：revert 本提交即可。
- 期限：主人 12-08 19:27 给了两天，至 12-10 晚；播不出来按他说的办（删库）。

## 证据：#49 为什么失败（读码确认，不是猜）

- #49 verdict 09:03（主人截图）：《凤鸣天京》01 仍 0 KB/s 转圈。
- #49 本意“不发 Referer”，但 `M3u8.java request()` 在 referer 参数缺失时回落到 `DEFAULT_REFERER`（4gtv），且同时发 `Origin: 4gtv`。#49 的 pushPlayer 去掉 Referer 后，`toLocalM3u8Proxy` 根本不带 referer 参数，所以代理实际发的是 `Referer: https://www.4gtv.tv/` + `Origin: https://www.4gtv.tv/`——不是浏览器的“无 Referer”。给 ffzy/fengbao 发一个错站的 Referer，正是防盗链会拦的形状。
- 第二处：`ExoHlsAdblockDataSource` 会对本机代理的清单再洗一次（按 Content-Type 识别，不看 URL 后缀），#49 的 raw 只免了代理侧清洗，Exo 侧的清洗仍在。

## 改动

- `SiteApi.toLocalM3u8Proxy`：referer 永远带上（为空表示“不发 Referer”）；不带参数时 M3u8 会回落到 4gtv 默认值，#49 就是这么漏的。
- `M3u8.java request()`：referer 三态——null（无参数，直播源）用 4gtv 默认值；空串（调用方显式“不发 Referer”）不发 Referer 也不发 Origin；非空用给定值。ua：null/空用默认值，非空用给定值。
- `ExoHlsAdblockDataSource.open()`：本机地址（127.0.0.1/localhost）的清单不再重复清洗，直接透传上游。直播源的清单同样经本代理洗过，不受影响。
- pushPlayer 的去 Referer、raw=1、分片直连保持 #49 不变；懒解析、线路、诊断 toast 不变。

## 验证

- 本地无 Android SDK，无法编译；以 CI 构建为准。
- 代码复核：三文件 diff 已读；括号平衡；`clean` 作用域问题已在 #49 修复中解决（本次未动 playlist）；`Uri` 已在 ExoHlsAdblockDataSource 中 import；`isLocalhost` 只用于 open() 内的提前返回。
- 构建后核对：tag 含 -beta 且为预发布；mobile arm64 APK 大小与 SHA 与发布页一致；SHA 与 #49（37b8b7eb…）不同。

## 未解决 / 下一步

- 若 #50 仍不行：请求头（UA/Referer/Origin）、清单获取、清洗、分片代理四层都已排除，剩下的是播放器本身（Exo HLS 配置 / 清单处理）或 URL 交接。届时改从播放器侧查：同一条链换 ijk/mpv 内核试播，或做最小复现。不再改头。
- 若 #50 播了：海报仍是另一件事（图片加载层），另起一版。
- 海阔分支仍不合 main；合 main 仍等主人点头。
