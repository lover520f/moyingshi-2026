# sync cfec59d9：服务端 /file 读取限制在共享根内

## 目标

把上游 cfec59d9 `fix(server): confine remote /file reads to shared storage`
（2026-11-28）挑到 yingshi main 上。修之前局域网远程设备能读到共享根之外的文件；
修之后只有本机 loopback 能读共享根之外，远程一律限制在共享根内，符号链接逃逸先解析再比较。

## 为什么现在才挑

这次同步故意先放着的：它依赖 sync-29 里才有的 `contained()`。两个同步分支已合进
main（PR #3、PR #4，新 main HEAD ec8404c6），现在直接挑应干净落下。
直接往旧 main 上挑会冲突——不要那样做。

## 排练结论（parent 2026-11-30 15:25，临时 worktree，已删）

- sync-20261130 合进 sync-nonrename-29 头干净；cfec59d9 再 cherry-pick --no-commit
  干净落下，3 个文件 +211/−19，diff 里 0 次新包名。
- 注意：上游文件路径在新包名下，yingshi 树里是 `com/github/moyingshi/...`；
  cherry-pick 靠改名检测落到 moyingshi 路径上。

## 文件

- app/src/main/java/com/github/moyingshi/osc/tv/server/process/Local.java
- app/src/testLeanback/java/com/github/moyingshi/osc/tv/server/process/LocalFileEndpointStatusTest.java
- docs/C-TV-FILE-SAFETY-local-endpoint-paths.md（新增）

## 验收

- cherry-pick 干净（有冲突就停下报 parent，不要猜着合）。
- `git diff --check` 通过；整条分支 diff 里新包名出现次数为 0。
- 每个被改文件的最终内容与上游该提交后的版本仅差包名改写，别无二致
  （包名改写后逐文件 byte-identical 核对）。
- 本地提交 + recovery tag；不 push（构建由 parent 触发，验收通过后 PR 合 main）。

## 实现记录

- 2026-11-30 20:0x：worktree `~/workspace/yingshi-wt-cfec59d9`，分支 `test/sync-cfec59d9`，
  基 main ec8404c6（PR #3 + PR #4 已合）。task_guard 会话 sync-cfec59d9（standard）。
- cherry-pick cfec59d9 一次干净落下，零冲突；提交 cbd7bc41
  `sync: fix(server): confine remote /file reads to shared storage`
  （原 cherry-pick 提交 a4ce454b 仅改了信息为 sync: 形式；作者保留上游 Team Lead，
  committer 为 Muse Sync）。
- 核实：3 个文件 +211/−19；`git diff --check` 通过；分支 diff 里新包名出现 0 次；
  三个文件逐个与上游提交后版本比对（包名改写新包名→moyingshi 后）全部 byte-identical。
- 新逻辑在位：`resolveReadable` + `contained()`（Local.java:66/80/158），远程越界读
  返回 FORBIDDEN（Local.java:56）。`contained()` 本身由 sync-29 带入的 Local.java 提供。
- 本地提交完成，未 push。下一步：parent 触发 Android Release 构建（beta + prerelease），
  验收通过后 PR 合进 main。
