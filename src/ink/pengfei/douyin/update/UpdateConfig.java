package ink.pengfei.douyin.update;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;

/** 正式版只从本仓库的 GitHub Releases 获取元数据和安装包。 */
final class UpdateConfig {
    private UpdateConfig() {}

    static final String PACKAGE = "ink.pengfei.douyin";
    private static final String REPO = "/benjamin1108/douyin-tv/releases/";
    static final String MANIFEST = "https://github.com" + REPO + "latest/download/update.json";
    static final String DOWNLOAD = "https://github.com" + REPO + "download/v";
    static final long CHECK_INTERVAL_MS = 10 * 60_000L;

    static boolean trusted(URL url) {
        if (!"https".equalsIgnoreCase(url.getProtocol()) || url.getUserInfo() != null
                || (url.getPort() != -1 && url.getPort() != 443) || url.getRef() != null) return false;
        String host = url.getHost();
        if ("github.com".equalsIgnoreCase(host)) {
            return MANIFEST.equals(url.toString())
                    || url.getPath().matches(REPO + "download/v[0-9.]+/(update\\.json|DouyinTV-[0-9.]+\\.apk)");
        }
        return "release-assets.githubusercontent.com".equalsIgnoreCase(host)
                || "objects.githubusercontent.com".equalsIgnoreCase(host)
                || "github-releases.githubusercontent.com".equalsIgnoreCase(host);
    }

    /** 每一跳都校验目标。下载续传时在 GitHub 的资产服务器也发送 Range。 */
    static HttpURLConnection open(String address, long offset) throws IOException {
        URL url = new URL(address);
        for (int hop = 0; hop <= 5; hop++) {
            if (!trusted(url)) throw new IOException("Unexpected release origin");
            HttpURLConnection h = (HttpURLConnection) url.openConnection();
            boolean keep = false;
            try {
                h.setInstanceFollowRedirects(false);
                h.setUseCaches(false);
                h.setConnectTimeout(6000);
                h.setReadTimeout(15000);
                h.setRequestProperty("User-Agent", "DouyinTV");
                h.setRequestProperty("Accept-Encoding", "identity");
                if (offset > 0) h.setRequestProperty("Range", "bytes=" + offset + "-");
                int code = h.getResponseCode();
                if (code != 301 && code != 302 && code != 303 && code != 307 && code != 308) {
                    keep = true;
                    return h;
                }
                String next = h.getHeaderField("Location");
                if (next == null || next.isEmpty()) throw new IOException("Missing redirect");
                url = new URL(url, next);
            } finally {
                if (!keep) h.disconnect();
            }
        }
        throw new IOException("Too many release redirects");
    }
}
