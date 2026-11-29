# 海阔小程序：实验室里的小程序列表

> Recovery anchor：目标是在实验室页里加一个“海阔小程序”分组，列出已装的海阔规则，点开进卡片页；海阔规则从本地源列表里拿掉。底栏选项卡方案已取消（见“已 superseded 的方案”）。分支 test/hk-replicate-1，工作区 ~/workspace/yingshi-wt-hkfix，HEAD 1953b72（步骤 2+3 已合入）。做完后由父代理把新提交合进 test/combined-hk-sync29 再推、编 #14。合 main 仍需主人验收后明确点头，现在不合。

## 0. 来龙去脉（2026-11-29）

- 13:55 主人：“反正海阔小程序弄成一个独立的选项卡而不是在，本地源里边”——当时按底栏选项卡理解，查完了改动点（menu_nav.xml + HomeActivity.syncGlassState + handleNavItem），并在 13:57 发了确认卡。
- 13:56 主人找不到小程序、无法验证：原因是当天 #13 是同步版（分支 test/sync-nonrename-29），完全没有海阔代码；海阔只在 #12（test/hk-replicate-1，v5.6.0-202611282019）。#12 已重发给他，入口仍是 Lab → 本地源 → AI 生成器。
- 15:33 后台准备的二合一方案：测试分支上先合海阔 + 同步 27 提交，本地分支 test/combined-hk-sync29（HEAD 87562ff8）已干净合好，未推未编；并给了二选一（先做选项卡再编 #14 / 先编 #14 不带选项卡）。主人没点。
- **16:54 主人改主意：“在实验室里弄个小程序列表，而不是在本地配置里”**——落点改为实验室页，不做底栏选项卡；“本地配置”指本地源（Local Sources）列表。15:33 的二选一卡作废；新顺序：实验室列表做完 → 合进二合一分支 → 编 #14。

## 1. 现状（已核对代码，2026-11-29 16:5x）

- 实验室页 `app/src/main/java/com/github/moyingshi/osc/tv/lab/LabActivity.java`（948 行，main 源集，手机 TV 共用）：
  - 顶部横向分组条 `groupRecycler`（LabGroupAdapter.Row，id + 名称）；`render()`（约 236 行起）先放 `GROUP_ALL`（“全部”），手机端再放 `GROUP_LOCAL_SOURCE = "__local_source__"`（标题 `R.string.setting_local_source`，即“本地源”），随后是配置里的分组。
  - 选中本地源分组时提前返回：`Setting.isLocalSourceDialog()` 为真走 `showLocalSourceEntry()`（页内一行入口，点开本地源弹窗），否则走 `showLocalSources()`（LocalSourceAdapter + `LocalSource.getSites()`，点一条切站源）。
  - 下拉刷新 `onRefresh()`：本地源分组时重扫目录，否则重载实验室配置。
  - 工具栏菜单 `app/src/main/res/menu/menu_lab.xml` 已有分组专属项的先例：`scan_local_dir`（默认 `visible=false`，切到本地源分组时 `setScanMenuVisible(true)` 才显示）。
- 海阔规则现在进本地源列表的口子：`LocalSource.getSites()` 末尾 `result.addAll(HkRuleStore.builtinSites())`（`app/src/main/java/com/github/moyingshi/osc/tv/utils/LocalSource.java:163`，注释在 135 行）。`HkRuleStore.builtinSites()`（`app/src/main/java/com/github/moyingshi/osc/tv/api/hk/HkRuleStore.java:189`）返回已启用规则的 Site 列表（key/api 均为 `hk://<标题>`，type=3）。
- 点规则进卡片页的拦截现存两处：第 1 步加的 `LocalSourceDialog.java:303`（`HkListActivity.start(getActivity(), rule, rule.title())`）和 `SiteDialog.java:282`。注意：SiteDialog 的列表读的是 `VodConfig.get().getSites()`（SiteDialog.java:231/235），不是 LocalSource——实施时必须先核对 SiteDialog 的列表里是否还可能出现 hk:// 站，再决定那处拦截留不留，不要猜。
- `HkListActivity`（`app/src/mobile/java/.../ui/hk/HkListActivity.java`，505 行）只能打开指定规则的卡片页：`start()` 要求 rule 非空，`initView` 里 rule 为空直接 finish。它**没有**规则列表模式（第 2 步的管理规则对话框里 `HkRuleManager.get().list()` 只是对话框内的列表）。所以实验室分组需要自己的列表呈现，不能直接拿 HkListActivity 当列表页。
- `HkRuleManager.get().list()`（HkRuleManager.java:135）返回全部规则；导入/管理对话框目前是 HkListActivity 的私有方法 `showImportDialog()`（粘贴 / 选文件 / 云口令三路）与 `showManageDialog()`（按行 Switch 启用、导出 .hkzip、删除）。
- `LocalSourceAdapter` 在 main 源集（`app/src/main/java/.../ui/adapter/LocalSourceAdapter.java`），接口 `OnClickListener { onItemClick(Site), onDeleteClick(Site), onSelectionChanged() }`。LabActivity 已实现该接口。
- 海阔 UI 目前只在 mobile 源集（ui/hk），leanback/TV 不受影响；实验室分组里的本地源分组已有 `!Util.isLeanback()` 的手机独占门，新分组照此办理。

## 2. 设计（改动清单）

1. **LabActivity 加“海阔小程序”分组**：新常量 `GROUP_HK = "__haikuo__"`，在 `render()` 的分组列表里紧挨本地源分组加入（手机端才加，`!Util.isLeanback()`），标题用新增 string 资源（中文“海阔小程序”）。
2. **选中该分组时列规则**：新方法 `showHkRules()`，仿 `showLocalSources()` 的写法——复用 LocalSourceAdapter（`setCheckable(false).setCardBackground(true)`），数据喂 `HkRuleStore.builtinSites()`（已只含启用规则）；空态、progress、swipeRefresh 的收尾与 `showLocalSources()` 一致；下拉刷新时重读规则列表（不扫目录）。
3. **点规则进卡片页**：该分组适配器的 `onItemClick` 遇 hk:// 站直接 `HkListActivity.start(activity, rule, title)`（规则按 key 里的标题从 HkRuleManager 取，与 LocalSourceDialog:303 的拦截同款逻辑）。`onDeleteClick` 对 hk 行走 `HkRuleManager.deleteRule(title)` 后刷新列表（不要调 LocalSource 的删除路径，那是删本地源文件的）。
4. **导入 / 管理入口必须挂在这个分组视图上**：工具栏菜单 `menu_lab.xml` 里仿 `scan_local_dir` 的先例加两项（默认隐藏，仅海阔分组选中时显示，用 `setScanMenuVisible` 同款的 `setHkMenuVisible` 控制）——“导入规则”和“管理规则”。把 HkListActivity 的 `showImportDialog()` / `showManageDialog()` 抽成共享辅助类（如 `api/hk/HkRuleDialogs`，放 main 源集），HkListActivity 改调它，LabActivity 也调它；不要复制两份对话框代码。导入成功 / 删除 / 开关切换后列表要刷新（仿 `refreshLocalSourceGroup()` 加 `refreshHkGroup()`；并确认 onResume 是否重载分组视图）。
5. **海阔规则从本地源列表拿掉**：删 `LocalSource.getSites()` 里的 `result.addAll(HkRuleStore.builtinSites())` 一行并更新 135 行注释。删完核对：本地源分组（两种模式）不再出现 AI 生成器 / 海阔测试。
6. **两处旧拦截的去留（先核对再动手）**：LocalSourceDialog:303 的 hk 分支在第 5 步之后已不可达（列表里不再有 hk 站），核对无其他调用方后删掉；SiteDialog:282 先核对它的列表来源——若确认 hk:// 站只可能来自 LocalSource，也删；若存在其他来源（如配置里的 hk:// 站），保留并在文档里写明原因。
7. **不动的**：底栏（menu_nav.xml、GlassNav、HomeActivity.handleNavItem 一律不动，不加海阔项）；TV/leanback；包名、签名、`ModuleManager` 的 yingshi REPO；同步分支 test/sync-nonrename-29 不动。

## 3. 验收标准（设备验收，#14 包）

- 进实验室，顶部出现“海阔小程序”分组（与“本地源”并列）；点它列出 AI 生成器、海阔测试（及已导入的规则），不显示本地 .py/.js 源。
- 点一条规则，进该规则的卡片页（与现在从本地源点进去一致）；点卡能播（步骤 1 已验通的 Big Buck Bunny）。
- 在海阔分组里点“导入规则”，粘贴一条规则 JSON 能导入成功，列表里随即出现新规则；“管理规则”里开关、导出、删除都生效，列表即时刷新。
- 切回“本地源”分组：不再有任何海阔规则（两种模式都验：弹窗入口模式与页内列表模式）。
- 其他实验室分组（全部 / 本地源 / 其余）行为不变；TV 端实验室页无此分组。
- CI 编过（干净合并不等于编译一定过，#10/#11 都是合完编不过修好的，以 CI 为准）。

## 4. 回滚

- 单提交回滚：恢复标签指向的提交即回到旧入口（海阔规则仍在本地源列表里，从 Lab → 本地源进）。不删分支、不动 #12/#13 已发包。

## 5. 执行约定

- task_guard 会话必填（`.codex/scripts/task_guard.sh start --id hk-lab-list --mode standard --scope <路径>`，每个 scope 路径单独一个 `--scope`；无 `--mode architecture`）。一个 guard 会话 = 一个原子提交 + 恢复标签；本地提交，不推（父代理走浏览器推）。
- 先读 AGENTS.md（仓库约法）与本文件；只改第 2 节列出的路径与行为，不要顺手重构、不要动无关文件。
- 完成后向父代理交：本地提交 hash、恢复标签、改动文件清单、逐项验收自查（哪些是代码核对、哪些必须等设备验收）。

## 6. 实施记录（2026-11-29 17:03，分支 test/hk-replicate-1，本地提交，未推未编）

改动文件（11 个，guard 会话 hk-lab-list，一个原子提交）：
- 新建 `app/src/main/java/com/github/moyingshi/osc/tv/api/hk/HkRuleLauncher.java`：main 源集打开 HkListActivity 的唯一入口。
- 新建 `app/src/main/java/com/github/moyingshi/osc/tv/api/hk/HkRuleDialogs.java`：导入 / 管理对话框共享辅助类。
- `app/src/main/java/com/github/moyingshi/osc/tv/lab/LabActivity.java`：GROUP_HK 分组 + showHkRules / refreshHkGroup / setHkMenuVisible + 菜单接线 + onItemClick/onDeleteClick 海阔分支 + onResume/onRefresh。
- `app/src/main/java/com/github/moyingshi/osc/tv/utils/LocalSource.java`：删 getSites() 末尾的 `result.addAll(HkRuleStore.builtinSites())` 及两行注释，更新 isMiniapp javadoc，删 HkRuleStore import。
- `app/src/main/java/com/github/moyingshi/osc/tv/api/hk/HkRuleStore.java`：只改 builtinSites() javadoc（“供 LocalSource.getSites() 追加”→“供实验室海阔分组列出已启用规则”）。
- `app/src/mobile/java/com/github/moyingshi/osc/tv/ui/hk/HkListActivity.java`：删 11 个私有对话框方法 + dp() + ImportTask，改调 HkRuleDialogs；删 21 个变多余的 import；start()/readRuleJson() 未动。
- `app/src/mobile/java/com/github/moyingshi/osc/tv/ui/dialog/LocalSourceDialog.java`：删 onItemClick 里 hk:// 分支及 HkRule/HkRuleStore/HkListActivity import。
- `app/src/main/res/menu/menu_lab.xml`：加 hk_import_rule / hk_manage_rules（默认隐藏，showAsAction="never"）。
- `app/src/main/res/values/strings.xml` 与 `app/src/main/res/values-zh-rCN/strings.xml`：各加 lab_hk_group / lab_hk_empty / hk_import_rule / hk_manage_rules（中英文各 4 条，无重名）。

关键决定及理由：
- HkRuleLauncher 用显式类名 Intent（`setClassName(packageName, "com.github.moyingshi.osc.tv.ui.hk.HkListActivity")`），不给 HkListActivity 加 intent-filter、不 export。extras 与临时文件协议与 HkListActivity.start()/readRuleJson() 逐项对过：title / listHost / data 或 ruleKey、200KB（200*1024）阈值、hk_temp_rule.txt 内容 `md5\njson`、非 Activity context 加 FLAG_ACTIVITY_NEW_TASK、md5 小写 hex 同款算法；唯一有意的差别是 launcher 不写静态 S/RULE_JSON（mobile 类的私有静态字段，main 侧够不着），readRuleJson 会走临时文件比对 md5 的兜底分支。startActivity 包在 try/catch(ActivityNotFoundException) 里，失败 Toast“打不开小程序页面”。类注释写明与 start() 的镜像关系，改任一侧协议必须同步另一侧；HkListActivity.start() 本身未动。
- HkRuleDialogs 从 HkListActivity 原样搬移 11 个方法 + ImportTask + dp：逐字面量核对过，41 个字符串字面量全部一致，唯一改动是开关切换 Toast 去掉“，下次打开源列表生效”后缀（实验室列表立即刷新，后缀已不成立；HkListActivity 侧同样适用）。导入成功后先在 App.post 里调 onImported（宿主刷新列表）再弹成功对话框；开关切换 / 删除后调 onChanged；导出 intent 由辅助类拼（ACTION_CREATE_DOCUMENT、type application/zip、EXTRA_TITLE 用 fileNameFor 去 .json 后缀 + ".hkzip"），宿主负责存 pending 规则并 launch。
- SiteDialog.java 不动，保留 282 行 hk:// 拦截：它的列表来自 VodConfig.get().getSites()（231/235 行），来源有二——配置 JSON 的 sites（理论上可能含 hk:// 站，VodConfig 没有 isMiniapp 这类过滤）与 LocalSource 合并（第 5 步后不再带 hk 站）；删拦截会让配置里万一出现的 hk:// 站走 setSite 后拉空详情。
- 溢出菜单选择：hk 两项 showAsAction="never"（不配图标），工具栏已有 help/import_pkg/setting/scan_local_dir 4 个常驻图标，再加两个会挤；HkListActivity 的菜单本就是纯文字项。
- 已知小 wart（未改）：工具栏 import_pkg（+）按钮在海阔分组仍开实验室“导入包”（showImportDialog），不是导入规则；导入规则走溢出菜单的“导入规则”。留待以后如需再改，不顺手扩大本次 scope。
- TV/leanback：新分组只在 `!Util.isLeanback()` 时加，TV 端无此分组；底栏、包名、签名、ModuleManager REPO、同步分支均未动。

代码已核对（本地无 Android SDK，未编译，CI 才是编译 verdict）：
- git diff --check 通过；git status 只有 scope 内 11 个文件。
- grep：LocalSource.java 里无 builtinSites（唯一调用方现为 LabActivity.showHkRules）；LabActivity 里无 HkListActivity/HkListFragment/HkSearchActivity 的直接引用；HkRuleLauncher 里只有类名字符串常量 + 注释；LocalSourceDialog.java 里无 hk:// 分支残留。
- 被删的 import 逐个 grep 确认无其他引用才删（HkListActivity 删 21 个：Cursor、Uri、OpenableColumns、InputType、ViewGroup、Button、EditText、LinearLayout、ScrollView、Switch、TextView、AlertDialog、HkRuleManager、HkRuleStore、WebHtvAlertDialogBuilder、Notify、Task、ByteArrayOutputStream、InputStream、OutputStream、List；StandardCharsets、File、FileOutputStream、MessageDigest、SpiderDebug、App 仍被 start()/readRuleJson() 用到，留着）；新增 import 全部被使用（HkRuleDialogs/HkRuleLauncher 各文件逐个计数确认；LabActivity 新增 5 个 import 均有引用）。
- render() 三条分支菜单显隐对过：海阔分组只显示 hk 两项（scan 藏），本地源分组（入口/列表两种模式）只显示扫描项（hk 藏），通用分支两者都藏。
- HkRuleManager.deleteRule 返回 boolean（HkRuleManager.java:807），与 LabActivity.onDeleteClick 的用法一致。

必须等设备验收（#14 包，见第 3 节）：
- 实验室出现“海阔小程序”分组并列出规则；点规则进卡片页并播通 Big Buck Bunny。
- 海阔分组里导入/管理后列表即时刷新（粘贴导入、开关、导出、删除）。
- 本地源分组两种模式下都不再有海阔规则；TV 端无此分组；CI 编过。
