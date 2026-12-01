# hk-25-scope-fix：每次求值全新顶层作用域（修 #24 的两次真机报错）

> Recovery anchor：目标——一次修好 #24 留下的两个真机报错（`ReferenceError: "html" 未定义`、
> `TypeError: 重新声明了常量 cate_temp`），本地提交 + recovery tag，不 push、不编，等 parent 推 + 编 #25。
> 验收：星辰首次打开出列表；点电视剧/电影/动漫三个分类都出列表、无空页；返回后列表还在；
> 海报或调试日志二选一有进展；回归海阔实测 v2、AI 生成器、详情页/线路切换（回归由 parent 真机验）。
> 计划状态：根因已钉死（Rhino 1.7.15 源码证据见 §1），选型已定（§2 选 a），待实现。
> 当前文件/符号：`HkJsRuntime.java` 的 `newEvalScope`(:729)、`evalJs`(:698)、`evalLazy`(:815)、
> `evalLazyDry`(:847)、`evalLazyRuleJs`(:882)、`replayJs`(:1850/:1854)；`docs/hk-25-scope-fix.md`（本文件）。
> 已完成：Rhino 源码核对、9 处 evaluateString 调用点审计、无其他文件读 JS 作用域变量（除 `getRuleJsObject` 读 base 的 MY_RULE）。
> 未验证：本地无 Android SDK，未编译；真机验收待 #25 构建后。
> 下一步：实现工按 §3 改 `HkJsRuntime.java` + 补 §5 实现记录，跑 §4 验证，`task_guard finish` 提交 + 打 tag。

## 0. 背景

- 分支 `test/hk-replicate-1`，远程 HEAD `286fc8c0`（#24 已推），本地 HEAD 一致、工作树干净。
- #24（commit `f082fad5`）把每次顶层求值改成全新子作用域：`newEvalScope` 用
  `cx.newObject(scope)` + `setPrototype(scope)` + `setParentScope(scope)`，
  `evalJs`/`evalLazy`/`evalLazyDry`/`evalLazyRuleJs`/`replayJs` 都走它。
- #24 真机验收失败（主人 2026-12-01 08:04 两张截图；#22 首次打开能出列表、只点分类才空页，
  #24 连首次打开都失败——证明子作用域方案本身有问题，不是规则问题）：
  1. `ReferenceError: "html" 未定义。(eval code#1(eval)#6)`——空页。
  2. `TypeError: 类型错误：重新声明了常量 cate_temp。(rule#21)`——空页。
- 规则结构（静态读过规则文件；**严禁执行规则 JS、严禁拉取 preRule 点名的任何远程地址**）：
  - find_rule（`js:` 开头，`evalRuleJs` 剥前缀后经 `evalJs` 求值，sourceName `"rule"`）：
    声明 const 分类颜色/大类定位/拼接分类/小类定位/分类标题/分类链接、let true_url、
    `const page = MY_PAGE`；第 19 行 `var html = request(true_url)`；
    第 21 行 `eval(JSON.parse(request('hiker://page/dt')).rule)`；之后 `pdfa(html, …)` 取列表并 `setResult`。
  - dt 子规则（`hiker://page/dt`，`request` 只返回 JSON 文本、不求值——`HkJsRuntime.java:1065-1079`）：
    第 1 行 `const empty`，第 4/6 行 try/catch 里 `pdfa(html, 大类定位)`，
    第 15/16/17 行 `const fold / cate_temp_json / cate_temp`，其余共 10 个 const/let；
    读 find_rule 的 `html`、大类定位、`page`、`d` 等。
  - 一次列表加载只有一次 `evalRuleJs(findRule)`（`HkListEvalTask.java:63`）；
    `fetchDocument` 不向 JS 作用域写 `html`（只置 MY_URL/MY_PAGE，文档存 Java 侧 currentDoc）；
    bootstrap（:955）只在 base scope 上 eval 插件 + 垫片，没有自定义 eval。

## 1. 根因（Rhino 1.7.15 源码证据，`gradle/libs.versions.toml:63`）

一句话：**#24 的子作用域 `parentScope != null`，导致规则里的直接 `eval(dt)` 被 Rhino 降级成间接 eval，
dt 改跑在 base scope 里——既读不到 find_rule 在子作用域里声明的 `var html`，它的 const 又落到
base scope 上跨求值残留，第二次求值重声明。**

### 1a. 为什么内层 eval(dt) 读不到 `var html`

链条（全部是 Rhino 1.7.15 `Rhino1_7_15_Release` 源码）：

1. `eval(...)` 是裸名调用，编译器发 `Icode_CALLSPECIAL`（SPECIALCALL_EVAL）。
   解释器 `Interpreter.doCallSpecial`（`Interpreter.java:5402-5489`）把栈上的 `functionThis`
   当 `thisObj`、把 `frame.scope`（= #24 的子作用域）当 `scope` 传给
   `ScriptRuntime.callSpecial`。
2. `functionThis` 的来源：`Icode_VALUE_AND_THIS`（`Interpreter.java:3262-3282`）取
   `ScriptRuntime.lastStoredScriptable`，即 `ScriptRuntime.bind(cx, scope, "eval")` 返回的那个对象。
   `bind`（`ScriptRuntime.java:4059-4155`）在每级作用域上调
   `ScriptableObject.hasProperty(scope, id)`（`ScriptableObject.java:4109-4113`，经 `getBase`
   走**原型链**）：子作用域自身没有 `eval`，但它的原型就是 base scope，base 有 `eval`，
   于是第一轮就返回**子作用域本身**。`functionThis` = 子作用域。
3. `ScriptRuntime.callSpecial`（`ScriptRuntime.java:5278-5283`）：
   ```java
   if (callType == Node.SPECIALCALL_EVAL) {
       if (thisObj.getParentScope() == null && NativeGlobal.isEvalFunction(fun)) {
           return evalSpecial(cx, scope, callerThis, args, filename, lineNumber);
       }
   }
   ```
   直接 eval 的判定条件是 `thisObj.getParentScope() == null`。子作用域的 parentScope 是 base scope，
   非空 → **条件失败，不走直接 eval**，落到 `fun.call(cx, scope, thisObj, args)`——对全局 eval
   函数的普通调用。
4. 普通调用进 `NativeGlobal.execIdCall` 的 `Id_eval` 分支 → `js_eval`
   （`NativeGlobal.java:912-926`，注释原文：*"This is an indirect call to eval, and thus uses
   the global environment. Direct calls are executed via ScriptRuntime.callSpecial()."*）：
   ```java
   private static Object js_eval(Context cx, Scriptable scope, Object[] args) {
       Scriptable global = ScriptableObject.getTopLevelScope(scope);
       return ScriptRuntime.evalSpecial(cx, global, global, args, "eval code", 1);
   }
   ```
   `getTopLevelScope`（`ScriptableObject.java:3737-3753`）沿 `getParentScope()` 走到 null——
   子作用域的顶层就是 **base scope**。于是 dt 以 base scope 为作用域编译求值，
   sourceName 变成 `"eval code#1"`——与截图 1 的 `eval code#1(eval)#6` 完全一致。
5. `var html` 在哪里？find_rule 经 `evaluateString(子作用域, …)` 求值，帧初始化时
   `ScriptRuntime.initScript`（`ScriptRuntime.java:7626-7705`）把全部顶层 var/const 预定义到
   `varScope = scope`（= 子作用域，:7646；非 evalScript 时 `defineProperty(varScope, name, …,
   PERMANENT)`，:7683-7685）。`html` 只在子作用域里，base scope 里的 dt 沿父作用域链
   （base → null）永远看不到它（作用域链只向上，子作用域在 base 的“下方”）。
   dt 第 4 行 try 分支 `pdfa(html, …)` 先抛 ReferenceError，catch 分支第 6 行
   `pdfa(html, 大类定位)` 再抛一次——截图 1 正是第 6 行的报错。

### 1b. 为什么第二次求值重声明 `cate_temp`

1. dt 在 base scope 里求值，帧初始化 `initScript` 在**函数体执行前**就把 dt 全部顶层声明
   提升定义到 base scope 上（`varScope = scope` = base；const 走
   `defineConstProperty(varScope, name)`，:7671-7673）。即使函数体第 6 行抛错，
   `const empty / init_cate / fold / cate_temp_json / cate_temp` 等已全部落在 base scope 上，
   求值结束也不消失——base scope 是 `HkEngine` 按规则缓存的 runtime 的终身作用域。
2. 第二次求值（点分类 → `refreshPage` → 重跑列表，或重新打开规则）：find_rule 跑在全新的
   子作用域里，自己的 const（`page` 等）不撞——所以报错不在 find_rule 第 11 行；
   第 21 行 `eval(dt)` 又走间接 eval 进 base scope，dt 的 `initScript` 对每个名字先查
   `ScriptableObject.hasProperty(scope, name)`（:7669，走原型链，base 上已有）→ 走
   `redefineProperty(scope, name, isConst)`（:7697）。
3. `redefineProperty`（`ScriptableObject.java:4132-4149`）：已有属性是 const 或新声明是 const
   都抛 TypeError（`msg.const.redecl` / `msg.var.redecl`）。
   为什么偏偏是 `cate_temp` 而不是先声明的 `empty`？`initScript` 的循环是**倒序**
   （`for (int i = varCount; i-- != 0; )`，:7659）：dt 顶层声明按源码顺序是
   `empty、categories(var)、init_cate、fold、cate_temp_json、cate_temp`，倒序第一个撞上的
   就是 `cate_temp`。异常经 find_rule 第 21 行的 `eval()` 调用点上浮，报成 `(rule#21)`。
   与截图 2 逐字一致。

### 1c. #24 错在哪（给后人的一句话）

#24 只换了“求值的作用域对象”，没换“作用域在 Rhino 眼里的身份”：
`cx.newObject(scope)` 造出来的对象 parentScope 非空，在 Rhino 的直接 eval 判定
（`thisObj.getParentScope() == null`）里永远不是顶层作用域——规则内层的 `eval()` 必然回落到
base scope。子作用域方案对“没有内层 eval 的规则”有效，对星辰这种 `find_rule` 里 `eval(dt)` 的
规则是反效果：#22 至少首次打开能出列表，#24 连首次打开都失败。

## 2. 选型：每次求值建一个真正的顶层作用域（选 a）

修法：**每次顶层求值新建一个 `NativeObject`，`setPrototype(base scope)`、
`setParentScope(null)`，用完即弃**；五个求值入口（`evalJs` :698、`evalLazy` :815、
`evalLazyDry` :847、`evalLazyRuleJs` :882、`replayJs` :1850/:1854）都走它，取代 `newEvalScope`。

为什么它成立（对照 §1 的链条逐项堵住）：

- `bind(cx, T, "eval")`：`T.getParentScope() == null`，跳过子作用域循环，直接在顶层查
  `hasProperty(T, "eval")`——经原型链在 base 上找到，返回 T 本身；
  `callSpecial` 里 `T.getParentScope() == null` 成立 → 走直接 eval，
  `evalSpecial(cx, scope = frame.scope = T, …)` → dt 与 find_rule 跑在**同一个 T** 里：
  `html`、`d`、find_rule 的 const 全在 T 上，dt 全能读到；dt 自己的 const 也定义在 T 上，
  求值完 T 被丢弃，下次求值又是全新的——与原版海阔“每次求值新环境”同款语义。
- 读共享状态：T 的原型是 base，`request/pdfa/putVar/getVar/$/JSON/RegExp`、194 个宿主 API、
  插件函数、`MY_RULE`（base 上的 var）、`MY_URL/MY_PAGE/MY_PARAMS/input/MY_POSITION/dryRun`
  （putProperty 进 base 的普通属性）全部经原型链读到；`ScriptableObject.getProperty(T, …)`、
  `getExistingCtor` 一类 Rhino 内部调用同样走原型链找 base。
- 写不污染 base：未声明名字赋值时 `ScriptRuntime.setName`（`ScriptRuntime.java:4186-4196`）
  用 `getTopLevelScope(scope)` = T 落点；`var/const` 声明由 `initScript` 定义在 T 上。
  base 上只留 init 时的东西（`var MY_RULE`、插件、`var ua`、`var __hkToken`）和每次求值前
  Java 侧 `putProperty(scope, …)` 置入的共享状态。
- 闭包语义正确：上一次求值里定义的 lazyRule 回调函数，其父作用域是当时的 T1（函数对象持有引用，
  T1 不会提前释放）；下次求值调用它时，自由变量（`cate_temp`、`page` 等）经 T1 的原型链
  （T1 → base）解析，`input`/`MY_URL` 同理。这是标准闭包行为，与原版一致。

为什么不用其余两个：

- **(b) 回到 base scope 求值、每次求值之间清除规则声明的顶层 const/let 绑定——不用。**
  行不通：const 属性是 `PERMANENT | READONLY`（`ScriptableObject.CONST`，:185），
  `delete` 删不掉；要清就得逐个名字用反射掏 `SlotMap`， fragile 且与 `initScript` 的
  `hasProperty` 原型链检查纠缠。更糟的是它治标不治本：dt 在 base 里求值时，
  `initScript` 的提升发生在函数体执行前，第一次求值里 dt 的 const 就已落到 base 上，
  “求值之间清除”还要区分哪些是规则声明、哪些是宿主 API/插件/`MY_RULE`——分不干净。
  （b) 的可见性部分其实没问题——都在 base 里 dt 能读到 `html`——但它清不掉 const，
  第二次求值必撞，与 #22 同病。
- **(c) 把 find_rule + dt 包进同一个函数作用域求值——不用。**
  治不了内层 eval：函数里的裸 `eval()` 同样走 `callSpecial` 的 `thisObj.getParentScope() == null`
  判定——函数激活对象（NativeCall）的 parentScope 是函数定义时的作用域，非空 → 仍是间接 eval，
  dt 仍跑 base scope，`html`（函数局部变量，存在激活对象里）照样读不到。
  除非同时改写规则文本把 `eval(…)` 换掉，但**禁止改规则文本**。而且函数包装还会改 `this`、
  `arguments`、提升语义，风险面更大，收益为零。

为什么不用 `cx.initStandardObjects()` 每求值建全套 TopLevel：太重——每次列表求值都要重建
全部内置对象、重注册 194 个宿主 API、重跑插件 + preRule；且 `MY_RULE`/`var ua` 等 base 状态
要逐项复制进新 TopLevel，复制本身就是新的不一致来源。原型链复用 base 是等价且轻量的做法：
新 T 只有一层空壳，读全部走原型链，写全部落在 T 上。

残留风险（写给验收与后人）：T 不是 `TopLevel` 实例；Rhino 内部 `instanceof TopLevel` 的
检查只出现在初始化路径（`initSafeStandardObjects` 的 `cacheBuiltins`，`Interpreter` 里无此检查——
已 grep 确认），求值路径不依赖它是 TopLevel。若 #25 真机仍有异常，先查报错是否来自某处
`getTopLevelScope` 拿到 T 后又要求它是 TopLevel——目前源码审计未发现此类路径。

## 3. 实施清单

文件：`app/src/main/java/com/github/moyingshi/osc/tv/api/hk/HkJsRuntime.java`（只改这一处实现文件；
`HkListEvalTask.java` 不用动——它只调 `evalRuleJs`，入口不变）。

1. 删 `newEvalScope`（:729），新增 `newEvalTopScope()`：
   ```java
   /**
    * 每次顶层求值建一个真正的顶层作用域（#25，取代 #24 的 newEvalScope）。
    * 关键是 parentScope 必须为 null：Rhino 只认 parentScope == null 的对象为顶层，
    * 规则里的直接 eval() 才走直接 eval 分支（见 docs/hk-25-scope-fix.md §1），
    * find_rule 与其内层 eval 的 dt 才能共享同一次求值的变量；const/let 声明落在
    * 这个用完即弃的作用域上，下次求值不再重声明。
    * 共享状态经原型链读 base scope：宿主 API、插件、MY_RULE、MY_URL/MY_PAGE/
    * MY_PARAMS/input/MY_POSITION/dryRun 全在 base 上，不用复制。
    */
   private Scriptable newEvalTopScope() {
       Scriptable top = new NativeObject();
       top.setPrototype(scope);
       top.setParentScope(null);
       return top;
   }
   ```
   注意：`NativeObject` 需 import（`org.mozilla.javascript.NativeObject`）；`newEvalScope(cx)` 的
   `Context` 参数不再需要——新方法不取 `cx.newObject`。`cx` 参数删掉，调用点同步改。
   不要用 `cx.newObject(scope)` 再 `setParentScope(null)` 的写法——`newObject` 内部
   `setObjectProtoAndParent` 会把 parent 设成 `getTopLevelScope(scope)`（= base），
   再改回来是绕路，直接 `new NativeObject()` 最干净。
2. 五个求值入口把 `newEvalScope(cx)` 换成 `newEvalTopScope()`：
   `evalJs`(:698)、`evalLazy`(:815)、`evalLazyDry`(:847)、`evalLazyRuleJs`(:882)、
   `replayJs`(:1850/:1854，两处：IIFE 形与直接形）。
   调用点之外的逻辑一字不动：`MY_URL/MY_PARAMS/input/MY_POSITION/dryRun` 的 putProperty
   仍写 base scope 字段 `scope`（不是 T），`currentUrl` 处理不变。
3. 不动的部分（逐项核对，改了任何一处即回退）：
   - base scope 求值：`defineConstants` 的 `var MY_RULE`（:332）、`evalBestEffort` 插件/bootstrap（:362）、
     `evalJsOnBase` 的 preRule（:768，`var ua` 留 base）、`restoreEvalContext` 的 `var __hkToken`（:938）。
   - `setKeyword` 的 putProperty 进 base（:737）；`getRuleJsObject` 读 base 的 MY_RULE（:1722）。
   - #24 的海报诊断（`setResult` 前 3 条 `setResult[%d/%d] title=%s pic=%s`，:1566）与
     `ImgUtil.getUrl` 的空 Referer 跳过——两处不许回退。
   - 不改规则文本、不动 main 与同步分支、不反编译任何东西、不执行规则 JS。
4. 把 `newEvalScope` 的旧注释整段换成新注释（不要留“子作用域”说法误导后人）；
   `evalJsOnBase` 注释里“其余求值入口一律走子作用域”改成“走全新顶层作用域（见 newEvalTopScope）”。
5. 本文件（`docs/hk-25-scope-fix.md`）§5 补实现记录（commit/tag/改动行数）。

## 4. 验证（实现工跑，parent 不重复跑）

- `git diff --check` 通过。
- 全仓审计 `evaluateString` 调用点（9 处）：base 求值的 4 处（:332/:362/:768/:938）不动；
  其余 5 处入口（:698/:815/:847/:882/:1850/:1854）全部走 `newEvalTopScope()`，
  没有求值入口还走旧的共享作用域声明规则 const。`newEvalScope` 全仓零引用。
- `grep -rn "newObject(scope)\|setParentScope(scope)"` 确认旧子作用域构造已删干净。
- 确认没改规则文本、没动 main 与同步分支、没反编译任何东西、没执行规则 JS。
- 本地无 Android SDK，未编译；编译与真机验收走 parent 的 #25 构建。

## 5. 实现记录

- 本地 commit：`be3d6079e85c86aa1b2f6198c07cacdbf9f69de3`
- Recovery tag：`recovery/hk-25-scope-fix/20261201081323-be3d6079e85c`
- 改动文件：`app/src/main/java/com/github/moyingshi/osc/tv/api/hk/HkJsRuntime.java`（+20/−29：新增
  `import org.mozilla.javascript.NativeObject` 1 行；`newEvalScope(cx)` 删、新增 `newEvalTopScope()`
  （新注释整段替换旧注释）；6 处求值调用点 `newEvalScope(cx)`→`newEvalTopScope()`（evalJs :699、
  evalLazy :806、evalLazyDry :838、evalLazyRuleJs :873、replayJs :1841/:1845）；`evalJsOnBase`
  注释 1 行。另本规格文档 `docs/hk-25-scope-fix.md` 随主提交新建入仓。
  未动：base scope 求值 4 处（`var MY_RULE` :333、`evalBestEffort` :362、`evalJsOnBase` preRule :759、
  `var __hkToken` :929）、`setKeyword`、`getRuleJsObject`、#24 海报诊断日志、`ImgUtil` 空 Referer 跳过、
  规则文本、main 与同步分支。
- task_guard 会话：`hk-25-scope-fix`（--mode standard，scope 一次声明 `api/hk` + `docs`，未扩），
  `finish` 一次通过。不 push、不触发构建，等 parent 推 + 编 #25。
- 验证（本地无 Android SDK，未编译）：`git diff --check` 通过；`evaluateString` 全仓审计——base 求值
  4 处（:333/:362/:759/:929）仍走 `scope`，其余 6 处调用点全部走 `newEvalTopScope()`；
  `newEvalScope` 代码零引用（仅新注释里的历史提及“取代 #24 的 newEvalScope”与本规格文档正文）；
  `grep newObject(scope)|setParentScope(scope)` 全仓零命中；`git diff --stat` 仅 `HkJsRuntime.java` 1 个
  实现文件 +20/−29。未执行规则 JS、未拉取规则 preRule 点名的任何远程地址、未反编译任何东西。
