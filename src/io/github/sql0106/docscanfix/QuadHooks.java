package io.github.sql0106.docscanfix;

import android.graphics.Bitmap;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.Hooker;
import io.github.libxposed.api.XposedModule;

/**
 * 边缘检测防裁：检测框面积过小时回退整图。
 *
 * <p>只拦截 Java 公开入口，native 内部（findBestQuad / shrinkQuad）不改；
 * 判定成本是一次鞋带公式，对每帧/每张图的耗时可以忽略。</p>
 */
final class QuadHooks {

    private static final String RECTIFIER = "com.coloros.docrectification.DocRectifier";
    private static final String QUAD_BOX = "com.coloros.docrectification.QuadBox";

    private QuadHooks() {
    }

    static void install(XposedModule mod, ClassLoader cl) throws Throwable {
        Class<?> dr = Class.forName(RECTIFIER, false, cl);
        Class<?> qb = Class.forName(QUAD_BOX, false, cl);

        Field pointsField = qb.getField("points");
        Constructor<?> tmpCtor = null;
        try {
            tmpCtor = qb.getDeclaredConstructor(int[].class, Bitmap.class);
            tmpCtor.setAccessible(true);
        } catch (Throwable t) {
            XLog.w("QuadBox ctor unavailable, will mutate points only", t);
        }
        final Constructor<?> boxCtor = tmpCtor;

        final AtomicInteger nPoint = new AtomicInteger();
        Method detectPoint = dr.getDeclaredMethod("docDetectPoint", Bitmap.class, int.class);
        hook(mod, detectPoint, chain -> {
            Object result = chain.proceed();
            Bitmap src = (Bitmap) chain.getArg(0);
            int[] pts = (int[]) result;
            if (QuadGuard.tooSmall(pts, src.getWidth(), src.getHeight())) {
                int[] full = QuadGuard.full(src.getWidth(), src.getHeight());
                if (nPoint.incrementAndGet() <= Config.LOG_LIMIT) {
                    XLog.i("docDetectPoint shrink: "
                            + QuadGuard.describe(pts, src.getWidth(), src.getHeight())
                            + " -> full");
                }
                return full;
            }
            return result;
        });

        final AtomicInteger nRect = new AtomicInteger();
        Method detectRectify = dr.getDeclaredMethod("docDetectAndRectify", Bitmap.class, int.class);
        hook(mod, detectRectify, chain -> {
            Object box = chain.proceed();
            if (box == null) {
                return null;
            }
            Bitmap src = (Bitmap) chain.getArg(0);
            int[] pts = (int[]) pointsField.get(box);
            if (QuadGuard.tooSmall(pts, src.getWidth(), src.getHeight())) {
                int[] full = QuadGuard.full(src.getWidth(), src.getHeight());
                if (nRect.incrementAndGet() <= Config.LOG_LIMIT) {
                    XLog.i("docDetectAndRectify shrink: "
                            + QuadGuard.describe(pts, src.getWidth(), src.getHeight())
                            + " -> full");
                }
                if (boxCtor != null) {
                    try {
                        return boxCtor.newInstance(full, src);
                    } catch (Throwable ignored) {
                        // fall through
                    }
                }
                pointsField.set(box, full);
            }
            return box;
        });

        final AtomicInteger nSmart = new AtomicInteger();
        Method smart = dr.getDeclaredMethod("docDetectAndSmartRectify",
                Bitmap.class, int[].class, int.class);
        hook(mod, smart, chain -> {
            Object box = chain.proceed();
            if (box == null) {
                return null;
            }
            Bitmap src = (Bitmap) chain.getArg(0);
            int[] pts = (int[]) pointsField.get(box);
            if (QuadGuard.tooSmall(pts, src.getWidth(), src.getHeight())) {
                int[] full = QuadGuard.full(src.getWidth(), src.getHeight());
                if (nSmart.incrementAndGet() <= Config.LOG_LIMIT) {
                    XLog.i("docDetectAndSmartRectify shrink: "
                            + QuadGuard.describe(pts, src.getWidth(), src.getHeight())
                            + " -> full");
                }
                if (boxCtor != null) {
                    try {
                        return boxCtor.newInstance(full, src);
                    } catch (Throwable ignored) {
                        // fall through
                    }
                }
                pointsField.set(box, full);
            }
            return box;
        });

        XLog.i("QuadHooks installed");
    }

    private static void hook(XposedModule mod, Method m, Hooker h) {
        m.setAccessible(true);
        mod.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(h);
    }
}
