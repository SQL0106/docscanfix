# TODO

- [x] 解除导入解码 4096 上限（`c.a` / `c.i` / `c.c` 抬到 8192）
- [x] 真机验证：`doc_source/*.jpg` 由 2480×3512 变为 4960×7024
- [x] 移除边缘/裁剪相关 hook（不做智能裁了）
- [ ] 算法阶段 2048 长边上限（`doc_pre_process/*_F.jpg`），不在 ocrscanner Java 层，待定位
