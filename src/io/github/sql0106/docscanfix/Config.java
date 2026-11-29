package io.github.sql0106.docscanfix;

/**
 * 可调参数。改完重新 build 即可，模块没有 UI。
 *
 * <p>性能提示：{@link #MAX_DIM} 越大内存越高。A4 600dpi 长边 7016，8192 刚好完整保留；
 * 若出现 OOM 或明显卡顿，降到 6144（约 520dpi）。</p>
 */
public final class Config {

    /** 解码长边上限，替代 App 内部写死的 4096。 */
    public static final int MAX_DIM = 8192;

    /** 解码总像素上限，替代 App 内部的 0x1000000（4096×4096）。 */
    public static final long MAX_PIXELS = (long) MAX_DIM * MAX_DIM;

    /**
     * 检测四边形面积 / 整图面积 低于该值，判定为「裁过头」，回退整图。
     * 0.55 表示保留至少 55% 画面；想更激进地保留整页可以调到 0.85。
     */
    public static final double MIN_AREA_RATIO = 0.55;

    /** 每个 hook 点最多打印多少条日志，避免解码/检测高频调用刷屏。 */
    public static final int LOG_LIMIT = 8;

    /** 诊断模式：额外 hook AIImage.scaled/compress 并打印调用栈。定位完可关。 */
    public static final boolean DIAG = true;

    private Config() {
    }
}
