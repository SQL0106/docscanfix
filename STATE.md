# docscanfix 状态

## 现状（2026-11-29 23:40）

| 项 | 值 |
|---|---|
| 仓库 | https://github.com/SQL0106/docscanfix（private），`main` @ `77955b5` |
| CI | run `46279603410` success（`ubuntu-24.04`，47 s） |
| 产物 | `docscanfix-1.0.0-universal.apk`，17,008 B，sha256 `82809f853043a8cadddfdc50272c4d43a6da32e5cdf1900df76a3b3ad8b9bf1c` |
| 手机 | 已 `pm install -r` 成功；**LSPosed 里还没启用、没勾作用域** |
| lspd | 正常运行（用户软重启后恢复） |

模块装了但没启用 = 现在没有任何 hook 生效，也没有日志。

## 目标

600dpi 扫描件（A4 ≈ 4960×7016）经 `com.coloros.ocrscanner`「AI 文档修复」后：

- 输出不糊（现在是 1446×2048）
- 整页保留，不被裁成中间一小块
- 瑕疵去除保持原样（色彩偏移是它的代价，用户已接受，不动）

形态：LSPosed 模块，不改 APK。

## 已证实的缩水链

| 阶段 | 位置 | 现象 | 证据 |
|---|---|---|---|
| 1 导入解码 | `com.oplus.docscanner.common.utils.c.a(Options, 4096, 4096)`；`c.i(String, 0x1000000)`；Glide 路径 `.s(4096,4096)` | `inSampleSize=2`，长边 7016→3508 | 真机 `files/document/doc_source/*.jpg` = **2480×3512** |
| 2 算法/保存 | 未定位 | 长边压到 2048 | `doc_edited_algorithm/*_F.jpg` = **1446×2048**，0.47–1.5 MB |
| 3 落盘 | `DocumentEditActivity.j3` JPEG quality 95 | 有损 | 代码 |

边缘检测：`libDocRectification.so` 出单四边形，`findBestQuad` → `shrinkQuad`（继续向内收）→ `filteringOutBlankImage`。算法本身偏向“裁到内容块”，不是参数问题。
推理本地跑（`/data/data/com.oplus.aiunit/files/`，`libaiboost.so`），不走云。

## 2048 的三种可能（等日志定论）

- **A** detector 固定输入 2048 → 改 Java 侧 limit 无效，只能整页直通（跳检测，`docRectifyByPoint` 在原图上 warp）
- **B** 导出/预览缩放：`ExportHelper$exportAsLargePicture`、`export/g.a(String)` 的 `inSampleSize`
- **C** `AIImage$Companion.scaled/compress` 的 limit

## 模块已实现的 hook

| Hook | 作用 |
|---|---|
| `c.a(BitmapFactory$Options,int,int)` | 4096 → `Config.MAX_DIM`（8192） |
| `c.i(String,int)` | maxPixels → `Config.MAX_PIXELS`（8192²） |
| `c.c(File,int,int)` | 两尺寸 → 8192 |
| `DocRectifier.docDetectPoint(Bitmap,int)` after | 面积 < `MIN_AREA_RATIO`(0.55) 回退整图四点 |
| `DocRectifier.docDetectAndRectify(Bitmap,int)` after | 同上，返回 `new QuadBox(full, 原图)` |
| `DocRectifier.docDetectAndSmartRectify(Bitmap,int[],int)` after | 同上 |
| `AIImage$Companion.scaled/compress` | 仅诊断：in/out 尺寸、limit、耗时、栈 |
| `DocRectifier.docRectifyByPoint` | 仅诊断：in 尺寸、pts、out 尺寸、耗时 |

`Config.DIAG=true`，日志 TAG `DOCSCANFIX`。源码在 `src/io/github/sql0106/docscanfix/`。

## 下一步

1. **用户做**：LSPosed 管理器启用「文档扫描修复」，作用域勾 `com.coloros.ocrscanner`（需开“显示系统应用”）。
2. **我抓日志**（只读）：
   ```bash
   ssh host-android 'grep -h DOCSCANFIX /data/adb/lspd/log/*.log | tail -80'
   ```
3. 导入一张 600dpi 图走一次修复，看 `DIAG AIImage.*` 的栈和 `DIAG rectifyByPoint` 的 in/out 尺寸。
4. 按 A/B/C 改 hook：
   - A → 面积 ≥0.92 或 <0.55 都回退整图，整页直通
   - B → hook 导出 `inSampleSize`
   - C → hook `scaled/compress` 的 limit
5. 验收：`doc_source` 长边 ≥4900、`_F.jpg` ≥4000 且 ≥2 MB、单张 <3 s、连跑 5 张不 OOM。

## 构建

只有一条路：GitHub Actions（`.github/workflows/build.yml`）。

- runner `ubuntu-24.04`（x86_64），用 runner 自带 Android SDK；
- `aapt`/`zipalign`/`apksigner` 走 apt，`android.jar` 用 `platform-34-ext7_r02.zip`，d8 用 `cmdline-tools/*/lib/r8.jar`；
- 上传 artifact 时**不要**加 `archive: false`，否则下载下来是解开的目录而不是 `.apk`（coolapk-xposed 老 workflow 就有这个坑）。

**本地禁止编译**：不跑 `build.sh`/`javac`/`d8`/`aapt`/`zipalign`/`apksigner`，不保留 `toolchain/`、`.sdk/`、`build/`、`*.apk`。`build.sh` 保留在仓库，只是我不执行。

取包：`gh run download <id> --repo SQL0106/docscanfix`。

## 设备红线

- 只读随便：`ls/cat/stat/pidof/ps/dumpsys/logcat/pm list|path|dump/getprop`。
- 先问再做：`am start/force-stop/broadcast`、`kill/pkill`、`reboot`、改 `/data/adb/**`。
- 绝对禁止：杀 `lspd`（不会自动重启，管理器会失联）、改 `modules_config.db`、未经明说就 reboot。
- LSPosed 启用/勾作用域只能用户在 UI 做。
- 装 APK 可以自己做，但不要影响前台正在用的 App（别 force-stop 别人的应用）。

## 证据路径

- `/data/data/com.coloros.ocrscanner/files/document/doc_source/`（原图）
- `/data/data/com.coloros.ocrscanner/files/document/doc_edited_algorithm/`（`*_F.jpg`）
- `/data/adb/lspd/log/`（LSPosed 日志，不在 logcat 里）
- 逆向样本：`/home/SQL916/projects/ocrscanner/com.coloros.ocrscanner_170404.apk`
