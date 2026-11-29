package io.github.sql0106.docscanfix;

import android.util.Log;

import io.github.libxposed.api.XposedInterface;

/** 统一日志出口：LSPosed 的 verbose 日志里按 TAG 过滤。 */
public final class XLog {

    public static final String TAG = "DOCSCANFIX";

    private static volatile XposedInterface sApi;

    private XLog() {
    }

    public static void bind(XposedInterface api) {
        sApi = api;
    }

    public static void i(String msg) {
        XposedInterface a = sApi;
        if (a != null) {
            a.log(Log.INFO, TAG, msg);
        }
    }

    public static void w(String msg, Throwable t) {
        XposedInterface a = sApi;
        if (a != null) {
            a.log(Log.WARN, TAG, msg + " -> " + t);
        }
    }
}
