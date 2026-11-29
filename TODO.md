# TODO

按优先级从上到下。

## P0 —— 验证主链路

- [ ] 真机跑一次「相册导入 600dpi 扫描件 → 编辑页」，确认日志里出现 `decode a: 4096x4096 -> 8192x8192`
- [ ] 确认输出图片的实际像素尺寸（相册详情里看宽高）
- [ ] 确认边缘检测不再把整页裁成小块（`docDetectPoint shrink` / `docDetectAndRectify shrink` 命中）
- [ ] 如果 `decode` 日志不出现，说明走的是 Glide 路径（`c.b(File)`），补 hook 或改走 `c.i`

## P1 —— 输出端二次压缩（已确认存在！）

实测：`doc_source` 原图 2480×3512，算法输出 `doc_edited_algorithm/*_F.jpg` 只有 **1446×2048**。

- [ ] 定位 aiunit 把图缩到长边 2048 的那一刀（`AIImage$Companion.scaled/compress`、
      `calculateScaleSize`、`minEdgeScaleToSpecificValue`，或 detector 固定输入尺寸）
- [ ] hook 到 4096/原尺寸，并观察算法耗时与内存
- [ ] `ExportHelper$exportAsLargePicture` / `export/g.a(String)` 里的 `inSampleSize`
- [ ] `c.r(Bitmap,File,int)` 的 JPEG quality（导出/分享用）
- [ ] `DocumentEditActivity.j3` 的 quality 95（预览临时文件，确认是否影响最终结果）

## P2 —— 边缘策略细化

- [ ] 给 `Config.MIN_AREA_RATIO` 加多档：0.55 / 0.75 / 全图不裁
- [ ] 拍照场景（有透视）保留四边形形状、只外扩，不直接回退整图
- [ ] 对比 `docDetectAndSmartRectify`（传了用户已有 points）是否该跳过

## P3 —— 分享菜单入口（可做可不做）

- [ ] 在系统分享菜单里加一个「文档扫描修复」快捷入口，把多张图一次性全部导入
      - 方向：`ACTION_SEND_MULTIPLE` 的 chooser 里注入自定义 `Intent`/`ResolveInfo`；
        或 hook `com.coloros.ocrscanner` 的分享接收 Activity，支持批量 Uri。
      - 只是便利功能，不阻塞主线。
