package io.github.sql0106.docscanfix;

/** 四边形面积判定，纯算术，不碰像素。 */
final class QuadGuard {

    private QuadGuard() {
    }

    /** 整图四点，顺序与 native 的 sortPtsClockwise 一致：左上、右上、右下、左下。 */
    static int[] full(int w, int h) {
        return new int[]{0, 0, w, 0, w, h, 0, h};
    }

    /** 鞋带公式，返回 |面积|。 */
    static double area(int[] p) {
        if (p == null || p.length < 8) {
            return 0;
        }
        double s = 0;
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            s += (double) p[i * 2] * p[j * 2 + 1] - (double) p[j * 2] * p[i * 2 + 1];
        }
        return Math.abs(s) * 0.5;
    }

    /** 检测框是否明显小于整图（判定为裁过头）。 */
    static boolean tooSmall(int[] p, int w, int h) {
        if (p == null || p.length < 8 || w <= 0 || h <= 0) {
            return true;
        }
        return area(p) / ((double) w * h) < Config.MIN_AREA_RATIO;
    }

    static String describe(int[] p, int w, int h) {
        double r = area(p) / ((double) w * h) * 100.0;
        return String.format(java.util.Locale.US, "quad %.1f%% of %dx%d", r, w, h);
    }
}
