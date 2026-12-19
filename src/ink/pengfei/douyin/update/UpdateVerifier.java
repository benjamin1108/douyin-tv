package ink.pengfei.douyin.update;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

/** 同时检查 GitHub 资产完整性和当前设备上的应用身份。下载缓存不能绕过校验。 */
final class UpdateVerifier {
    private UpdateVerifier() {}

    static boolean verify(Context context, File apk, UpdateInfo info) {
        if (!UpdateDownloader.verify(apk, info)) return false;
        try {
            PackageManager pm = context.getPackageManager();
            int flags = Build.VERSION.SDK_INT >= 28
                    ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
            PackageInfo installed = pm.getPackageInfo(context.getPackageName(), flags);
            PackageInfo candidate = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
            return candidate != null && UpdateConfig.PACKAGE.equals(installed.packageName)
                    && info.newerThan(UpdateChecker.code(installed), installed.versionName)
                    && matches(info, candidate.packageName, UpdateChecker.code(candidate),
                    candidate.versionName, signers(installed), signers(candidate));
        } catch (Exception e) {
            return false;
        }
    }

    static boolean matches(UpdateInfo info, String packageName, long code, String version,
                           Set<String> installed, Set<String> downloaded) {
        return UpdateConfig.PACKAGE.equals(packageName) && code == info.versionCode
                && info.versionName.equals(version) && !installed.isEmpty() && installed.equals(downloaded);
    }

    private static Set<String> signers(PackageInfo pkg) {
        Signature[] signatures;
        if (Build.VERSION.SDK_INT >= 28) {
            // 只允许当前签名完全一致，不接受历史签名或仅部分签名相同。
            signatures = pkg.signingInfo == null ? null : pkg.signingInfo.getApkContentsSigners();
        } else {
            signatures = pkg.signatures;
        }
        Set<String> result = new HashSet<>();
        if (signatures != null) {
            for (Signature signer : signatures) result.add(signer.toCharsString());
        }
        return result;
    }
}
