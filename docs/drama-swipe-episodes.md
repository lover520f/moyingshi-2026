# 短剧两级上下滑：默认换片，点一下后换集

## Recovery anchor

- 目标：短剧 FEED 页支持两级上下滑——默认上下滑换片（换一部剧）；在视频区点一下进入换集模式，该模式下上下滑换当前剧的集；再点一下回到换片模式；切到另一部剧自动回到换片模式；到第一集/最后一集时滑动被挡住（阻尼，不滑到下一部剧）；换集模式有可见提示。
- 验收：默认滑换片；点一下后滑换集；再点一下回换片；切剧复位；到头尾滑不动；提示可见；选集弹窗与自动下一集正常。
- 当前文件：`app/src/mobile/java/com/github/moyingshi/osc/tv/ui/activity/ShortDramaActivity.java`（FEED 页是垂直 ViewPager2，每页一个 PageHolder；换集走现有 `playEpisode(position, episodeIndex)`；播完自动下一集在 `onVideoEnded()`）。
- 当前状态：任务文档已建；代码未改。
- 回滚：`git revert <本次提交>`（单提交，只碰短剧相关文件）。

## 用户原话（2026-12-08 22:41）

> 进去短剧模式或者点推荐后，直接上下滑动换片，点击一下后换集
> 点一下后，上下滑动换集

理解成的交互模型（用户如有异议会再纠正）：默认滑换片（现有推荐 FEED 页行为，不动）；视频区点一下切到换集模式，上下滑换当前剧的集；再点一下回换片模式；切剧自动复位。

## 现状核实（2026-12-08，代码实测为准）

- 短剧页 `ShortDramaActivity.java`：模式 FEED（推荐）/ THEATER（剧场）/ HISTORY（历史），底部 tab 切模式，中间橙色按钮是换源。
- FEED 页是垂直 `ViewPager2`（`mBinding.pager`），`setCurrentItem` 切剧；`onPageChosen()` 切剧时把 `playingEpisodeIndex` 置 0 并重新 resolve（第 1 集）。
- 每页一个 `PageHolder`：右侧 `railKeep` 收藏、`railDetail` 展开简介、`railEpisodes` 选集；`content` 点一下展开简介、`name` 点进详情。
- 视频区是 `PlayerView`（`app:use_controller="false"`，`surface_type="texture_view"`），上面盖着 `poster`（播出后 GONE）。播放器 surface 现在没有任何点按行为（不暂停、不显隐控制条），所以“点一下切模式”没有冲突。
- 手势落点已核实：`VideoActivity` 里 `mBinding.video` 是包着 PlayerView 的 FrameLayout（`clickable=true`），switcher 挂在它上面能收到触摸——说明 PlayerView 内部不会先吞掉 DOWN 事件；本方案把同一个 `OnTouchListener` 挂在每页的 `player` 和 `poster` 上同样能收到（poster 加载时盖住 player，播出后 GONE，两者不会同时接到同一手势）。本地没有 media3 源码可查，结论依据的是 VideoActivity 这一已上线的现成模式。
- 换集走现有 `playEpisode(position, episodeIndex)`；播完自动下一集在 `onVideoEnded()`（同剧有下一集就流内换集，否则滑到下一部剧）；选集弹窗是 `EpisodeGridDialog`，都不动。
- `VerticalPageSwitcher`（`ui/custom/VerticalPageSwitcher.java`，全页跟手滑动切集、带对端页滑入与阻尼）目前只在 `VideoActivity` 里用，是常规播放器的切集手势；短剧 FEED 页没用它。

## 设计选择

### 为什么不直接复用 VerticalPageSwitcher

它需要一个对端页 view（`peer`）从反向边缘滑入；短剧换集是同一页内换播放地址（`playEpisode` 原地重载），没有第二页可滑入。直接复用会为了动画多养一个播放器，得不偿失。

### 采用的方案：页内轻量手势拦截

- 在 `PageAdapter.onCreateViewHolder` 里给每页的 `binding.player` 和 `binding.poster` 挂同一个 `OnTouchListener`（参考 `VideoActivity` 把 switcher 挂在 `mBinding.video` 上的现成模式；poster 在加载时盖住 player，播出后 GONE，两者不会同时接到同一手势）。
- 手势判定复用 `VerticalPageSwitchGestures.startsDrag()` / `commits()`（与 `VideoActivity` 同一套阈值：位移取页面高度 18% 与 80dp 的较小者，或速度 > 350px/s 即切集），边界阻尼复用 `VerticalPageSwitcher` 的 `BLOCKED_DAMPING = 0.35f` 思路（拖不动时页面仍跟手但明显吃力，松手弹回）。
- 方向：上滑（dy < 0）下一集，下滑（dy > 0）上一集，与 `VerticalPageSwitcher` 的 offset 语义一致（offset +1 = 下一集）。
- 模式状态只用一个 boolean `episodeSwipeMode`，存在 activity 里；切剧（`onPageChosen`）、离开 FEED 模式（`setMode` 非 FEED）时复位为 false。
- 集数边界来自 `bindDetail` 里缓存的当前剧集数列表 `currentEpisodes`（`onPageChosen` 时清空，详情未加载完时未知——未知时当作不可切，只做阻尼，不调 `playEpisode`，避免越界触发“加载失败”提示）。
- 只有一集的剧：点一下进不了换集模式，提示“只有一集”。

### 提示（两种都做，都是现成机制）

- 进入换集模式时 `Notify.show(R.string.drama_episode_mode)`（“已切换到选集模式，上下滑动换集”；`Notify.show(int)` 是 `VideoActivity.showNightModeToast()` 同款用法）。
- 换集模式下 `meta`（“第X集 | 共N集”那行）文字色改成强调橙 `COLOR_ACCENT`；退出时恢复原色 `#E6FFFFFF`；`bindDetail` / `onBindViewHolder` 里按当前模式重设颜色，避免复用后颜色串位。
- 新增 2 条 string，三个 locale 都加（`values` / `values-zh-rCN` / `values-zh-rTW`，`drama_episode_meta` 旁边就是现成位置）：
  - `drama_episode_mode`：已切换到选集模式，上下滑动换集 / 已切換到選集模式，上下滑動換集 / Episode mode: swipe up or down to switch episodes
  - `drama_episode_mode_single`：只有一集 / 只有一集 / Only one episode

### 点按与滑动不打架

- 触摸分流：`OnTouchListener` 在 ACTION_DOWN 时总是返回 true 拿住事件流；换集模式下同时 `requestDisallowInterceptTouchEvent(true)`，让 ViewPager2 抢不走；换片模式下不禁拦截，ViewPager2 照常接管滑动切剧。
- 点按判定在 ACTION_UP：位移小于 slop 且时间短 → 点按（切模式）；位移/速度达标 → 换集；否则弹回。
- 可点击子 view（右侧三个 rail、`content`、`name`、`pageHint`）自己消费触摸，根手势碰不到它们，所以收藏/简介/选集/进详情都不受影响。

## 验收标准

1. 默认上下滑换片（与改前一致）。
2. 视频区点一下 → Toast“已切换到选集模式，上下滑动换集”，“第X集 | 共N集”变橙色；此时上下滑换当前剧的集。
3. 再点一下 → 回到换片模式，meta 颜色恢复；上下滑重新换片。
4. 换集模式下切到另一部剧（滑走或从剧场/历史回来）→ 自动回到换片模式。
5. 到第一集再下滑 / 最后一集再上滑 → 页面只轻微跟手（阻尼），松手弹回，不换集、不滑到下一部剧、模式不乱。
6. 选集弹窗（点“选集”）与播完自动下一集行为不变。
7. 构建全绿；只碰短剧相关文件。

## 变更记录

- 2026-12-08：新建本文档；实现两级滑动（`ShortDramaActivity` + 2 条新 string × 3 个 locale）：player/poster 挂 `OnTouchListener`，点按切模式，换集模式下拦截竖滑走 `playEpisode`，边界用 0.35 阻尼；判定复用 `VerticalPageSwitchGestures`；提示用 `Notify.show` + meta 变橙。回滚：`git revert <本次提交>`。
