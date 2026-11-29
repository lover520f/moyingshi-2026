# 列表空页可见报错（星辰影视123.Dr 视频反馈）

## 背景

- 2026-11-29 22:48 主人发录屏：实验室 → 点 星辰影视123.Dr，规则页 3 次打开，
  每次约 1 秒内就显示“暂无内容”，一直空着。点的是规则本身，还没到点卡那一步。
- 这与 #17 验收的 22:21 截图矛盾：同一条规则、同一版 #17，那时分类行 + 视频卡都出来了。
- #18（已推 2b1cd34，正在编）只修点卡 4 处，不动列表求值路，修不了这个空页。
- 本任务只做一件事：**列表加载失败时，把失败原因显示在空页上**，下次主人一截图就能看到
  原因，不用再盲猜。不要改求值/取数/超时行为，不要为“修好空页”猜一个原因去改引擎。

## 已核实的排查结论（不要重做这些检查）

- 站点没死：本机 curl `https://www.stcyf.com/class/12/page/1.html` → 200，1.3 秒，75,905 B。
- 规则文件没坏：重新解了主人上传的 .hkzip（`~/workspace/xc-rule/rule.json`），
  pages 有 dt + lazy 两条；find_rule、dt 子规则全文已读过。
- MY_URL / MY_PAGE：fetchDocument 里先置后取数，失败也置，不会未定义。
- MY_RULE：init 里 `var MY_RULE = <规则 JSON>`，已定义。
- request / doRequest：失败返回 ""，永不抛。
- pdfa：永远返回数组（可空），`.concat` / `.forEach` 安全。
- dt 子规则：html 为空时仍会推折叠卡（page==1），所以“站取不到数”也该至少有 1 张卡，
  不是 0 张——0 张说明求值在 setResult 之前抛了，或初始化没完成。
- Lab 不跑求值：LabActivity 里没有任何 HkSession / eval 调用。
- preRule：runPreRule 自己 catch，只记日志，不阻断 init。
- ensureInit：确定性逻辑；HkInitTask 全仓库无调用方（死代码），initMinimal  theory 不成立。
- 每次打开都是新 fragment + 新 executor（标准 launchMode，loadPage(1) 在 onViewCreated 调一次），
  没有复用旧 fragment、没有卡住的 loading 守卫。
- bootstrapListEval：全部 best-effort，永不抛。
- 布局：fragment_hk_list.xml 里 loading 与 empty 默认都是 gone；“暂无内容”只在
  loadPage 回调里、结果为空时才置为 VISIBLE——所以视频里 1 秒就出现，说明那次加载
  已经结束且结果为空，不是“还在加载”。
- 剩下的可能都藏在日志里：evalRuleJs 抛错（call() 里 catch → []）、ensureInit 抛错
  （HkSession.list() 里 catch → []）、bootstrap 失败后 scope 为空（evalJs 直接回 ""）、
  HkEvalGuard 超驰——静态分不出来，必须让页面自己报原因。

## 任务

- 新增一个极小的静态 holder（`api/hk/HkLastError.java`，约 30 行，按规则 key 存取）：
  最近一次列表求值失败的原因字符串（异常的简短信息即可，如 `ReferenceError: $ is not defined`
  或 `list eval failed: ...`），以及“求值完成但无结果”时的 URL。
- 写点（3 处，只记，不改行为）：
  1. `HkListEvalTask.call()` 的 `catch (Throwable)` 里（超驰异常除外，超驰单独记一句话）；
  2. `HkSession.list()` 里 `ensureInit` 的 catch；
  3. `HkListFragment.loadPage` 自己的 catch。
  结果为空且无任何失败时也记一条“完成无结果（url=…）”，与“失败”区分开。
- 读点（1 处）：`HkListFragment.loadPage` 的 UI 回调里，结果为空时：
  有失败原因 → empty 文本改为 `暂无内容\n<原因>`（原因最多两行，超长截断）；
  无失败原因 → 保持原来的 `暂无内容`。
  布局不动，复用现有的 empty TextView；不要新增网络请求，不要改超时，不要动求值逻辑。
- 实现记录追加到本文档 §实现记录（落点行号 + 每个写点的核实）。

## 验收（下个测试包主人真机验）

- 打开星辰影视123.Dr：若仍空，空页上出现一行原因（如某行 JS 抛错名），主人截图即能定位；
  若列表出来了，页面正常，不多任何文案。
- 回归：海阔实测 v2、AI生成器列表行为不变；空页无原因时仍只显示“暂无内容”。

## 约束

- 工作区 `~/workspace/yingshi-wt-hkfix`，分支 `test/hk-replicate-1`（基 HEAD 2b1cd34，
  即 #18 已推的状态；不要 rebase，不要碰 main、包名、签名、TV/leanback）。
- 按仓库 AGENTS.md：task_guard 会话（id hk-empty-diagnostic，`--mode standard`，
  scope：HkLastError.java、HkListEvalTask.java、HkSession.java、HkListFragment.java、
  docs/hk-empty-diagnostic.md——文档以 --adopt-dirty 纳入），本地提交 + recovery tag，
  **不 push**（push 与构建由 parent 来做，#19 会把这处与 #18 的 4 处合在一起发）。
- 不要拉规则点名的任何远程地址，不要执行规则 JS，不要把规则文件导进仓库。

## 实现记录
- 会话：task_guard `hk-empty-diagnostic`（`--mode standard`，5 个 scope 一次声明未扩；
  `docs/hk-empty-diagnostic.md` 以 `--adopt-dirty` 纳入），本地提交，不 push。
- 新增 `api/hk/HkLastError.java`（48 行）：`ConcurrentHashMap<String,String>` 按规则 key
  存最近一次备注；`record(key, reason)` 记失败原因、`recordEmpty(key, url)` 记
  “完成无结果（url=…）”（与失败文本区分开）、`note(key)` 取备注（无则 null）、
  `clear(key)` 清掉旧备注。
- 写点 1——`HkListEvalTask.call()`（落点行：结果空分支 ~74 行、`HkSupersededException`
  catch ~79 行、`Throwable` catch ~83 行）：超驰记“超驰：被更新的同规则求值取代”；
  其它异常记 `e.toString()`；结果为空记 `recordEmpty(key, listUrl)`。
  `evalSearch` 的 catch 未动（搜索不在本次规格内）。
- 写点 2——`HkSession.list()` 的 `ensureInit` catch（~405 行）：
  记 `HkLastError.record(HkEngine.ruleKey(rule), e.toString())`，其余不动。
- 写点 3——`HkListFragment.loadPage` 自己的 catch（~235 行）：
  记 `HkLastError.record(HkEngine.ruleKey(rule), e.toString())`，其余不动。
- 读点——`HkListFragment.loadPage` 的 UI 回调（~251 行）：结果为空时读
  `HkLastError.note(HkEngine.ruleKey(rule))`，有备注 → empty 文本为
  `暂无内容\n<原因>`，无备注 → 保持 `暂无内容`；有结果时 empty 照旧 GONE。
  截断 helper `clipReason`（~208 行）：原因最多取前两行、每行最多 60 字、超长加“…”；
  布局文件未动（fragment_hk_list.xml 的 empty 仍是默认 gone、“暂无内容”）。
- 规格字面之外的两处小决定（均只影响诊断文案，不动求值行为）：
  1. “完成无结果”备注也在空页上显示：备注文本本身已与失败区分
     （“完成无结果（url=…）” vs 异常信息），显示它正是诊断价值所在——
     空页 1 秒出现时能分清“求值抛了”还是“求值完了但没结果”。
  2. `loadPage(1)` 开始时 `HkLastError.clear(key)`：避免上一轮的旧备注在新一轮
     无记录返回空（如 `session == null`）时残留；新一轮的失败/完成无结果会在
     本次加载内重新记上。
- 验证：逐项读回 diff 对照规格复核；`git diff --check` 通过；改动文件括号平衡与
  HEAD 差值为 0（HkSession.java 括号差 3 是 HEAD 原有——文件内 JS 字符串字面量所致，
  本次只加了一行平衡代码）；未编译（本地无 Android SDK）；未拉规则点名的任何远程地址，
  未执行规则 JS，未把规则文件导进仓库。
