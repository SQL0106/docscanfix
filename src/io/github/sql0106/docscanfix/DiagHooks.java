package io.github.sql0106.docscanfix;

import android.graphics.Bitmap;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedInterface.Chain;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedModule;

/**
 * 诊断钩子：只观察，不改行为。
 *
 * <p>目标是回答两个问题：</p>
 * <ol>
 *   <li>是谁把算法输入/输出缩到长边 2048 的（{@code AIImage.scaled/compress} 的调用栈）；</li>
 *   <li>矫正本身有没有再缩放（{@code docRectifyByPoint} 的入参/返回值尺寸）。</li>
 * </ol>
 *
 * <p>跑一次正常流程后，日志里搜 {@code DIAG} 即可。确认结论后可以把
 * {@link Config#DIAG} 关掉。</p>
 */
final class DiagHooks {

    private static final AtomicInteger N = new AtomicInteger();

    private DiagHooks() {
    }

    static void install(XposedModule mod, ClassLoader cl) {
        try {
            Class<?> comp = Class.forName("com.oplus.aiunit.core.utils.AIImage$Companion", false, cl);
            hook(mod, comp, "scaled", new Class<?>[]{Bitmap.class, int.class, int.class});
            hook(mod, comp, "compress", new Class<?>[]{Bitmap.class, int.class, int.class});
            XLog.i("DIAG AIImage hooks installed");
        } catch (Throwable t) {
            XLog.w("DIAG AIImage hooks skipped", t);
        }

        try {
            Class<?> dr = Class.forName("com.coloros.docrectification.DocRectifier", false, cl);
            Method rectify = dr.getDeclaredMethod("docRectifyByPoint", Bitmap.class, int[].class);
            final AtomicInteger nRect = new AtomicInteger();
            hook(mod, rectify, chain -> {
                Bitmap in = (Bitmap) chain.getArg(0);
                int[] pts = (int[]) chain.getArg(1);
                long t0 = System.nanoTime();
                Object out = chain.proceed();
                long ms = (System.nanoTime() - t0) / 1_000_000;
                if (nRect.incrementAndGet() <= Config.LOG_LIMIT) {
                    String outSize = (out instanceof Bitmap)
                            ? ((Bitmap) out).getWidth() + "x" + ((Bitmap) out).getHeight()
                            : String.valueOf(out);
                    XLog.i("DIAG rectifyByPoint in=" + in.getWidth() + "x" + in.getHeight()
                            + " pts=" + Arrays.toString(pts)
                            + " -> out=" + outSize + " in " + ms + "ms");
                }
                return out;
            });
            XLog.i("DIAG DocRectifier hooks installed");
        } catch (Throwable t) {
            XLog.w("DIAG DocRectifier hooks skipped", t);
        }
    }

    private static void hook(XposedModule mod, Method m, XposedInterface.Hooker h) {
        m.setAccessible(true);
        mod.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(h);
    }

    private static void hook(XposedModule mod, Class<?> owner, String name, Class<?>[] sig) {
        try {
            Method m = owner.getDeclaredMethod(name, sig);
            m.setAccessible(true);
            mod.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                List<Object> args = chain.getArgs();
                Bitmap in = (Bitmap) args.get(0);
                int w = (Integer) args.get(1);
                int h = (Integer) args.get(2);
                long t0 = System.nanoTime();
                Object out = chain.proceed();
                long ms = (System.nanoTime() - t0) / 1_000_000;
                if (N.incrementAndGet() <= Config.LOG_LIMIT) {
                    String outSize = (out instanceof Bitmap)
                            ? ((Bitmap) out).getWidth() + "x" + ((Bitmap) out).getHeight()
                            : String.valueOf(out);
                    XLog.i("DIAG AIImage." + name
                            + " in=" + in.getWidth() + "x" + in.getHeight()
                            + " limit=" + w + "x" + h
                            + " -> out=" + outSize + " in " + ms + "ms"
                            + trace());
                }
                return out;
            });
        } catch (Throwable t) {
            XLog.w("DIAG hook " + name + " skipped", t);
        }
    }

    /** 只保留业务栈帧，避免把框架和 lambda 噪声写进日志。 */
    private static String trace() {
        StackTraceElement[] st = new Throwable().getStackTrace();
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (StackTraceElement e : st) {
            String cn = e.getClassName();
            if (cn.startsWith("io.github.sql0106") || cn.startsWith("io.github.libxposed")
                    || cn.startsWith("java.") || cn.startsWith("android.") || cn.startsWith("kotlin.")) {
                continue;
            }
            if (!(cn.contains("docscanner") || cn.contains("docrectification")
                    || cn.contains("aiunit") || cn.contains("scanner"))) {
                continue;
            }
            if (n++ >= 6) {
                break;
            }
            sb.append("\n    at ").append(cn).append('#').append(e.getMethodName());
        }
        return sb.toString();
    }
}
