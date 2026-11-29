# STATE

更新时间：2026-11-29

## 目标

`com.coloros.ocrscanner` 导入 600dpi 扫描件时不再被压成 300dpi。
只做分辨率，不做裁剪/算法/色彩。

## 结论

- 导入走 `com.oplus.docscanner.common.utils.c`，`c.a(Options,4096,4096)`、`c.i(String,0x1000000)`、`c.b` Glide 4096。
- 模块把上限抬到 8192（`Config.MAX_DIM`）。
- 真机实测：`doc_source/*.jpg` 由 **2480×3512 → 4960×7024**，体积 6.9 MB。
- 仍存在长边 **2048** 的中间产物：`files/document/doc_pre_process/*_F.jpg`（1446×2048）、
  `doc_edited_algorithm/*_F.jpg`（长边恒 2048）、`doc_algo_share/*.jpg`（长边 2000）。
  这些不在 ocrscanner 的 Java 层（`AIImage` / `DocRectifier` 的 hook 运行期从未被调用），
  疑在 `com.oplus.aiunit` 进程内的插件里，暂未处理。

## 模块

- 包名 `io.github.sql0106.docscanfix`，libxposed API 102，`staticScope=true`，作用域 `com.coloros.ocrscanner`。
- 源码：`HookEntry` / `Config` / `DecodeHooks` / `XLog`。
- 构建：只走 GitHub Actions（`.github/workflows/build.yml`），本地禁止 javac/d8/aapt/zipalign/apksigner。

## 设备红线

见 `AGENTS.md`。摘要：只读随意；`pm install`、`am start`、`kill`、`reboot`、改 `/data/adb/**` 必须先问；
LSPosed 模块启用/勾选作用域只能用户自己操作；禁止 `kill lspd`、禁止改 `modules_config.db`。
