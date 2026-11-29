package io.github.sql0106.docscanfix;

import android.graphics.BitmapFactory;

import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedInterface.Chain;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedModule;

/**
 * 解除 App 内部的解码降采样上限。
 *
 * <p>目标类 {@code com.oplus.docscanner.common.utils.c} 是 pure-static 工具类；
 * 所有导入路径最后都会落到 {@code a(Options,int,int)} 或 {@code i(String,int)}。</p>
 */
final class DecodeHooks {

    private static final String CLS = "com.oplus.docscanner.common.utils.c";

    private DecodeHooks() {
    }

    static void install(XposedModule mod, ClassLoader cl) throws Throwable {
        Class<?> c = Class.forName(CLS, false, cl);

        final AtomicInteger nA = new AtomicInteger();
        Method a = c.getDeclaredMethod("a", BitmapFactory.Options.class, int.class, int.class);
        hook(mod, a, chain -> {
            List<Object> args = chain.getArgs();
            int oldW = (Integer) args.get(1);
            int oldH = (Integer) args.get(2);
            if (oldW < Config.MAX_DIM || oldH < Config.MAX_DIM) {
                Object[] next = args.toArray();
                next[1] = Config.MAX_DIM;
                next[2] = Config.MAX_DIM;
                if (nA.incrementAndGet() <= Config.LOG_LIMIT) {
                    XLog.i("decode a: " + oldW + "x" + oldH + " -> "
                            + Config.MAX_DIM + "x" + Config.MAX_DIM);
                }
                return chain.proceed(next);
            }
            return chain.proceed();
        });

        final AtomicInteger nI = new AtomicInteger();
        Method i = c.getDeclaredMethod("i", String.class, int.class);
        hook(mod, i, chain -> {
            List<Object> args = chain.getArgs();
            long old = ((Integer) args.get(1)).longValue();
            if (old < Config.MAX_PIXELS) {
                Object[] next = args.toArray();
                next[1] = (int) Math.min(Integer.MAX_VALUE, Config.MAX_PIXELS);
                if (nI.incrementAndGet() <= Config.LOG_LIMIT) {
                    XLog.i("decode i: maxPixels " + old + " -> " + next[1]);
                }
                return chain.proceed(next);
            }
            return chain.proceed();
        });

        final AtomicInteger nC = new AtomicInteger();
        Method cm = c.getDeclaredMethod("c", java.io.File.class, int.class, int.class);
        hook(mod, cm, chain -> {
            List<Object> args = chain.getArgs();
            Object[] next = args.toArray();
            next[2] = Config.MAX_DIM;
            next[3] = Config.MAX_DIM;
            if (nC.incrementAndGet() <= Config.LOG_LIMIT) {
                XLog.i("decode c: " + args.get(2) + "x" + args.get(3)
                        + " -> " + Config.MAX_DIM + "x" + Config.MAX_DIM);
            }
            return chain.proceed(next);
        });

        XLog.i("DecodeHooks installed");
    }

    private static void hook(XposedModule mod, Method m, XposedInterface.Hooker h) {
        m.setAccessible(true);
        mod.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(h);
    }
}
