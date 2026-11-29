# 文档扫描修复（docscanfix）

LSPosed 模块，作用于 ColorOS 文档扫描组件 `com.coloros.ocrscanner`（实测 17.4.4 / vc170404）。

**只做一件事：解除 App 内部 4096 的解码上限，让 600dpi 扫描件按原分辨率进入处理链。**
不碰裁剪、不碰算法、不改色彩、不联网、不重打包系统应用。

## 为什么需要它

导入图片统一走 `com.oplus.docscanner.common.utils.c`：

| 方法 | 默认行为 |
|---|---|
| `c.a(BitmapFactory$Options,int,int)` | 长边 < `max*1.5` → `inSampleSize=1`；< `max*3` → 2；< `max*6` → 4；否则 8 |
| `c.g(Context,Uri)` | 相册导入，固定传 `0x1000,0x1000`（**4096**） |
| `c.c(File,int,int)` | 文件导入，上限由调用方给，多数也是 4096 |
| `c.i(String,int)` | 本地文件兜底，`maxPixels = 0x1000000`（4096×4096） |
| `c.b(File)` | Glide 路径，`.override(4096,4096)` |

A4 600dpi 约 4960×7016，长边 7016 > 4096×1.5 = 6144，于是 `inSampleSize = 2`，
解码结果约 2480×3508 —— 直接掉到 300dpi，再被 JPEG 中间文件（quality 95）转一手，看起来就是「糊」。

模块把这三个入口的上限抬到 8192（`Config.MAX_DIM`），600dpi 原图完整进入后续流程。

## 实测效果

真机（realme RMX5062，ColorOS）导入 A4 600dpi 扫描件：

| 位置 | 开启前 | 开启后 |
|---|---|---|
| `files/document/doc_source/*.jpg` | 2480×3512 | **4960×7024** |
| 文件体积 | 2–2.5 MB | 6.9 MB |

日志（`DOCSCANFIX`）：

```
decode i: maxPixels 16777216 -> 67108864
decode a: 569x806 -> 8192x8192
```

## 已知限制

算法阶段仍会产出长边 2048 的中间文件（`doc_pre_process/*_F.jpg`、`doc_edited_algorithm/*_F.jpg`）。
这一刀不在 `com.coloros.ocrscanner` 的 Java 层，暂时没有在本模块里处理；
本模块保证的是「进算法之前不丢分辨率」。

## 安装

1. 从 [Releases](../../releases) 下载 `docscanfix-*-universal.apk` 安装；
2. LSPosed 管理器里启用「文档扫描修复」；
3. 作用域勾选 `com.coloros.ocrscanner`（系统应用，需先打开 LSPosed 的「显示系统应用」）；
4. 强制停止扫描组件，再重新打开。

日志：`grep DOCSCANFIX /data/adb/lspd/log/*.log`。

## 参数

`src/io/github/sql0106/docscanfix/Config.java`：

```java
MAX_DIM    = 8192;                       // 解码长边上限
MAX_PIXELS = (long) MAX_DIM * MAX_DIM;   // 解码总像素上限
LOG_LIMIT  = 8;                          // 每类日志最多打印条数
```

8192 覆盖 A4 600dpi（长边 7016）并留余量；若遇到 OOM 或明显卡顿，降到 6144（约 520dpi，肉眼几乎无差）。

## 构建

**只走 GitHub Actions，不在本地编译**（见 `AGENTS.md`）。

`.github/workflows/build.yml` 跑在 `ubuntu-24.04`：runner 自带 Android SDK（`platform-34`），
apt 装原生 `aapt` / `zipalign` / `apksigner`，`d8` 用 SDK 里的 `r8.jar`，JDK 17。

- push / PR → artifact `docscanfix-<版本>-universal.apk`
- push `v*` tag → 自动发 Release

`build.sh` 是同一套流程的脚本版，留作参考，CI 不使用。

## 源码结构

```
src/io/github/sql0106/docscanfix/
  HookEntry.java       入口（extends XposedModule，libxposed API 102）
  Config.java          可调参数
  DecodeHooks.java     解码上限（c.a / c.i / c.c）
  XLog.java            日志封装
module/META-INF/xposed/
  module.prop          模块元信息（staticScope=true）
  scope.list           com.coloros.ocrscanner
  java_init.list       io.github.sql0106.docscanfix.HookEntry
```

## 兼容性

- 目标：`com.coloros.ocrscanner` 17.4.4（vc170404），ColorOS / realme UI 自带「文档扫描」。
- 其它版本未验证；方法签名不变即可用，缺失时 hook 静默跳过，不会让 App 崩溃。
- 需要 LSPosed（libxposed API 102）或兼容实现。
