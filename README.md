# 文档扫描修复（docscanfix）

LSPosed 模块，作用于 ColorOS 文档扫描组件 `com.coloros.ocrscanner`（实测 17.4.4 / vc170404）。

只做两件事，不碰业务、不联网、不改 APK：

1. **保住高分辨率**：解除 App 内部的 4096 长边解码上限，600dpi 扫描件不再被压成 300dpi；
2. **保住整页**：边缘检测把页面裁成一小块时，回退为整图，不再「好端端的文档只剩一张图」。

瑕疵去除（DocumentFilter / 去污）保持原样——它本来就工作正常，色彩偏移是它拉参数的代价，不去动。

## 一、逆向结论（为什么糊、为什么被裁）

### 1. 分辨率：4096 长边硬上限

导入图片统一走 `com.oplus.docscanner.common.utils.c`：

| 方法 | 行为 |
|---|---|
| `c.a(BitmapFactory$Options,int,int)` | 计算 `inSampleSize`：长边 < `max*1.5` → 1；< `max*3` → 2；< `max*6` → 4；否则 8 |
| `c.g(Context,Uri)` | 相册导入，调 `c.a(options, 0x1000, 0x1000)`，即 **max = 4096** |
| `c.c(File,int,int)` | 文件导入，同样 `c.a`，上限由调用方给 |
| `c.i(String,int)` | 本地文件兜底，`maxPixels = 0x1000000`（16,777,216 ≈ 4096×4096） |
| `c.b(File)` | 优先 Glide，`.s(4096,4096).W(4096,4096)`，同样是 **4096** |

A4 600dpi ≈ 4960×7016，长边 7016 > 4096×1.5 = 6144，于是 `inSampleSize = 2`，
解码结果约 2480×3508，正好掉到 300dpi。再经过 JPEG 中间文件（quality **95**，
见 `DocumentEditActivity.j3`），最终看起来就是「糊」。

### 2. 裁剪：`findBestQuad` 只返回一个四边形

边缘检测在 `libDocRectification.so`（`DocRectification_aiboost` 1.7.5.3）：
`CodeEdgeDetect_0324_BCHW.tflite` 出边缘概率图 → OpenCV Hough/聚类 →
`findBestQuad` / `findBestQuadV9` 选**单个**四边形 → `shrinkQuad` **向内收缩** →
`filteringOutBlankImage` 筛空白区域。

对扫描仪输入（整页、无透视、大片白边），模型很容易把「有内容的块」当成文档边界，
于是 quad 面积远小于整页，warp 后只剩中间一小块。这不是参数没调好，是策略如此。

### 3. 瑕疵去除

编辑页 `DocumentEditAlgorithmManager` 挂 `documentFilterClient`
（`com.oplus.aiunit.vision.client.DocumentFilterClient.processStage(Bitmap,int)`），
本地推理，效果正常。色彩偏移是算法为了压污渍拉对比度/白平衡的结果，属于预期。

## 二、模块做了什么

| Hook 点 | 时机 | 动作 |
|---|---|---|
| `c.a(Options,int,int)` | before | 把 `maxWidth/maxHeight` 抬到 `MAX_DIM`（默认 8192） |
| `c.i(String,int)` | before | 把 `maxPixels` 抬到 `MAX_DIM²` |
| `c.c(File,int,int)` | before | 同上，抬两个尺寸参数 |
| `DocRectifier.docDetectPoint(Bitmap,int)` | after | 四边形面积占整图 < `MIN_AREA_RATIO` 时返回整图四点 |
| `DocRectifier.docDetectAndRectify(Bitmap,int)` | after | 同上，返回 `QuadBox(整图四点, 原图)` |
| `DocRectifier.docDetectAndSmartRectify(Bitmap,int[],int)` | after | 同上 |

面积判定是纯整数/浮点运算，不做像素遍历，单次开销可忽略。

### 参数（`Config.java`）

| 常量 | 默认 | 说明 |
|---|---|---|
| `MAX_DIM` | `8192` | 解码长边上限。A4 600dpi 的 7016 能完整保留；内存吃紧可降到 6144 |
| `MIN_AREA_RATIO` | `0.55` | 检测框面积低于整图 55% 就判定为「裁过头」，回退整图 |
| `LOG_LIMIT` | `8` | 每个 hook 点最多打几条日志，避免刷屏 |

> 性能：抬高上限后单张 7016×4960 的 ARGB_8888 约 139 MB（native heap）。
> 处理链路会同时持有原图 + 中间副本，极端情况 300–400 MB。手机 12 GB 内存没问题，
> 但如果遇到 OOM 或明显卡顿，把 `MAX_DIM` 降到 `6144`（约 520dpi）。

## 三、构建

不依赖 Gradle，手工链，**只在 GitHub Actions 里跑**（本地禁止编译）：

```
javac --release 17 → d8 --min-api 24 → aapt package
  → zip classes.dex + META-INF/xposed → zipalign → apksigner
```

`.github/workflows/build.yml`：runner `ubuntu-24.04`（x86_64），用 runner 自带 Android SDK，
`aapt`/`zipalign`/`apksigner` 走 apt，`android.jar` 取 `platform-34-ext7_r02.zip`，
d8 取 `cmdline-tools/*/lib/r8.jar`。push 出 artifact，`v*` tag 发 Release。

```bash
./build.sh          # 产出 docscanfix-<版本>-universal.apk（我本地不执行，仅 CI 调用）
./deploy.sh         # 装到手机并 force-stop 目标进程
./check.sh          # 看 DOCSCANFIX 日志
```

libxposed API **102**。

## 四、安装

1. `adb install -r docscanfix-*.apk`（或手机点开）；
2. LSPosed 里启用「文档扫描修复」；
3. 作用域勾选 `com.coloros.ocrscanner`（系统应用，需要打开 LSPosed 的「显示系统应用」）；
4. 强制停止扫描组件，再重新打开。

## 五、调试

日志 TAG：`DOCSCANFIX`

```bash
logcat -s DOCSCANFIX
# 或
grep DOCSCANFIX /data/adb/lspd/log/*.log
```

正常一次导入应该看到：

```
DOCSCANFIX: decode a: 4096x4096 -> 8192x8192
DOCSCANFIX: decode i: maxPixels 16777216 -> 67108864
DOCSCANFIX: quad shrink: 812x1043 / 4960x7016 (2.4%) -> full
DOCSCANFIX: rectify out 4960x7016 (in 4960x7016)
```

如果 `decode` 那条一直不出现，说明你走的不是 `c.*` 这条导入路径，
把日志发回来，再补 hook 点。

## 六、已知限制

- 只处理 `com.coloros.ocrscanner` 主进程；如果有 `:xxx` 子进程做图像处理，需要把进程名加进判断。
- Glide 路径（`c.b(File)`）内部写死 4096，目前只记录不改；多数相册导入走 `c.g`，不受影响。
- 摄像头实时预览走 `docDetectByteWithTrackPro`（YUV），模块不动它，避免影响取景帧率。
- 不改变导出/分享时的二次压缩（`ExportHelper` 自己还会 decode + resize）。
- 本模块由 LLM 生成，仅供学习与个人使用；不收集、不上传任何数据。

## 七、文件结构

```
AndroidManifest.xml              模块清单（label/description 供 LSPosed 显示）
res/values/strings.xml
module/META-INF/xposed/
  module.prop                    minApiVersion=102 / staticScope=true
  java_init.list                 入口类
  scope.list                     com.coloros.ocrscanner
src/io/github/sql0106/docscanfix/
  HookEntry.java                 入口（extends XposedModule）
  Config.java                    可调参数
  DecodeHooks.java               解码上限
  QuadHooks.java                 边缘检测防裁
  QuadGuard.java                 四边形面积判定
  Log.java                       日志封装
build.sh / deploy.sh / check.sh
```
