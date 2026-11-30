# #19 真机反馈修复（星辰影视123.Dr，两张截图，2026-11-30 19:56）

## 背景

- #19（v5.6.0-beta-202611292258，commit 21f4127）主人真机验收，两张截图：
  - 图 1：规则列表能出来了（初次打开不再空）——空页问题在首次加载上已消失。
    但三个残留问题：① 所有卡片海报缺失，全部是色块 + 首字（letter tile）；
    ② 标题带原文引号：折叠卡 `""""：)`、分类卡 `""""电影`，HTML 样式没了；
    ③ 第二行第三张 `!` 卡无标题。
  - 图 2：点开后某次列表求值抛错，空页显示 `暂无内容` + 一行
    `java.lang.RuntimeException: org.mozilla.javascript.EcmaError...`——
    空页报错（#19 的诊断）起作用了，但报错被截断，看不清具体是哪句 JS 错。
- 主人问“怎么回事”。parent 已静态核实以下三点，不要重做这些核实，直接实施修复。

## 已核实的根因（不要重做）

### A. 海报缺失——规则用 `img` 键，我们只认 `pic`（已证实，修它）
- 星辰规则 find_rule 的视频卡用 `img: pd(...) + '@Referer='`（rule.json 里 `img:` 出现 3 次）。
- `HkItem.fromJs`（HkItem.java:85-86）只读 `pic`，空则读 `pic_url`，从不读 `img`——
  所以所有视频卡 pic 全是 ""，`ImgUtil.load` 走首字 fallback。
- #18 的 extractFirst（data-original 优先）本身没错：pd() 确实返回了图地址，只是
  `img` 字段根本没被读。`ImgUtil.getUrl` 也已核实会剥 `@Referer=` 并加 header；
  `GithubProxy.apply` 只改写 GitHub 下载地址，img.jisuimage.com 原样直通；
  img.jisuimage.com 本机可达（根路径 403、假路径 404，服务活着）。
- 修复：`fromJs` 里 pic 回退链改为 `pic → pic_url → img`。
  另查：若另有一条 JSON 解析路径（如 fromJson / Gson 直转）也读卡片图片键，
  同样补 `img` 回退；只改读键，不改写键、不改 pd()/extractFirst、不改 ImgUtil。

### B. 标题引号 + 样式丢失——stripHtml 剥掉了原版会渲染的 HTML（修它）
- 折叠卡标题是规则原文：`'““””<b><span style="color: #19B89D">: (</span></b>'`，
  选中分类标题同理（`““””<b><span ...>电影</span></b>`）——`““””` 是规则自带的装饰引号，
  原版海阔渲染这段 HTML（彩色 `: (` / 彩色分类名），看着是设计；我们 stripHtml 后
  只剩纯文本 `""""：)`，看着像乱码。
- 修复：HkListFragment 两个标题设值处（约 707、784 行）改用
  `Html.fromHtml(title, Html.FROM_HTML_MODE_LEGACY)` 渲染，纯文本标题不受影响；
  fromHtml 结果为空时回退 stripHtml。不要改 stripHtml 本身，不要动规则。

### C. 点按后列表求值抛 EcmaError——诊断截断了关键信息（只改诊断显示，不猜修）
- 已排除：分类回调的 `input` 置对了（lazyParse @lazyRule= 分支传 headResolved；
  evalLazyRuleJs:817 置 `input`）；且 evalLazyRuleJs 自己 catch 全异常返回 ""，
  回调里抛错只会走 head 回退，不会把空页顶出来——所以图 2 的 EcmaError 来自
  列表求值本身（find_rule/dt 求值路），不是回调。
- 静态分不出具体是哪句 JS（可能是某页 DOM 下的 TypeError 或 JSON.parse 抛错），
  必须让下次截图报出全名。
- 修复（只改诊断，不改求值）：
  1. `HkLastError.record` 里沿 cause 链解到最深一层再存（去掉
     `java.lang.RuntimeException: ` 外壳，存 EcmaError 本身的信息，如
     `ReferenceError: "x" is not defined (…#行)`）。
  2. `HkListFragment.clipReason` 放宽到最多 3 行、每行最多 90 字。
  3. 其余不动：不改求值/取数/超时，不新增网络请求。

## 任务

- 按上列 A、B、C 三处改，工作区 `~/workspace/yingshi-wt-hkfix`，分支 `test/hk-replicate-1`
  （基 HEAD 21f4127，即 #19 已推状态；不要 rebase，不要碰 main、包名、签名、TV/leanback）。
- 按仓库 AGENTS.md：task_guard 会话（id hk-19-feedback-fix，`--mode standard`，
  scope：HkItem.java、HkListFragment.java、HkLastError.java、docs/hk-19-feedback-fix.md——
  文档以 --adopt-dirty 纳入），本地提交 + recovery tag，**不 push**（push 与构建由 parent 来做，编 #20）。
- 实现记录追加到本文档 §实现记录（每处落点行号 + 核实）。
- 不要拉规则点名的任何远程地址，不要执行规则 JS，不要把规则文件导进仓库。

## 验收（下个测试包主人真机验）

- 星辰列表：海报出来（不再是首字色块）；折叠卡/选中分类标题带颜色，不再是 `""""`；
  点分类切过去列表正常出（不再空页）；若仍有求值抛错，空页上的原因能读出具体 JS 错名。
- 回归：海阔实测 v2、AI 生成器列表行为不变；无原因空页仍只显示“暂无内容”。

## 实现记录

- 本地 commit：`（见 task_guard finish 结果）`，分支 `test/hk-replicate-1`，基 HEAD `21f4127`；
  task_guard 会话 `hk-19-feedback-fix`（`--mode standard`，4 个 scope 一次声明未扩；
  文档以 `--adopt-dirty` 纳入），本地提交 + recovery tag，不 push、不触发 CI。
- A（海报）：`HkItem.java:85-88`，`fromJs` 里 pic 回退链改为
  `pic → pic_url → img`（注释同步更新）。另查另一条 JSON 解析路径：全仓无
  `HkItem.class` / `fromJson.*HkItem` 的 Gson 反序列化路径（`@SerializedName`
  只用于序列化）；其余 HkItem 构造点均为 DOM 路径（`HkJsRuntime.java:1433` 的
  pdfa 构造、`HkRouter.java:279` 的透传）或空构造，不读 JS 图片键，无需补。
  未改 `pd()`/`extractFirst`，未改 `ImgUtil`。
- B（标题）：`HkListFragment.java`：新增 `import android.text.Html`（:7）；
  新增 `renderTitle()`（:209-221），`Html.fromHtml(title, FROM_HTML_MODE_LEGACY)`
  渲染、结果为空时回退 `stripHtml`；两处设值改用它——卡片标题（:719）、输入卡
  标题（:796）。`stripHtml` 本身未动。`Html.fromHtml` 在仓内已有先例
  （`Vod.java:138`、`Util.java:385` 等），API 可用。
  已知局限（供 parent 判断是否需后续处理）：① Android `Html` 不渲染
  `<span style="color:...">`，所以折叠卡/选中分类标题的**颜色仍出不来**，
  只能恢复 `<b>` 加粗与去标签；② `““””` 是规则原文里的字面字符（非标签），
  渲染后仍会显示——看着是规则自带装饰，与原版一致。
- C（诊断解包）：`HkLastError.java:21-40`，`record()` 内新增 `unwrap()`：
  异常 `toString()` 是“外层: 内层: …”嵌套，逐层剥掉带包名的异常类名前缀
  （形如 `java.lang.RuntimeException: `、`org.mozilla.javascript.EcmaError: `），
  只留最深层；不带包名的错名本身（如 `ReferenceError: …`）不再剥。
  采用字符串解包而非 Throwable 重载：三个 `record()` 调用点传的都是
  `e.toString()`，其中 `HkListEvalTask`/`HkSession` 不在本次 scope 内，
  字符串解包对三处调用点同样生效。`clipReason` 放宽到最多 3 行、每行最多 90 字
  （`HkListFragment.java:222-233`）。未改求值/取数/超时，未新增网络请求。
  解包逻辑已用同款正则在 Python 里模拟验证 5 例：图 2 形状
  `java.lang.RuntimeException: org.mozilla.javascript.EcmaError: ReferenceError:
  "input" is not defined. (lazyRule#3)` → `ReferenceError: "input" is not defined.
  (lazyRule#3)`；无包装的 `ReferenceError: $ is not defined` 原样保留；
  “完成无结果（url=…）”备注不受影响。
- 图 2 触发条件（主人 2026-11-30 20:01 亲口确认）：点分类卡（电视剧/电影这些）
  → 列表经 `refreshPage` 重新加载时抛 EcmaError → 空页；返回后列表恢复正常
  （图 1 状态）。与规格 §C 结论一致：EcmaError 来自点分类后 `refreshPage`
  触发的那次列表求值（find_rule/dt 求值路），不是回调本身（回调抛错由
  `evalLazyRuleJs` 自 catch、走 head 回退）。本次仍不猜修引擎；C 项解包就是为了
  下次截图能报出具体 JS 错名，再定修复。
- 验证：逐项读回 diff 对照规格复核；`git diff --check` 通过；未编译
  （本地无 Android SDK）；未拉规则点名的任何远程地址，未执行规则 JS，
  未把规则文件导进仓库。
