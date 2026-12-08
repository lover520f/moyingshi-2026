# #48 海阔播放走本地清单代理（修复版）

## Recovery anchor

- 目标：星辰点 01 能播出来。验收：装 mobile arm64，打开星辰点 01，看能不能播。
- 当前文件：SiteApi.java、M3u8.java、HkDetailBridge.java（已改，未提交）；本文档（新建）。
- 已完成：代码改完、diff 复核（三文件括号平衡，HkDetailBridge 与 #45 版只差 1 行注释）；待做：guard finish 提交打标 → 浏览器上传 → beta 构建 → 验包 → 发主人。
- 风险：见“未解决”。回滚：revert 本提交即可（#47 的回滚包含在内）。
- 期限：主人 12-08 19:27 给了两天，至 12-10 晚；播不出来按他说的办（删库）。

## 证据：海阔原版怎么播（拆 8.83 未加固包，子代理完成，我已抽查验证）

- 播放器 ExoPlayer 2.15.1 + OkHttp；UA 是设备真实 WebView UA（与 #45 同类，非决定因素）。
- Referer 照发（头块进 OkHttp 默认头，清单+分片都带）。#47 去 Referer 方向反了，已停掉 #47 构建（run 48048999235，commit c017684，停时 In progress；发布页可能冒出 #47 包，别装）。
- **清单走本地代理**：命中去广告规则时起 AndServer，播址变 `http://127.0.0.1:<port>/clearM3u8?rule=…&url=…&headers=…`；代理用自家 HTTP 栈带头取清单、递归代理变体、相对分片转绝对、按规则去广告，再喂给 ExoPlayer；分片直连 CDN。dex 里 M3u8ClearUtil、M3u8ClearAdRule、clearM3u8?rule=、AndServer、127.0.0.1 均已验证存在。
- 未证实：代理规则是运行时加载的，星辰/ffzy 是否命中某条规则未知。所以本版不照搬“只命中规则才代理”，而是**带头块的 m3u8 一律走本地代理**——实验设计上只改变清单获取层。

## 改动

- `SiteApi.pushPlayer`：带 `;{…}` 头块的 m3u8 直链，播址改写成本地代理 `http://127.0.0.1:<port>/m3u8?url=…&ua=…&referer=…`（端口取 `Proxy.getPort()`，Nano 未启动时返回 null 走直连）；parse=0（不嗅探本机地址，因 Sniffer 遇 `url=http` 会判非视频格式）。无头块或非 m3u8 不动。
- `M3u8.java`：`doResponse` 读 `ua`/`referer` 参数；`request()` 有参数时用它们且不发 Origin，无参数时保持 4gtv 默认值（直播源行为不变）；`playlist()`/`rewrite()`/`proxy()` 把头带进重写的分片地址；`proxy()` 端口取实际 Nano 端口（不写死 9978），用全限定名 `com.github.catvod.Proxy`（本包内已有 server.process.Proxy，import 会冲突）。
- `HkDetailBridge.java`：回滚 #47，恢复 #36 的 `;{Referer@…}` 追加（siteOrigin/originOf 全数恢复），与 #45 版只差 1 行 #48 注释。
- #45 的浏览器 UA 保留；懒解析、线路、诊断 toast 不变。

## 验证

- 本地无 Android SDK，无法编译；以 CI 构建为准。
- 代码复核：三文件 diff 已读；SiteApi/M3u8 括号平衡；HkDetailBridge 与 #45 版只差 1 行注释；`Proxy` 在 SiteApi 无同名冲突，M3u8 用全限定名。
- 构建后核对：tag 含 -beta 且为预发布；mobile arm64 APK 大小与 SHA 与发布页一致；SHA 与 #45（18293061…）不同。

## 未解决 / 下一步

- 若 #48 仍 0 KB/s：清单获取层已排除，下一个嫌疑是 `HlsAdblockPipeline` 清单清洗（代理与 Exo 共用同一清洗器）或分片层。届时先试关广告拦截（Setting.isAdblock）再定，不再改头。
- 若 #48 播了：海报仍是另一件事（图片加载层），另起一版，不混在这版里。
- 海阔分支仍不合 main；合 main 仍等主人点头。
