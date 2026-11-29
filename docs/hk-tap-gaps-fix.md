# hk 点卡缺口一次修完（星辰影视123.Dr #17 真机验收反馈）

## 背景（主人原话：一次弄好再发，不要一步步试）

- #17（tag v5.6.0-beta-202611292146，f5cfec5）真机验收：列表能出来了——分类行 + 视频卡都有，
  7 个列表缺口确认修好。但两张截图暴露了 4 处新问题（全部是咱们自己代码 + 规则文本核实的）：
  - 图 2（列表页）：前两张卡标题是原文 HTML `"""<b><span style="color: #9101...`，
    影片卡（王爷请留步 / 笑探太平镇 / 古乐风华录）只有色块 + 单字，没有海报图。
  - 图 1（列表页）：显示“暂无内容”，并弹出 toast“小程序未解析出播放地址”。
- 图 1 的空页机制静态分析未完全对上（见 §未对上的事）：本次先修 4 处已核实的，
  空页等主人回“点的是哪张卡”后再对；不要凭猜测改。

## 已核实的卡点（按触发顺序）

### 1：标题里的 HTML 是规则自己写的，咱们当纯文本显示了
- 规则 dt 子规则（pages.path=dt）里折叠卡与选中分类卡的标题就是带 HTML 的字符串：
  `'““””<b><span style="color: #910113">: )</span></b>'`（折叠态）、
  `'““””<b><span style="color: ' + 分类颜色 + '">' + title + '</span></b>'`（选中分类）。
  原版海阔把标题当 HTML 渲染（只显示 `: )` / 分类名，带颜色）；咱们
  `HkListFragment.java:669 card.binding.title.setText(item.getTitle())` 是纯文本，
  所以 `<b><span style=...` 原样露出来了。:746 另一处 titleView.setText 同理。
- 修：卡片标题显示时剥掉 HTML 标签（`title.replaceAll("<[^>]*>", "")` 或等价处理），
  只留可见文本。剥标签后折叠卡标题为 `““””: )`、选中分类为 `““””<分类名>`，
  与原版可见文本一致。注意 `““””` 是规则自带的标记字符，保留不动。
  作用域：列表卡片标题（669 行与 746 行两处都看一下）；详情页标题如走同一路顺带，
  不要动其它文案。不要用 Html.fromHtml（`<span style="color:...">` 它渲染不了）。

### 2：影片海报取错了——`.lazyload` 备选取成了元素文本
- 站内实测 DOM（2026-11-29 22:22 curl `https://www.stcyf.com/class/12/page/1.html`）：
  `<a class="vodlist_thumb lazyload" href="/video/250634.html" title="王爷请留步"
  data-original="https://img.jisuimage.com/cover/f12f0b084e445fbcb9c46971be4289c2.jpg" ...>`
  `<span class="xszxj text_right">全17集</span><span class="pic_text text_right">...8.0</span>`。
  列表规则取图：`pd(list[j],'.lazyload||a&&data-original')`。
- 现状：`evalFirstNonEmptyString` 先算备选 1 `.lazyload`（单段，无提取）→
  `extractFirst`（HkJsRuntime.java:1276，`extraction == null` 时返回 `first.text()`），
  该 `<a>` 的文本是 `"全17集8.0"`（非空）→ 备选 1 胜出，img 变成 `"全17集8.0@Referer="`，
  图片加载失败 → 卡片只剩色块 + 标题首字。备选 2 `a&&data-original` 永远走不到。
- 修：在 `extractFirst` 里，`extraction == null` 时先看元素有没有图地址属性：
  有非空 `data-original` → 返回它；否则有非空 `src` → 返回它；否则返回 `first.text()`。
  只影响无提取的单段选择器；`a&&title`（@title）、`.pic_text&&Text`（text）、
  `.lazyload&&data-original`（@data-original，详情规则用）都不受影响。
  备注：原版海阔对单段选择器的确切语义未逐字核对；本修法以“规则作者明显想要图地址”
  为准，且只在元素确实带有图地址属性时才改行为，文本元素行为不变。

### 3：点分类卡弹 toast——lazyRule 回调里的自由变量 `input` 没定义
- 分类卡 URL 形如 `<分类地址>#noLoading#@lazyRule=.js:<IIFE>`，
  回调（dt 子规则）里写了 `putVar(MY_RULE.url, input)`。
  `Hikerurl.js` 里没有全局 `input`（只有 `$.inputParam` 内部量与 `x5Rule` 内联的
  `var input=`）；`BOOTSTRAP_SHIM` 里也没有；`HkJsRuntime.evalJs` 只置 `MY_PARAMS`，
  `input` 只在 `replayJs`（showSelectOptions 回放，1727 行）里置过。
  所以 `evalLazyJs`（HkSession.java）求值 IIFE 时抛 ReferenceError → 返回 "" →
  走 head 回退（分类地址本身）→ `onResolvedOnUi` 走详情路 → `detail()` 返回空 →
  toast“小程序未解析出播放地址”（HkListFragment:376）。
  折叠卡回调不用 `input`，不受此条影响；详情规则的 lazy（`request(input)`）同样受影响。
- 修：`HkSession.evalLazyJs` 求值前，在作用域里置 `input` = `@lazyRule=` 之前的 head
  部分（即 `$()` 的 param1，如 `<分类地址>#noLoading#`），与原版“`input` 即 lazyRule 输入”
  一致。置之前先确认 `HkHttp.fetch` / `request()` 是否剥 `#noLoading#` 这类标记：
  若不剥，`input` 存 `stripLazyMarkers(head)` 后的干净地址；若剥，存原样。把选择写进实现记录。
  同理检查 `HkJsRuntime.evalLazy` / `evalLazyDry`（719–780 行）是否也需补 `input`，
  有则一并补，无则记录“已核实无须改”。

### 4：点影片卡弹 toast——相对地址 `/video/....html` 没拼成完整地址
- 影片卡 URL = `pd(list[j], 'a&&href') + '#immersiveTheme#'` = `/video/250634.html#immersiveTheme#`
  （相对地址，站内实测确认）。
- `HkSession.parse()`（93 行）号称“相对地址补齐”，但它取 `rule.url()` 里 `##` 之前的部分当 base：
  本规则 `rule.url()` = `hiker://empty##https://www.stcyf.com/class/12/page/fypage.html`，
  `##` 之前是 `hiker://empty`（不是 http）→ 相对地址原样返回。
  接着 `HkSiteAdapter.evalDetail` 的 `HkHttp.resolveUrl` 也不拼绝对地址（只处理 fypage 模板），
  `fetchDocument("/video/250634.html")` 取数失败返回 "" → 详情规则 `getResCode()` 为空 →
  `playBtn` 为空 → `request('https://www.stcyf.com')` 取到首页 → 无线路无选集 →
  `toVod` 返回空 → toast（HkListFragment:376）。
- 修：`HkSession.parse()` 里 base 的取法：`##` 之后的部分若以 http(s) 开头，就用它当 base；
  否则用 `##` 之前的部分（保持原来 `https://...##fypage` 这类规则的行为不变）。
  另在 `HkSiteAdapter.evalDetail` 里加一道保险：传给 `fetchDocument` 之前，
  若 URL 仍不是绝对 http(s)，按详情页来源拼绝对地址（不要改 `resolveUrl` 的模板语义）。
  详情规则里 `request('https://www.stcyf.com' + playBtn)` 是绝对拼接，不动。

## 未对上的事（本次不动，等主人回话）
- 图 1 列表页“暂无内容”：点卡走详情路失败只会弹 toast，不会清空列表页；
  点分类卡回调抛错也不会触发 refreshPage；点折叠卡回调能跑完，刷新后仍应至少有一张折叠卡。
  三种已核实的点卡路径都解释不了“列表变空”。可能主人是在 toast 后又做了别的动作
  （返回、重进、切分类），或点的是别的卡。已请主人回“图 1 之前点的是哪张卡”
  并录一段“打开规则 → 点那张卡”的小视频；拿到后再对，不要凭猜测改。
- 规格外风险（实现时留意，验收时看）：`&&` 切分是朴素 `split("&&")`（上次遗留）；
  `,N` 正则对属性值引号内 `,数字` 结尾的选择器会误判（上次遗留）。

## 验收（一次编包后主人真机验，不分步）
- 打开星辰影视123.Dr：分类行标题干净（折叠卡显示 `: )` 或 `: (`、选中分类显示分类名，
  不再见 `<b><span`）；影片卡有海报图。
- 点分类卡（电视剧/动漫/综艺）：列表按分类刷新，不弹 toast。
- 点影片卡（王爷请留步）：进详情页，标题/简介/线路/选集正常，点一集能播。
- 点折叠卡：分类行折叠/展开切换。
- 搜索该规则有结果（搜一个片名）。
- 回归：海阔实测 v2（列表 4 卡、详情两条线路×3 集）、AI生成器（5 卡 + 输入框）行为不变。

## 约束
- 工作区 `~/workspace/yingshi-wt-hkfix`，分支 `test/hk-replicate-1`（勿碰 `~/workspace/yingshi`，
  勿碰 main）。按仓库 AGENTS.md：task_guard 会话（多文件结构改动用 `--mode standard`），
  本地提交 + recovery tag，**不 push**（push 由 parent 走浏览器）。
- 改动集中在 `HkJsRuntime.java`（extractFirst、evalLazy/evalLazyDry 附近）、
  `HkSession.java`（parse、evalLazyJs）、`HkSiteAdapter.java`（evalDetail 附近）、
  `HkListFragment.java`（669/746 行标题显示）；不动包名、签名、TV/leanback。
- 不要为了验证去拉规则点名的任何远程地址，不要执行规则 JS，不要把规则文件导进仓库。
  （站内列表页 DOM 已由 parent 在诊断时 curl 取过，见 §2；实现时不再拉。）
- 实现记录追加到本文档 §实现记录（含每个修复点的落点行号与核实项结果）。

## 实现记录（2026-11-29 晚，hk-tap-gaps-fix 会话，一次提交）

- 工作区 `~/workspace/yingshi-wt-hkfix`，分支 `test/hk-replicate-1`，基 HEAD `f5cfec5`。
  改动 4 个代码文件 + 本文档；本地提交 + recovery tag，不 push。
  task_guard 会话 `hk-tap-gaps-fix`（`--mode standard`，5 个 scope，一次声明未扩；
  `docs/hk-tap-gaps-fix.md` 以 `--adopt-dirty` 纳入，系 parent 明确指定的任务文档）。
- 验证办法（本地无 Android SDK，无法编译）：逐项读回 diff 对照规格复核 +
  `git diff --check` 通过 + 全文件括号平衡与 HEAD 差值为 0。
  未拉规则点名的任何远程地址，未执行规则 JS，未把规则文件导进仓库。
  （站内列表页 DOM 沿用 parent 诊断时 curl 的结果，见规格 §2；实现时不再拉。）

### 4 个修复点落点（行号以提交后文件为准）

1. **标题剥 HTML 标签**：`HkListFragment.java`（780 行）新增静态 helper
   `stripHtml`（201 行，`title.replaceAll("<[^>]*>", "")`，null 回 `""`），
   两处调用：卡片标题 681 行（原 669 行）、输入框标题行 758 行（原 746 行）。
   未用 `Html.fromHtml`；desc、详情页标题未动。
2. **extractFirst 取图**：`HkJsRuntime.java`（2012 行）`extractFirst` 内
   1326–1331 行：`extraction == null` 时先取 `data-original`，再取 `src`，
   都空才回 `first.text()`。`@attr`/`text`/`html`/`outerHtml` 等显式提取分支未动；
   `.lazyload&&data-original`（详情规则用）、`a&&title`、`.pic_text&&Text` 均不受影响。
   结合 find_rule `pd(list[j],'.lazyload||a&&data-original') + '@Referer='`，
   备选 1 现取到图地址，img 如 `https://img.jisuimage.com/...jpg@Referer=`。
3. **`input` 自由变量**：三处。
   - `HkSession.evalLazyJs` 改签名为 `(js, input)`（`HkSession.java` 325 行），
     调用处 253 行传 `headResolved`；新增 `HkJsRuntime.evalLazyRuleJs(js, input)`
     （`HkJsRuntime.java` 807 行，求值前置 `input` 进作用域，`.js:`/`js:` 前缀剥离
     与旧 `evalLazyJs` 同口径，失败回 `""`）。
   - `HkJsRuntime.evalLazy` 749 行与 `evalLazyDry` 780 行各补一行
     `putProperty(scope, "input", pageUrl)`（与同方法内 `MY_URL` 同值）。
     依据：`HkRouter.evalTab` 注释已写明官方语义——input = @lazyRule= 前的 URL 部分，
     而 evalTab/evalEntryLazy 传给 evalLazy 的 pageUrl 正是该 head；
     `evalLazyDry` 调用方（HkEpisodeDryClassifier）同理。
     `replayJs`（1777 行）原有 `input` 置入未动。
4. **相对地址拼绝对**：
   - `HkSession.parse()`（`HkSession.java` 107 行起）：`##` 之后的部分以 http(s)
     开头就用它当 base，否则仍用 `##` 之前（`https://...##fypage` 型规则行为不变）。
   - `HkSiteAdapter.evalDetail` 保险（`HkSiteAdapter.java` 233–239 行）：
     `resolveUrl` 之后、`fetchDocument` 之前，URL 仍非绝对 http(s) 时用
     `session.parse(stripLazyMarkers(url))` 拼绝对地址，拼不出则保持原样走既有失败路；
     `resolveUrl` 的模板语义未动。

### 核实项结果（规格第 3 条的决策依据）

- **`HkHttp.fetch` / `request()` 不剥 `#noLoading#` 这类标记**（已核实）：
  `HkHttp.fetch`（`HkHttp.java` 153 行）只按 `;` 切头参数/method/body，
  `#noLoading#` 留在 target 里当 URL fragment（OkHttp 不发 fragment）；
  `doRequest`（`HkJsRuntime.java` 891 行）把 url 原样交 `OkHttp Request.Builder`，
  相对地址直接抛异常 → 返回 `""`。所以按规格分支，`input` 存
  `stripLazyMarkers(head)` 后的干净地址。
- **另加一步绝对化（规格字面之外，附理由）**：`input` 实际存的是
  `headResolved = parse(stripLazyMarkers(head))`，即在 strip 之后又经 `parse()`
  拼成绝对地址。理由：分类回调把 `input` 存进 `MY_RULE.url`，find_rule 随后
  `request(true_url)` 取数；详情 lazy 直接 `request(input)`。
  分类链接与分集地址都是相对地址（`/list/....html`、`/play/....html`），
  存相对 head 会使两次 request 都失败——分类切了刷出空列表，详情 lazy 退到
  `'video://'+input` 后播放器拿到的是分集 HTML 页地址而非 m3u8。
  分类 head 已是绝对地址时，`headResolved` 与 `stripLazyMarkers(head)` 逐字相同
  （`stripLazyMarkers` 只剥打头的 `#...#` 标记，尾部 `#noLoading#` 保留；
  fragment 不发给服务器，与 `MY_URL` 既有行为一致），故分类路不受影响。
- **`parse()` 改动的波及面**：调用点只有 `HkSession.lazyParse` 各分支
  （176/224/234/238 行）与本次新增的 `evalDetail` 保险。
  内置规则不受影响：`ai-generator.json` url 为 `hiker://empty##`（`##` 后为空，
  base 仍取 `##` 之前），`hk-test.json` 与海阔实测 v2 为 `hiker://empty##fypage`
  （`##` 后 `fypage` 非 http，base 仍取 `##` 之前）。
- **Hikerurl.js 懒构造**：`lazyRule()`（`app/src/main/assets/Hikerurl.js` 503–504 行）
  返回 `param1 + "@lazyRule=" + param2 + ".js:" + base64Func(...)`——
  `@lazyRule=` 之前的 head 即 `$()` 的 param1，与规格一致。
  详情分集 URL = `parseDom(list[j], 'a&&href') + lazy`（lazy 的 param1 为 `''`），
  故分集 head 就是分集相对地址，`input` 取 `headResolved` 后为绝对地址。
- **折叠卡回调不用 `input`**（`putVar` + `refreshPage`），不受第 3 条影响；
  详情规则 `setTabs` 的 `@lazyRule=` 回调（`putVar`/`refreshPage`/`toast://`）
  同样不用 `input`，但经 `HkRouter.evalTab` → `evalLazy` 时 `input` 也已置入。

### 仍 open（本次未动，按任务要求留待 parent 拿主人回复后再对）

- 图 1 列表页“暂无内容”的空页机制：点卡走详情路失败只弹 toast，不清空列表；
  点分类卡回调抛错不触发 refreshPage；点折叠卡回调能跑完，刷新后仍应至少有一张
  折叠卡——三种已核实的点卡路径都解释不了“列表变空”。已请主人回“图 1 之前点的是
  哪张卡”并录一段“打开规则 → 点那张卡”的小视频；拿到后再对，不要凭猜测改。
- 规格外遗留（上次）：`&&` 切分是朴素 `split("&&")`；`,N` 正则对属性值引号内
  `,数字` 结尾的选择器会误判。
