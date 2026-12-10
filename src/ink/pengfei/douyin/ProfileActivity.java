package ink.pengfei.douyin;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.FocusFinder;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import ink.pengfei.douyin.model.Aweme;
import ink.pengfei.douyin.model.MixInfo;
import ink.pengfei.douyin.model.UserProfile;
import ink.pengfei.douyin.net.DouyinApi;
import ink.pengfei.douyin.ui.IconView;
import ink.pengfei.douyin.ui.Ui;
import ink.pengfei.douyin.ui.VideoPage;
import ink.pengfei.douyin.ui.widget.CardGrid;
import ink.pengfei.douyin.ui.widget.FocusScrollView;
import ink.pengfei.douyin.ui.widget.RoundFrame;
import ink.pengfei.douyin.ui.widget.TvDialog;
import ink.pengfei.douyin.util.Async;
import ink.pengfei.douyin.util.Images;
import ink.pengfei.douyin.util.Theme;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 作者主页：
 * 1. 支持「作品」与「合集专辑」双分区切换及合集内剧集选集/正倒序连播；
 * 2. 支持作品列表三种排序（最新发布 / 正序追更连播 / 最多点赞）；
 * 3. 支持高亮标记并一键定位刚刚观看（或上次观看）的视频及所属合集续集。
 */
public class ProfileActivity extends Activity {
    private static final int TAB_WORKS = 0;
    private static final int TAB_MIXES = 1;

    private static final int SORT_NEWEST = 0;
    private static final int SORT_OLDEST = 1;
    private static final int SORT_MOST_LIKED = 2;
    private static final String[] SORT_SHORT_LABELS = {"最新发布", "正序追更", "最多点赞"};
    private static final String[] SORT_DIALOG_LABELS = {
            "最新发布（默认倒序）",
            "正序追更（从早到晚连播续集）",
            "最多点赞（热门作品优先）"
    };

    private static final int MIX_PAGE_SIZE = 20;
    private static final int BADGE_WATCHED_BG = 0xFFC6ED92;
    private static final int BADGE_WATCHED_FG = 0xFF121F09;
    private static final int BADGE_TOP_BG = 0xE6FE2C55;
    private static final int BADGE_TOP_FG = 0xFFFFFFFF;

    private static Aweme handoffSource;

    private FrameLayout rootView;
    private FrameLayout content;
    private FocusScrollView scrollView;
    private LinearLayout pageCol;
    private View backRef;
    private LinearLayout mixQuickBanner;
    private TextView mixQuickTitle;
    private TextView mixQuickAction;
    private IconView mixQuickIcon;
    private LinearLayout toolbarRow;
    private FrameLayout tabWorks;
    private TextView tabWorksLabel;
    private View tabWorksLine;
    private FrameLayout tabMixes;
    private TextView tabMixesLabel;
    private View tabMixesLine;
    private ProgressBar toolbarSpinner;
    private TextView toolbarStatusText;
    private LinearLayout toolbarActions;
    private TextView sortBtn;
    private TextView locateBtn;
    private TextView allMixesBtn;
    private TextView mixRangeBtn;
    private TextView mixOrderBtn;
    private TextView mixLocateBtn;
    private LinearLayout mixDetailHeader;
    private FrameLayout contentHost;
    private CardGrid activeGrid;
    private TextView sortMoreBtn;

    private String secUid;
    private String fallbackName;
    private String fallbackAvatar;
    private UserProfile userProfile;

    // 刚刚观看 / 上次观看上下文
    private String targetAwemeId = "";
    private long targetCreateTime;
    private String targetMixId = "";
    private String targetMixName = "";
    private int targetMixEpisode;
    private int targetMixTotal;
    private boolean targetIsFromHistory;

    // 作品列表与排序状态
    private int activeTab = TAB_WORKS;
    private int sortMode = SORT_NEWEST;
    private final List<Aweme> posts = new ArrayList<>();
    private final List<Aweme> displayPosts = new ArrayList<>();
    private long nextCursor;
    private boolean hasMorePosts;
    private boolean loadingMorePosts;
    private boolean sortBatchLoading;
    private int sortBatchGen;
    private boolean locatingInProgress;
    private int locateGen;

    // 合集专辑列表与合集内剧集状态
    private final List<MixInfo> mixes = new ArrayList<>();
    private long nextMixListCursor;
    private boolean hasMoreMixList;
    private boolean mixListLoaded;
    private boolean mixListLoading;
    private boolean mixListFailed;

    private MixInfo selectedMix;
    private final List<Aweme> mixEpisodes = new ArrayList<>();
    private boolean mixAscending = true;
    private long mixWindowStart;
    private long nextMixEpisodeCursor;
    private boolean hasMoreMixEpisodes;
    private long reverseNextEndOffset;
    private boolean mixEpisodesLoading;
    private boolean mixEpisodesFailed;
    private int mixDetailGen;
    private String lastOpenedMixId = "";

    private boolean openedPlayerFromProfile;
    private boolean backDown;

    public static void open(Context c, Aweme source) {
        if (c == null || source == null || source.authorSecUid == null || source.authorSecUid.isEmpty()) {
            return;
        }
        boolean hasVideo = source.id != null && !source.id.isEmpty();
        handoffSource = hasVideo ? source : null;
        Intent i = new Intent(c, ProfileActivity.class);
        i.putExtra("secUid", source.authorSecUid);
        i.putExtra("name", source.authorName == null ? "" : source.authorName);
        i.putExtra("avatar", source.authorAvatar == null ? "" : source.authorAvatar);
        if (hasVideo) {
            i.putExtra("sourceAwemeId", source.id);
            i.putExtra("sourceCreateTime", source.createTime);
            i.putExtra("sourceMixId", source.mixId == null ? "" : source.mixId);
            i.putExtra("sourceMixName", source.mixName == null ? "" : source.mixName);
            i.putExtra("sourceMixEpisode", source.mixCurrentEpisode);
            i.putExtra("sourceMixTotal", source.mixTotalEpisodes);
        }
        c.startActivity(i);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!App.get().api().loggedIn()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        Theme.applyWindow(this);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Ui.BG));
        Intent in = getIntent();
        secUid = in.getStringExtra("secUid");
        fallbackName = in.getStringExtra("name");
        fallbackAvatar = in.getStringExtra("avatar");
        if (secUid == null || secUid.isEmpty()) {
            finish();
            return;
        }

        Aweme handoff = handoffSource;
        handoffSource = null;
        targetAwemeId = nonNull(in.getStringExtra("sourceAwemeId"));
        targetCreateTime = in.getLongExtra("sourceCreateTime", 0L);
        targetMixId = nonNull(in.getStringExtra("sourceMixId"));
        targetMixName = nonNull(in.getStringExtra("sourceMixName"));
        targetMixEpisode = in.getIntExtra("sourceMixEpisode", 0);
        targetMixTotal = in.getIntExtra("sourceMixTotal", 0);
        if (handoff != null && handoff.id.equals(targetAwemeId)) {
            absorbAwemeContext(handoff);
        }
        if (targetAwemeId.isEmpty()) {
            for (Aweme recent : App.get().store().recent()) {
                if (recent != null && secUid.equals(recent.authorSecUid) && !recent.id.isEmpty()) {
                    targetIsFromHistory = true;
                    targetAwemeId = recent.id;
                    absorbAwemeContext(recent);
                    break;
                }
            }
        }

        rootView = new FrameLayout(this);
        rootView.setBackgroundColor(Ui.BG);
        content = new FrameLayout(this);
        rootView.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(rootView);
        showSkeleton();
        loadInitial();
    }

    private void absorbAwemeContext(Aweme a) {
        if (a == null) return;
        if (a.createTime > 0L) targetCreateTime = a.createTime;
        if (a.mixId != null && !a.mixId.isEmpty()) {
            targetMixId = a.mixId;
            if (a.mixName != null && !a.mixName.isEmpty()) targetMixName = a.mixName;
            if (a.mixCurrentEpisode > 0) targetMixEpisode = a.mixCurrentEpisode;
            if (a.mixTotalEpisodes > 0) targetMixTotal = a.mixTotalEpisodes;
        }
    }

    private void showSkeleton() {
        content.removeAllViews();
        LinearLayout page = Ui.column(this);
        Ui.padding(page, 48, 22, 48, 30);
        page.addView(Ui.skeletonProfileHeader(this), Ui.margin(-1, -2, 0, 0, 0, Ui.dp(this, 20)));
        page.addView(Ui.pulse(Ui.skeletonBlock(this, 220, 34, 17)),
                Ui.margin(Ui.dp(this, 220), Ui.dp(this, 34), 0, 0, 0, Ui.dp(this, 16)));
        page.addView(Ui.skeletonGrid(this, 7, 2));
        content.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void loadInitial() {
        final String wantTargetId = targetAwemeId;
        final boolean needTargetEnrich = !wantTargetId.isEmpty()
                && (targetCreateTime <= 0L || targetMixId.isEmpty());
        Async.run(() -> {
            DouyinApi api = App.get().api();
            UserProfile p = null;
            try { p = api.profile(secUid); } catch (Exception ignored) {}
            DouyinApi.AwemePage postPage = null;
            try { postPage = api.postPage(secUid, 0); } catch (Exception ignored) {}
            DouyinApi.MixListPage mixPage = null;
            try { mixPage = api.mixListPage(secUid, 0, 16); } catch (Exception ignored) {}

            Aweme enrichedTarget = null;
            if (!wantTargetId.isEmpty() && postPage != null) {
                for (Aweme item : postPage.items) {
                    if (wantTargetId.equals(item.id)) {
                        enrichedTarget = item;
                        break;
                    }
                }
            }
            if (enrichedTarget == null && needTargetEnrich) {
                try { enrichedTarget = api.detail(wantTargetId); } catch (Exception ignored) {}
            }
            return new Object[]{p, postPage, mixPage, enrichedTarget};
        }, (value, error) -> {
            if (isFinishing() || isDestroyed()) return;
            userProfile = value == null ? null : (UserProfile) value[0];
            DouyinApi.AwemePage page = value == null ? null : (DouyinApi.AwemePage) value[1];
            DouyinApi.MixListPage mixPage = value == null ? null : (DouyinApi.MixListPage) value[2];
            Aweme enriched = value == null ? null : (Aweme) value[3];

            if (enriched != null && (enriched.authorSecUid.isEmpty() || secUid.equals(enriched.authorSecUid))) {
                absorbAwemeContext(enriched);
            }

            posts.clear();
            if (page != null) {
                Set<String> seen = new HashSet<>();
                for (Aweme a : page.items) {
                    if (seen.add(a.id)) {
                        posts.add(a);
                        if (a.id.equals(targetAwemeId)) absorbAwemeContext(a);
                    }
                }
                nextCursor = page.nextCursor;
                hasMorePosts = page.hasMore && page.nextCursor > 0;
            } else {
                nextCursor = 0;
                hasMorePosts = false;
            }

            mixes.clear();
            if (mixPage != null) {
                mixListLoaded = true;
                mixListFailed = false;
                mixes.addAll(mixPage.items);
                nextMixListCursor = mixPage.nextCursor;
                hasMoreMixList = mixPage.hasMore;
                syncMixMetaFromList();
            } else {
                mixListLoaded = false;
                mixListFailed = false;
                nextMixListCursor = 0;
                hasMoreMixList = false;
            }

            if (userProfile == null && posts.isEmpty() && mixes.isEmpty()) {
                showErrorPage();
                return;
            }
            buildShellAndRender();
        });
    }

    private void syncMixMetaFromList() {
        if (targetMixId.isEmpty()) return;
        for (MixInfo m : mixes) {
            if (targetMixId.equals(m.mixId)) {
                if (targetMixName.isEmpty() && !m.mixName.isEmpty()) targetMixName = m.mixName;
                if (m.updatedToEpisode > 0) targetMixTotal = Math.max(targetMixTotal, m.updatedToEpisode);
                break;
            }
        }
    }

    private void showErrorPage() {
        content.removeAllViews();
        LinearLayout box = Ui.column(this);
        box.setGravity(Gravity.CENTER);
        TextView t = Ui.bold(this, "主页加载失败", 24, Ui.TEXT);
        t.setGravity(Gravity.CENTER);
        TextView s = Ui.text(this, "网络波动或作者设置了隐私限制", 14, Ui.TEXT_3, false);
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 20));
        LinearLayout btns = Ui.row(this);
        btns.setGravity(Gravity.CENTER);
        TextView retry = Ui.action(this, "重试", IconView.REFRESH, false);
        retry.setOnClickListener(v -> { showSkeleton(); loadInitial(); });
        TextView back = Ui.action(this, "返回", IconView.BACK, false);
        back.setOnClickListener(v -> finish());
        btns.addView(retry, Ui.lp(Ui.dp(this, 148), Ui.dp(this, 46)));
        btns.addView(back, Ui.margin(Ui.dp(this, 132), Ui.dp(this, 46), Ui.dp(this, 14), 0, 0, 0));
        box.addView(t);
        box.addView(s);
        box.addView(btns);
        content.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        retry.requestFocus();
    }

    // ---------------------------------------------------------------- UI Shell

    private void buildShellAndRender() {
        content.removeAllViews();
        scrollView = new FocusScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);

        pageCol = Ui.column(this);
        pageCol.setClipChildren(false);
        pageCol.setClipToPadding(false);
        pageCol.setPadding(Ui.dp(this, 48), Ui.dp(this, 22), Ui.dp(this, 48), Ui.dp(this, 40));
        scrollView.addView(pageCol, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Ui.enter(pageCol, 0, 12, 200);

        // 1. 紧凑作者资料头 + 右侧返回按钮
        pageCol.addView(buildProfileHeader(userProfile), Ui.margin(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                0, 0, 0, Ui.dp(this, 14)));

        // 2. 所属合集一键追更横幅（当前观看作品属于某合集时自动出现）
        mixQuickBanner = buildMixQuickBanner();
        pageCol.addView(mixQuickBanner, Ui.margin(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                0, 0, 0, Ui.dp(this, 14)));
        refreshMixQuickBanner();

        // 3. 分区标签（作品 / 合集专辑）+ 状态提示 + 右侧工具栏（排序 / 定位 / 选集）
        toolbarRow = Ui.row(this);
        toolbarRow.setGravity(Gravity.CENTER_VERTICAL);
        toolbarRow.setClipChildren(false);
        toolbarRow.setClipToPadding(false);

        tabWorks = buildSectionTab(TAB_WORKS);
        tabMixes = buildSectionTab(TAB_MIXES);
        toolbarRow.addView(tabWorks, Ui.margin(-2, Ui.dp(this, 38), 0, 0, Ui.dp(this, 10), 0));
        toolbarRow.addView(tabMixes, Ui.margin(-2, Ui.dp(this, 38), 0, 0, Ui.dp(this, 14), 0));

        toolbarSpinner = new ProgressBar(this);
        toolbarSpinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Ui.PRIMARY));
        toolbarSpinner.setVisibility(View.GONE);
        toolbarRow.addView(toolbarSpinner, Ui.margin(Ui.dp(this, 18), Ui.dp(this, 18), 0, 0, Ui.dp(this, 8), 0));

        toolbarStatusText = Ui.text(this, "", 12.5f, Ui.TEXT_3, false);
        toolbarStatusText.setSingleLine(true);
        toolbarStatusText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        toolbarRow.addView(toolbarStatusText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        toolbarActions = Ui.row(this);
        toolbarActions.setGravity(Gravity.CENTER_VERTICAL);
        toolbarActions.setClipChildren(false);
        toolbarActions.setClipToPadding(false);
        toolbarRow.addView(toolbarActions, Ui.lp(-2, -2));

        pageCol.addView(toolbarRow, Ui.margin(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                0, 0, 0, Ui.dp(this, 14)));

        // 4. 合集剧集详情头部说明栏（仅打开某个合集时显示）
        mixDetailHeader = Ui.row(this);
        mixDetailHeader.setGravity(Gravity.CENTER_VERTICAL);
        mixDetailHeader.setBackground(Ui.roundStroke(this, Ui.SURFACE, 14, Ui.SEPARATOR, 1));
        Ui.padding(mixDetailHeader, 18, 12, 18, 12);
        mixDetailHeader.setVisibility(View.GONE);
        pageCol.addView(mixDetailHeader, Ui.margin(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                0, 0, 0, Ui.dp(this, 14)));

        // 5. 主内容区
        contentHost = new FrameLayout(this);
        contentHost.setClipChildren(false);
        contentHost.setClipToPadding(false);
        pageCol.addView(contentHost, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        content.addView(scrollView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        renderActiveSection(false);
        if (hasMorePosts && posts.size() <= 18) {
            loadMorePostsSilently();
        }
        applyInitialEntryFocus();
    }

    private LinearLayout buildProfileHeader(UserProfile p) {
        LinearLayout header = Ui.row(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackground(Ui.roundStroke(this, Ui.SURFACE, 18, Ui.SEPARATOR, 1));
        Ui.padding(header, 22, 16, 22, 16);

        String nick = p != null && p.nickname != null && !p.nickname.isEmpty()
                ? p.nickname : (fallbackName == null || fallbackName.isEmpty() ? "抖音作者" : fallbackName);
        RoundFrame avatarFrame = RoundFrame.circle(this);
        avatarFrame.setBackgroundColor(Ui.PRIMARY);
        String initialText = nick.isEmpty() ? "抖" : nick.substring(0, nick.offsetByCodePoints(0, 1));
        TextView initial = Ui.bold(this, initialText, 24, Ui.ON_ACCENT);
        initial.setGravity(Gravity.CENTER);
        avatarFrame.addView(initial, new FrameLayout.LayoutParams(-1, -1));
        ImageView avatar = new ImageView(this);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatarFrame.addView(avatar, new FrameLayout.LayoutParams(-1, -1));
        String avatarUrl = p != null && p.avatar != null && !p.avatar.isEmpty()
                ? p.avatar : (!nonNull(fallbackAvatar).isEmpty() ? fallbackAvatar
                : (posts.isEmpty() ? "" : posts.get(0).authorAvatar));
        if (avatarUrl != null && !avatarUrl.isEmpty()) {
            Images.load(avatarUrl, avatar, Ui.dp(this, 68), 0);
        }
        header.addView(avatarFrame, Ui.lp(Ui.dp(this, 68), Ui.dp(this, 68)));

        LinearLayout text = Ui.column(this);
        Ui.padding(text, 18, 0, 14, 0);
        TextView name = Ui.ellipsis(this, nick, 21, Ui.TEXT, 1);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        String sig = p != null && p.signature != null && !p.signature.trim().isEmpty()
                ? p.signature.replace('\n', ' ').trim() : "这个人很神秘，什么都没有留下";
        TextView signature = Ui.ellipsis(this, sig, 12.5f, Ui.TEXT_3, 1);
        signature.setSingleLine(true);
        text.addView(name);
        text.addView(signature, Ui.margin(-1, -2, 0, Ui.dp(this, 5), 0, 0));
        header.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout stats = Ui.row(this);
        stats.setGravity(Gravity.CENTER_VERTICAL);
        long followers = p != null ? p.followers : 0;
        long likes = p != null ? p.likes : 0;
        long worksCount = totalWorksCount();
        int mixTotal = totalMixCount();
        addStat(stats, Ui.count(followers), "粉丝");
        addStat(stats, Ui.count(likes), "获赞");
        addStat(stats, Ui.count(worksCount), "作品");
        if (mixTotal > 0) {
            addStat(stats, String.valueOf(mixTotal), "合集");
        }
        header.addView(stats, Ui.margin(-2, -2, 0, 0, Ui.dp(this, 10), 0));

        TextView back = Ui.action(this, "返回", IconView.BACK, false);
        back.setMinHeight(Ui.dp(this, 40));
        Ui.padding(back, 16, 0, 18, 0);
        back.setId(View.generateViewId());
        back.setOnClickListener(v -> handleBackAction());
        header.addView(back, Ui.lp(-2, Ui.dp(this, 40)));
        backRef = back;
        return header;
    }

    private LinearLayout buildMixQuickBanner() {
        final LinearLayout bar = Ui.row(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setFocusable(true);
        bar.setClickable(true);
        if (android.os.Build.VERSION.SDK_INT >= 26) bar.setDefaultFocusHighlightEnabled(false);
        Ui.padding(bar, 18, 10, 18, 10);

        mixQuickIcon = new IconView(this, IconView.EPISODES, 18);
        bar.addView(mixQuickIcon, Ui.margin(Ui.dp(this, 18), Ui.dp(this, 18), 0, 0, Ui.dp(this, 10), 0));

        mixQuickTitle = Ui.text(this, "", 13.5f, Ui.TEXT, true);
        mixQuickTitle.setSingleLine(true);
        mixQuickTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(mixQuickTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        mixQuickAction = Ui.text(this, "打开合集看续集 →", 13f, Ui.ACCENT_TEXT, true);
        mixQuickAction.setSingleLine(true);
        bar.addView(mixQuickAction, Ui.margin(-2, -2, Ui.dp(this, 14), 0, 0, 0));

        final Runnable paint = () -> {
            boolean f = bar.hasFocus();
            bar.setBackground(f
                    ? Ui.round(this, Ui.FOCUS_FILL, 14)
                    : Ui.roundStroke(this, Ui.TINT_PRIMARY, 14, Ui.PRIMARY_DIM, 1));
            mixQuickIcon.setColor(f ? Ui.ON_FOCUS : Ui.ACCENT_TEXT);
            mixQuickTitle.setTextColor(f ? Ui.ON_FOCUS : Ui.TEXT);
            mixQuickAction.setTextColor(f ? Ui.ON_FOCUS : Ui.ACCENT_TEXT);
        };
        bar.setOnFocusChangeListener((v, has) -> paint.run());
        bar.setOnClickListener(v -> openTargetMixForSequel());
        paint.run();
        return bar;
    }

    private void refreshMixQuickBanner() {
        if (mixQuickBanner == null) return;
        boolean show = !targetMixId.isEmpty()
                && !(activeTab == TAB_MIXES && selectedMix != null && targetMixId.equals(selectedMix.mixId));
        if (!show) {
            mixQuickBanner.setVisibility(View.GONE);
            return;
        }
        String name = targetMixName.isEmpty() ? "当前连载合集" : targetMixName;
        StringBuilder sb = new StringBuilder();
        sb.append(targetIsFromHistory ? "上次观看所属合集：《" : "刚刚观看所属合集：《").append(name).append("》");
        if (targetMixEpisode > 0) {
            sb.append(" · 第 ").append(targetMixEpisode);
            if (targetMixTotal > 0) sb.append('/').append(targetMixTotal);
            sb.append(" 集");
        } else if (targetMixTotal > 0) {
            sb.append(" · 更新至 ").append(targetMixTotal).append(" 集");
        }
        mixQuickTitle.setText(sb.toString());
        mixQuickBanner.setVisibility(View.VISIBLE);
    }

    private FrameLayout buildSectionTab(final int tabIndex) {
        FrameLayout tab = new FrameLayout(this);
        tab.setId(View.generateViewId());
        tab.setFocusable(true);
        tab.setClickable(true);
        tab.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (android.os.Build.VERSION.SDK_INT >= 26) tab.setDefaultFocusHighlightEnabled(false);
        Ui.padding(tab, 18, 0, 18, 0);

        TextView label = Ui.text(this, "", 15, Ui.TEXT_2, false);
        label.setSingleLine(true);
        label.setGravity(Gravity.CENTER);
        tab.addView(label, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        View line = new View(this);
        FrameLayout.LayoutParams lpLine = new FrameLayout.LayoutParams(
                Ui.dp(this, 22), Ui.dp(this, 3), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lpLine.bottomMargin = Ui.dp(this, 2);
        tab.addView(line, lpLine);

        if (tabIndex == TAB_WORKS) {
            tabWorksLabel = label;
            tabWorksLine = line;
        } else {
            tabMixesLabel = label;
            tabMixesLine = line;
        }

        tab.setOnFocusChangeListener((v, has) -> paintSectionTabs());
        tab.setOnClickListener(v -> {
            if (tabIndex == TAB_MIXES && activeTab == TAB_MIXES && selectedMix != null) {
                closeMixDetail(false);
                v.requestFocus();
                return;
            }
            selectSectionTab(tabIndex, false);
            v.requestFocus();
        });
        return tab;
    }

    private void paintSectionTabs() {
        if (tabWorks == null || tabMixes == null) return;
        long wCount = totalWorksCount();
        int mCount = totalMixCount();
        tabWorksLabel.setText(wCount > 0 ? ("作品 · " + Ui.count(wCount)) : "作品");
        tabMixesLabel.setText(mCount > 0 ? ("合集专辑 · " + mCount) : "合集专辑");

        FrameLayout[] tabs = {tabWorks, tabMixes};
        TextView[] labels = {tabWorksLabel, tabMixesLabel};
        View[] lines = {tabWorksLine, tabMixesLine};
        for (int i = 0; i < tabs.length; i++) {
            boolean focused = tabs[i].hasFocus();
            boolean active = activeTab == i;
            if (focused) {
                tabs[i].setBackground(Ui.pill(this, Ui.FOCUS_FILL));
                labels[i].setTextColor(Ui.ON_FOCUS);
                labels[i].setTypeface(Typeface.defaultFromStyle(Typeface.BOLD));
                lines[i].setVisibility(View.INVISIBLE);
            } else {
                tabs[i].setBackground(null);
                labels[i].setTextColor(active ? Ui.ACCENT_TEXT : Ui.TEXT_3);
                labels[i].setTypeface(Typeface.defaultFromStyle(active ? Typeface.BOLD : Typeface.NORMAL));
                lines[i].setBackground(Ui.round(this, Ui.ACCENT_TEXT, 2));
                lines[i].setVisibility(active ? View.VISIBLE : View.INVISIBLE);
            }
        }
    }

    private TextView makeToolbarAction(String text, int iconType, View.OnClickListener click) {
        TextView btn = Ui.action(this, text, iconType, false);
        btn.setMinHeight(Ui.dp(this, 38));
        btn.setTextSize(13.5f);
        Ui.padding(btn, 15, 0, 16, 0);
        btn.setOnClickListener(click);
        return btn;
    }

    private void rebuildToolbarActions() {
        if (toolbarActions == null) return;
        toolbarActions.removeAllViews();
        sortBtn = null;
        locateBtn = null;
        allMixesBtn = null;
        mixRangeBtn = null;
        mixOrderBtn = null;
        mixLocateBtn = null;

        if (activeTab == TAB_WORKS) {
            sortBtn = makeToolbarAction("排序：" + SORT_SHORT_LABELS[sortMode],
                    IconView.SLIDERS, v -> openSortDialog());
            toolbarActions.addView(sortBtn, Ui.lp(-2, Ui.dp(this, 38)));

            if (!targetAwemeId.isEmpty()) {
                String locLabel = locatingInProgress ? "停止定位"
                        : (targetIsFromHistory ? "定位上次观看" : "定位刚看");
                locateBtn = makeToolbarAction(locLabel, IconView.LOCATE, v -> {
                    if (locatingInProgress) {
                        cancelLocateTask("已取消定位");
                    } else {
                        locateTargetInWorks();
                    }
                });
                toolbarActions.addView(locateBtn, Ui.margin(-2, Ui.dp(this, 38), Ui.dp(this, 10), 0, 0, 0));
            }
        } else if (activeTab == TAB_MIXES && selectedMix != null) {
            allMixesBtn = makeToolbarAction("全部合集", IconView.BACK, v -> closeMixDetail(true));
            toolbarActions.addView(allMixesBtn, Ui.lp(-2, Ui.dp(this, 38)));

            int totalEp = selectedMixTotalEpisodes();
            if (mixAscending && totalEp > MIX_PAGE_SIZE) {
                mixRangeBtn = makeToolbarAction(currentMixRangeLabel(totalEp),
                        IconView.EPISODES, v -> openMixRangeDialog());
                toolbarActions.addView(mixRangeBtn, Ui.margin(-2, Ui.dp(this, 38), Ui.dp(this, 10), 0, 0, 0));
            }

            mixOrderBtn = makeToolbarAction(mixAscending ? "正序连播" : "最新集起",
                    IconView.SLIDERS, v -> openMixOrderDialog());
            toolbarActions.addView(mixOrderBtn, Ui.margin(-2, Ui.dp(this, 38), Ui.dp(this, 10), 0, 0, 0));

            if (!targetAwemeId.isEmpty() && selectedMix.mixId.equals(targetMixId)) {
                String label = targetMixEpisode > 0 ? ("定位第" + targetMixEpisode + "集") : "定位刚看";
                mixLocateBtn = makeToolbarAction(label, IconView.LOCATE, v -> locateTargetInMix());
                toolbarActions.addView(mixLocateBtn, Ui.margin(-2, Ui.dp(this, 38), Ui.dp(this, 10), 0, 0, 0));
            }
        }
        updateToolbarStatus();
    }

    private void updateToolbarStatus() {
        if (toolbarStatusText == null || toolbarSpinner == null) return;
        if (locatingInProgress) {
            toolbarSpinner.setVisibility(View.VISIBLE);
            toolbarStatusText.setText("正在检索定位（已加载 " + posts.size() + " 条）…");
            return;
        }
        if (sortBatchLoading) {
            toolbarSpinner.setVisibility(View.VISIBLE);
            toolbarStatusText.setText("正在加载更多作品参与排序（" + posts.size() + " 条）…");
            return;
        }
        if (activeTab == TAB_MIXES && (mixListLoading || mixEpisodesLoading)) {
            toolbarSpinner.setVisibility(View.VISIBLE);
            toolbarStatusText.setText(selectedMix != null ? "正在加载剧集…" : "正在加载合集…");
            return;
        }
        toolbarSpinner.setVisibility(View.GONE);
        if (activeTab == TAB_WORKS) {
            if (posts.isEmpty()) {
                toolbarStatusText.setText("");
            } else if (sortMode == SORT_NEWEST) {
                toolbarStatusText.setText("已加载 " + posts.size() + (hasMorePosts ? "+" : "") + " 个作品");
            } else {
                toolbarStatusText.setText("当前按「" + SORT_SHORT_LABELS[sortMode] + "」排列已加载的 "
                        + posts.size() + " 个作品");
            }
        } else if (selectedMix == null) {
            int mc = totalMixCount();
            toolbarStatusText.setText(mc > 0 ? ("共 " + mc + " 个合集专辑") : "");
        } else {
            int total = selectedMixTotalEpisodes();
            toolbarStatusText.setText(total > 0
                    ? ("已加载 " + mixEpisodes.size() + " / " + total + " 集")
                    : ("已加载 " + mixEpisodes.size() + " 集"));
        }
    }

    private void applyInitialEntryFocus() {
        if (!targetAwemeId.isEmpty() && activeGrid != null) {
            final int idx = activeGrid.indexOfId(targetAwemeId);
            if (idx >= 0) {
                activeGrid.post(() -> activeGrid.focusIndex(idx));
                return;
            }
        }
        if (!targetMixId.isEmpty() && !targetIsFromHistory
                && mixQuickBanner != null && mixQuickBanner.getVisibility() == View.VISIBLE) {
            mixQuickBanner.post(mixQuickBanner::requestFocus);
            return;
        }
        if (!targetAwemeId.isEmpty() && !targetIsFromHistory && locateBtn != null) {
            locateBtn.post(locateBtn::requestFocus);
            return;
        }
        if (activeGrid != null && !activeGrid.items().isEmpty()) {
            activeGrid.post(activeGrid::focusFirst);
        } else if (backRef != null) {
            backRef.requestFocus();
        }
    }

    private void selectSectionTab(int tabIndex, boolean focusFirstContent) {
        if (activeTab != tabIndex) {
            cancelLocateTask(null);
            activeTab = tabIndex;
        }
        if (tabIndex == TAB_MIXES && !mixListLoaded && !mixListLoading) {
            loadMixList(false);
        }
        renderActiveSection(focusFirstContent);
    }

    // ---------------------------------------------------------------- Works Section & Sorting

    private void renderActiveSection(boolean focusFirstContent) {
        if (contentHost == null) return;
        paintSectionTabs();
        refreshMixQuickBanner();
        rebuildToolbarActions();
        contentHost.removeAllViews();
        activeGrid = null;
        sortMoreBtn = null;

        if (activeTab == TAB_WORKS) {
            mixDetailHeader.setVisibility(View.GONE);
            renderWorksSection(focusFirstContent);
        } else {
            if (selectedMix == null) {
                mixDetailHeader.setVisibility(View.GONE);
                renderMixListSection(focusFirstContent);
            } else {
                renderMixEpisodesSection(focusFirstContent);
            }
        }
    }

    private void rebuildDisplayPosts() {
        displayPosts.clear();
        displayPosts.addAll(posts);
        if (sortMode == SORT_OLDEST) {
            Collections.sort(displayPosts, (a, b) -> {
                long ta = normalizeCreateTimeMs(a.createTime);
                long tb = normalizeCreateTimeMs(b.createTime);
                if (ta != tb) {
                    if (ta <= 0L) return 1;
                    if (tb <= 0L) return -1;
                    return Long.compare(ta, tb);
                }
                return compareAwemeId(a.id, b.id);
            });
        } else if (sortMode == SORT_MOST_LIKED) {
            Collections.sort(displayPosts, (a, b) -> {
                int cmp = Long.compare(b.diggCount, a.diggCount);
                if (cmp != 0) return cmp;
                return compareAwemeId(b.id, a.id);
            });
        }
    }

    private void renderWorksSection(boolean focusFirstContent) {
        rebuildDisplayPosts();
        updateToolbarStatus();
        if (displayPosts.isEmpty()) {
            contentHost.addView(buildEmptyBox("暂无可播放的作品", "作者可能设置了隐私限制，或还在审核中。"));
            return;
        }
        LinearLayout box = Ui.column(this);
        box.setClipChildren(false);
        box.setClipToPadding(false);

        final CardGrid grid = new CardGrid(this);
        grid.setId(View.generateViewId());
        grid.setData(buildWorkCards(displayPosts, 0));
        grid.setOnPick(card -> {
            int pos = (Integer) card.payload;
            if (pos < 0 || pos >= displayPosts.size()) return;
            openWorksPlayer(pos);
        });
        if (sortMode == SORT_NEWEST) {
            grid.setOnNearEnd(this::loadMorePostsSilently);
        } else {
            grid.setAutoBatch(true);
        }
        activeGrid = grid;
        box.addView(grid, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (sortMode != SORT_NEWEST && hasMorePosts) {
            String moreLabel = sortBatchLoading ? "正在拉取更多历史作品…"
                    : ("继续加载更早作品参与排序（已加载 " + posts.size() + " / " + Ui.count(totalWorksCount()) + "）");
            sortMoreBtn = Ui.action(this, moreLabel, IconView.REFRESH, false);
            sortMoreBtn.setOnClickListener(v -> prefetchMoreForSort(5, true));
            box.addView(sortMoreBtn, Ui.margin(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 44),
                    0, Ui.dp(this, 10), 0, 0));
        }

        contentHost.addView(box, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (focusFirstContent) {
            grid.post(() -> {
                if (!targetAwemeId.isEmpty() && grid.focusById(targetAwemeId)) return;
                grid.focusFirst();
            });
        }
    }

    private List<CardGrid.Card> buildWorkCards(List<Aweme> source, int from) {
        List<CardGrid.Card> cards = new ArrayList<>();
        for (int i = from; i < source.size(); i++) {
            Aweme a = source.get(i);
            String dur = a.durationMs > 0 ? VideoPage.fmt(a.durationMs) : "";
            String title = workTitle(a);
            CardGrid.Card card = new CardGrid.Card(a.id, a.cover, title, dur);
            boolean isWatched = !targetAwemeId.isEmpty() && targetAwemeId.equals(a.id);
            if (isWatched) {
                card.topBadge = targetIsFromHistory ? "上次观看" : "刚刚观看";
                card.topBadgeBg = BADGE_WATCHED_BG;
                card.topBadgeFg = BADGE_WATCHED_FG;
            } else if (a.isTop && sortMode == SORT_NEWEST) {
                card.topBadge = "置顶";
                card.topBadgeBg = BADGE_TOP_BG;
                card.topBadgeFg = BADGE_TOP_FG;
            } else if (a.mixCurrentEpisode > 0) {
                card.topBadge = "合集·第" + a.mixCurrentEpisode + "集";
            } else if (a.diggCount > 0) {
                card.topBadge = "♥ " + Ui.count(a.diggCount);
            }
            card.subtitle = workSubtitle(a, isWatched || (a.isTop && sortMode == SORT_NEWEST) || a.mixCurrentEpisode > 0);
            card.payload = i;
            cards.add(card);
        }
        return cards;
    }

    private static String workTitle(Aweme a) {
        if (a == null) return "抖音作品";
        String d = a.desc == null ? "" : a.desc.trim();
        if (!d.isEmpty()) return d;
        if (a.mixName != null && !a.mixName.isEmpty()) {
            return a.mixCurrentEpisode > 0
                    ? ("第 " + a.mixCurrentEpisode + " 集 · " + a.mixName)
                    : a.mixName;
        }
        return "抖音作品";
    }

    private static String workSubtitle(Aweme a, boolean includeLikes) {
        if (a == null) return "";
        String date = shortDate(a.createTime);
        String likes = includeLikes && a.diggCount > 0 ? ("♥ " + Ui.count(a.diggCount)) : "";
        if (!date.isEmpty() && !likes.isEmpty()) return date + " · " + likes;
        return !date.isEmpty() ? date : likes;
    }

    private void openSortDialog() {
        TvDialog.choose(this, "作品排序方式",
                "切换为「正序追更」后点击任意一集即可按时间顺序连续自动播放后续剧集",
                SORT_DIALOG_LABELS, sortMode, sortBtn, this::applySortMode);
    }

    private void applySortMode(int newMode) {
        if (newMode < SORT_NEWEST || newMode > SORT_MOST_LIKED) return;
        boolean changed = sortMode != newMode;
        sortMode = newMode;
        sortBatchGen++;
        sortBatchLoading = false;
        String keepFocusId = focusedCardId();
        renderActiveSection(false);
        if (!targetAwemeId.isEmpty() && activeGrid != null && activeGrid.focusById(targetAwemeId)) {
            // 优先锁定在刚刚观看的作品卡片上，切换正序/倒序后立刻看到相邻续集
        } else if (!keepFocusId.isEmpty() && activeGrid != null && activeGrid.focusById(keepFocusId)) {
            // 保持原卡片焦点
        } else if (sortBtn != null) {
            sortBtn.requestFocus();
        }
        if (changed) {
            notice("已切换为「" + SORT_SHORT_LABELS[sortMode] + "」");
        }
        if (sortMode != SORT_NEWEST && hasMorePosts && posts.size() < 108) {
            prefetchMoreForSort(5, false);
        }
    }

    private void prefetchMoreForSort(final int maxExtraPages, final boolean fromFooterBtn) {
        if (sortBatchLoading || loadingMorePosts || !hasMorePosts || nextCursor <= 0) return;
        sortBatchLoading = true;
        final int gen = ++sortBatchGen;
        updateToolbarStatus();
        if (sortMoreBtn != null) sortMoreBtn.setText("正在拉取更多历史作品…");

        Async.run(() -> {
            List<Aweme> batch = new ArrayList<>();
            long cur = nextCursor;
            boolean more = hasMorePosts;
            int fetchedPages = 0;
            while (more && cur > 0 && fetchedPages < maxExtraPages) {
                if (fetchedPages > 0) SystemClock.sleep(170L);
                DouyinApi.AwemePage page = App.get().api().postPage(secUid, cur);
                if (page == null || page.items.isEmpty()) {
                    more = false;
                    break;
                }
                batch.addAll(page.items);
                more = page.hasMore && page.nextCursor > 0 && page.nextCursor != cur;
                cur = page.nextCursor;
                fetchedPages++;
            }
            return new Object[]{batch, cur, more};
        }, (res, err) -> {
            if (isFinishing() || isDestroyed() || gen != sortBatchGen) return;
            sortBatchLoading = false;
            if (res != null) {
                @SuppressWarnings("unchecked")
                List<Aweme> batch = (List<Aweme>) res[0];
                nextCursor = (Long) res[1];
                hasMorePosts = (Boolean) res[2];
                mergeIntoPosts(batch);
            }
            if (activeTab == TAB_WORKS) {
                String preserveId = focusedCardId();
                boolean hadToolbarFocus = isUnder(toolbarRow, getCurrentFocus());
                renderWorksSection(false);
                updateToolbarStatus();
                if (fromFooterBtn && sortMoreBtn != null && sortMoreBtn.isShown()) {
                    sortMoreBtn.requestFocus();
                } else if (!preserveId.isEmpty() && activeGrid != null) {
                    activeGrid.focusById(preserveId);
                } else if (hadToolbarFocus && sortBtn != null) {
                    sortBtn.requestFocus();
                } else if (!targetAwemeId.isEmpty() && activeGrid != null && activeGrid.hasFocus()) {
                    activeGrid.focusById(targetAwemeId);
                }
            }
        });
    }

    private List<Aweme> mergeIntoPosts(List<Aweme> incoming) {
        if (incoming == null || incoming.isEmpty()) return Collections.emptyList();
        Set<String> seen = new HashSet<>();
        for (Aweme existing : posts) seen.add(existing.id);
        List<Aweme> added = new ArrayList<>();
        for (Aweme a : incoming) {
            if (a == null || a.id.isEmpty() || !seen.add(a.id)) continue;
            posts.add(a);
            added.add(a);
            if (a.id.equals(targetAwemeId)) absorbAwemeContext(a);
        }
        return added;
    }

    private void loadMorePostsSilently() {
        if (loadingMorePosts || sortBatchLoading || locatingInProgress || !hasMorePosts || nextCursor <= 0) return;
        loadingMorePosts = true;
        final long at = nextCursor;
        Async.run(() -> App.get().api().postPage(secUid, at), (page, error) -> {
            loadingMorePosts = false;
            if (isFinishing() || isDestroyed() || page == null) return;
            appendNewestPostPage(page, at);
        });
    }

    private List<Aweme> appendNewestPostPage(DouyinApi.AwemePage page, long at) {
        hasMorePosts = page.hasMore && page.nextCursor != at && page.nextCursor > 0;
        nextCursor = page.nextCursor;
        int startSize = posts.size();
        List<Aweme> added = mergeIntoPosts(page.items);
        if (!added.isEmpty() && activeTab == TAB_WORKS) {
            if (sortMode == SORT_NEWEST && activeGrid != null) {
                rebuildDisplayPosts();
                activeGrid.append(buildWorkCards(displayPosts, startSize));
            }
            paintSectionTabs();
            refreshMixQuickBanner();
            updateToolbarStatus();
        }
        return added;
    }

    // ---------------------------------------------------------------- Locate Watched Video

    private void cancelLocateTask(String toastMsg) {
        if (!locatingInProgress) return;
        locateGen++;
        locatingInProgress = false;
        rebuildToolbarActions();
        if (toastMsg != null && !toastMsg.isEmpty()) notice(toastMsg);
    }

    private void locateTargetInWorks() {
        if (targetAwemeId.isEmpty()) return;
        if (activeTab != TAB_WORKS) {
            selectSectionTab(TAB_WORKS, false);
        }
        if (activeGrid != null && activeGrid.focusById(targetAwemeId)) {
            notice("已定位到" + (targetIsFromHistory ? "上次观看" : "刚刚观看") + "的视频");
            return;
        }
        if (!hasMorePosts && nextCursor <= 0) {
            if (!targetMixId.isEmpty()) {
                notice("作品列表中未见该集，正在打开所属合集定位…");
                openTargetMixForSequel();
            } else {
                notice("未在作者公开作品列表中找到该视频");
            }
            return;
        }

        locatingInProgress = true;
        final int gen = ++locateGen;
        final String wantId = targetAwemeId;
        final long wantTimeMs = normalizeCreateTimeMs(targetCreateTime);
        rebuildToolbarActions();
        if (locateBtn != null) locateBtn.requestFocus();

        Async.run(() -> {
            DouyinApi api = App.get().api();
            List<Aweme> collected = new ArrayList<>();
            long cur = nextCursor;
            boolean more = hasMorePosts;
            boolean found = false;
            int scannedPages = 0;
            boolean triedDirectLocate = false;

            while (more && cur > 0 && scannedPages < 18) {
                if (gen != locateGen) break;
                if (scannedPages > 0) SystemClock.sleep(160L);
                DouyinApi.AwemePage page = null;
                try { page = api.postPage(secUid, cur); } catch (Exception ignored) {}
                if (page == null || page.items.isEmpty()) {
                    more = false;
                    break;
                }
                collected.addAll(page.items);
                more = page.hasMore && page.nextCursor > 0 && page.nextCursor != cur;
                cur = page.nextCursor;
                scannedPages++;

                for (Aweme a : page.items) {
                    if (wantId.equals(a.id)) {
                        found = true;
                        break;
                    }
                }
                if (found) break;

                final int approxTotal = posts.size() + collected.size();
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && gen == locateGen && toolbarStatusText != null) {
                        toolbarStatusText.setText("正在定位（已检索 " + approxTotal + " 条）…");
                    }
                });

                // 若游标已比目标视频发布时间早超过 14 天仍未出现，提前结束无谓翻页
                if (wantTimeMs > 0L && cur > 0L && cur < wantTimeMs - 14L * 86_400_000L) {
                    break;
                }

                // 超长作品线（翻完 10 页距离目标时间仍超过 30 天）尝试一次服务端精准定位接口加速
                if (!triedDirectLocate && scannedPages >= 10 && wantTimeMs > 0L
                        && cur > wantTimeMs + 30L * 86_400_000L) {
                    triedDirectLocate = true;
                    try {
                        DouyinApi.AwemePage jumped = api.locatePostPage(secUid, wantId, wantTimeMs);
                        if (jumped != null && !jumped.items.isEmpty()) {
                            for (Aweme a : jumped.items) {
                                if (wantId.equals(a.id)) {
                                    collected.addAll(jumped.items);
                                    cur = jumped.nextCursor;
                                    more = jumped.hasMore && jumped.nextCursor > 0;
                                    found = true;
                                    break;
                                }
                            }
                            if (found) break;
                        }
                    } catch (Exception ignored) {}
                }
            }

            if (!found && !triedDirectLocate) {
                try {
                    DouyinApi.AwemePage jumped = api.locatePostPage(secUid, wantId, wantTimeMs);
                    if (jumped != null && !jumped.items.isEmpty()) {
                        for (Aweme a : jumped.items) {
                            if (wantId.equals(a.id)) {
                                collected.addAll(jumped.items);
                                if (jumped.nextCursor > 0) {
                                    cur = jumped.nextCursor;
                                    more = jumped.hasMore;
                                }
                                found = true;
                                break;
                            }
                        }
                    }
                } catch (Exception ignored) {}
            }
            return new Object[]{collected, cur, more, found};
        }, (res, err) -> {
            if (isFinishing() || isDestroyed() || gen != locateGen) return;
            locatingInProgress = false;
            boolean found = false;
            if (res != null) {
                @SuppressWarnings("unchecked")
                List<Aweme> batch = (List<Aweme>) res[0];
                nextCursor = (Long) res[1];
                hasMorePosts = (Boolean) res[2];
                found = (Boolean) res[3];
                mergeIntoPosts(batch);
            }
            renderActiveSection(false);
            if (activeGrid != null && activeGrid.focusById(targetAwemeId)) {
                notice("已定位到" + (targetIsFromHistory ? "上次观看" : "刚刚观看") + "的视频");
            } else if (!found && hasMorePosts) {
                if (locateBtn != null) locateBtn.requestFocus();
                notice("已检索前 " + posts.size() + " 条作品，再次点击「定位」可继续向更早作品查找");
            } else if (!targetMixId.isEmpty()) {
                notice("作品流未见该集，正在跳转所属合集定位…");
                openTargetMixForSequel();
            } else {
                if (locateBtn != null) locateBtn.requestFocus();
                notice("未在公开作品中找到该视频");
            }
        });
    }

    // ---------------------------------------------------------------- Mixes / Albums Section

    private void loadMixList(final boolean loadMore) {
        if (mixListLoading) return;
        if (loadMore && (!hasMoreMixList || nextMixListCursor <= 0)) return;
        mixListLoading = true;
        mixListFailed = false;
        final long reqCursor = loadMore ? nextMixListCursor : 0L;
        updateToolbarStatus();
        if (!loadMore && activeTab == TAB_MIXES && selectedMix == null) {
            renderMixListSection(false);
        }

        Async.run(() -> App.get().api().mixListPage(secUid, reqCursor, 16), (page, err) -> {
            if (isFinishing() || isDestroyed()) return;
            mixListLoading = false;
            if (err != null || page == null) {
                if (!loadMore) mixListFailed = true;
                hasMoreMixList = false;
            } else {
                mixListLoaded = true;
                mixListFailed = false;
                if (!loadMore) mixes.clear();
                Set<String> seen = new HashSet<>();
                for (MixInfo existing : mixes) seen.add(existing.mixId);
                List<MixInfo> added = new ArrayList<>();
                for (MixInfo m : page.items) {
                    if (seen.add(m.mixId)) {
                        mixes.add(m);
                        added.add(m);
                    }
                }
                nextMixListCursor = page.nextCursor;
                hasMoreMixList = page.hasMore;
                syncMixMetaFromList();
                paintSectionTabs();
                refreshMixQuickBanner();
                if (loadMore && activeTab == TAB_MIXES && selectedMix == null && activeGrid != null && !added.isEmpty()) {
                    activeGrid.append(buildMixAlbumCards(mixes, mixes.size() - added.size()));
                    updateToolbarStatus();
                    return;
                }
            }
            if (activeTab == TAB_MIXES && selectedMix == null) {
                renderActiveSection(false);
            } else {
                updateToolbarStatus();
            }
        });
    }

    private void renderMixListSection(boolean focusFirstContent) {
        updateToolbarStatus();
        if (mixListLoading && mixes.isEmpty()) {
            contentHost.addView(Ui.skeletonGrid(this, 7, 2));
            return;
        }
        if (mixListFailed && mixes.isEmpty()) {
            LinearLayout box = buildEmptyBox("合集加载失败", "网络波动，请稍后重试。");
            TextView retry = Ui.action(this, "重试", IconView.REFRESH, false);
            retry.setOnClickListener(v -> loadMixList(false));
            box.addView(retry, Ui.margin(Ui.dp(this, 148), Ui.dp(this, 44), 0, Ui.dp(this, 14), 0, 0));
            contentHost.addView(box);
            if (focusFirstContent) retry.post(retry::requestFocus);
            return;
        }
        if (mixes.isEmpty()) {
            contentHost.addView(buildEmptyBox("作者暂未创建合集专辑",
                    "可切回「作品」分区，使用「正序追更」或「定位刚看」查找上下集。"));
            return;
        }

        final CardGrid grid = new CardGrid(this);
        grid.setId(View.generateViewId());
        grid.setData(buildMixAlbumCards(mixes, 0));
        grid.setOnPick(card -> {
            int pos = (Integer) card.payload;
            if (pos < 0 || pos >= mixes.size()) return;
            MixInfo picked = mixes.get(pos);
            openMixDetail(picked, picked.mixId.equals(targetMixId));
        });
        grid.setOnNearEnd(() -> loadMixList(true));
        activeGrid = grid;
        contentHost.addView(grid, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (focusFirstContent) {
            grid.post(() -> {
                if (!lastOpenedMixId.isEmpty() && grid.focusById(lastOpenedMixId)) return;
                if (!targetMixId.isEmpty() && grid.focusById(targetMixId)) return;
                grid.focusFirst();
            });
        }
    }

    private List<CardGrid.Card> buildMixAlbumCards(List<MixInfo> list, int from) {
        List<CardGrid.Card> cards = new ArrayList<>();
        for (int i = from; i < list.size(); i++) {
            MixInfo m = list.get(i);
            String title = m.mixName.isEmpty() ? "未命名合集" : m.mixName;
            String badge = m.updatedToEpisode > 0 ? ("更新至 " + m.updatedToEpisode + " 集") : "合集";
            CardGrid.Card card = new CardGrid.Card(m.mixId, m.cover, title, badge);
            boolean isWatchedMix = !targetMixId.isEmpty() && targetMixId.equals(m.mixId);
            if (isWatchedMix) {
                card.topBadge = targetMixEpisode > 0 ? ("刚看第" + targetMixEpisode + "集") : "刚刚观看";
                card.topBadgeBg = BADGE_WATCHED_BG;
                card.topBadgeFg = BADGE_WATCHED_FG;
            } else {
                card.topBadge = "专辑";
            }
            if (m.playVv > 0) {
                card.subtitle = Ui.count(m.playVv) + "次播放";
            } else if (!m.desc.isEmpty()) {
                card.subtitle = m.desc;
            }
            card.payload = i;
            cards.add(card);
        }
        return cards;
    }

    private void openTargetMixForSequel() {
        if (targetMixId.isEmpty()) return;
        MixInfo target = null;
        for (MixInfo m : mixes) {
            if (targetMixId.equals(m.mixId)) {
                target = m;
                break;
            }
        }
        if (target == null) {
            target = new MixInfo();
            target.mixId = targetMixId;
            target.mixName = targetMixName.isEmpty() ? "连载合集" : targetMixName;
            target.updatedToEpisode = targetMixTotal;
        }
        activeTab = TAB_MIXES;
        openMixDetail(target, true);
    }

    private void openMixDetail(MixInfo mix, boolean autoLocateWatched) {
        if (mix == null || mix.mixId.isEmpty()) return;
        cancelLocateTask(null);
        selectedMix = mix;
        lastOpenedMixId = mix.mixId;
        mixAscending = true;
        long startOffset = 0L;
        if (autoLocateWatched && mix.mixId.equals(targetMixId) && targetMixEpisode > MIX_PAGE_SIZE) {
            startOffset = ((long) (targetMixEpisode - 1) / MIX_PAGE_SIZE) * MIX_PAGE_SIZE;
        }
        loadMixEpisodesWindow(startOffset, true, autoLocateWatched);
    }

    private void closeMixDetail(boolean restoreCardFocus) {
        if (selectedMix == null) return;
        mixDetailGen++;
        mixEpisodesLoading = false;
        mixEpisodesFailed = false;
        String closedId = selectedMix.mixId;
        selectedMix = null;
        mixEpisodes.clear();
        if (!mixListLoaded && !mixListLoading) {
            loadMixList(false);
        }
        renderActiveSection(false);
        if (restoreCardFocus && activeGrid != null) {
            activeGrid.post(() -> {
                if (!closedId.isEmpty() && activeGrid.focusById(closedId)) return;
                activeGrid.focusFirst();
            });
        }
    }

    private void loadMixEpisodesWindow(final long startOffset, final boolean ascending, final boolean autoFocusWatched) {
        if (selectedMix == null) return;
        final String mixId = selectedMix.mixId;
        final int totalKnown = selectedMixTotalEpisodes();
        final int gen = ++mixDetailGen;
        mixAscending = ascending;
        mixWindowStart = Math.max(0L, startOffset);
        mixEpisodes.clear();
        mixEpisodesLoading = true;
        mixEpisodesFailed = false;
        hasMoreMixEpisodes = false;
        renderActiveSection(false);

        Async.run(() -> {
            DouyinApi api = App.get().api();
            if (ascending) {
                DouyinApi.AwemePage page = api.mixAwemePage(mixId, Math.max(0L, startOffset), MIX_PAGE_SIZE);
                return new Object[]{page.items, page.nextCursor, page.hasMore && page.nextCursor > startOffset, 0L};
            }
            // 倒序模式：直接从最新一集所在的尾部区间拉取并反转，无需从第 1 集翻到底
            long estTotal = totalKnown > 0 ? totalKnown : MIX_PAGE_SIZE;
            long tailStart = Math.max(0L, estTotal - MIX_PAGE_SIZE);
            DouyinApi.AwemePage page = api.mixAwemePage(mixId, tailStart, MIX_PAGE_SIZE + 4);
            List<Aweme> merged = new ArrayList<>(page.items);
            long cursor = page.nextCursor;
            boolean more = page.hasMore && cursor > tailStart;
            int guard = 0;
            while (more && guard < 2) {
                DouyinApi.AwemePage extra = api.mixAwemePage(mixId, cursor, MIX_PAGE_SIZE);
                if (extra.items.isEmpty()) break;
                merged.addAll(extra.items);
                more = extra.hasMore && extra.nextCursor > cursor;
                cursor = extra.nextCursor;
                guard++;
            }
            Collections.reverse(merged);
            return new Object[]{merged, 0L, tailStart > 0L, tailStart};
        }, (res, err) -> {
            if (isFinishing() || isDestroyed() || gen != mixDetailGen || selectedMix == null) return;
            mixEpisodesLoading = false;
            if (err != null || res == null) {
                mixEpisodesFailed = true;
                renderActiveSection(true);
                return;
            }
            @SuppressWarnings("unchecked")
            List<Aweme> items = (List<Aweme>) res[0];
            nextMixEpisodeCursor = (Long) res[1];
            hasMoreMixEpisodes = (Boolean) res[2];
            reverseNextEndOffset = (Long) res[3];

            Set<String> seen = new HashSet<>();
            for (Aweme a : items) {
                if (a != null && !a.id.isEmpty() && seen.add(a.id)) {
                    mixEpisodes.add(a);
                    if (a.mixTotalEpisodes > selectedMix.updatedToEpisode) {
                        selectedMix.updatedToEpisode = a.mixTotalEpisodes;
                    }
                    if (selectedMix.mixName.isEmpty() && !a.mixName.isEmpty()) {
                        selectedMix.mixName = a.mixName;
                    }
                    if (a.id.equals(targetAwemeId)) absorbAwemeContext(a);
                }
            }
            renderActiveSection(false);
            if (activeGrid != null && !activeGrid.items().isEmpty()) {
                activeGrid.post(() -> {
                    if (autoFocusWatched && !targetAwemeId.isEmpty() && activeGrid.focusById(targetAwemeId)) {
                        return;
                    }
                    activeGrid.focusFirst();
                });
            } else if (allMixesBtn != null) {
                allMixesBtn.requestFocus();
            }
        });
    }

    private void loadMoreMixEpisodes() {
        if (selectedMix == null || mixEpisodesLoading || !hasMoreMixEpisodes) return;
        final String mixId = selectedMix.mixId;
        final int gen = mixDetailGen;
        final boolean asc = mixAscending;
        final long reqCursor = asc ? nextMixEpisodeCursor : Math.max(0L, reverseNextEndOffset - MIX_PAGE_SIZE);
        final int reqCount = asc ? MIX_PAGE_SIZE : (int) Math.min(MIX_PAGE_SIZE, reverseNextEndOffset);
        if (!asc && reqCount <= 0) {
            hasMoreMixEpisodes = false;
            return;
        }
        mixEpisodesLoading = true;
        updateToolbarStatus();

        Async.run(() -> App.get().api().mixAwemePage(mixId, reqCursor, reqCount), (page, err) -> {
            if (isFinishing() || isDestroyed() || gen != mixDetailGen || selectedMix == null) return;
            mixEpisodesLoading = false;
            if (err != null || page == null || page.items.isEmpty()) {
                hasMoreMixEpisodes = false;
                updateToolbarStatus();
                return;
            }
            List<Aweme> incoming = new ArrayList<>(page.items);
            if (!asc) {
                Collections.reverse(incoming);
                reverseNextEndOffset = reqCursor;
                hasMoreMixEpisodes = reverseNextEndOffset > 0L;
            } else {
                hasMoreMixEpisodes = page.hasMore && page.nextCursor > reqCursor;
                nextMixEpisodeCursor = page.nextCursor;
            }
            int from = mixEpisodes.size();
            Set<String> seen = new HashSet<>();
            for (Aweme old : mixEpisodes) seen.add(old.id);
            for (Aweme a : incoming) {
                if (a != null && !a.id.isEmpty() && seen.add(a.id)) {
                    mixEpisodes.add(a);
                    if (a.id.equals(targetAwemeId)) absorbAwemeContext(a);
                }
            }
            if (activeTab == TAB_MIXES && selectedMix != null && activeGrid != null && mixEpisodes.size() > from) {
                activeGrid.append(buildMixEpisodeCards(mixEpisodes, from));
            }
            updateToolbarStatus();
        });
    }

    private void renderMixEpisodesSection(boolean focusFirstContent) {
        populateMixDetailHeader();
        updateToolbarStatus();
        if (mixEpisodesLoading && mixEpisodes.isEmpty()) {
            contentHost.addView(Ui.skeletonGrid(this, 7, 2));
            return;
        }
        if (mixEpisodesFailed && mixEpisodes.isEmpty()) {
            LinearLayout box = buildEmptyBox("合集剧集加载失败", "网络波动，请重试。");
            TextView retry = Ui.action(this, "重试", IconView.REFRESH, false);
            retry.setOnClickListener(v -> loadMixEpisodesWindow(mixWindowStart, mixAscending, true));
            box.addView(retry, Ui.margin(Ui.dp(this, 148), Ui.dp(this, 44), 0, Ui.dp(this, 14), 0, 0));
            contentHost.addView(box);
            if (focusFirstContent) retry.post(retry::requestFocus);
            return;
        }
        if (mixEpisodes.isEmpty()) {
            contentHost.addView(buildEmptyBox("该合集暂无可播放的视频", "作者可能尚未公开剧集内容。"));
            return;
        }

        final CardGrid grid = new CardGrid(this);
        grid.setId(View.generateViewId());
        grid.setData(buildMixEpisodeCards(mixEpisodes, 0));
        grid.setOnPick(card -> {
            int pos = (Integer) card.payload;
            if (pos < 0 || pos >= mixEpisodes.size()) return;
            openMixPlayer(pos);
        });
        grid.setOnNearEnd(this::loadMoreMixEpisodes);
        activeGrid = grid;
        contentHost.addView(grid, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (focusFirstContent) {
            grid.post(() -> {
                if (!targetAwemeId.isEmpty() && grid.focusById(targetAwemeId)) return;
                grid.focusFirst();
            });
        }
    }

    private void populateMixDetailHeader() {
        if (mixDetailHeader == null || selectedMix == null) return;
        mixDetailHeader.removeAllViews();
        mixDetailHeader.setVisibility(View.VISIBLE);

        IconView ic = new IconView(this, IconView.EPISODES, 20);
        ic.setColor(Ui.ACCENT_TEXT);
        mixDetailHeader.addView(ic, Ui.margin(Ui.dp(this, 20), Ui.dp(this, 20), 0, 0, Ui.dp(this, 12), 0));

        LinearLayout info = Ui.column(this);
        String name = selectedMix.mixName.isEmpty() ? "合集详情" : ("《" + selectedMix.mixName + "》");
        TextView title = Ui.bold(this, name, 16, Ui.TEXT);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(title);

        StringBuilder meta = new StringBuilder();
        int total = selectedMixTotalEpisodes();
        if (total > 0) meta.append("更新至 ").append(total).append(" 集");
        if (selectedMix.playVv > 0) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append(Ui.count(selectedMix.playVv)).append("次播放");
        }
        if (!selectedMix.desc.isEmpty()) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append(selectedMix.desc);
        }
        if (meta.length() > 0) {
            TextView sub = Ui.ellipsis(this, meta.toString(), 12.5f, Ui.TEXT_3, 1);
            sub.setSingleLine(true);
            info.addView(sub, Ui.margin(-1, -2, 0, Ui.dp(this, 3), 0, 0));
        }
        mixDetailHeader.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tip = Ui.text(this, mixAscending ? "点击任一集自动向后连播续集" : "当前从最新集倒序浏览",
                12f, Ui.ACCENT_TEXT, false);
        mixDetailHeader.addView(tip, Ui.margin(-2, -2, Ui.dp(this, 12), 0, 0, 0));
    }

    private List<CardGrid.Card> buildMixEpisodeCards(List<Aweme> list, int from) {
        List<CardGrid.Card> cards = new ArrayList<>();
        String mixTitle = selectedMix == null ? "" : selectedMix.mixName;
        for (int i = from; i < list.size(); i++) {
            Aweme a = list.get(i);
            int ep = a.mixCurrentEpisode > 0 ? a.mixCurrentEpisode
                    : (mixAscending ? (int) (mixWindowStart + i + 1) : 0);
            String epPrefix = ep > 0 ? ("第" + ep + "集") : "";
            String rawDesc = a.desc == null ? "" : a.desc.trim();
            String title;
            if (rawDesc.isEmpty()) {
                title = !epPrefix.isEmpty() ? ("第 " + ep + " 集") : (mixTitle.isEmpty() ? "剧集" : mixTitle);
            } else if (!epPrefix.isEmpty() && !rawDesc.startsWith("第")) {
                title = epPrefix + " · " + rawDesc;
            } else {
                title = rawDesc;
            }
            String dur = a.durationMs > 0 ? VideoPage.fmt(a.durationMs) : "";
            CardGrid.Card card = new CardGrid.Card(a.id, a.cover, title, dur);
            boolean isWatched = !targetAwemeId.isEmpty() && targetAwemeId.equals(a.id);
            if (isWatched) {
                card.topBadge = ep > 0 ? ("刚看·第" + ep + "集") : "刚刚观看";
                card.topBadgeBg = BADGE_WATCHED_BG;
                card.topBadgeFg = BADGE_WATCHED_FG;
            } else if (ep > 0) {
                card.topBadge = "第 " + ep + " 集";
            }
            card.subtitle = workSubtitle(a, true);
            card.payload = i;
            cards.add(card);
        }
        return cards;
    }

    private int selectedMixTotalEpisodes() {
        if (selectedMix == null) return 0;
        int t = selectedMix.updatedToEpisode;
        if (selectedMix.mixId.equals(targetMixId) && targetMixTotal > t) t = targetMixTotal;
        return t;
    }

    private String currentMixRangeLabel(int totalEp) {
        long startEp = mixWindowStart + 1;
        long endEp = Math.min(totalEp, mixWindowStart + Math.max(MIX_PAGE_SIZE, mixEpisodes.size()));
        return startEp + "-" + Math.max(startEp, endEp) + "集";
    }

    private void openMixRangeDialog() {
        if (selectedMix == null) return;
        int total = selectedMixTotalEpisodes();
        if (total <= MIX_PAGE_SIZE) return;
        int buckets = (total + MIX_PAGE_SIZE - 1) / MIX_PAGE_SIZE;
        String[] labels = new String[buckets];
        int currentBucket = Math.max(0, Math.min(buckets - 1, (int) (mixWindowStart / MIX_PAGE_SIZE)));
        for (int i = 0; i < buckets; i++) {
            int s = i * MIX_PAGE_SIZE + 1;
            int e = Math.min(total, (i + 1) * MIX_PAGE_SIZE);
            String mark = "";
            if (selectedMix.mixId.equals(targetMixId) && targetMixEpisode >= s && targetMixEpisode <= e) {
                mark = "（含刚看第 " + targetMixEpisode + " 集）";
            }
            labels[i] = "第 " + s + " - " + e + " 集" + mark;
        }
        TvDialog.choose(this, "快速选集 · " + selectedMix.mixName,
                "选择剧集区间后将直接从该区间加载并支持连续向后追更",
                labels, currentBucket, mixRangeBtn,
                idx -> loadMixEpisodesWindow((long) idx * MIX_PAGE_SIZE, true, false));
    }

    private void openMixOrderDialog() {
        String[] opts = {
                "正序连播（第 1 集 → 最新集，推荐追剧）",
                "最新集起（最新集 → 第 1 集，追最新更新）"
        };
        TvDialog.choose(this, "合集播放顺序", null, opts, mixAscending ? 0 : 1, mixOrderBtn, idx -> {
            boolean wantAsc = idx == 0;
            if (wantAsc == mixAscending) return;
            loadMixEpisodesWindow(0L, wantAsc, true);
        });
    }

    private void locateTargetInMix() {
        if (selectedMix == null || targetAwemeId.isEmpty()) return;
        if (activeGrid != null && activeGrid.focusById(targetAwemeId)) {
            notice("已定位到刚刚观看的剧集");
            return;
        }
        if (targetMixEpisode > 0) {
            long bucketStart = ((long) (targetMixEpisode - 1) / MIX_PAGE_SIZE) * MIX_PAGE_SIZE;
            loadMixEpisodesWindow(bucketStart, true, true);
            return;
        }
        // 若未知集号但确定属于该合集，从 0 起快速扫描定位
        final String mixId = selectedMix.mixId;
        final int gen = ++mixDetailGen;
        mixAscending = true;
        mixWindowStart = 0L;
        mixEpisodesLoading = true;
        updateToolbarStatus();
        Async.run(() -> {
            DouyinApi api = App.get().api();
            List<Aweme> all = new ArrayList<>();
            long cur = 0L;
            boolean more = true;
            int pages = 0;
            while (more && pages < 15) {
                if (pages > 0) SystemClock.sleep(140L);
                DouyinApi.AwemePage p = api.mixAwemePage(mixId, cur, MIX_PAGE_SIZE);
                if (p == null || p.items.isEmpty()) break;
                all.addAll(p.items);
                more = p.hasMore && p.nextCursor > cur;
                cur = p.nextCursor;
                pages++;
                for (Aweme a : p.items) {
                    if (targetAwemeId.equals(a.id)) {
                        return new Object[]{all, cur, more, true};
                    }
                }
            }
            return new Object[]{all, cur, more, false};
        }, (res, err) -> {
            if (isFinishing() || isDestroyed() || gen != mixDetailGen || selectedMix == null) return;
            mixEpisodesLoading = false;
            if (res != null) {
                @SuppressWarnings("unchecked")
                List<Aweme> items = (List<Aweme>) res[0];
                nextMixEpisodeCursor = (Long) res[1];
                hasMoreMixEpisodes = (Boolean) res[2];
                mixEpisodes.clear();
                Set<String> seen = new HashSet<>();
                for (Aweme a : items) {
                    if (a != null && !a.id.isEmpty() && seen.add(a.id)) {
                        mixEpisodes.add(a);
                        if (a.id.equals(targetAwemeId)) absorbAwemeContext(a);
                    }
                }
            }
            renderActiveSection(false);
            if (activeGrid != null && activeGrid.focusById(targetAwemeId)) {
                notice("已定位到刚刚观看的剧集");
            } else {
                notice("未在该合集中找到对应剧集");
            }
        });
    }

    // ---------------------------------------------------------------- Player Launch & Pagers

    private void openWorksPlayer(int position) {
        if (position < 0 || position >= displayPosts.size()) return;
        openedPlayerFromProfile = true;
        PlayerActivity.clearLastViewed();
        List<Aweme> snapshot = new ArrayList<>(displayPosts);
        PlayerActivity.Pager pager = sortMode == SORT_NEWEST ? makeNewestWorksPager() : null;
        PlayerActivity.openFeed(this, snapshot, position, false, pager);
    }

    private PlayerActivity.Pager makeNewestWorksPager() {
        final long[] cursor = {nextCursor};
        final boolean[] more = {hasMorePosts};
        final Set<String> seen = new HashSet<>();
        for (Aweme a : posts) seen.add(a.id);
        return new PlayerActivity.Pager() {
            @Override public boolean hasMore() {
                return more[0] && cursor[0] > 0;
            }

            @Override public List<Aweme> loadMore() throws Exception {
                if (!hasMore()) return Collections.emptyList();
                final long at = cursor[0];
                final DouyinApi.AwemePage page = App.get().api().postPage(secUid, at);
                if (page == null) {
                    more[0] = false;
                    return Collections.emptyList();
                }
                more[0] = page.hasMore && page.nextCursor != at && page.nextCursor > 0;
                cursor[0] = page.nextCursor;
                final List<Aweme> added = new ArrayList<>();
                for (Aweme a : page.items) {
                    if (seen.add(a.id)) added.add(a);
                }
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) appendNewestPostPage(page, at);
                });
                return added;
            }
        };
    }

    private void openMixPlayer(int position) {
        if (selectedMix == null || position < 0 || position >= mixEpisodes.size()) return;
        openedPlayerFromProfile = true;
        PlayerActivity.clearLastViewed();
        List<Aweme> snapshot = new ArrayList<>(mixEpisodes);
        PlayerActivity.openFeed(this, snapshot, position, false, makeMixEpisodesPager(selectedMix.mixId));
    }

    private PlayerActivity.Pager makeMixEpisodesPager(final String mixId) {
        final boolean asc = mixAscending;
        final long[] cursor = {asc ? nextMixEpisodeCursor : reverseNextEndOffset};
        final boolean[] more = {hasMoreMixEpisodes};
        final Set<String> seen = new HashSet<>();
        for (Aweme a : mixEpisodes) seen.add(a.id);
        final int gen = mixDetailGen;

        return new PlayerActivity.Pager() {
            @Override public boolean hasMore() {
                return more[0] && (asc ? cursor[0] > 0 : cursor[0] > 0);
            }

            @Override public List<Aweme> loadMore() throws Exception {
                if (!hasMore()) return Collections.emptyList();
                final long reqCur = asc ? cursor[0] : Math.max(0L, cursor[0] - MIX_PAGE_SIZE);
                final int reqCnt = asc ? MIX_PAGE_SIZE : (int) Math.min(MIX_PAGE_SIZE, cursor[0]);
                if (!asc && reqCnt <= 0) {
                    more[0] = false;
                    return Collections.emptyList();
                }
                final DouyinApi.AwemePage page = App.get().api().mixAwemePage(mixId, reqCur, reqCnt);
                if (page == null || page.items.isEmpty()) {
                    more[0] = false;
                    return Collections.emptyList();
                }
                List<Aweme> ordered = new ArrayList<>(page.items);
                if (!asc) {
                    Collections.reverse(ordered);
                    cursor[0] = reqCur;
                    more[0] = reqCur > 0L;
                } else {
                    more[0] = page.hasMore && page.nextCursor > reqCur;
                    cursor[0] = page.nextCursor;
                }
                final List<Aweme> added = new ArrayList<>();
                for (Aweme a : ordered) {
                    if (seen.add(a.id)) added.add(a);
                }
                final long nextCurVal = cursor[0];
                final boolean nextMoreVal = more[0];
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || gen != mixDetailGen || selectedMix == null) return;
                    if (asc) nextMixEpisodeCursor = nextCurVal;
                    else reverseNextEndOffset = nextCurVal;
                    hasMoreMixEpisodes = nextMoreVal;
                    int from = mixEpisodes.size();
                    Set<String> uiSeen = new HashSet<>();
                    for (Aweme old : mixEpisodes) uiSeen.add(old.id);
                    for (Aweme a : added) {
                        if (uiSeen.add(a.id)) mixEpisodes.add(a);
                    }
                    if (activeTab == TAB_MIXES && selectedMix != null
                            && activeGrid != null && mixEpisodes.size() > from) {
                        activeGrid.append(buildMixEpisodeCards(mixEpisodes, from));
                    }
                    updateToolbarStatus();
                });
                return added;
            }
        };
    }

    // ---------------------------------------------------------------- Lifecycle & TV Focus Navigation

    @Override
    protected void onResume() {
        super.onResume();
        backDown = false;
        if (openedPlayerFromProfile) {
            openedPlayerFromProfile = false;
            Aweme last = PlayerActivity.consumeLastViewed();
            if (last != null && !last.id.isEmpty()
                    && (last.authorSecUid.isEmpty() || secUid.equals(last.authorSecUid))) {
                targetIsFromHistory = false;
                targetAwemeId = last.id;
                absorbAwemeContext(last);
                if (contentHost != null) {
                    renderActiveSection(false);
                    if (activeGrid != null) {
                        activeGrid.post(() -> activeGrid.focusById(targetAwemeId));
                    }
                }
            }
        }
    }

    private void handleBackAction() {
        if (locatingInProgress) {
            cancelLocateTask("已取消定位");
            return;
        }
        if (activeTab == TAB_MIXES && selectedMix != null) {
            closeMixDetail(true);
            return;
        }
        finish();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_ESCAPE
                || key == KeyEvent.KEYCODE_BUTTON_B) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) backDown = true;
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_UP) {
                boolean fire = backDown && !event.isCanceled();
                backDown = false;
                if (fire) handleBackAction();
                return true;
            }
            return true;
        }

        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            View focus = getCurrentFocus();
            if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (focus == backRef || focus == mixQuickBanner) {
                    return true;
                }
                if (isUnder(toolbarRow, focus)) {
                    List<View> items = collectToolbarFocusables();
                    int idx = items.indexOf(focus);
                    if (idx >= 0) {
                        int next = key == KeyEvent.KEYCODE_DPAD_LEFT ? idx - 1 : idx + 1;
                        if (next >= 0 && next < items.size()) items.get(next).requestFocus();
                        return true;
                    }
                }
                if (key == KeyEvent.KEYCODE_DPAD_LEFT && focus != null
                        && activeGrid != null && activeGrid.isLeftEdgeFocus(focus)) {
                    return true;
                }
            }

            if (key == KeyEvent.KEYCODE_DPAD_UP) {
                if (focus == backRef) return true;
                if (focus == mixQuickBanner && backRef != null) {
                    backRef.requestFocus();
                    return true;
                }
                if (isUnder(toolbarRow, focus)) {
                    if (mixQuickBanner != null && mixQuickBanner.getVisibility() == View.VISIBLE) {
                        mixQuickBanner.requestFocus();
                        return true;
                    }
                    if (backRef != null) {
                        backRef.requestFocus();
                        return true;
                    }
                }
                if (focus != null && activeGrid != null && activeGrid.isTopRowFocus(focus)) {
                    focusNearestToolbarItem(focus);
                    return true;
                }
                if (focus != null && activeGrid == null && isUnder(contentHost, focus)) {
                    focusActiveTabView();
                    return true;
                }
            }

            if (key == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (focus == backRef) {
                    if (mixQuickBanner != null && mixQuickBanner.getVisibility() == View.VISIBLE) {
                        mixQuickBanner.requestFocus();
                    } else {
                        focusActiveTabView();
                    }
                    return true;
                }
                if (focus == mixQuickBanner) {
                    focusActiveTabView();
                    return true;
                }
                if (isUnder(toolbarRow, focus)) {
                    if (focus == tabWorks && activeTab != TAB_WORKS) {
                        selectSectionTab(TAB_WORKS, true);
                        return true;
                    }
                    if (focus == tabMixes && activeTab != TAB_MIXES) {
                        selectSectionTab(TAB_MIXES, true);
                        return true;
                    }
                    if (activeGrid != null && !activeGrid.items().isEmpty()) {
                        activeGrid.focusFirst();
                        return true;
                    }
                    View first = firstFocusable(contentHost);
                    if (first != null) {
                        first.requestFocus();
                        return true;
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private List<View> collectToolbarFocusables() {
        List<View> out = new ArrayList<>();
        if (tabWorks != null && tabWorks.getVisibility() == View.VISIBLE) out.add(tabWorks);
        if (tabMixes != null && tabMixes.getVisibility() == View.VISIBLE) out.add(tabMixes);
        if (toolbarActions != null) {
            for (int i = 0; i < toolbarActions.getChildCount(); i++) {
                View ch = toolbarActions.getChildAt(i);
                if (ch.getVisibility() == View.VISIBLE && ch.isFocusable()) out.add(ch);
            }
        }
        return out;
    }

    private void focusActiveTabView() {
        View target = activeTab == TAB_MIXES ? tabMixes : tabWorks;
        if (target != null && target.getVisibility() == View.VISIBLE) target.requestFocus();
    }

    private void focusNearestToolbarItem(View from) {
        if (toolbarRow != null && pageCol != null && from != null) {
            View nearest = FocusFinder.getInstance().findNextFocus(pageCol, from, View.FOCUS_UP);
            if (nearest != null && isUnder(toolbarRow, nearest)) {
                nearest.requestFocus();
                return;
            }
        }
        focusActiveTabView();
    }

    // ---------------------------------------------------------------- Helpers

    private LinearLayout buildEmptyBox(String title, String sub) {
        LinearLayout empty = Ui.column(this);
        empty.setBackground(Ui.roundStroke(this, Ui.SURFACE, 16, Ui.SEPARATOR, 1));
        empty.setPadding(Ui.dp(this, 24), Ui.dp(this, 22), Ui.dp(this, 24), Ui.dp(this, 22));
        empty.addView(Ui.bold(this, title, 16, Ui.TEXT));
        TextView s = Ui.text(this, sub, 13, Ui.TEXT_3, false);
        s.setPadding(0, Ui.dp(this, 6), 0, 0);
        empty.addView(s);
        return empty;
    }

    private void addStat(LinearLayout row, String value, String label) {
        LinearLayout box = Ui.column(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setMinimumWidth(Ui.dp(this, 50));
        TextView v = Ui.bold(this, value, 18, Ui.ACCENT_TEXT);
        v.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams vp = Ui.lp(-2, -2);
        vp.gravity = Gravity.CENTER_HORIZONTAL;
        TextView l = Ui.text(this, label, 11.5f, Ui.TEXT_3, false);
        l.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = Ui.margin(-2, -2, 0, Ui.dp(this, 2), 0, 0);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(v, vp);
        box.addView(l, lp);
        row.addView(box, Ui.margin(-2, -2, Ui.dp(this, 10), 0, Ui.dp(this, 8), 0));
    }

    private long totalWorksCount() {
        long pCount = userProfile != null ? userProfile.awemes : 0L;
        return Math.max(pCount, posts.size());
    }

    private int totalMixCount() {
        int pMix = userProfile != null ? userProfile.mixCount : 0;
        int loaded = mixes.size();
        if (mixListLoaded && !hasMoreMixList) return loaded;
        return Math.max(pMix, loaded);
    }

    private String focusedCardId() {
        if (activeGrid == null || !activeGrid.hasFocus()) return "";
        int idx = activeGrid.focusedIndex();
        if (idx >= 0 && idx < activeGrid.items().size()) {
            return nonNull(activeGrid.items().get(idx).id);
        }
        return "";
    }

    private void notice(String msg) {
        if (rootView != null && msg != null && !msg.isEmpty()) {
            Ui.notice(rootView, msg);
        }
    }

    private static boolean isUnder(ViewGroup parent, View child) {
        if (parent == null || child == null) return false;
        View cur = child;
        while (cur != null) {
            if (cur == parent) return true;
            cur = cur.getParent() instanceof View ? (View) cur.getParent() : null;
        }
        return false;
    }

    private static View firstFocusable(ViewGroup vg) {
        if (vg == null) return null;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View ch = vg.getChildAt(i);
            if (ch.getVisibility() != View.VISIBLE) continue;
            if (ch.isFocusable()) return ch;
            if (ch instanceof ViewGroup) {
                View found = firstFocusable((ViewGroup) ch);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }

    private static long normalizeCreateTimeMs(long raw) {
        if (raw <= 0L) return 0L;
        return raw < 10_000_000_000L ? raw * 1000L : raw;
    }

    private static int compareAwemeId(String a, String b) {
        String sa = a == null ? "" : a;
        String sb = b == null ? "" : b;
        if (sa.length() != sb.length()) return Integer.compare(sa.length(), sb.length());
        return sa.compareTo(sb);
    }

    private static String shortDate(long createTimeRaw) {
        long ms = normalizeCreateTimeMs(createTimeRaw);
        if (ms <= 0L) return "";
        return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date(ms));
    }
}
