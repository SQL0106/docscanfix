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

    /** 每个 hook 点最多打印多少条日志，避免高频调用刷屏。 */
    public static final int LOG_LIMIT = 8;

    private Config() {
    }
}
