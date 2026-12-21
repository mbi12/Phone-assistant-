package io.github.mangi.eta;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Process;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

public final class CrashGuard {
    private static final String TAG = "EtaCrashGuard";
    private static final int MAX_INTENT_CHARS = 16000;
    private static volatile boolean installed = false;
    private static volatile boolean launching = false;
    private static volatile Thread.UncaughtExceptionHandler previousHandler;

    private CrashGuard() {}

    public static void install(final Context context) {
        if (installed) {
            return;
        }
        installed = true;
        final Context appCtx = context.getApplicationContext() != null
            ? context.getApplicationContext()
            : context;
        previousHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable throwable) {
                try {
                    recordAndLaunch(appCtx, "Thread: " + thread.getName(), throwable);
                    try {
                        Thread.sleep(300L);
                    } catch (InterruptedException ignored) {
                    }
                } catch (Throwable inner) {
                    Log.e(TAG, "Failed to launch crash reporter", inner);
                    if (previousHandler != null) {
                        previousHandler.uncaughtException(thread, throwable);
                    }
                }
                Process.killProcess(Process.myPid());
                System.exit(10);
            }
        });
    }

    public static String formatReport(String stage, Throwable throwable) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println("Eta Crash Report");
        pw.println("Stage: " + stage);
        pw.println("Device: " + Build.MANUFACTURER + " " + Build.MODEL);
        pw.println("Android: " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")");
        pw.println("ABI: " + (Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "unknown"));
        pw.println("Version: " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")");
        pw.println("----------------------------------------");
        throwable.printStackTrace(pw);
        pw.flush();
        return sw.toString();
    }

    public static void recordAndLaunch(Context context, String stage, Throwable throwable) {
        if (launching) {
            return;
        }
        launching = true;
        String report = formatReport(stage, throwable);
        Log.e(TAG, report);
        try {
            File file = new File(context.getFilesDir(), "eta_last_crash.txt");
            try (FileOutputStream fos = new FileOutputStream(file)) {
                fos.write(report.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
        }
        try {
            File extDir = context.getExternalFilesDir(null);
            if (extDir != null) {
                File extFile = new File(extDir, "eta_last_crash.txt");
                try (FileOutputStream fos = new FileOutputStream(extFile)) {
                    fos.write(report.getBytes(StandardCharsets.UTF_8));
                }
            }
        } catch (Throwable ignored) {
        }
        Intent intent = new Intent(context, CrashReporterActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        String trimmed = report.length() > MAX_INTENT_CHARS
            ? report.substring(0, MAX_INTENT_CHARS) + "\n... (truncated)"
            : report;
        intent.putExtra(CrashReporterActivity.EXTRA_REPORT, trimmed);
        context.startActivity(intent);
    }

    public static void showAndFinish(Activity activity, String stage, Throwable throwable) {
        try {
            recordAndLaunch(activity.getApplicationContext(), stage, throwable);
        } finally {
            activity.finish();
        }
    }
}
