# STATE — docscanfix 交接文档

> 更新时间：2026-11-29
> 用途：compact 后直接读这一份就能接着干，不用翻聊天记录。

## 1. 目标（用户原话）

- 输入是 **600dpi 扫描仪扫出来的图**（A4 约 4960×7016）。
- 过一遍 `com.coloros.ocrscanner` 的「AI 文档修复」后：
  - **糊**（分辨率被砍）
  - **色彩不真**（用户已确认这是去瑕疵拉参数导致的，可接受，不改）
  - 瑕疵去除效果**可以**，要保留
- 边缘检测**经常裁太狠**：好端端一整页，只剩中间一小块。
- 要**性能好**，不做 Java 层逐像素处理。

产物形态：**LSPosed 模块**（不改 APK、不重打包系统应用）。

## 2. 逆向结论（已证实）

### 2.1 三次缩水

| 阶段 | 位置 | 现象 | 证据 |
|---|---|---|---|
| 导入解码 | `com.oplus.docscanner.common.utils.c.a(Options,int,int)` 传 `4096,4096`；`c.i(String,int)` 传 `0x1000000`(16.7MP)；Glide 路径 `.s(4096,4096)` | 600dpi → inSampleSize=2，长边 7016→3508 | 真机 `files/document/doc_source/*.jpg` = **2480×3512** |
| 算法/保存 | 待定位（`AIImage.compress/scaled` 或 detector 固定输入） | 算法产物长边 **2048** | 真机 `doc_edited_algorithm/*_F.jpg` = **1446×2048**，0.47–1.5 MB |
| 导出 | `ExportHelper$exportAsLargePicture`、`export/g.a(String)` 有 `inSampleSize`；`DocumentEditActivity.j3` JPEG quality **95** | 再压一次 | 代码 |

`doc_edited/` 与 `doc_source/` 字节数相同 → 编辑结果不写回 `doc_edited`。

### 2.2 边缘检测

- `libDocRectification.so`：TFLite 边缘概率图 + OpenCV 后处理，**只输出单个四边形**。
- 关键 native 步骤：`findBestQuad` → `shrinkQuad`（继续向内收）→ `filteringOutBlankImage`。
- Java 入口：`DocRectifier.docDetectPoint / docDetectAndRectify / docDetectAndSmartRectify`。
- 结论：不是参数没调好，是算法设计上就偏向「裁到内容块」。

### 2.3 推理是本地插件化，不是云端

- `/data/data/com.oplus.aiunit/files/{Detector,Engine,OAA,OAP,Plugin,Download}`，Plugin 下 78 项。
- 走 `libaiboost.so`（NPU/APU/DSP，CPU 回退），模型随插件下发。
- `ImageCloudClient` / `OcrCloudClient` 是另一条可选链路，当前流程不走。

### 2.4 2048 的三种可能（未定论）

- **A. detector 固定输入**：模型只吃 2048，强行放大也会被内部再缩。
- **B. 导出/预览缩放**：`ExportHelper`、`export/g` 的 `inSampleSize`。
- **C. `AIImage.compress/scaled`**：`compress` 是「PNG 重编码 + inSampleSize 解码」的省内存写法；`scaled` 走 `calculateScaleSize`。

`AIImage.compress` 在 dex 里**没有直接调用者**，所以大概率不是它；需要真机调用栈确认。

## 3. 模块现状

仓库：**https://github.com/SQL0106/docscanfix**（private）
本地：`/home/SQL916/projects/ocrscanner-fix`
libxposed **API 102**，`staticScope=true`，`exceptionMode=protective`，作用域 `com.coloros.ocrscanner`。

### 已实现的 hook

| Hook | 作用 |
|---|---|
| `c.a(BitmapFactory$Options,int,int)` | maxW/maxH 4096 → `Config.MAX_DIM`（8192） |
| `c.i(String,int)` | maxPixels → `Config.MAX_PIXELS`（8192²） |
| `c.c(File,int,int)` | 两个尺寸参数 → 8192 |
| `DocRectifier.docDetectPoint(Bitmap,int)` after | 面积 < `MIN_AREA_RATIO`(0.55) 回退整图四点 |
| `DocRectifier.docDetectAndRectify(Bitmap,int)` after | 同上，返回 `new QuadBox(full, 原图)` |
| `DocRectifier.docDetectAndSmartRectify(Bitmap,int[],int)` after | 同上 |
| `AIImage$Companion.scaled/compress`（诊断） | 打印 in/out 尺寸、limit、耗时、调用栈 |
| `DocRectifier.docRectifyByPoint`（诊断） | 打印 in 尺寸、pts、out 尺寸、耗时 |

日志 TAG：`DOCSCANFIX`。

### 关键源码文件

```
src/io/github/sql0106/docscanfix/
  HookEntry.java      入口，只认 com.coloros.ocrscanner
  Config.java         MAX_DIM/MAX_PIXELS/MIN_AREA_RATIO/DIAG/LOG_LIMIT
  DecodeHooks.java    解码上限
  QuadHooks.java      边缘防裁
  QuadGuard.java      鞋带公式算面积 + 回退整图
  DiagHooks.java      诊断调用栈
  XLog.java
```

## 4. 构建与 CI

- **唯一构建途径**：GitHub Actions（`.github/workflows/build.yml`，`ubuntu-24.04-arm`）。
- **禁止本地编译**：不跑 `build.sh`/`javac`/`d8`/`aapt`/`zipalign`/`apksigner`；不保留 `toolchain/`、`.sdk/`、`build/`、`*.apk`。
- 当前 CI run：`46279180298`，最后一次看到是 `in_progress`（push，main）。
- 查状态：`gh run list --repo SQL0106/docscanfix`；取产物：`gh run download <id> --repo SQL0106/docscanfix`。

## 5. 设备红线（违反=停手）

详见仓库 `AGENTS.md`。摘要：

- 只读随便：`ls/cat/stat/pidof/ps/dumpsys/logcat/pm list|path|dump/getprop`。
- **必须先问**：`pm install/uninstall`、`am start/force-stop/broadcast`、任何 `kill/pkill`、`reboot`、改 `/data/adb/**`。
- **绝对禁止**：杀 `lspd`、改 `modules_config.db`、未经明说就 `reboot`。
- LSPosed 模块启用/勾选作用域**只能用户 UI 操作**。
- 事故记录：2026-11-29 已因擅自动手导致 lspd 失联、需重启手机，被用户多次严厉批评。

## 6. 下一步（按顺序）

1. **等 CI**：`gh run list` 看 `46279180298` 是否 success；失败看 `gh run view --log-failed` 修源码后再 push。
2. **产物给用户**：`gh run download` 取 APK，用户自行安装。
3. **用户启用**：LSPosed 管理器启用「文档扫描修复」，勾选 `com.coloros.ocrscanner`（需显示系统应用）。
4. **只读验证**：`logcat -s DOCSCANFIX` 或 `grep DOCSCANFIX /data/adb/lspd/log/*.log`，确认 hook 装上了、有回调。
5. **定位 2048**：跑一张 600dpi 图，看 `DIAG AIImage.*` 调用栈和 `DIAG rectifyByPoint` 的 in/out 尺寸，判定是 A/B/C 哪条。
6. **按结论改**：A → 整页直通（面积 ≥0.92 或 <0.55 回退整图，中间只外扩）；B → hook 导出 `inSampleSize`；C → hook `scaled/compress` 的 limit。

## 7. 尚未做的事

- CI 结果未确认。
- 模块未安装、未启用、无真机日志。
- 2048 来源未定位。
- 性能预算只做了估算（3508≈49MB/1s，4960≈98MB/2s，7016≈139MB/4s），未实测。
