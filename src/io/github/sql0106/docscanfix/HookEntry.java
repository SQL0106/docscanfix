package io.github.sql0106.docscanfix;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam;

/**
 * 入口（libxposed API 102）。
 *
 * <p>作用域只有 {@code com.coloros.ocrscanner}，写在
 * {@code META-INF/xposed/scope.list}，安装后勾选即可。</p>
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
        XLog.i("package loaded: " + pkg + " cl=" + cl);

        try {
            DecodeHooks.install(this, cl);
        } catch (Throwable t) {
            XLog.w("DecodeHooks install failed", t);
        }
        try {
            QuadHooks.install(this, cl);
        } catch (Throwable t) {
            XLog.w("QuadHooks install failed", t);
        }
        if (Config.DIAG) {
            try {
                DiagHooks.install(this, cl);
            } catch (Throwable t) {
                XLog.w("DiagHooks install failed", t);
            }
        }
        XLog.i("hooks installed");
    }
}
