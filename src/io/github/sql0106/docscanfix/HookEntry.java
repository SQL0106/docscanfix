package io.github.sql0106.docscanfix;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam;

/**
 * 入口（libxposed API 102）。
 *
 * <p>只做一件事：解除 App 内部 4096 的解码上限，让 600dpi 扫描件按原分辨率进入处理链。
 * 不碰裁剪、不碰算法、不动色彩。</p>
 */
public class HookEntry extends XposedModule {

    private static final String TARGET = "com.coloros.ocrscanner";

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        XLog.bind(this);
        XLog.i("module loaded, process=" + param.getProcessName()
                + ", api=" + XposedInterface.LIB_API);
    }

    @Override
    public void onPackageLoaded(PackageLoadedParam param) {
        String pkg = param.getPackageName();
        if (!TARGET.equals(pkg)) {
            return;
        }
        ClassLoader cl = param.getDefaultClassLoader();
        XLog.i("package loaded: " + pkg);

        try {
            DecodeHooks.install(this, cl);
        } catch (Throwable t) {
            XLog.w("DecodeHooks install failed", t);
        }
        XLog.i("hooks installed");
    }
}
