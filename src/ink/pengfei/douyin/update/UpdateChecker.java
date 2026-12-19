package ink.pengfei.douyin.update;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;

/** 只读取 GitHub 最新正式发布的 update.json。 */
final class UpdateChecker {
    private UpdateChecker() {}

    static long code(PackageInfo pi) {
        return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
    }

    static long versionCode(Context c) {
        try {
            return code(c.getPackageManager().getPackageInfo(c.getPackageName(), 0));
        } catch (Exception e) {
            return 0;
        }
    }

    static String versionName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    static final class Result {
        final boolean ok;
        final UpdateInfo info;

        Result(boolean ok, UpdateInfo info) {
            this.ok = ok;
            this.info = info;
        }
    }

    static Result check(Context c) throws Exception {
        if (!UpdateConfig.PACKAGE.equals(c.getPackageName())) return new Result(false, null);
        PackageInfo installed = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
        HttpURLConnection h = UpdateConfig.open(UpdateConfig.MANIFEST, 0);
        try {
            int status = h.getResponseCode();
            if (status != 200) return parse(status, null, code(installed), installed.versionName);
            try (InputStream in = h.getInputStream()) {
                return parse(status, in, code(installed), installed.versionName);
            }
        } finally {
            h.disconnect();
        }
    }

    static Result parse(int status, InputStream in, long installedCode, String installedName) throws Exception {
        if (status != 200) return new Result(status == 404, null);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) {
            if (out.size() + n > 65536) throw new IOException("Update manifest too large");
            out.write(buf, 0, n);
        }
        UpdateInfo info = new UpdateInfo(new JSONObject(out.toString("UTF-8")));
        return new Result(true, info.newerThan(installedCode, installedName) ? info : null);
    }
}
