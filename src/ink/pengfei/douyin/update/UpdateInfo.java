package ink.pengfei.douyin.update;

import org.json.JSONObject;

/** update.json 的不可变快照。下载地址由已验证的版本和文件名推导。 */
final class UpdateInfo {
    final String versionName, url, sha256, notes;
    final int versionCode;
    final long size;

    UpdateInfo(JSONObject j) {
        long code = integer(j.opt("versionCode"));
        size = integer(j.opt("size"));
        versionName = string(j, "versionName");
        sha256 = string(j, "sha256");
        notes = string(j, "notes");
        String apk = string(j, "apk");
        if (integer(j.opt("schema")) != 1 || !UpdateConfig.PACKAGE.equals(j.opt("packageName"))
                || code <= 0 || code > Integer.MAX_VALUE || size <= 0 || size > 128L * 1024 * 1024
                || !versionName.matches("[0-9]{1,9}(\\.[0-9]{1,9}){2}")
                || !apk.equals("DouyinTV-" + versionName + ".apk") || !sha256.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Invalid update manifest");
        }
        versionCode = (int) code;
        url = UpdateConfig.DOWNLOAD + versionName + "/" + apk;
    }

    private static long integer(Object value) {
        if (value instanceof Integer || value instanceof Long) return ((Number) value).longValue();
        throw new IllegalArgumentException("Integer expected");
    }

    private static String string(JSONObject j, String key) {
        Object value = j.opt(key);
        if (value instanceof String) return (String) value;
        throw new IllegalArgumentException("Missing " + key);
    }

    boolean newerThan(long installedCode, String installedName) {
        if (installedCode <= 0 || versionCode <= installedCode) return false;
        if (installedName == null || !installedName.matches("[0-9]{1,9}(\\.[0-9]{1,9})*")) return false;
        String[] next = versionName.split("\\."), current = installedName.split("\\.");
        for (int i = 0; i < Math.max(next.length, current.length); i++) {
            int a = i < next.length ? Integer.parseInt(next[i]) : 0;
            int b = i < current.length ? Integer.parseInt(current[i]) : 0;
            if (a != b) return a > b;
        }
        return true; // 允许版本名相同但构建号更高的修正版。
    }

    String fileName() { return "update-" + versionCode + ".apk"; }
}
