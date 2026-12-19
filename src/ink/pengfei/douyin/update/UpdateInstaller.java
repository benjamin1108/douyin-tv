package ink.pengfei.douyin.update;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;

/** 交给系统安装器安装。优先直接调起系统「安装包安装器」Activity，失败再走 PackageInstaller 会话。 */
final class UpdateInstaller {
    private static final String MIME_APK = "application/vnd.android.package-archive";
    private UpdateInstaller() {}

    /** 已经把用户带去开权限、回来后要继续安装的 apk（未知来源授权路径用）。 */
    static volatile File pending;
    enum Launch { SETTINGS, SYSTEM, SESSION, FAILED }

    /** 只在主线程启动系统界面。需要复制 APK 时由后台线程提交安装会话。 */
    static Launch installVerified(Activity a, File apk) {
        try {
            if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
                pending = apk;
                Toast.makeText(a, "请允许安装未知应用，返回后自动继续", Toast.LENGTH_LONG).show();
                a.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + a.getPackageName())));
                return Launch.SETTINGS;
            }
        } catch (RuntimeException e) {
            pending = null;
            return Launch.FAILED;
        }
        pending = null;
        return systemInstall(a, apk) ? Launch.SYSTEM : Launch.SESSION;
    }

    /**
     * 首选：直接拉起系统安装器 Activity。
     * 小米/红米电视上 PackageInstaller 会话经常「提交成功但没有任何确认界面」，
     * 所以先交给系统安装器。所有系统只读取应用内部已校验的同一文件。
     */
    private static boolean systemInstall(Activity a, File apk) {
        try {
            if (apk == null || !apk.isFile() || apk.length() <= 0) return false;
            int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK;
            Uri content = UpdateFileProvider.uriFor(a, apk);
            if (startIfHandled(a, new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(content, MIME_APK).addFlags(flags))) return true;
            if (startIfHandled(a, new Intent(Intent.ACTION_INSTALL_PACKAGE).setData(content)
                    .putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true).addFlags(flags))) return true;
            return false;
        } catch (Throwable e) {
            return false;
        }
    }

    private static boolean startIfHandled(Activity a, Intent intent) {
        try {
            // Android 11 起，包可见性限制会让 resolveActivity 漏掉仍可直接启动的安装器。
            a.startActivity(intent);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /** 兜底：PackageInstaller 会话安装（设备没有可用的安装器 Activity 时）。 */
    static boolean sessionInstall(Context a, File apk) {
        try {
            if (apk == null || !apk.isFile() || apk.length() <= 0) return false;
            PackageInstaller pi = a.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            try { params.setAppPackageName(a.getPackageName()); } catch (Throwable ignored) {}
            int sessionId = pi.createSession(params);
            PackageInstaller.Session session = pi.openSession(sessionId);
            try {
                try (InputStream in = new FileInputStream(apk);
                     OutputStream out = session.openWrite("base.apk", 0, apk.length())) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    session.fsync(out);
                }
                Intent cb = new Intent(a.getApplicationContext(), UpdateInstallReceiver.class);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT
                        | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                PendingIntent intent = PendingIntent.getBroadcast(a.getApplicationContext(), sessionId, cb, flags);
                session.commit(intent.getIntentSender());
                return true;
            } catch (Throwable inner) {
                try { session.abandon(); } catch (Throwable ignored) {}
                throw inner;
            } finally {
                try { session.close(); } catch (Throwable ignored) {}
            }
        } catch (Throwable e) {
            return false;
        }
    }
}
