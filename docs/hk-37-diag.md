# #37 海阔诊断版（屏幕诊断 + 海报 Referer 默认值）

## 目标

#36 只修好了集名（主人 2026-12-05 21:30 确认“集数对了”），但点 01 仍 0 KB/s、海报仍字母块。
懒解析整条链纸面上全通（垫片/解码/求值/request/无提前解码），断点只在真机运行；主人拉不到
logcat（2026-12-05 22:11 “我都做不到”），也没有应用内日志查看器（SpiderDebug 只进 logcat）。
本版不猜修法：把两处关键事实弹到屏幕上，主人各截一张图，下一版一次修好。另顺手带一个有
依据的海报小改（空 @Referer= 填站点 origin，见“海报改动”）。

## 改动

1. **播放诊断（HkSession + HkDetailBridge）**：`HkSession.lazyParse` 的 `@lazyRule=` 分支记下
   本次懒解析结论（`lastLazyDiag`，实例字段）：求值成功→目标地址；求值抛错→异常文本
   （`evalLazyJs` 的 catch 里记 `lastLazyError`）；求值返回空→“返回空→播原页”。`resolveEpisode`
   遇 `video://` 前缀（懒规则“直接播 input”，即解析出的地址不是 m3u8/mp4）时记
   “懒解析得非视频址→播原页”。`toVod` 每次开头清诊断、结尾若有含 `@lazyRule=` 的集被解析过，
   主线程弹一次 Toast（`Notify.show`，`Handler(Looper.getMainLooper()).post` 包一层，
   详情组装在后台线程跑）。文案形如：`海阔诊断 懒解析OK→https://cdn…/x.m3u8` /
   `海阔诊断 懒解析失败：…` / `海阔诊断 懒解析得非视频址→播原页`。只弹一次（首个含
   @lazyRule= 的集），不刷屏。
2. **海报诊断（HkJsRuntime.setResultFromJs）**：拼完 pic 后主线程弹一次 Toast，显示首条
   `图1：<pic>`（截 200 字）。每次列表/分类/搜索求值弹一次，诊断版可接受。
3. **海报 Referer 默认值（HkJsRuntime.resolvePic 附近）**：pic 含 `@Referer=` 且值为空时，
   填成当前页 origin（`scheme://host[:port]`，新增 `originOf` 小工具，与 HkDetailBridge
   的同名方法口径一致）；没有 `@Referer=` 指令的 pic 不动。只影响海阔 pic，不动其它图。
   依据：规则 pic 就是 `data-original + '@Referer='`（空值）；ImgUtil 会剥掉 @ 指令，
   等于不发 Referer；MacCMS 图床常拦无 Referer 的直链（2026-12-04 海报审计的第二可
   能原因；第一可能“相对地址”#36 已修，但截图仍全是字母块）。

## 验收（真机）

- 开星辰列表：截“图1：…”Toast；海报是否出现。
- 开任意详情页：截“海阔诊断 …”Toast；点 01，看是否播出画面。
- 两张截图即定下一版修法：懒解析OK但仍 0 KB/s→播址/播放器侧；懒解析失败→按异常文本修
  求值/取页/正则；图1 为空或纯文本→取图侧；图1 为绝对地址仍无图→图床/Referer 侧。

## 影响面

- 只动海阔三处 + 任务文档；不碰播放器、内核、同步分支。Toast 只在海阔列表/详情求值时出现，
  诊断版临时行为，定案后下一版去掉。
- 构建：beta 通道（release_channel=beta，绝不用 auto）；验包后交付验收清单；不合 main。

## 恢复锚点

- 基线：本地 `test/hk-replicate-1` @ `cbd8b22f`（#36，远端头 99bdf0d）。
- 未完成：本地提交、上传、构建、交付。
