package com.stepx.swipegallery;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Local, opt-in-to-copy diagnostic. Do not persist error messages, URIs or media names. */
final class ExitDiagnostics {
    private static final int LIMIT = 4096;
    private static final String APP = "com.stepx.swipegallery.";
    private static volatile String step = "启动";
    private static volatile boolean installed;
    private static volatile Context current;
    private static final AtomicBoolean saving = new AtomicBoolean();

    private static AtomicFile reportFile(Context context) {
        return new AtomicFile(new File(context.getNoBackupFilesDir(), "last-app-crash.txt"));
    }

    static synchronized void install(Context context) {
        if (installed) return;
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        if (previous == null) return;
        Context app = context.getApplicationContext();
        current = app;
        reportFile(app);
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                write(app, error, step);
            } catch (Throwable ignored) {
                // Never obstruct Android's normal crash handling, including under low memory.
            } finally {
                previous.uncaughtException(thread, error);
            }
        });
        installed = true;
    }

    static void step(String label) { step = label; }

    /** 手势入口等高频路径的兜底：记下异常但不让进程退出 */
    static void recover(Throwable error) {
        Context context = current;
        if (context == null) return;
        try {
            write(context, error, step);
        } catch (Throwable ignored) {
        }
    }

    private static void write(Context context, Throwable error, String where) {
        if (!saving.compareAndSet(false, true)) return;
        try {
            AtomicFile file = reportFile(context);
            StringBuilder text = new StringBuilder("一掠图库 ").append(version(context))
                    .append(" | Android ").append(Build.VERSION.RELEASE)
                    .append("\n时间戳：").append(System.currentTimeMillis())
                    .append("\n最后操作：").append(where);
            Throwable cause = error;
            int framesLeft = 10;
            for (int depth = 0; cause != null && depth < 3; ++depth, cause = cause.getCause()) {
                text.append("\n").append(cause.getClass().getName());
                String message = cause.getMessage();
                if (message != null) {
                    text.append("：").append(message.length() > 160 ? message.substring(0, 160) : message);
                }
                for (StackTraceElement frame : cause.getStackTrace()) {
                    if (framesLeft == 0) break;
                    if (!frame.getClassName().startsWith(APP)) continue;
                    --framesLeft;
                    text.append("\n  ").append(frame.getClassName().substring(APP.length()))
                            .append('.').append(frame.getMethodName()).append(':').append(frame.getLineNumber());
                }
                // 自家帧之后补几条系统帧，便于判断是绘制、Surface 还是视图层级问题
                int systemLeft = 6;
                for (StackTraceElement frame : cause.getStackTrace()) {
                    if (systemLeft == 0) break;
                    if (frame.getClassName().startsWith(APP)) continue;
                    --systemLeft;
                    text.append("\n  @").append(frame.getClassName()).append('.')
                            .append(frame.getMethodName()).append(':').append(frame.getLineNumber());
                }
            }
            FileOutputStream out = null;
            try {
                out = file.startWrite();
                byte[] bytes = text.toString().getBytes(StandardCharsets.UTF_8);
                out.write(bytes, 0, Math.min(bytes.length, LIMIT));
                file.finishWrite(out);
            } catch (Exception failed) {
                if (out != null) file.failWrite(out);
            }
        } finally {
            saving.set(false);
        }
    }

    private static String version(Context context) {
        try { return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName; }
        catch (Exception ignored) { return "?"; }
    }

    static String latest(Context context) {
        String stored = "";
        try (FileInputStream in = reportFile(context).openRead()) {
            byte[] bytes = new byte[LIMIT];
            int total = 0;
            while (total < bytes.length) {
                int read = in.read(bytes, total, bytes.length - total);
                if (read <= 0) break;
                total += read;
            }
            stored = new String(bytes, 0, total, StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
        // Android can still describe a native kill or ANR when Java never ran its handler.
        try {
            ActivityManager manager = context.getSystemService(ActivityManager.class);
            if (manager == null) return stored;
            List<ApplicationExitInfo> exits = manager.getHistoricalProcessExitReasons(context.getPackageName(), 0, 8);
            for (ApplicationExitInfo exit : exits) {
                int reason = exit.getReason();
                String type;
                if (reason == ApplicationExitInfo.REASON_CRASH) type = "Java 崩溃";
                else if (reason == ApplicationExitInfo.REASON_CRASH_NATIVE) type = "原生崩溃";
                else if (reason == ApplicationExitInfo.REASON_ANR) type = "应用无响应";
                else if (reason == ApplicationExitInfo.REASON_LOW_MEMORY) type = "系统因内存压力结束应用";
                else continue;
                String OS = "系统退出记录：" + type + "（" + exit.getTimestamp() + "）";
                return stored.isEmpty() ? OS + "\n当前一掠图库 " + version(context)
                        + " | Android " + Build.VERSION.RELEASE : OS + "\n最近本地 Java 记录（时间可能不同）：\n" + stored;
            }
        } catch (RuntimeException ignored) {}
        return stored;
    }
}
