# hk-44-probe-dialog（#44 播放探测改弹窗，诊断版）

## 背景

- #43（toast 探测）已装机复测：主人 18:31 重装后重测，点 01 仍是 9 KB/s 转圈 → 「网络读取失败」，且「播放探测」toast 三次尝试均未出现。
- 18:31 第二张截图同时出现「图1：空」toast：提示本身能弹，问题出在探测结果的呈现方式：
  1. 探测是 3 次顺序 GET，每次 connect 4s + read 4s，最慢约 24 秒才出结果——主人截报错屏时它还没出来；
  2. Notify.makeText 会取消上一条 toast，「图1」类提示随后弹出会把探测结果顶掉。
- 另查：樱笋当前线是暴风（`v.fengbao14.com/video/yingsun/fd9713e357c4/index.m3u8`，即播单页 line 2），不是之前手机浏览器验过的 ffzy 线（line 1）。本机 curl：fengbao 404（有/无 Referer 均 404），ffzy 403（地域封）；本机结果不能代表主人手机，只作参考。探测弹窗须写明被测 host，避免再把两条线混在一起。

## 做法（诊断版，修好后删除）

- `SiteApi.probeGet` 超时改为 connect 2s / read 2s（最慢约 12 秒，通常 2–3 秒出结果）。
- 探测结果除保留 toast 外，再弹一个常驻弹窗：`App.activity()` 取当前 Activity（空/正在结束/已销毁则只发 toast），`WebHtvAlertDialogBuilder`，标题「播放探测」，内容为三组读数 + 被测 host，确定按钮关闭；弹窗 try/catch 包住，任何异常不影响播放。
- 每次点播 m3u8 都探测一次（可重复触发），只改 `SiteApi.java` 一个文件。

## 读数 → 下一步（与 #43 相同）

- A=403、B=200 → Referer 是毒：下一版 `HkDetailBridge.resolveEpisode` 不再附 `;{Referer@…}`。
- A=403、B=403、C=200 → OkHttp UA 是毒：下一版播放请求改发浏览器 UA。
- 三组都 200/清单 → 请求本身没问题，断点在 Exo 内（先看 adblock 清单改写）或分片级（清单里分片另站）。
- 三组都 403/超时/404 → 应用出口被拦或链接本身在手机上也死，再议（注意区分 fengbao 与 ffzy 两条线）。

## 不碰

- 播放本身一行不改；不改线路选择逻辑（暴风/非凡哪条是「默认」另案，不在本次盲猜）。
