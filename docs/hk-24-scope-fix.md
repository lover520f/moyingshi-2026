# hk-24-scope-fix：每次求值全新子作用域（修 #22 的 const 重声明崩溃）

## Recovery anchor

- 目标：#24 一次修好 #22 真机反馈的两件事——(A) 点分类后空页报 `TypeError: 重新声明了常量 page`；(B) 海报仍全是字母块（做两件确定的事：空 Referer 不加头 + setResult 打图日志，不猜原因硬修）。
- 分支：`test/hk-replicate-1`，工作区 `~/workspace/yingshi-wt-hkfix`，基线 HEAD `d71dd1d3`（#22）。
- task_guard 会话：`hk-24-scope-fix`（--mode standard），本地提交 + recovery tag；不 push、不触发构建（parent 推 + 编 #24）。
- 验收：打开星辰规则 → 点电视剧 → 列表正常出；再点电影 → 正常出；再点动漫 → 正常出；返回 → 列表还在；全程不再出空页。回归：海阔实测 v2、AI 生成器、详情页/线路切换。
- 回滚：revert 本提交即可（改动只在 3 个代码文件 + 本文档）。

## A. 根因（已钉死，2026-11-30 21:08 真机截图 + 代码逐项核实）

- 空页报错（#22 的诊断解包已起作用，终于看清了）：
  `TypeError: 类型错误：重新声明了常量 page。(r8-map-id-722c05419158c48732f252aafea6017c514c55632acbad6b4...`
- 规则 `~/workspace/xc-rule/rule.json` 的 find_rule 开头声明 7 个 const
  （分类颜色/大类定位/拼接分类/小类定位/分类标题/分类链接/page=`const page = MY_PAGE`），
  另有 `let true_url`；嵌套 eval 的 dt 子规则（path=dt）又声明 10 个 const/let
  （empty/fold/cate_temp_json/cate_temp 等）。dt 引用 find_rule 的 const
  （大类定位/拼接分类/小类定位/分类标题/分类链接/分类颜色/page），两者在同一次求值里
  通过 JS `eval()` 共享作用域——第一次求值能跑，说明两边名字不冲突。
- 引擎只用一个 scope：`HkJsRuntime.java:163 private Scriptable scope`，init 时建一次
  （:289），`evalJs`（:689-697）/`evalRuleJs`（:718-722）每次都
  `cx.evaluateString(scope, js, ...)` 跑在同一个 scope 里；
  `HkEngine.java:23 RUNTIMES` 按规则缓存 runtime，refresh 不重建。
- 所以第一次列表求值声明了这些 const，点分类 → refreshPage → 同一 scope 里第二次求值
  → Rhino 抛 const 重声明 TypeError。原版海阔每次求值是新环境，我们复用了同一个。
- 标题颜色其实能渲染（fromHtml 起作用，#22 截图里分类标题带了颜色），`""""` 是规则
  原文里的字面字符——两项都不动。

## A. 修复设计：每次求值建一个全新子作用域

### 选型

- 采用：每次顶层求值建一个子作用域（`cx.newObject(scope)` + `setPrototype(scope)` +
  `setParentScope(scope)`，Rhino shell 同款子作用域做法），在子作用域里 eval；
  共享状态留在父（base）scope 上。
- 否决：refresh 时重建整个 runtime——`vars` 临时变量表是 `HkJsRuntime` 的实例字段
  （:189 附近，`ConcurrentHashMap`），`putVar(MY_RULE.url/group/title)` 的分类状态
  全存在里面；重建 runtime 会把分类状态清掉，点分类后就丢了当前分类。子作用域方案
  不动 runtime、不动 vars，改动最小、最稳。
- 不改规则文本（不把 const 改写成 var 之类 hack）。

### 为什么子作用域是安全的（逐项核对过）

- 共享状态全部不在 const/var 声明里：
  - `MY_URL`/`MY_PAGE`：`fetchDocument` 用 `ScriptableObject.putProperty(scope, …)`
    置进 base scope 的普通属性（:841 前后）；每次列表求值前 `fetchDocument` 都会重设。
  - `MY_RULE`：init 时 `var MY_RULE = …` 声明在 base scope（`defineConstants` :332，
    不改）；子作用域经作用域链读到它，`MY_RULE.url = …` 是对象属性赋值，不受作用域影响。
  - `vars`/`myVars`/`items`/`publicItems`/`hkStore`：Java 侧 `ConcurrentHashMap`，
    `getVar`/`putVar` 等宿主函数读，与 scope 无关。
  - `MY_PARAMS`/`input`/`MY_POSITION`/`dryRun`：每次求值入口用 putProperty 置进 base
    scope（`evalJs`/`evalLazy`/`evalLazyDry`/`evalLazyRuleJs`/`replayJs` 内），
    子作用域经链读到；求值完丢弃子作用域也不影响下次重设。
  - `__hkToken`：`restoreEvalContext` 直接在 base scope 声明 `var`（:875，不改）；
    全仓无读取方，只写不读。
- 声明只在一次求值内共享，跨求值不共享：
  - find_rule 与嵌套 dt 的 `eval()` 在同一次 `evaluateString` 里跑，共享同一个子作用域
    ——dt 能读到 find_rule 的 const，与今天行为一致。
  - 懒规则回调（分类/折叠/详情 lazy）：`HkSession.lazyParse` 从 `@lazyRule=` 后取出
    回调源码文本（Hikerurl.js `lazyRule()` 拼成的 `(fn)(args)` IIFE 形），
    `evalLazyRuleJs` 重求值；回调的自由变量只有 `putVar`/`MY_RULE`/`input`/`refreshPage`/
    `JSON`/`request` 等 base scope 名字，`params`/`fold` 是 IIFE 形参——全部自包含，
    不依赖上一次列表求值的 const。
  - `Hikerurl.js`/`plugin.js` 的插件函数定义在 base scope（`evalBestEffort` :361，
    不改，仍在 base scope 求值）；它们只引用 `hiker://page/` 字符串与自身局部变量
    （`let pageModule` 是函数内局部量，与规则的 `page` 无关），不引用规则 const。
  - `var` 重声明本身合法（JS 语义），只有 `const`/`let` 会抛；本修把所有顶层求值都换
    子作用域，一并覆盖将来可能带 const 的懒规则/详情规则/`.js:` 字段。
- `MY_KEYWORD` 是跨求值依赖 `var` 声明的一处：
  `HkListEvalTask.setKeywordBestEffort` 先 `evalJs("var MY_KEYWORD = '…';")`，
  再 `evalRuleJs(searchFind)`。若 evalJs 换子作用域，`MY_KEYWORD` 会随子作用域丢弃，
  搜索规则读不到（本条规则的 searchFind 没用到它，但别的规则可能用）。
  处理：新增 `HkJsRuntime.setKeyword(String)`，用 putProperty 把 `MY_KEYWORD`
  置进 base scope（与 `MY_URL`/`MY_PAGE` 同口径）；`setKeywordBestEffort` 改调它，
  不再经过 `evalJs` 声明。
- `preRule` 是另一处跨求值依赖声明的：init 时 `runPreRule()` 跑规则的 preRule，
  星辰规则的 preRule 声明了 `var ua=''`（还 require 一个预处理脚本）；后续列表/详情
  求值可能读它。处理：新增 `evalJsOnBase(js, sourceName)`，`runPreRule` 改走它——
  preRule 只在 init 时跑一次，不会重声明，其 var 声明留在 base scope 上供后续求值读。
  其余求值入口（`evalRule` 供 `.js:` 字段用）仍走子作用域——字段是自包含的单值计算，
  不做跨求值共享。

### 落点（行号为提交前文件）

- `HkJsRuntime.java`：新增 `newEvalScope(Context)`（子作用域构造）；`evalJs`（:697）、
  `evalLazy`（:752）、`evalLazyDry`（:784）、`evalLazyRuleJs`（:819）、`replayJs`
  （:1780-1784）五处 `evaluateString(scope, …)` 改为 `evaluateString(newEvalScope(cx), …)`。
  不动：`defineConstants`（:332，`var MY_RULE` 仍在 base scope）、`evalBestEffort`（:361，
  插件/bootstrap 仍在 base scope）、`restoreEvalContext`（:875，`var __hkToken` 仍在 base scope）。
  新增 `setKeyword(String)`（putProperty 置 `MY_KEYWORD` 进 base scope）。
  新增 `evalJsOnBase(js, sourceName)`（init 时 `runPreRule` 专用，直接在 base scope 求值）。
- `HkListEvalTask.java`：`setKeywordBestEffort` 改调 `runtime.setKeyword(keyword)`。

## B. 海报（链路已逐段查完，未钉死，不猜原因硬修）

- 已验证通的链路：站上 `<a class="vodlist_thumb lazyload" data-original="https://pic.feifeixiang.com/...jpg">`
  是绝对地址（本机拉过站首页核实）；`pd('.lazyload||a&&data-original')` 经
  `evalFirstNonEmptyString→selectChain→extractFirst`（data-original 优先）应返回该地址；
  `HkItem.fromJs` 的 `pic→pic_url→img` 回退在 #22 已落地；卡片经
  `ImgUtil.load(title, pic, view)` 绑图；`ImgUtil.getUrl`/`UrlUtil.convert`/`GithubProxy`
  对该地址干净；本机 curl 该图地址无 Referer/空 Referer/站 Referer 都是 HTTP 200（19,747 字节）。
  图床本身不拦。
- #24 做两件确定的事：
  1. `ImgUtil.getUrl`：`@Referer=` 值为空时不要加 Referer 请求头（空头本身无意义，部分 CDN
     会拒；改动小且正确）。同时 `hasReferer` 只在真正加了非空 Referer 时才置 true，
     否则 `ImageHeaderPolicy.doubanImageReferer(url, hasReferer)` 的豆瓣策略仍能生效。
     `param` 的赋值保留（`url.split("@")[0]` 剥指令仍要靠它）。
  2. `HkJsRuntime.setResultFromJs`（:1476）：结果落袋后打 SpiderDebug 日志，前 3 条，
     每条 `title=<标题> pic=<图地址>`。下次真机调试日志直接说出图地址是空（引擎侧）还是
     有值（Glide 侧）——不要再靠猜。

## 不做的事

- 不反编译任何东西（主人的“反编译魔影 1:1 拷过来”parent 已回掉：闭源侵权 + R8 混淆后
  代码面目全非，拷了也跑不起来；真要对照也是以后的事，本次不做）。
- 不动标题的 `""""`（规则原文里的字面字符）和颜色渲染（已经能渲染）。
- 不动 main、不动同步分支、不 push、不触发构建。

## 验收

- 打开星辰规则 → 点电视剧 → 列表正常出；再点电影 → 正常出；再点动漫 → 正常出；
  返回 → 列表还在；全程不再出空页。
- 回归：海阔实测 v2（`~/workspace/your_files/海阔实测.json`）、AI 生成器、详情页/线路切换。
- 海报：下次真机调试日志里看 `setResult[0/…] title=… pic=…` 这一行——pic 为空是引擎侧，
  pic 有值仍不出图是 Glide 侧。

## 实现记录

- 本地 commit：`f082fad579086da6dc06d5db1f991b00d602b237`
- Recovery tag：`recovery/hk-24-scope-fix/20261130211959-f082fad57908`
- A 项落点（提交后行号）：
  - `HkJsRuntime.java:729` 新增 `newEvalScope(Context)`；`evalJs`（:698）、`evalLazy`（:815）、
    `evalLazyDry`（:847）、`evalLazyRuleJs`（:882）、`replayJs`（:1850/:1854）五处求值入口
    改走全新子作用域；base scope 上仍求值的只有 `defineConstants`（:332，`var MY_RULE`）、
    `evalBestEffort`（:362，插件/bootstrap）、`evalJsOnBase`（:768，preRule 专用）、
    `restoreEvalContext`（:938，`var __hkToken`）。
  - 新增 `setKeyword(String)`（:737，putProperty 置 `MY_KEYWORD` 进 base scope）；
    `HkListEvalTask.java:168` 的 `setKeywordBestEffort` 改调它，`jsStringLiteral` 随之删除（无人调用）。
  - 新增 `evalJsOnBase(js, sourceName)`（:761）；`runPreRule`（:346）改走它——preRule 只在 init
    时跑一次，其 `var` 声明（如星辰规则 `var ua=''`）留在 base scope 上供后续求值读。
    这是实施中补查到的第二处跨求值依赖（第一处是 MY_KEYWORD），不补会把 preRule 的 var 声明丢掉。
- B 项落点：
  - `ImgUtil.java` 的 `getUrl`：`@Referer=` 值为空时不加 Referer 请求头，`hasReferer` 只在
    真正加了非空 Referer 时才置 true；`param` 赋值保留（剥指令用）。
  - `HkJsRuntime.java` 的 `setResultFromJs`：结果落袋后打前 3 条
    `setResult[%d/%d] title=%s pic=%s` 日志。下次真机调试日志里看这一行：pic 为空是引擎侧，
    pic 有值仍不出图是 Glide 侧。
- 验证（本地无 Android SDK，未编译）：
  - `git diff --check` 通过；`evaluateString` 全仓审计：base scope 仅 4 处（332/362/768/938），
    其余 6 处求值调用全走 `newEvalScope`。
  - 逐项核对：共享状态（MY_URL/MY_PAGE/MY_PARAMS/input/MY_POSITION/dryRun 的 putProperty、
    base scope 的 `var MY_RULE`、Java 侧 vars/myVars/items/hkStore map、base scope 的插件函数）
    全部不受子作用域影响；find_rule 与嵌套 dt 在同一次求值里共享同一个子作用域；
    懒回调是 `(fn)(args)` IIFE 形，自由变量全是 base scope 名字。
  - Rhino 版本 1.7.15（`gradle/libs.versions.toml:63`），`Context.newObject` /
    `setPrototype` / `setParentScope` 均为长期存在的 API。
- 未动：规则文本、标题渲染、`""""`、main、同步分支；未反编译任何东西；未拉规则点名的任何远程地址，
  未执行规则 JS。
