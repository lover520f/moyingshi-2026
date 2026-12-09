# 短剧剧场频道选择列表

## 目标

用户 2026-12-09 08:07 原话：“短剧模式的剧场里面要出现选择频道的列表，而不是只要推荐的内容”。

剧场（THEATER）模式顶部出现频道选择列表，点频道切到该频道的剧；默认选中第一个频道（即现在的推荐内容）。

## 现状（改前）

- `ShortDramaActivity`：FEED（推荐，垂直 ViewPager2）/ THEATER（剧场，3 列网格）/ HISTORY（历史）三个模式共用同一份 `feed`。
- `loadSource`：`SiteApi.homeContent(site)` 返回 `result.getTypes()`（该短剧站的分类/频道），只取了 `types.get(0)`，用 `categoryContent(key, types[0].typeId, "1", ...)` 当推荐 feed；types 没有留下来。
- 剧场网格没有分页，只展示 `feed` 首屏。

## 设计选择

- **频道 = 站点的 types**。`loadSource` 里把 `homeContent` 返回的 types 留下来（`channelTypes`），不重复请求。
- **频道条复用 VodFragment 的站源分类 Tab**：直接用 `TypeAdapter` + `AdapterTypeBinding`（同一套 chip、选中态、玻璃效果），不自创样式。`TypeAdapter.addAll(Result)` 会在 result list 非空时在前面加一个“首页”项，所以传一个合成的 `Result`（types = 频道，list = 空），不带“首页”项；`addAll` 本身会默认选中第 0 项。
- **剧场用独立的 `theaterList`，推荐 `feed` 不动**。`GridAdapter` 改读 `theaterList`；初始 `theaterList = feed`（默认频道即推荐内容）。
  - 备选（否决）：直接替换 `feed`。切频道就会改掉推荐页内容，违背“推荐 FEED 页不动”。
- **点网格里的剧**：先在 `feed` 里按 vod id 找；找到了按老行为跳到该位置；没找到（其他频道的剧）才把 `theaterList` 换成 `feed` 再进播放页——否则那部剧没法播。点播后上下滑就在该频道内继续。
- **切频道**：`categoryContent(key, typeId, "1", ...)` 首屏进 `theaterList`，网格回到顶部（`post` 后 `scrollToPosition(0)`，布局后再滚）。空结果/异常时恢复上一个频道的选中态并提示 `drama_no_content`，不留空网格。
- **并发**：`channelToken` 计数，过期结果丢弃；`loadSource` 开始时 `channelToken++`，换源后在途的频道请求不会覆盖新站内容。
- **选择记忆**：会话内记住（切到推荐/历史再回剧场，频道与网格都在）；换源时重置为第一个频道。不做跨启动持久化（typeId 随站源配置变，存下来可能过期）。
- **无 types 时优雅降级**：频道条 `GONE`，网格照旧展示推荐 feed，不崩。
- **不新增 string**：失败提示复用已有的 `drama_no_content`；三个 locale 无需改动。
- **分页**：网格本来就没有分页，本次只做首屏；如需翻页，后续给网格加滚动到底加载（`categoryContent` 支持 page 参数与 `getPageCount()`）。

## 改动

- `app/src/mobile/java/com/github/moyingshi/osc/tv/ui/activity/ShortDramaActivity.java`：频道条接入、theaterList、loadChannel、GridAdapter 改读 theaterList、setMode 改切 theaterBox。
- `app/src/mobile/res/layout/activity_short_drama.xml`：网格包进 `theaterBox`（LinearLayout），顶部加横向 `channelBar`（RecyclerView，`scrollbars="none"`）。

## 验收标准

- 剧场顶部出现频道列表，样式与首页站源分类 Tab 一致（选中态/玻璃）。
- 点频道切到该频道首屏剧；默认选中第一个频道，内容即推荐内容。
- 切到推荐/历史再回剧场，频道选择与网格内容保持。
- 点网格里的剧正常进播放页；其他频道的剧点后上下滑在该频道内继续。
- 推荐页内容、历史页、换源按钮、两级滑动（点一下换集）都不变。
- 当前站没有 types 时剧场只有网格，不崩。
- 频道加载失败时选中态回到上一个频道，不留空网格。

## 验证

- GitHub beta 构建全绿，release 22 个资产（待用户真机验上述验收项）。

## 回滚

Revert 本提交即可。行为回退到：剧场只有推荐网格，无频道条。

## Recovery anchor

- 目标：剧场加频道选择列表（见上）。
- 分支/HEAD：main，基线 84a0ecde6（第 122 版）。
- 已完成：代码 + 布局 + 本文档；待：提交、推送、beta 构建、release 核对、上报。
- 未验证：真机验收（频道切换、默认频道、网格点播、换源重置、无 types 降级）。
- 下一步：task_guard finish 提交并打 recovery tag，推 main，触发 beta 构建。
