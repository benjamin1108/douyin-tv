package ink.pengfei.douyin.update;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.widget.FrameLayout;
import android.widget.Toast;

import ink.pengfei.douyin.App;
import ink.pengfei.douyin.ui.Ui;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 检查更新的统一入口：
 * 冷启动检查 GitHub Releases，进程内节流。检查、下载和验证共用独立的串行后台线程。
 */
public final class UpdateManager {
    private UpdateManager() {}

    private enum State { IDLE, AVAILABLE, DOWNLOADING, READY }

    private static final String P_IGNORED = "update_ignored_code";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService POOL = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "update");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY);
        return t;
    });

    private static volatile State state = State.IDLE;
    private static volatile UpdateInfo info;
    private static volatile File ready;
    private static volatile long done, total;
    private static boolean checking, verifying, checkFailed, readyPrompted;
    private static int promptedCode;
    private static UpdateDialog prompt;
    private static volatile long lastSessionCheckAt;
    private static volatile UpdateDownloader downloader;
    private static volatile UpdateDialog progressDialog;
    private static volatile Runnable listener;
    private static final Runnable PROGRESS_TICK = UpdateManager::tickProgress;

    private static boolean active(Activity host) {
        return host != null && host == App.currentActivity() && !host.isFinishing() && !host.isDestroyed();
    }

    private static boolean busy() {
        return checking || verifying || (prompt != null && prompt.showing());
    }

    private static void clearPrompt() {
        if (prompt != null && !prompt.showing()) prompt = null;
    }

    private static SharedPreferences prefs(Context c) {
        Context base = c != null ? c.getApplicationContext() : App.get();
        return base.getSharedPreferences("update_prefs", Context.MODE_PRIVATE);
    }

    public static void setListener(Runnable l) {
        listener = l;
    }

    private static void notifyListener() {
        Runnable l = listener;
        if (l != null) MAIN.post(l);
    }

    /** 设置页「检查更新」右侧状态文字。 */
    public static String statusLabel() {
        try {
            if (checking) return "正在检查…";
            if (verifying) return "正在校验…";
            switch (state) {
                case AVAILABLE: return "发现 " + info.versionName;
                case DOWNLOADING: return "下载中 " + percent() + "%";
                case READY: return "可安装 " + info.versionName;
                default: return checkFailed ? "检查失败，点击重试" : lastSessionCheckAt == 0 ? "检查更新" : "已是最新";
            }
        } catch (Throwable e) {
            return "检查更新";
        }
    }

    public static String versionLabel(Context c) {
        String name = UpdateChecker.versionName(c);
        return name == null || name.isEmpty() ? "抖音TV" : "抖音TV " + name;
    }

    /** 关于页展示：有待安装的新版本时返回版本名，否则返回 null。 */
    public static String availableVersion() {
        UpdateInfo i = info;
        return i == null || state == State.IDLE ? null : i.versionName;
    }

    /** 首页恢复时调用：每次冷启动立即检查；同一次进程内按间隔节流；有后台下好的新版本则提示安装。绝不抛异常。 */
    public static void onHomeResume(Activity host) {
        try {
            if (!active(host) || busy() || resumePendingInstall(host)) return;
            if (state == State.READY) {
                promptReadyOnce(host);
                return;
            }
            if (state == State.DOWNLOADING) return;
            if (state == State.AVAILABLE && info != null && shouldPrompt(host, info)) {
                showFound(host);
                return;
            }
            long now = android.os.SystemClock.elapsedRealtime();
            if (lastSessionCheckAt > 0 && now - lastSessionCheckAt < UpdateConfig.CHECK_INTERVAL_MS) return;
            runCheck(host, false);
        } catch (Throwable ignored) {}
    }

    /** 点击设置里的「检查更新」。 */
    public static void onItemClick(Activity host) {
        try {
            if (!active(host) || busy()) return;
            switch (state) {
                case READY: install(host); return;
                case DOWNLOADING: showProgress(host); return;
                default: break;
            }
            toast(host, "正在检查更新…");
            runCheck(host, true);
        } catch (Throwable e) {
            toast(host, "检查失败，请稍后重试");
        }
    }

    /** 启动时清理旧安装包（已安装的版本 / 残留的半成品）。 */
    public static void cleanup(Context c) {
        final Context app = c.getApplicationContext();
        POOL.execute(() -> {
            try {
                long cur = UpdateChecker.versionCode(app);
                File[] fs = UpdateDownloader.dir(app).listFiles();
                if (fs == null) return;
                for (File f : fs) {
                    String n = f.getName();
                    int code = -1;
                    try {
                        code = Integer.parseInt(n.replaceAll("^update-(\\d+)\\.apk(\\.part)?$", "$1"));
                    } catch (Exception ignored) {}
                    if (code <= cur || code < 0) //noinspection ResultOfMethodCallIgnored
                        f.delete();
                }
            } catch (Throwable ignored) {}
        });
    }

    /** 删掉除 keepCode 以外的所有已下载安装包（keepCode = -1 表示全删；正在下载的不动）。 */
    private static void purgeExcept(Context c, int keepCode) {
        try {
            if (state == State.DOWNLOADING) return;
            File[] fs = UpdateDownloader.dir(c).listFiles();
            if (fs == null) return;
            String keep = keepCode > 0 ? "update-" + keepCode + ".apk" : null;
            for (File f : fs) {
                if (f.getName().startsWith("update-") && (keep == null || !f.getName().startsWith(keep))) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void runCheck(Activity host, boolean manual) {
        checking = true;
        notifyListener();
        final Context app = host.getApplicationContext();
        POOL.execute(() -> {
            UpdateChecker.Result r;
            File verified = null;
            try {
                r = UpdateChecker.check(app);
                if (r.info != null) {
                    File cached = new File(UpdateDownloader.dir(app), r.info.fileName());
                    if (cached.isFile()) {
                        if (UpdateVerifier.verify(app, cached, r.info)) verified = cached;
                        else cached.delete();
                    }
                }
            } catch (Throwable e) {
                r = new UpdateChecker.Result(false, null);
            }
            if (r.ok) purgeExcept(app, r.info == null ? -1 : r.info.versionCode);
            final UpdateChecker.Result res = r;
            final File cached = verified;
            MAIN.post(() -> {
                checking = false;
                lastSessionCheckAt = android.os.SystemClock.elapsedRealtime();
                checkFailed = !res.ok;
                try {
                    if (res.ok) {
                        info = res.info;
                        ready = cached;
                        state = cached != null ? State.READY : info != null ? State.AVAILABLE : State.IDLE;
                    }
                    notifyListener();
                    if (!active(host)) return;
                    if (res.info != null) {
                        if (state == State.READY) {
                            if (manual) install(host);
                            else promptReadyOnce(host);
                        } else if (state == State.AVAILABLE && (manual || shouldPrompt(app, info))) {
                            showFound(host);
                        }
                    } else if (manual) {
                        toast(host, res.ok ? "已是最新版本" : "检查失败，请稍后重试");
                    }
                } catch (Throwable ignored) {
                    notifyListener();
                }
            });
        });
    }

    /** 同一版本在本次运行中只自动提示一次。忽略后，手动检查仍可更新。 */
    private static boolean shouldPrompt(Context c, UpdateInfo i) {
        return promptedCode != i.versionCode && !ignored(c, i);
    }

    private static boolean ignored(Context c, UpdateInfo i) {
        return prefs(c).getInt(P_IGNORED, 0) == i.versionCode;
    }

    private static void showFound(Activity host) {
        final UpdateInfo i = info;
        if (i == null || !active(host) || busy()) return;
        String msg = String.format(Locale.US, "%s · %.1f MB", i.versionName, i.size / 1048576.0)
                + (i.notes.isEmpty() ? "" : "\n\n" + i.notes);
        String title = "发现新版本 " + i.versionName;
        UpdateDialog.Btn ignore = new UpdateDialog.Btn("忽略此版", false, () ->
                prefs(host).edit().putInt(P_IGNORED, i.versionCode).apply());
        UpdateDialog.Btn go = new UpdateDialog.Btn("更新", true, () -> {
            startDownload(host, i);
            showProgress(host);
        });
        prompt = new UpdateDialog(host, title, msg, false, true, UpdateManager::clearPrompt,
                new UpdateDialog.Btn("稍后", false, null), ignore, go);
        promptedCode = i.versionCode;
    }

    private static void showProgress(Activity host) {
        final UpdateInfo i = info;
        if (i == null || !active(host)) return;
        if (progressDialog != null && progressDialog.showing()) return;
        progressDialog = new UpdateDialog(host, "正在下载 " + i.versionName, progressText(), true, true,
                () -> { if (progressDialog != null && !progressDialog.showing()) progressDialog = null; },
                new UpdateDialog.Btn("取消", false, UpdateManager::cancelDownload),
                new UpdateDialog.Btn("后台更新", true, () -> toast(host, "已转入后台下载")));
        tickProgress();
    }

    private static void tickProgress() {
        MAIN.removeCallbacks(PROGRESS_TICK);
        UpdateDialog d = progressDialog;
        if (d == null || !d.showing()) return;
        d.setProgress(total > 0 ? (float) done / total : 0f, progressText());
        if (state == State.DOWNLOADING) MAIN.postDelayed(PROGRESS_TICK, 300);
    }

    private static String progressText() {
        return String.format(Locale.US, "%d%% · %.1f / %.1f MB",
                percent(), done / 1048576.0, total / 1048576.0);
    }

    private static int percent() {
        return total > 0 ? (int) Math.min(100, done * 100 / total) : 0;
    }

    private static void promptReadyOnce(Activity host) {
        final UpdateInfo i = info;
        if (readyPrompted || i == null || ready == null || !active(host) || busy() || ignored(host, i)) return;
        readyPrompted = true;
        prompt = new UpdateDialog(host, "新版本已下载", i.versionName + " 已准备好，是否现在安装？", false, true, UpdateManager::clearPrompt,
                new UpdateDialog.Btn("取消", false, null),
                new UpdateDialog.Btn("安装", true, () -> install(host)));
    }

    private static void startDownload(Activity host, UpdateInfo i) {
        if (state != State.AVAILABLE || i != info || !active(host)) return;
        state = State.DOWNLOADING;
        readyPrompted = false;
        notifyListener();
        done = 0;
        total = i.size;
        final Context app = host.getApplicationContext();
        final UpdateDownloader d = new UpdateDownloader();
        downloader = d;
        POOL.execute(() -> {
            File f = null;
            try {
                f = d.download(app, i, (a, t) -> {
                    done = a;
                    total = t;
                });
            } catch (Throwable ignored) {}
            final File out = f;
            MAIN.post(() -> {
                downloader = null;
                try {
                    UpdateDialog pd = progressDialog;
                    boolean foreground = pd != null && pd.showing();
                    if (foreground) pd.dismiss();
                    if (out != null && !d.isCancelled()) {
                        ready = out;
                        state = State.READY;
                        notifyListener();
                        if (foreground && active(host)) {
                            install(host);
                        } else if (active(host)) {
                            toast(host, "新版本已下载，可在设置中安装");
                        }
                    } else {
                        state = State.AVAILABLE;
                        notifyListener();
                        if (active(host) && !d.isCancelled()) toast(host, "下载或校验失败，可在设置中重试");
                    }
                } catch (Throwable ignored) {}
            });
        });
    }

    private static void cancelDownload() {
        UpdateDownloader d = downloader;
        if (d != null) d.cancel();
    }

    private static final int INSTALL_COUNTDOWN = 5;

    private static void install(Activity host) {
        if (!active(host) || busy() || state != State.READY) return;
        File f = ready;
        if (f == null || !f.isFile()) {
            state = State.AVAILABLE;
            notifyListener();
            return;
        }
        final String ver = info != null ? info.versionName : "新版本";
        final boolean[] cancelled = {false};
        final Runnable[] tick = new Runnable[1];
        final UpdateDialog[] dlg = new UpdateDialog[1];
        final Runnable go = () -> {
            if (cancelled[0]) return;
            cancelled[0] = true;
            MAIN.removeCallbacks(tick[0]);
            if (dlg[0] != null) dlg[0].dismiss();
            verifyAndInstall(host, f);
        };
        dlg[0] = new UpdateDialog(host, "即将安装 " + ver, countdownText(INSTALL_COUNTDOWN), true, true,
                () -> {
                    clearPrompt();
                    if (!cancelled[0]) {
                        cancelled[0] = true;
                        MAIN.removeCallbacks(tick[0]);
                    }
                },
                new UpdateDialog.Btn("取消", false, null),
                new UpdateDialog.Btn("立即安装", true, go));
        prompt = dlg[0];
        readyPrompted = true;
        final long start = android.os.SystemClock.uptimeMillis(), totalMs = INSTALL_COUNTDOWN * 1000L;
        tick[0] = new Runnable() {
            @Override public void run() {
                if (cancelled[0]) return;
                if (!active(host) || !dlg[0].showing()) {
                    dlg[0].dismiss();
                    return;
                }
                long el = android.os.SystemClock.uptimeMillis() - start;
                if (el >= totalMs) {
                    go.run();
                    return;
                }
                int left = (int) Math.ceil((totalMs - el) / 1000.0);
                dlg[0].setProgress(el / (float) totalMs, countdownText(left));
                MAIN.postDelayed(this, 100);
            }
        };
        MAIN.post(tick[0]);
    }

    private static String countdownText(int sec) {
        return sec + " 秒后打开系统安装器，请在电视上确认。";
    }

    private static boolean resumePendingInstall(Activity host) {
        File f = UpdateInstaller.pending;
        if (f == null) return false;
        UpdateInstaller.pending = null;
        if (android.os.Build.VERSION.SDK_INT >= 26 && !host.getPackageManager().canRequestPackageInstalls()) {
            toast(host, "未获得安装权限，可稍后在设置中重试");
        } else {
            verifyAndInstall(host, f);
        }
        return true;
    }

    /** 常规、缓存、未知来源授权返回三条路径必须经过同一校验。 */
    private static void verifyAndInstall(Activity host, File file) {
        final UpdateInfo expected = info;
        if (verifying || expected == null || !file.equals(ready) || !active(host)) return;
        verifying = true;
        notifyListener();
        Context app = host.getApplicationContext();
        POOL.execute(() -> {
            boolean valid = UpdateVerifier.verify(app, file, expected);
            MAIN.post(() -> {
                if (!valid) {
                    file.delete();
                    ready = null;
                    state = State.AVAILABLE;
                    if (active(host)) toast(host, "安装包校验失败，请重新下载");
                } else if (active(host)) {
                    UpdateInstaller.Launch launched = UpdateInstaller.installVerified(host, file);
                    if (launched == UpdateInstaller.Launch.SESSION) {
                        POOL.execute(() -> {
                            boolean sent = UpdateInstaller.sessionInstall(app, file);
                            if (sent) UpdateRelaunchReceiver.arm(app);
                            MAIN.post(() -> {
                                verifying = false;
                                notifyListener();
                                if (!sent && active(host)) toast(host, "无法调起系统安装器，请检查安装权限");
                            });
                        });
                        return;
                    }
                    if (launched == UpdateInstaller.Launch.SYSTEM) {
                        UpdateRelaunchReceiver.arm(app);
                    } else if (launched == UpdateInstaller.Launch.FAILED) {
                        toast(host, "无法调起系统安装器，请检查安装权限");
                    }
                }
                verifying = false;
                notifyListener();
            });
        });
    }

    private static void toast(Activity host, String s) {
        try {
            FrameLayout content = host.findViewById(android.R.id.content);
            if (content != null) Ui.notice(content, s);
            else Toast.makeText(host, s, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {}
    }
}
