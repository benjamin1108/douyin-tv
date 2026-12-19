package ink.pengfei.douyin.update;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.cert.Certificate;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * 离线 JVM 测试。类路径使用已编译的应用、org.json 和 android.jar（按此顺序）。
 * 可选参数为旧版、同签名新版和异签名新版 APK 路径，测试包需带 v1 签名。
 */
public final class UpdateProtocolTest {
    private static final String DIGEST = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    private static JSONObject manifest() throws Exception {
        return new JSONObject().put("schema", 1).put("packageName", "ink.pengfei.douyin")
                .put("versionCode", 1101).put("versionName", "1.1.1").put("apk", "DouyinTV-1.1.1.apk")
                .put("sha256", DIGEST).put("size", 3).put("notes", "更新说明");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static void invalid(String property, Object replacement) throws Exception {
        try {
            new UpdateInfo(manifest().put(property, replacement));
            throw new AssertionError("Accepted invalid " + property);
        } catch (IllegalArgumentException expected) {}
    }

    public static void main(String[] args) throws Exception {
        check(UpdateChecker.parse(404, null, 1100, "1.1.0").ok, "missing first release");
        check(!UpdateChecker.parse(500, null, 1100, "1.1.0").ok, "server failure");
        byte[] bytes = manifest().put("url", "https://other.example/file.apk")
                .toString().getBytes(StandardCharsets.UTF_8);
        UpdateInfo info = UpdateChecker.parse(200, new ByteArrayInputStream(bytes), 1100, "1.1.0").info;
        check(info.url.equals("https://github.com/benjamin1108/douyin-tv/releases/download/v1.1.1/DouyinTV-1.1.1.apk"),
                "derived APK address");
        check(!info.newerThan(1101, "1.1.1") && !info.newerThan(1102, "1.1.2")
                && !info.newerThan(1099, "1.10.0"), "rollback");
        invalid("schema", 2);
        invalid("packageName", "another.app");
        invalid("versionCode", "1101");
        invalid("versionCode", 1.5);
        invalid("versionName", "../v1");
        invalid("apk", "../DouyinTV-1.1.1.apk");
        invalid("size", 0);
        invalid("size", 134217729);
        invalid("sha256", DIGEST.toUpperCase(java.util.Locale.ROOT));
        for (String url : new String[]{UpdateConfig.MANIFEST, info.url,
                "https://github.com/benjamin1108/douyin-tv/releases/download/v1.1.1/update.json",
                "https://release-assets.githubusercontent.com/asset?signature=example"}) {
            check(UpdateConfig.trusted(new URL(url)), "rejecting GitHub " + url);
        }
        for (String url : new String[]{"http://release-assets.githubusercontent.com/asset",
                "https://github.com/other/repo/releases/download/v1.1.1/update.json",
                "https://release-assets.githubusercontent.com.example.org/asset",
                "https://objects.githubusercontent.com:8080/a", "https://user@github.com/a"}) {
            check(!UpdateConfig.trusted(new URL(url)), "unsafe redirect " + url);
        }
        File temp = File.createTempFile("update-test", ".apk");
        try {
            Files.write(temp.toPath(), new byte[]{97, 98, 99});
            check(UpdateDownloader.verify(temp, info), "valid bytes");
            Files.write(temp.toPath(), new byte[]{97, 98, 100});
            check(!UpdateDownloader.verify(temp, info), "same-size corruption");
            Files.write(temp.toPath(), new byte[]{97});
            check(!UpdateDownloader.verify(temp, info), "truncated APK");
        } finally {
            Files.deleteIfExists(temp.toPath());
        }
        Set<String> signer = Collections.singleton("signer");
        check(!UpdateVerifier.matches(info, "other", 1101, "1.1.1", signer, signer), "package mismatch");
        check(!UpdateVerifier.matches(info, UpdateConfig.PACKAGE, 1100, "1.1.1", signer, signer), "code mismatch");
        check(!UpdateVerifier.matches(info, UpdateConfig.PACKAGE, 1101, "1.1.0", signer, signer), "name mismatch");
        check(!UpdateVerifier.matches(info, UpdateConfig.PACKAGE, 1101, "1.1.1",
                Collections.emptySet(), Collections.emptySet()), "unsigned APK");
        System.out.println("PASS manifest, no update, rollback, redirects, size, SHA-256, APK identity");
        if (args.length == 3) {
            Set<String> installed = certificates(args[0]);
            check(UpdateVerifier.matches(info, UpdateConfig.PACKAGE, 1101, "1.1.1",
                    installed, certificates(args[1])), "matching signer");
            check(!UpdateVerifier.matches(info, UpdateConfig.PACKAGE, 1101, "1.1.1",
                    installed, certificates(args[2])), "mismatched signer");
            System.out.println("PASS APK certificates: same key accepted, different key rejected");
        }
    }

    private static Set<String> certificates(String path) throws Exception {
        try (JarFile jar = new JarFile(path, true)) {
            JarEntry entry = jar.getJarEntry("AndroidManifest.xml");
            try (InputStream in = jar.getInputStream(entry)) {
                byte[] buf = new byte[4096];
                while (in.read(buf) != -1) { /* Trigger v1 verification. */ }
            }
            Set<String> result = new HashSet<>();
            for (Certificate cert : entry.getCertificates()) {
                result.add(java.util.Base64.getEncoder().encodeToString(cert.getEncoded()));
            }
            check(!result.isEmpty(), "missing certificates");
            return result;
        }
    }
}
