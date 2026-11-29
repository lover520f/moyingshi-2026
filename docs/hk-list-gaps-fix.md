# hk 列表缺口一次修完（星辰影视123.Dr 空白根因）

## 背景（主人原话：一次弄好再发，不要一步步试）

- 现象：星辰影视123.Dr 在 yingshi 里打开列表显示“暂无内容”；同一条规则在原版海阔里详情页正常（线路、选集全有）——规则和源站没问题，问题在咱们引擎。
- 规则文件主人已两次提供（.hiker 分享文本、.hkzip 包），并点了“继续拆这条规则”，静态分析已获明确授权。分析只读规则文本，不执行、不导入、不拉规则点名的远程地址。
- 本次目标：把这条规则列表/搜索/详情/分类切换所缺的引擎能力一次补齐，编一个测试包（#17）验收，不再分步试。

## 已确认的卡点（全部是咱们自己代码核实的，按列表求值触发顺序）

### 致命 1：MY_PAGE 未定义 → ReferenceError，列表在第一行就死
- `HkJsRuntime` 全仓搜不到 `MY_PAGE`（putProperty、垫片、assets 全无）。
- 触发：find_rule 里 `const page = MY_PAGE`。`setResult` 根本没跑到，所以页面全空。
- 修：`HkJsRuntime.setPage(int)` 已存 `this.page`（字段默认 0），列表/搜索求值都调它。
  在 `fetchDocument()` 里（与 #16 的 MY_URL 修复同一位置，三路求值都经过它）加
  `ScriptableObject.putProperty(scope, "MY_PAGE", String.valueOf(Math.max(1, this.page)))`。
  注意 `this.page` 在详情求值时沿用上次列表页码，无害；详情本身不用 MY_PAGE。

### 致命 2：request/fetch('hiker://page/<path>') 返回 "" → JSON.parse("") 抛错
- `readInternalUrl()`（HkJsRuntime 约 952–968 行）对 `hiker://page/`、`hiker://home@`、`hiker://search`
  明确返回 ""，注释写“第 2/3 步再接”，从未接上；`doRequire()` 约 1012 行对 `hiker://page/` 同样返回 ""。
- 触发：find_rule 里 `eval(JSON.parse(request('hiker://page/dt')).rule)`。
- 修：加共享 helper `pageRuleJson(String path)`——解析 `rule.pages()`（HkRule.pages() 已有，
  是 JSON 数组字符串），找 `path` 相等的条目，返回该条目的 JSON 字符串；找不到返回 ""（保持现行为，
  只记日志）。`readInternalUrl()` 的 `hiker://page/` 分支改调它；`doRequire()` 的 `hiker://page/` 分支
  返回该条目的 `rule` 字段（JS 源码，require 语义是取代码文本）。`hiker://home@`、`hiker://search` 不动。

### 致命 3：pdfa 未实现，调用返回 null → 视频卡片一条不出
- `pdfa` 只出现在 API 名清单字符串里，`CORE_APIS` 集合里 0 次，dispatch 里没有 `case "pdfa"`，
  也没有任何 JS 定义。注册时因不在 CORE_APIS，调用只记一条“API pdfa 未实现”日志并返回 null。
  咱们自带的测试规则（hk-test.json 全静态卡、ai-generator 列表段）从来没用过 pdfa，所以从未暴露。
- 触发：find_rule `pdfa(html, '.vodlist&&li')`、dt 子规则 `pdfa(html, 大类定位)` 等、searchFind `pdfa(html, '.vodlist&&li')`。
- 修：把 `"pdfa"`（与 `"_pdfa"` 对称）加进 `CORE_APIS`；dispatch 加
  `case "pdfa": case "_pdfa": return doPdfa(cx, scope, args);`；新增 `doPdfa`：
  `Jsoup.parse(arg0)` → `selectChain(doc, arg1)`（含下面第 4–7 条的 selectChain 升级）→
  每个匹配元素的 `outerHtml()` → `cx.newArray(scope, ...)` 返回 JS 数组。
  注意 `pdfa` 的第一个参数是 HTML 文本（不是 URL），不要走 `docFor(url)`。

### 退化 4：`||` 备选链不支持（图和部分字段会空）
- 触发：`pd(list[j], '.lazyload||a&&data-original')`、`pdfa` 搜索段里的 `||`。
  现状：`||` 会原样进 jsoup 选择器，解析失败被 selectChain 吞掉变空（不抛错，但结果错）。
- 修：在 `doPdfh` / `doPdfa`（以及 `doParseDomForArray`，如其规则含 `||` 则同理）这一层处理：
  把规则串按顶层 `||` 切分（不在圆括号内的 `||` 才切），逐个求值；`pd/pdfh` 取第一个
  `extractFirst` 结果非空的；`pdfa` 取第一个匹配元素非空的。不要在 selectChain 内部按元素集判空，
  因为 `.lazyload` 能选出元素但取文本是 ""，必须按最终字符串结果判空才对。

### 退化 5：`:matches()` 伪选择器不支持（分类按钮会空）
- 触发：dt 子规则 `a:not(:matches(专题|首页|留言|最新|排行))`。jsoup 不认识 `:matches`，
  selectChain 现状是捕获异常变空集（不抛错），于是分类按钮全丢。
- 修：在 `selectChain` 里对每个 `&&` 段做预处理：用括号深度扫描找出 `:matches(...)`；
  若它包在 `:not(...)` 里，去掉整个 `:not(:matches(R))`，记一条排除过滤 R；
  若独立出现，去掉它，记一条保留过滤 R；jsoup 选完后对该步的元素集用
  `Pattern.matcher(el.text()).find()` 过滤（Hiker `:matches` 按元素文本匹配）。
  R 里含 `|`（多选一）是合法正则，原样传给 Pattern。不要试图把 `:matches` 原样交给 jsoup。

### 退化 6：`,N` 序号选择器不支持（详情标题、搜索简介会空）
- 触发：`pdfh(x, 'p,2&&Text')`、`pdfh(html, '.data,2&&Text')` / `.data,3` / `.data,4`。
  现状：`p,2` 进 jsoup 会解析失败变空。
- 修：在 `selectChain` 里，某 `&&` 段形如 `base,N`（逗号后全是数字，且 base 非空）时，
  先按 base 选，再取下标 N（0-based，与 Hiker 约定一致）。注意 `div,p` 这类逗号后非数字的
  仍是 jsoup 的 OR 语义，原样交给 jsoup，不要误判。

### 退化 7：末段裸词应按属性取（标题、链接、图地址会空）
- 触发：`pdfh(x, 'a&&title')`、`pd(x, 'a&&href')`、`a&&data-original`。
  现状：末段 `title`/`href`/`data-original` 被当成 CSS 标签选择器（`<title>` 不存在）→ 空。
- 修：在 `selectChain` 里，若是最后一段、且是裸词（只含字母数字 `_` `-`，无 `.` `#` `:` `[` 空格 `>` `,`），
  且当前元素集里至少一个元素拥有该属性，则把该段当成属性提取（extraction = "@" + 词），不再往下选；
  否则仍按选择器处理。`body&&div`（body 无 div 属性）仍走选择器，不受影响。
  注意 `Text`/`html`/`outerHtml`/`@xxx` 的现有分支优先级不变。

## 只核实、不动（核实后写进实现记录）
- `getVar(key, 默认值)` 双参默认值：已确认实现正确（缺失回 args[1]），不动。
- 远程 `require('https://...')`：`doRequire` 已走 `HkHttp.get`，不动。预处理 lib 缓存文件实测是
  一份 CSDN 登录页 HTML（gitcode 防盗链返回的），`require` 到它不影响列表（preRule 失败只记日志不阻断），不动。
- `lazyRule` 构造（Hikerurl.js 503 行，`@lazyRule=` + base64 函数）与消费
  （HkSession.lazyParse `@lazyRule=` → evalLazy）都存在；实现时通读
  `HkSession.java` 200–320 行与 `HkJsRuntime.evalLazy` 719–780 行，确认 dt 子规则里
  `lazyRule(fn, params)` 的 `params`（cate_temp/key/page）能回到回调作用域——若到不了，
  分类按钮点了没反应，本次一并修好；若到了，记录“已核实无须改”。
- `refreshPage` dispatch 已存在；`#immersiveTheme#` / `#noLoading#` 后缀剥离已存在
  （HkSession.stripMarkers、HkUrlDetector）；ES6 已开（setLanguageVersion 200）；不动。
- 详情规则本身不用 MY_PAGE / hiker://page / pdfa / `||` / `:matches`，只用 `,N`、lazyRule、
  parseDomForArray、getResCode——本次的第 6 条与既有 lazyRule 链即覆盖详情标题与选集。

## 验收（一次编包后主人真机验，不分步）
- 打开星辰影视123.Dr：列表出现分类按钮行 + 视频卡片（标题、图、简介都有），不再是“暂无内容”。
- 点分类按钮能切换分类（折叠/展开与选中态按规则走）。
- 点视频卡进详情页：标题/简介/线路/选集正常，点一集能播。
- 搜索该规则有结果（搜一个片名）。
- 回归：海阔实测 v2（列表 4 卡、详情两条线路×3 集）、AI生成器（5 卡 + 输入框）行为不变。

## 实现记录（2026-11-29 晚，hk-list-gaps-fix 会话，一次提交）

- 工作区 `~/workspace/yingshi-wt-hkfix`，分支 `test/hk-replicate-1`，基 HEAD `6ac5246`。
  全部改动只在 `app/src/main/java/com/github/moyingshi/osc/tv/api/hk/HkJsRuntime.java`
  （+264/−13）与本文档；`HkRule.java` / `HkSession.java` / `HkListEvalTask.java`
  只读未改（pages()、lazyRule、setPage 均已够用）。本地提交 + recovery tag，不 push。
- 验证办法（本地无 Android SDK，无法编译）：逐项读回 diff 对照规格复核 +
  `git diff --check` 通过 + 选择器逻辑 Python 仿真（见下）。未拉规则点名的任何远程地址，
  未执行规则 JS，未把规则文件导进仓库。

### 7 个修复点落点（行号以提交后文件为准，共 1962 行）

1. **MY_PAGE**：`fetchDocument()` 内 801 行
   `putProperty(scope, "MY_PAGE", String.valueOf(Math.max(1, this.page)))`，
   与 MY_URL（#16 修复）同一位置；javadoc 同步说明。`HkListEvalTask` 48/121 行
   `setPage` 在 `fetchDocument`（53/126 行）之前调，值已就绪。
2. **hiker://page/**：新增共享 helper `findPageEntry`（994 行）、`pageRuleJson`（1019 行）、
   `pageRuleCode`（1030 行），解析 `rule.pages()`（`HkRule.pages()` 已有）按 `path` 找条目，
   `?/#` 后缀先去掉；找不到返回 `""` + 记日志。`readInternalUrl` 974 行改调
   `pageRuleJson`（request/fetch 取条目 JSON）；`doRequire` 1077 行改调
   `pageRuleCode`（require 取条目 `rule` 字段 JS 文本）。`hiker://home@`、`hiker://search` 不动。
3. **pdfa**：`CORE_APIS` 108 行加 `"pdfa", "_pdfa"`；dispatch 417–419 行加
   `case "pdfa": case "_pdfa": return doPdfa(cx, scope, args);`；新增 `doPdfa`（1409 行）：
   `Jsoup.parse(arg0)` → `evalFirstNonEmptyElements` → 各元素 `outerHtml()` →
   `cx.newArray(scope, ...)`。第一个参数是 HTML 文本，不走 `docFor(url)`。
4. **`||` 备选**：新增 `splitAlternatives`（1290 行，顶层 `||` 切分，圆括号内不切）、
   `evalFirstNonEmptyString`（1316 行，按最终字符串结果判空）、
   `evalFirstNonEmptyElements`（1325 行，按元素集判空）。`doPdfh`（1404 行）、
   `doParseDom`（1355 行）走前者；`doPdfa`（1413 行）、`selectItems`（1374 行，走
   `doParseDomForArray`）走后者。无 `||` 时行为与原来逐字相同。
5. **`:matches()`**：`selectChain` 内新增 `stripMatches`（1145 行，括号深度扫描；
   `:not(:matches(R))` 删整段记排除，独立 `:matches(R)` 删记保留，R 原样当正则）、
   `matchParen`（括号配对）、`MatchesFilter.apply`（按 `el.text()` 做 `find()` 过滤）。
6. **`,N` 序号**：`INDEXED_SELECTOR`（1111 行，`^(.+),(\d+)$`）——先按 base 选再取下标 N
   （0-based，越界得空集不抛错）；逗号后非数字（`div,p`）仍走 jsoup OR。
7. **末段裸词按属性取**：`BARE_WORD`（1113 行）——最后一段是裸词且前段已选出元素集、
   且集里有人拥有该属性时，`extraction = "@" + 词` 不再往下选；否则按选择器。
   `Text`/`html`/`outerHtml`/`@xxx` 提取分支优先级不变。
   - **规格外澄清（实现时发现，记在这里）**：规格第 7 条注“`Text`/html/outerHtml/`@xxx`
     的现有分支优先级不变”，但旧代码只认小写 `text`/`html`，而规则通篇用大写 `Text`
    （`a&&Text`、`.pic_text&&Text`、`p,2&&Text`）——旧代码会把 `Text` 当 `<Text>` 标签选，
     标题/简介全空。已在 `selectChain` 1213–1224 行把提取关键字改为不分大小写识别并归一化存
     小写（`extractFirst` 原有分支直接命中）。无此项验收的“标题、图、简介都有”过不了。
   - 首段无当前集时不触发裸词按属性取（保持原有标签选择器行为，避免单段 `title` 这类
     规则语义被改）。

### 只核实、不动（核实结果）

- `getVar(key, 默认值)`：dispatch 435 行左右，键不存在回 `args[1]`，正确，不动。
- 远程 `require('https://...')`：`doRequire` 已走 `HkHttp.get`，不动。预处理 lib 缓存实测是
  CSDN 登录页 HTML，`require` 到它不影响列表（preRule 失败只记日志不阻断），不动。
- **`lazyRule` params 回流：已核实无须改。** 证据链：`Hikerurl.js` 503–504 行
  `lazyRule()` 返回 `param1 + "@lazyRule=" + param2 + ".js:" + base64Func(...)`；
  `toStringFun`（481 行）把回调编成 `(函数源码)(参数 JSON, ...)` 立即执行形，参数以内联实参
  形式写进 URL；`base64Func`（438 行）默认 `isbase64` 关，直接回原文；
  消费侧 `HkSession.lazyParse`（`@lazyRule=` 分支）→ `evalLazyJs` 剥 `.js:`/`js:` →
  `runtime.evalJs` 求值 IIFE，回调带着参数执行，`putVar`/`refreshPage` 均在作用域内已注册。
  唯一注意：`BOOTSTRAP_SHIM` 里的 `$` 兜底 `lazyRule` 忽略参数，但那只在 `Hikerurl.js`
  加载失败时生效，正常加载走的是真 `$`。
- `refreshPage` dispatch 已存在；`#immersiveTheme#` / `#noLoading#` 后缀剥离已存在
  （`HkSession.stripMarkers`、`HkUrlDetector`）；ES6 已开（`LANG_VERSION = 200`）；不动。
- 详情规则只用 `,N`、lazyRule、parseDomForArray、getResCode——本次第 6 条与既有 lazyRule 链覆盖。

### 选择器逻辑仿真结果（Python 逐字移植 stripMatches / splitAlternatives / 段循环决策）

- `.vodlist&&li` → 选 `.vodlist` 再选 `li` 标签（`li` 无同名属性，不误判）。
- `a&&title` / `a&&href` / `a&&data-original` → 属性提取 `@title` / `@href` / `@data-original`。
- `.pic_text&&Text`、`p,2&&Text`、`.data,2&&Text` → `Text` 归一化为文本提取；`,2` 取下标 2。
- `body&&a:not(:matches(专题|首页|留言|最新|排行))` → 清掉后剩 `a`，排除过滤
  `专题|首页|留言|最新|排行`。
- `.lazyload||a&&data-original` → 切成两备选；`div,p` 仍走 jsoup OR；`body&&div` 仍走选择器。

### 规格外风险（未修，留待真机验收看）

1. `&&` 切分是朴素 `split("&&")`：`:matches(...)` 里若出现 `&&` 会被误切（本次规则的
   `:matches` 内容无 `&&`，不影响本次验收；修它要改切分器，不在本次范围）。
2. 列表图：`.lazyload||a&&data-original` 的第一备选 `.lazyload` 选出 `<img>` 但取文本是 `""`，
   按规格应落到第二备选；若真机上列表图仍空，说明 `data-original` 不在 `<a>` 上，需真机
   证据再定下一步（不要仅凭猜测改）。
3. `,N` 正则 `^(.+),(\d+)$`：属性值引号内以 `,数字` 结尾的选择器会被误判（理论情况，
   本次规则无此写法）。

## 约束
- 工作区 `~/workspace/yingshi-wt-hkfix`，分支 `test/hk-replicate-1`（勿碰 `~/workspace/yingshi`，
  勿碰 main）。按仓库 AGENTS.md：task_guard 会话（多文件结构改动用 `--mode standard`），
  本地提交 + recovery tag，**不 push**（push 由 parent 走浏览器）。
- 改动集中在 `app/src/main/java/com/github/moyingshi/osc/tv/api/hk/HkJsRuntime.java`
  （dispatch、CORE_APIS、selectChain、readInternalUrl、doRequire、fetchDocument/setPage 附近），
  如需动 `HkRule.java`/`HkSession.java` 也在 api/hk 内；不动包名、签名、TV/leanback。
- 不要为了验证去拉规则点名的任何远程地址，不要执行规则 JS，不要把规则文件导进仓库。
- 实现记录追加到本文档 §实现记录（含每个修复点的落点行号与核实项结果）。
