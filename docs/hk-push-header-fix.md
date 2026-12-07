# hk-push-header-fix：PUSH 播放链拆 `;{Referer@...}` 头块

## 完成句
PUSH 播放链把 `;{Referer@...}` 头块拆成真请求头，m3u8 以干净地址进播放器；懒解析诊断 toast 附带详情海报地址，海报仍可凭截图定因。

## 用户验收结论（#40，2026-12-07 11:30，5 张截图）
- 懒解析已修好：三张详情截图的 toast 都是 `海阔诊断 懒解析OK→https://…m3u8`（ffzy 两条、fengbao 一条），`+` 解码 bug 已解决。
- 播放仍 0 KB/s 转圈：《天命在我手》02、《谜局鉴宝》01 都是 0 KB/s。
- 海报仍是字母块：列表全部卡片无海报；分类行仍带 `""""`（`"""" :)`、`""""电视剧`，规则 setTabs 标题原样， cosmetic，本次不动）。

## 根因（代码已核实）
#36 在 `HkDetailBridge.resolveEpisode` 给解析出的直链追加 `;{Referer@<siteOrigin>}`，
注释写“播放链认”，但 PUSH 播放链上没有任何代码认这个语法：
- `PushParser.fromId` 只剥 `push://` 和 `|title`，后缀原样通过。
- `Source.fetch`：https 无 extractor 匹配，原串返回。
- `SiteApi.pushPlayer`：不拆不剥。
- `Sniffer.isVideoFormat` 的 SNIFFER 正则是子串 `find()`（未锚定末尾），带后缀的地址仍判为
  视频格式 → `parse=0` → 播放器直接请求字面含 `;{...}` 的地址 → 服务端 404 → 0 KB/s。
  （Node 移植验证：带后缀地址 `isVideoFormat` 为 true，parse=0 直播毒地址。）
- 全仓 grep `";{"`：除 hk 包内 `HkRouter.splitEnhancement` 外无任何解析点。

curl 佐证（本机出口，非手机网络，仅供参考）：
- ffzy m3u8：403 "The region has been denied"——本机出口 IP 被地域拦，与 Referer 无关
  （有/无 Referer、换 UA 均同为 403），不能据此断定手机端需不需要 Referer。
- fengbao m3u8：404（链接可能已轮换过期）。

## 修复（两文件）
1. `SiteApi.pushPlayer`：先拆 `;{K@V&&K2@V2}` 头块（与 `HkRouter.splitEnhancement` 同口径，
   只拆 `;{...}` 段，不动其它 `;`），干净地址算 parse（m3u8 → parse=0 直播），
   拆出的头进 `Result.setHeader`——播放器经 `PlaySpec.headers` → Exo `RequestMetadata`
   extras 发真请求头（`ExoUtil:1091` 已核实）。无头块时行为与改前一致。
   只修 pushPlayer：海阔走的正是这条路（push_agent 站点未配置 → `site.isEmpty()` → pushPlayer）；
   spider 分支（需用户另配 push_agent spider 站）不在本次范围。
2. `HkDetailBridge`：诊断 toast 附带详情海报地址（`toVod` 记 `diagPic`，toast 内
   `| 图:<pic>`，各截短），下次截图即可直接看到海报地址是相对路径、空值还是不可达，
   不用再追问。`HkDetailBridge` 仍照常追加 `;{Referer@...}`——它是 toVod 到
   playerContent 之间唯一的传头通道，解析点改在 pushPlayer。

## 不修
- 分类行 `""""` 引号：规则 setTabs 标题原样，功能正常，cosmetic，另案。
- `HkEpisodeDryClassifier` 懒体解码（labels only）：另案。

## 验证
- Node 移植测试：strip 解析（单头、多头 `&&`、无头块、`{` 无闭合、地址含 `?`）10/10 PASS；
  isVideoFormat 对照：带后缀地址仍判视频格式（parse=0 直播毒地址），去后缀后同样 true——
  证实失败机制是直链毒地址而非嗅探（见根因）。
- CI beta 构建成功，tag 含 -beta，手机 arm64 包 SHA 与发布页一致。
- 真机验收（主人）：点 01 应出画面；toast 应为 `懒解析OK→…m3u8 | 图:…`。
