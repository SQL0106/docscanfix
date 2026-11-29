# 高分辨率方案（PLAN）

> 目标：600dpi 扫描件经 `com.coloros.ocrscanner` 处理后，输出仍是 600dpi 级别的清晰度；
> 同时保住整页、不裁成小块；瑕疵去除保持原样；性能可接受。
>
> 本文只写“怎么做”和“怎么验证”，不代替代码。

## 一、问题拆成三段

一张 600dpi A4（4960×7016）目前要过三道缩水：

| 阶段 | 位置 | 现状 | 结果 |
|---|---|---|---|
| 1. 导入解码 | `c.a(Options,4096,4096)` / `c.i(path,16777216)` | `inSampleSize=2` | 4960×7016 → **2480×3508** |
| 2. 算法处理 | aiunit detector / `AIImage.scaled` | 长边压到 2048 | → **1446×2048** |
| 3. 落盘 | `Bitmap.compress(JPEG, 95)` | 有损 | 文件 0.47–1.5 MB |

第 1 段已由模块处理（`DecodeHooks`，上限抬到 8192）。
第 2 段是当前瓶颈，也是本方案的重点。第 3 段影响较小，但顺手能提就提。

## 二、第 2 段：2048 的三种可能来源

必须先用调用栈区分，不能盲改：

### A. detector 固定输入（最可能）

`libDocRectification.so` / aiunit detector 的模型输入是固定尺寸（如 2048 长边）。
特征：调用栈里出现 detector 的 `process` / `detect`，且 `AIImage.scaled` 的 limit 来自常量。

处理：
- 若模型输入写死，改 Java 侧 limit 无效（内部还会再缩）；
- 可选做法：**只在输出端放大**（`docRectifyByPoint` 之后），但这只是插值，不增加细节；
- 更正确的做法：换用全分辨率推理（如果 so 支持动态输入），需要 patch so 或找现成参数，风险高、收益不确定；
- **对扫描件而言，更划算的是绕过 detector**：整页输入本来就不需要检测，直接把四点设为整图，
  让 `docRectifyByPoint` 在原图上做 warp，输出即原分辨率。

### B. 保存/预览缩放

`ExportHelper$exportAsLargePicture`、`export/g.a(String)`、`DocumentEditActivity.j3`
里都有自己的 `inSampleSize` 或 `createScaledBitmap`。
特征：调用栈落在 `export` / `DocumentEdit` / `j3`。

处理：hook 对应方法的尺寸参数，或 after 替换返回值。

### C. 中间文件转码

`AIImage$Companion.compress/scaled` 本身。
特征：栈顶就是 `AIImage`。

处理：hook `scaled` 的 `targetW/targetH`，改成 `Config.MAX_DIM`。

## 三、推荐的落地顺序

1. **先确认第 1 段生效**：导入后 `doc_source/*.jpg` 应该是 4960×7016（而不是现在的 2480×3512）。
   如果仍是 2480，说明走的是 Glide 路径（`c.b(File)`），需要补 hook。
2. **再定位第 2 段**：跑一张图，看 `DIAG AIImage.*` 的调用栈。
   - 栈里有具体业务类 → 按 B/C 处理；
   - 栈里只有 detector/native → 走 A 的“整页直通”策略。
3. **最后看落盘**：`_F.jpg` 的尺寸和体积，必要时提 quality。

## 四、“整页直通”策略（针对扫描件，推荐默认开）

扫描仪输入没有透视、没有手持抖动，边缘检测的价值主要是裁掉白边，而用户要的是保留整页。
所以对“已经接近整页”的图，直接跳过检测：

```
若检测框面积 ≥ FULL_PAGE_RATIO（如 0.92）→ 视为整页，四点 = 整图
若检测框面积 < MIN_AREA_RATIO（0.55）→ 判定裁过头，四点 = 整图
其余情况 → 保留检测框，只向外扩 padding
```

这样：
- 扫描件：永远整页，输出 = 输入分辨率；
- 拍照件：仍然走检测 + 透视矫正，只是不会裁太狠。

## 五、性能预算

| 输入长边 | ARGB 内存 | 预期单张耗时 | 备注 |
|---|---|---|---|
| 3508（当前） | ~49 MB | 0.8–1.5 s | 现状 |
| 4960 | ~98 MB | 1.5–3 s | 600dpi 目标 |
| 7016 | ~139 MB | 3–6 s | 极限，注意中间副本 |

建议默认 `MAX_DIM=8192`，并在 `Config` 里留 `MAX_DIM=6144` 的注释档位。
如果实测 OOM 或卡顿明显，降到 6144（约 520dpi，肉眼几乎无差）。

## 六、验证清单（验收标准）

- [ ] `doc_source/*.jpg` 长边 ≥ 4900（600dpi 保留）
- [ ] `doc_edited_algorithm/*_F.jpg` 长边 ≥ 4000，文件 ≥ 2 MB
- [ ] 整页扫描件不再被裁：输出宽高比与原图一致（±2%）
- [ ] 拍照件仍能正确矫正（四角贴合，不误裁）
- [ ] 单张处理耗时 < 3 s（4960 长边）
- [ ] 连续处理 5 张不 OOM、不闪退

## 七、测试方式（不打扰用户）

前提：模块已由用户在 LSPosed 里启用，作用域已勾选。

只读脚本能做的：
1. `logcat -c` 清日志；
2. 用户手动导入一张图（或经用户同意后用 `monkey` 拉起 App）；
3. `logcat -d -s DOCSCANFIX` 抓结果；
4. 用 `ls -l` / `stat` 看 `doc_source` 与 `doc_edited_algorithm` 的文件尺寸；
5. 需要读图片宽高时，用 `identify` 或 `python3 -c` 读 JPEG 头（只读）。

任何写操作（`pm install`、`am start`、`kill`、`reboot`）先列命令清单给用户确认。

## 八、风险与回退

- **OOM**：把 `MAX_DIM` 降档；或只对“扫描件来源”放大，拍照路径保持 4096。
- **算法耗时翻倍**：detector 输入不变时，只有 warp 变慢，通常可接受。
- **色彩偏移**：不动 `DocumentFilter`，维持现状。
- **模块失效**：所有 hook 都带 `try/catch`，异常时走原逻辑，不会让 App 崩溃。
