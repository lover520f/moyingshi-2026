# 液态玻璃全套：真折射扩到全部手机端 View 表面

## Recovery anchor

- 目标：把 Kyant 真折射（blur + lens + colorControls + highlight，参数取液态玻璃设置）
  从底栏扩到全部手机端 View 表面；开关 `liquid_glass`（默认开）继续管用（开=真折射，
  关=恢复实心/半透明）；只改外观不改功能；底栏 6 项上限不动；TV 不动；3 号 AGSL 纯 View
  路线不在本次范围，走不通的面用半透明兜底并在汇报里点名。
- Lane：standard；task id：`glass-full-surfaces`；分支 main；基线 HEAD 881a67543（第 118 版）。
- 状态：实现已全部完成（自查通过，待 GitHub 构建验证）。框架三件套已写好并接线：
  `GlassSurface.kt`（单面玻璃 + 实时捕获 + FAB 跟踪 + 静态快照模式）、
  `GlassBinder.kt`（树遍历匹配 shape_setting_row_card/shape_item/shape_item_round
  背景与 setting_card_bg 卡片）、`GlassDialogs.kt`（弹窗静态快照）。
  接线：mobile BaseActivity.onCreate（binder + DialogFragment 弹窗 hook）、
  mobile BaseFragment.onViewCreated（binder）、SettingFragment.addGroup（分组卡片
  attach）+ addConfigRow（homeBtn/historyBtn wrap）、VodFragment.setFabGlass（3 个
  FAB 玻璃圆跟踪）、TypeAdapter + adapter_type.xml（首页分类 chip）、
  WidgetBrowseActivity.ChipAdapter + adapter_widget_chip.xml（B5 chips，一起做了）。
- 实施中修掉的两处：(1) GlassSurfaceView 自身必须打 glass 标记，否则 trackFab 的
  玻璃（FAB 兄弟、非玻璃宿主的孩子）会被自己的实时捕获画进去造成回采；
  (2) 播放器 guard：`GlassSurface.isVideoBackdrop()`（ContextWrapper 链上溯到
  PlaybackActivity 就跳过），binder 与弹窗 attach 双处调用——播放器背后是视频，
  View 捕获画不出 SurfaceView 内容，玻璃会变黑。注意播放器是 main 的
  PlaybackActivity、不走 mobile BaseActivity，所以弹窗 hook 本来就碰不到它，
  guard 是双保险。
- 弹窗玻璃的局限（已核实，汇报里点名）：玻璃插在弹窗窗口 content 的第 0 位、面板之后，
  面板半透明时折射透出来，不透明面板会把它盖住；面板底色因主题叠加层而异，未逐个抽色。
  纯 AlertDialog（LightDialog / WebHtvAlertDialogBuilder）不走 DialogFragment，
  未覆盖，保留窗口模糊 + 半透明。播放器内弹窗同理未覆盖（见 guard）。
- 下一步：`task_guard.sh finish` 原子提交 + recovery tag，然后推 main、触发 beta 构建，
  全绿后核对 release 22 资产，再汇报。
- 验证：GitHub beta 构建全绿 + release 22 资产（本地无 JDK/SDK，唯一编译检查）；
  真机视觉效果由用户验。构建失败先分清代码错还是环境瞬时问题。
- 收尾：提交后推 main，直接触发 beta 构建（release_notes 写清玻璃全套版），
  全绿后汇报提交号/run 号/版本号/4 个 APK 链接（手机 arm64 在前）/改了哪些面/
  哪些面没做成及原因/要测的点。不定稳定版。

## 现状（已按代码核实）

- 底栏已有真折射：kyantBackdrop 2.0.0（2026-11-05 引进，`gradle/libs.versions.toml`）。
  `FloatingNavBar.kt` 用 `drawBackdrop + lens()`；`GlassNavBar.kt` 用
  `rememberCanvasBackdrop + GlassBackdropCapture`（逐帧捕获首页根布局底部条带，不含导航自身）；
  `InteractiveHighlight.kt` 用 `com.kyant.backdrop.RuntimeShader`。
- 底栏之外只有 `ThemeTokens.glass()` 的半透明填充色，无模糊无折射。唯一调用点：
  `ThemeController.glassControls()`（`ThemeController.java:217`），开关开时把解析出的 token
  派生为玻璃版，`ThemeBinder.bind()` 按精确匹配写进控件。`ThemeTokens.glass()` 的 javadoc
  已说明：涟漪背景（设置行、分类 chip 用的 `shape_item` / `shape_item_round`）与带透明度的
  状态色（chip 选中态 secondaryContainer@65%）不在 binder 覆盖内——正是本次要动的面。
- 开关与参数（`Setting.java`）：`liquid_glass`（默认开）、`liquid_glass_blur` 0–40 默认 10、
  `liquid_glass_distortion` 0–30 默认 30、`liquid_glass_translucency` 0–100 默认 50、
  `liquid_glass_dispersion` 默认开。切换走 `RefreshEvent.theme()` 全屏重建（行为不动）。
- 弹窗已有 API 31+ 窗口背景模糊：`ThemeController.applyGlassWindowBlur()`（经 `bindDialog`），
  面板本身是玻璃 token 半透明。跨窗口捕获不可行，弹窗折射需另想办法（见设计）。
- 设置页/首页壁纸模糊已有：`CustomWallView` + `ThemeController.applyWallpaperBlur()`。

## 表面清单（待逐项核查落点）

- 设置行（各 Setting*Fragment，`item_setting_card_row.xml` 等）
- 首页分类 chip 选中态（`adapter_widget_chip.xml`）
- 首页顶部图标（搜索条内骰子/历史/人物等图标）
- 设置行小方块按钮
- 设置开关
- 弹窗（`BaseAlertDialog` / `LightDialog` / `ChoiceDialog` / `BaseBottomSheetDialog` 等）
- 首页悬浮按钮（筛选/链接/回顶，`backgroundTint` = secondaryContainer）

## 设计（已定稿，2026-12-08 19:50 调查后）

- 通用框架放 `app/src/mobile/java/com/github/moyingshi/osc/tv/glass/`（`GlassSurface.kt` /
  `GlassBinder.kt` / `GlassDialogs.kt`），只用底栏已验证的老路（ComposeView +
  CanvasBackdrop + `drawBackdrop` blur/lens），不用 AGSL 纯 View 路线。
- 每个玻璃面 = 一个 `GlassSurfaceView`（ComposeView），作为面的第一个孩子（ViewGroup 面）
  或同位兄弟（FAB）。内容：`rememberCanvasBackdrop` 画捕获图 + `drawBackdrop`
  （shape 按面圆角；effects 与底栏同款：colorControls + blur + lens + dispersion；
  highlight 默认；onDrawSurface 画一层原填充色、alpha 按透光度缩放 `(1-translucency)`，
  与 `ThemeTokens.glass()` 同口径）。捕获不到时 fallback 画同一层填充色，不闪。
- 背景来源：逐面实时捕获（`GlassBackdropCapture` 泛化）：源 = 活动 content FrameLayout
  （含 CustomWallView 壁纸，底栏捕获只含首页根布局、看不到壁纸，所以必须取 content 层）；
  锚 = 面本身；每帧 pre-draw 重捕（pre-draw 本来只在有绘制时才触发，静止时零成本）；
  捕获时递归跳过锚子树与一切已打玻璃 tag 的子树；捕获区 = 锚矩形 + 32dp 采样边；
  面的原背景被清空、涟漪改画到 foreground（代码现建的 RippleDrawable + 圆角 mask，
  minSdk 24 支持 foreground）。
- 挂接（`GlassBinder`，照 `ThemeBinder` 的树遍历 + descendant-count 重走 +
  RecyclerView attach 监听）：匹配背景为 `shape_setting_row_card`（16dp，填充
  setting_card_bg）、`shape_item`（4dp）/`shape_item_round`（28dp，填充 selector_item）
  的 ViewGroup，以及 cardBackgroundColor = setting_card_bg 的 MaterialCardView。
  入口：mobile `BaseFragment.onViewCreated`（全部手机端 fragment 的静态行）+
  mobile `BaseActivity.onCreate`（活动层）。开关关时整个 binder 跳过，零成本、原样。
- 例外面逐个接：
  - 设置主分组卡片（`SettingFragment.addGroup` 代码建的 MaterialCardView，24dp）：直接 attach，
    卡片背景色改透明。
  - 设置行小方块按钮（homeBtn/historyBtn，单 ImageView）：`GlassSurface.wrap()` 运行时包一层
    FrameLayout + 玻璃，再清掉按钮原背景。
  - 首页分类 chip（`TypeAdapter` + `adapter_type.xml`）：item 根改 FrameLayout，内放玻璃 +
    TextView；选中态 overlay = 主色、未选中 = selector_item 默认色；TextView 背景清掉、
    foreground 给圆角涟漪；adapter 在 onBind 里同步 overlay。
  - 首页悬浮按钮（browse/link/top 三个 FAB）：FAB 不能包孩子，改在 `VodFragment.setGlassSurfaces`
    里把 backgroundTint 改透明 + 在 CoordinatorLayout 里给每个 FAB 配一个同位玻璃圆，
    每帧 pre-draw 跟 FAB 的位置/缩放/显隐同步（CustomFabBehavior 只认 FAB 本体，不能把
    behavior 挪到 wrapper 上）。
  - 弹窗：独立窗口、View 捕获拿不到窗后内容，改静态快照——打开时把宿主 activity decor view
    画成 0.5x 位图喂给面板，弹窗打开期间背后不动所以静态图够用；再按 window dimAmount 补一层
    遮罩。挂接点：mobile `BaseActivity` 的 FragmentLifecycleCallbacks（DialogFragment
    started 时 attach，73 个对话框类都走这条路）；LightDialog/WebHtvAlertDialogBuilder 的
    纯 AlertDialog 不走 fragment，接不上，保持窗口模糊 + 半透明兜底，汇报里点名。
- 不做的面（汇报里点名）：播放器控制条（背后是视频，View 捕获画不出 SurfaceView 内容，
  保留现有窗口模糊）；Switch 开关本体（设置页用“开/关”文字行、没有 Switch 控件；
  真 SwitchMaterial/MaterialSwitch 只在弹窗/骰子/插件页里，其所在容器面已做玻璃，
  开关本体保持 Material 渲染）；B5 组件浏览页 chips（adapter_widget_chip 根是单 TextView，
  与首页 chip 同款改法，时间够就一起做，不够就留到下一版——先看 TypeAdapter 那路的构建结果）。
- TV：不动。开关切换走既有 `RefreshEvent.theme()` 全屏重建，不动。

## 实施记录

- 2026-12-08 19:15 guard start，基线 881a67543，工作树干净。
- 2026-12-08 晚 实现完成并自查通过：新增 glass/ 三文件；改动 BaseActivity、
  BaseFragment、SettingFragment、VodFragment、TypeAdapter、WidgetBrowseActivity、
  adapter_type.xml、adapter_widget_chip.xml；任务文档同步更新。待提交 + 构建。
- 2026-12-08 19:35 提交 c6e5fc74f（tag recovery/glass-full-surfaces/20261208193523-c6e5fc74f1a6）
  推 main，run 48051251838 失败：6 处 Kotlin 编译错（setTag/getTag 的 key 只能是 Int；
  ComposeView 是 final 类不可继承；setSelected 与 View.setSelected 冲突）。
  修法见提交 cd42c128f（tag recovery/glass-full-surfaces-fix/20261208195019-cd42c128fdcb）：
  tag key 改 View.generateViewId()；GlassSurfaceView 改继承 FrameLayout、内嵌 plain
  ComposeView（与 GlassNavBar 用法一致）；setSelected 改 override + super。
- 2026-12-08 20:00 run 48053644006 全绿（headSha cd42c128f），release
  v5.6.0-beta-202612081950（第 119 版），22 资产；手机 arm64 APK 已下载核对，
  classes.dex 含 GlassSurfaceView/GlassSurfaceCapture/GlassBinder/isVideoBackdrop，
  确认是新编的。待用户真机验证玻璃效果。

- 2026-12-08 21:30 用户在 v119 上报启动闪退（Realme RMX3800、Android 16）：
  HomeActivity → VideoFragment.setGlassSurfaces → GlassSurface.markGlass →
  View.setTag 抛 IllegalArgumentException: The key must be an application-specific
  resource id。根因：GlassSurface.kt 的 TAG_KEY 用 View.generateViewId() 当
  setTag key——编译能过，但 generateViewId() 返回小整数、不是 0x7f 开头的应用资源 id，
  运行时必抛；cd42c128f 当时只修了“key 只能是 Int”的编译错，没修运行时。
  同一毛病还有 GlassDialogs.kt 的 RETRY_KEY，弹窗一开同样闪退。修法：新建
  mobile res/values/ids.xml 定义 glass_surface_tag、glass_dialog_retry_tag 两个
  真资源 id，两处 key 改成 R.id.xxx；全仓库扫过，其他 generateViewId() 都是 setId()
  的合法用法，没有第三处 setTag key 问题。

- 2026-12-08 22:38 用户发录屏：v120 设置页快速滑动卡顿、行重影（1 秒和 4 秒处行叠影）。
  根因：每帧 pre-draw 里每个可见玻璃面都把整个 content root 重画进自己的位图再走
  Kyant shader，设置页玻璃行多，滑动时每帧开销大、掉帧。修法（task
  glass-scroll-pause）：滚动时暂停捕获、停下再刷新——GlassSurface 增加全局滚动
  暂停协调（noteScroll/isScrollPaused + liveCaptures 弱引用注册表 + generation
  计数 + 主线程 Handler 120ms 空闲检测），GlassSurfaceCapture.capture() 开头见
  paused 直接返回、start/stop 注册/注销、新增 refresh()；GlassBinder 给每个
  RecyclerView 加 addOnScrollListener（onScrolled → noteScroll）；
  GlassSurface.ensureScrollWatcher 给每个 content root 加一份
  ViewTreeObserver.OnScrollChangedListener（覆盖 NestedScrollView/ScrollView，
  设置页走的正是 NestedScrollView；只加监听、不替换应用自己的
  OnScrollChangeListener，TmdbDetailActivity 与 VodFragment 各有自己的）。
  空闲时 refreshAllCaptures() 给全部 live 面各重捕一次，停下那一下背景是最新的。
  没碰：弹窗静态快照、FAB 玻璃圆跟随（syncFabGlass 独立于捕获照常跑）、底栏自有
  捕获、liquid_glass 开关行为、TV。备选比较：不改（卡顿留着）、节流（降频捕获，
  慢拖时仍每帧重画）、滚动暂停（选定：滑动时零捕获成本、停下立即刷新，改动最小且
  覆盖所有滚动容器）。

- 2026-12-09 用户发两张截图对比：玻璃版设置页站点三行（点播/直播/壁纸）名字+地址全看不见、两个小按钮合成一个宽空框（只有一个房子图标），通用行副标题淡到几乎看不见；要改成第 3 张图的样子（名字+地址可见、两个小按钮分开、副标题清晰可读）。
  根因两处（已按代码核实）：(1) GlassSurface.wrap() 把被包 view 的 params 改成 MATCH_PARENT，包它的 WRAP_CONTENT FrameLayout 在横向 LinearLayout 里被 MATCH_PARENT 孩子撑满整行宽，weight=1 的文字区被挤到 0 宽（标题/地址消失），第二个按钮没空间（只剩一个居中的房子图标）。(2) 副标题/地址行用 #96969C，在半透明玻璃卡片（壁纸透出来）上对比度不够；同一张坏图里 #55555A 的“跟随系统”仍清晰可读。
  修法（task setting-glass-text）：wrap() 保留被包 view 原宽高模式（WRAP_CONTENT 仍是 WRAP_CONTENT，居中），玻璃先 0x0、wrapper 布局完后按实测尺寸重设（OnLayoutChangeListener + 尺寸 guard 防循环）；SettingFragment 玻璃开时把副标题/value 文字色改成 setting_card_value（#55555A），玻璃关时保持原色。玻璃效果、行行为、TV 不动；wrap() 唯一调用点就是这两个小按钮。

- 2026-12-09 用户报玻璃底栏滑动也卡（v121 只修了 View 玻璃面，底栏自有捕获没动）。
  根因：GlassBackdropCapture（GlassNavBar.kt）在 home root 上挂 OnPreDrawListener，每帧把整条底部带（全宽 × 栏高+160px，home root 全部可见孩子）重画进位图再发 state.stripImage，滑动时每帧一次全量软件重绘 + Compose 重画；v121 的暂停/空闲刷新只接了 View 侧 GlassSurfaceCapture，底栏捕获既不查 isScrollPaused() 也不在 liveCaptures 里。修法（task glass-navbar-scroll-pause）：套用 v121 同款——capture() 开头见 paused 直接返回；GlassSurface 增加 liveNavCaptures 弱引用注册表 + registerNavCapture/unregisterNavCapture/refreshAllNavCaptures，空闲检测里 refreshAllCaptures() 之后立即刷底栏一次；start() 里注册并 ensureScrollWatcher(source)（每 root 幂等，首页没 View 捕获时信号也在）。滚动信号沿用同一套：首页列表是 RecyclerView，GlassBinder 的 OnScrollListener → noteScroll()。没碰：底栏折射外观、liquid_glass 开关、TV、设置页文字、短剧。备选比较：节流/降频（慢拖仍每帧重画）不如滚动暂停（滑动零捕获成本、停下立即刷新）。
