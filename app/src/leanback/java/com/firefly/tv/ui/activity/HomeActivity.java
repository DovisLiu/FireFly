package com.firefly.tv.ui.activity;

import com.firefly.tv.ui.activity.DetailActivity;

import android.annotation.SuppressLint;
import android.app.SearchManager;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.FocusHighlight;
import androidx.leanback.widget.BaseGridView;
import androidx.leanback.widget.HorizontalGridView;
import androidx.leanback.widget.ItemBridgeAdapter;
import androidx.leanback.widget.ListRow;
import androidx.leanback.widget.ObjectAdapter;
import androidx.leanback.widget.OnChildViewHolderSelectedListener;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.firefly.tv.App;
import com.firefly.tv.NoticeManager;
import com.firefly.tv.Product;
import com.firefly.tv.R;
import com.firefly.tv.Updater;
import com.firefly.tv.api.config.LiveConfig;
import com.firefly.tv.api.config.VodConfig;
import com.firefly.tv.bean.Cache;
import com.firefly.tv.bean.Config;
import com.firefly.tv.bean.FavLog;
import com.firefly.tv.bean.Func;
import com.firefly.tv.bean.EpisodeOrder;
import com.firefly.tv.bean.History;
import com.firefly.tv.bean.HomeResult;
import com.firefly.tv.bean.Keep;
import com.firefly.tv.bean.Result;
import com.firefly.tv.bean.Site;
import com.firefly.tv.bean.Style;
import com.firefly.tv.bean.Vod;
import com.firefly.tv.databinding.ActivityHomeBinding;
import com.firefly.tv.db.AppDatabase;
import com.firefly.tv.event.CastEvent;
import com.firefly.tv.event.ConfigEvent;
import com.firefly.tv.event.RefreshEvent;
import com.firefly.tv.event.ServerEvent;
import com.firefly.tv.impl.Callback;
import com.firefly.tv.impl.ConfigListener;
import com.firefly.tv.impl.SiteListener;
import com.firefly.tv.model.SiteViewModel;
import com.firefly.tv.player.extractor.Source;
import com.firefly.tv.setting.Setting;
import com.firefly.tv.utils.BackdropDiscovery;
import com.firefly.tv.server.Server;
import com.firefly.tv.service.DLNARendererService;
import com.firefly.tv.service.PlaybackService;
import com.firefly.tv.ui.adapter.BaseDiffCallback;
import com.firefly.tv.ui.base.BaseActivity;
import com.firefly.tv.ui.base.VodTag;
import com.firefly.tv.ui.custom.CustomRowPresenter;
import com.firefly.tv.ui.custom.HomeHero;
import com.firefly.tv.ui.custom.HomeHeroView;
import com.firefly.tv.ui.custom.LogoFit;
import com.firefly.tv.ui.custom.CustomSelector;
import com.firefly.tv.ui.custom.NavDelegate;
import com.firefly.tv.ui.custom.NavOverlay;
import com.firefly.tv.ui.custom.TopNavView;
import com.firefly.tv.ui.dialog.SiteDialog;
import com.firefly.tv.ui.presenter.FuncPresenter;
import com.firefly.tv.ui.presenter.HeaderPresenter;
import com.firefly.tv.ui.presenter.HomeHeroPresenter;
import com.firefly.tv.ui.presenter.HistoryPresenter;
import com.firefly.tv.ui.presenter.KeepPresenter;
import com.firefly.tv.ui.presenter.ProgressPresenter;
import com.firefly.tv.ui.presenter.VodPresenter;
import com.firefly.tv.utils.Clock;
import com.firefly.tv.utils.FileChooser;
import com.firefly.tv.utils.ImgUtil;
import com.firefly.tv.utils.KeyUtil;
import com.firefly.tv.utils.Notify;
import com.firefly.tv.utils.PermissionUtil;
import com.firefly.tv.utils.ResUtil;
import com.firefly.tv.utils.UrlUtil;
import com.firefly.tv.utils.Util;
import com.github.catvod.net.OkHttp;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.collect.Lists;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;

// T-210：SiteListener 必须显式声明——SiteDialog.show() 靠 `activity instanceof SiteListener` 取回调对象，
// 漏声明时本类已有的 setSite() 方法体永远收不到调用（顶部导航「片源」静默失效的真因）。
// T-211：首页显式实现 ConfigListener——NavDelegate.openHistory() 优先用宿主自身回调，
// 这样选中仓库后仍走本页 getCallback()（showContent/Notify），保住首页刷新语义；
// 未实现该接口的页面会走 openHistory 里的 fallback（VodConfig.load + 三个刷新事件），不会再像
// 早期 HistoryDialog 那样强制转型崩，也不会静默无反应（两路都有日志留痕）。
public class HomeActivity extends BaseActivity implements SiteListener, ConfigListener, TopNavView.OnNavListener, VodPresenter.OnClickListener, HistoryPresenter.OnClickListener, KeepPresenter.OnClickListener, HomeHeroPresenter.OnClickListener {

    private ActivityHomeBinding mBinding;
    private ArrayObjectAdapter mHistoryAdapter;
    private ArrayObjectAdapter mKeepAdapter;
    private KeepPresenter mKeepPresenter;   // T-303：与 mPresenter（历史侧）同构，删除态标志的持有者
    private ArrayObjectAdapter mAdapter;
    private HistoryPresenter mPresenter;
    private NavOverlay mOverlay;
    private SiteViewModel mViewModel;
    private Result mResult;
    private Clock mClock;
    private NoticeManager mNotice;
    private boolean mFirstContentShown; // T-152：首次内容加载后强制显示浮层（覆盖数据刷新期 position 瞬态 conceal）
    private long mIgnoreConcealUntil;   // T-152：初始化抑制窗口截止时间（此期间忽略位置联动 conceal）
    private boolean mLeavingHome;       // T-188-c：onPause 置真，onResume 消费 ⇒ 本次恢复是"从别的页面返回"
    // R105（round105-B5）：离开首页时的内容卡身份（name+site+id；无身份焦点＝全 null 走原口径）
    private String mLeaveName;
    private String mLeaveSite;
    private String mLeaveId;
    private boolean mLeaveFromHero;   // R118（round118-项①）：离页来源分区＝hero 小横卡源只回 hero、ListRow 竖卡源只回竖卡（不互抢）
    // β47 / 新3：T-188-c 的 `mHomeBackAbsorbed`（回首页后第一次 BACK 只归位不退出）已整条删除——
    // 它是刘先生"要按三次才弹退出框"里被吞掉的第二下。字段、置位、日志字段、消费分支四处一起清，不留半截。
    // β7 / ②根治（组③「从点播 BACK 回首页第一把 UP 不稳」）：归位改成**有界多次钉**。
    // 定位结论见 Test/evidence/round1-beta37-locate-B.md —— DOWN 那一刻焦点已被恢复期的重绑/系统焦点恢复
    // 接管到内容卡（C 实测 `from=none to=none vis=true`），单次抢焦＋一帧复核钉不住，故按窗内三次有界补钉。
    private static final int PIN_MAX_ATTEMPTS = 3;      // 上限 3 次（A 硬约束①）
    private static final long PIN_WINDOW_MS = 500;      // 时间窗 500ms（A 硬约束①）
    private static final long PIN_STEP_MS = 120;        // 每次间隔一帧以上，避开同帧覆盖
    private long mPinDeadline;                          // 窗外不再钉（0＝未开过窗）
    private boolean mPinStop;                           // 本页收到任意按键 DOWN ⇒ 立即停（A 硬约束②）
    private int mPinAttempt;                            // 当前第几次，仅用于日志与让路留痕
    // β10 / 组③**改设计**（A 主调度线 2026-10-29 第二轮，见事实日志 BL 与本轮派单 §二）：
    // 时间窗（RETURN_WINDOW_MS=500）整块删除 ⇒ 换成**状态标记**。原因＝C 的 21 次间隔曲线：
    // 150/300/500/800/1200/2000ms＋看屏后再按，成功率 1/3–2/3 且**与间隔无关**，失败一律 `not-armed`
    // ⇒ 500ms 不是瓶颈，卡的是「这把 UP 的 DOWN 到底到没到本页」这一个事实，用标记表达比用计时准确。
    // 四条口径逐条对应：①回首页置真 ②**任何 ACTION_DOWN 到达即清**（唯一常规消除条件）
    // ③无武装 UP ∧ 标记真 ⇒ 归位 nav_home、吃键、并**消费标记**（每返回只生效一次）
    // ④保险：本页收到任何**非 UP** 键（含 LEFT/RIGHT/MENU）立即清。
    private boolean mReturnedNoDown;                    // 本次「从子页返回」后，DOWN 一颗都没到过本页
    private long mReturnAt;                             // 本次返回的时刻（0＝没返回过）；仅供 since= 观测，不再参与判定
    private String mReturnClearedBy = "never-set";       // 留痕：标记被谁清掉（down/foreign-key/consume/never-set）
    // β8 / 取证 H3（零行为）：焦点迁移序列。只登记观察者、只打日志；观察者挂在窗口的 ViewTreeObserver 上，
    // 用同一个实例增删（VTO 会变，必须存引用），onDestroy 里注销，不留泄漏。
    private android.view.ViewTreeObserver mChainVto;
    private android.view.ViewTreeObserver.OnGlobalFocusChangeListener mChainListener;

    private Site getHome() {
        return VodConfig.get().getHome();
    }

    private Config getConfig() {
        return VodConfig.get().getConfig();
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityHomeBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        checkAction(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // R107（手测追加③）：AndroidX SplashScreen install 退役（库在 API<31 把 icon 塞进圆形容器
        // ＝TV 真机圆底根因）；起始窗画面＝Theme.Splash 静态 windowBackground（黑＋25% 横版 LOGO），
        // App 首帧由 activity_home splash 承接层同位同尺接续。
        super.onCreate(savedInstanceState);
        // R111（round111-项①）：v9 手测「进应用后的 LOGO 仍存在」＝v8/v9 删 install 后疏漏——
        // Android 9 无 post-splash 主题切换，Theme.Splash 的 windowBackground（含 LOGO 图层）
        // 在 Activity 运行期一直是窗口背景，内容透明区下透出大 LOGO。修＝运行期把窗口背景
        // 切回页面底色（bg_page 随日/夜＝Theme.Base colorBackground）；manifest 起始窗主题
        // 与 splash 覆盖层/endSplash 链不动＝系统起始窗仍展示黑＋25% LOGO。
        getWindow().setBackgroundDrawableResource(R.color.bg_page);
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        mInitAt = System.currentTimeMillis();   // R103（round103-6）：首屏阶段日志基准
        mResult = Result.empty();
        // R105（round105-C11）：承接层 LOGO 宽＝屏宽 25%（与 BrandWaitView 同位置同尺寸，
        // 系统起始窗→App 首帧视觉连续）；R109（round109-项③）：图含透明画布边＝按不透明
        // bbox 放图，可见内容宽恒＝视图宽（与起始窗静帧/等待层同口径）。
        android.view.ViewGroup.LayoutParams slp = mBinding.splashLogo.getLayoutParams();
        slp.width = getResources().getDisplayMetrics().widthPixels / 4;
        slp.height = slp.width * 9 / 16;
        mBinding.splashLogo.setLayoutParams(slp);
        LogoFit.apply(mBinding.splashLogo, slp.width);
        // R109（round109-项④）：固定 800ms＋400ms 淡出整条退役＝淡出会压在首页内容上（LOGO 被
        // 带进首页）。splash 覆盖层只做「系统起始窗→等待层」静态交接：等待层首帧落位（post 一帧）
        // 或 showContent 即整层 GONE（黑底对黑底零闪），不再新增任何淡入淡出。
        mBinding.progressLayout.post(this::endSplash);
        mClock = Clock.create(mBinding.navBar.clock);
        mBinding.progressLayout.showProgress();
        PermissionUtil.requestNotify(this);
        DLNARendererService.start(this);
        Updater.create().start(this);
        mNotice = NoticeManager.create();
        mNotice.check(this);
        setRecyclerView();
        setViewModel();
        setAdapter();
        initConfig();
        setNav();
        setLogo();
        setOverlay();
        // R111（round111-项③）：刘先生拍板恢复 round103-6 首屏解耦原时序——「先出历史/空推荐、
        // 过一会才刷站点推荐」观感差。initView 末尾的本地直出块（getHistory/getKeep/
        // logSections("first-paint")/showContent(false)＋stage=local 账）整删；恢复＝等待页
        // （BrandWaitView 品牌动画）持续展示到 VodConfig/jar/WebView 配置回调（success/error）
        // 才 showContent，站点推荐随首屏一起出（深链消费＝showContent(true) 原时序）。
        // 保留：firstscreen stage=config ok/err 阶段账（C 对锚）、feed 有界自愈、endSplash 链。
    }

    // 浮层导航（刘先生拍板；Round 10：浮层纯覆盖，内容不再平移）
    // Round 14 / T-137：撤销二级直出，不再有 navSub 联动（spec v1.10 拍板 43）
    // Round 14 / T-135（拍板 41）：动画目标改为菜单层 navMenu，LOGO/时间（navStatic）常驻不动
    private void setOverlay() {
        mOverlay = new NavOverlay(mBinding.navBar.navMenu, mBinding.navBar.topNav, R.id.nav_home);
        // β4 / T-208：探针法需要认出"焦点被系统交给了顶栏这一带（含常驻层 LOGO）"⇒ 交顶栏根 + 页面名
        mOverlay.setToolbarRoot(mBinding.navBar.getRoot());
        mOverlay.setPage("home");
        // T-142（问题 2 修复，A 裁决方案 A）：首页不挂 attach 的"导航失焦→conceal"焦点联动——
        // 首页是唯一同时挂「焦点联动 attach」与「位置联动 onChildViewHolderSelected」的页面：
        // 数据加载后 leanback 抢回焦点触发 conceal，而位置联动只在选中位置变化时回调 show，
        // 冷启动导航被收起后无自动恢复（问题 2 根因）。首页显隐改由位置联动 + 上键 reveal 驱动。
        mBinding.navBar.getRoot().post(() -> mOverlay.show());
    }

    @Override
    protected void initEvent() {
        mBinding.navBar.topNav.setListener(this);
        mBinding.recycler.addOnChildViewHolderSelectedListener(new OnChildViewHolderSelectedListener() {
            @Override
            public void onChildViewHolderSelected(@NonNull RecyclerView parent, @Nullable RecyclerView.ViewHolder child, int position, int subposition) {
                // 浮层联动：回首行/无选中展开、滚离首行收起（不抢焦点）
                // T-142（方案 B）：position==-1 为 NO_POSITION 瞬态（数据刷新/焦点丢失），
                // 此前被误判为"滚离首行"收起导航；归入展开语义
                // T-152 续修：初始化抑制窗口内忽略位置联动 conceal（防"强制 show"被数据刷新期瞬态覆盖）
                if (position <= 0) {
                    mOverlay.show();
                } else if (System.currentTimeMillis() > mIgnoreConcealUntil) {
                    Log.d("FireFlyHome", "position conceal position=" + position);
                    mOverlay.conceal();
                } else {
                    Log.d("FireFlyHome", "conceal suppressed position=" + position);
                }
                if (mPresenter.isDelete()) setHistoryDelete(false);
                // T-303：同一个钩子同时判收藏侧（A 派单「两个退出钩子同时判 KeepPresenter」）
                if (mKeepPresenter != null && mKeepPresenter.isDelete()) setKeepDelete(false);
            }
        });
    }

    private void checkAction(Intent intent) {
        if (Intent.ACTION_SEND.equals(intent.getAction())) {
            VideoActivity.push(this, intent.getStringExtra(Intent.EXTRA_TEXT));
        } else if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            PermissionUtil.requestFile(this, allGranted -> checkType(intent));
        } else if (Intent.ACTION_SEARCH.equals(intent.getAction())) {
            String keyword = intent.getStringExtra(SearchManager.QUERY);
            if (!TextUtils.isEmpty(keyword)) SearchActivity.start(this, keyword);
        }
    }

    private void checkType(Intent intent) {
        if ("text/plain".equals(intent.getType()) || UrlUtil.path(intent.getData()).endsWith(".m3u")) {
            loadLive("file:/" + FileChooser.getPathFromUri(intent.getData()));
        } else {
            VideoActivity.push(this, intent.getData().toString());
        }
    }

    @SuppressLint("RestrictedApi")
    private void setRecyclerView() {
        CustomSelector selector = new CustomSelector();
        selector.addPresenter(Integer.class, new HeaderPresenter());
        selector.addPresenter(String.class, new ProgressPresenter());
        selector.addPresenter(Vod.class, new VodPresenter(this, Style.list()));
        selector.addPresenter(ListRow.class, new CustomRowPresenter(16, FocusHighlight.ZOOM_FACTOR_NONE), VodPresenter.class);   // R78（§9）：行级聚焦缩放退役＝统一「底缘固定 1.10×」在 Holder
        selector.addPresenter(ListRow.class, new CustomRowPresenter(16), FuncPresenter.class);
        // T-186 根因（A 裁定 §一：真因是 presenter 注册缺失，不是 Keep 里的 null）：
        // getKeep() 于 :394 用 new ArrayObjectAdapter(new KeepPresenter(this)) 造「我的收藏」行塞进本网格，
        // 而 CustomSelector 对 ListRow 是按「行内 child presenter 的类型」查注册表的，
        // 这张表原先只有 VodPresenter/FuncPresenter/HistoryPresenter 三档 ⇒ KeepPresenter 走到 superclass 链
        // 也匹配不到 ⇒ getPresenter 返回 null ⇒ ItemBridgeAdapter.onCreateViewHolder 直接 NPE（C 抓到 3 次同栈）。
        // 这条注册同时解释了刘先生看到的两点与 C 的精确复现链（beta24，Test-result §5）：
        //   1) 「点了收藏才出现」——收藏行为空时整行不插入（getKeep 只在 items 非空时 add），
        //      一旦收藏表有第一条（详情页 toggleKeep / 直播 addKeep / 远端 sync），行被插入、下一次 layout 必崩；
        //   2) 「详情页当场就崩、不必先回首页」——BaseActivity 在 onCreate 注册 EventBus、onDestroy 才注销
        //      （leanback BaseActivity:48/122），首页在详情页前台期间仍是订阅者，toggleKeep 末尾的
        //      RefreshEvent.keep() 会立刻在主线程跑本 getKeep() 并 notifyItemInserted，
        //      首页窗口此时仍 attached ⇒ 当帧布局即命中 null presenter ⇒「Toast 收藏成功刚出→进程被杀」；
        //   3) 「多页都崩」——行宿主只有首页网格（ItemBridgeAdapter 全仓仅 Home/Type/Collect 三处，
        //      Detail/Live 用普通 RecyclerView.Adapter 不在此路径），但装配由 KEEP/SIZE 事件在任何页面触发，
        //      崩前窗口能同时看到 Detail/Collect/Vod/Home 四个页面痕迹；
        //   4) 「栈顶是 SingleRow.appendVisibleItems」——GridLayoutManager 把每个 ListRow 映射成一个 SingleRow
        //      （首页每行都是横向网格行），收藏行正是这种横向单行，与栈形态一致。
        // 换源态不是独立成因：两态共用同一个 keep 按钮（:189 单绑定）与同一个 toggleKeep，
        // Keep.type 也不进 presenter 选择（只用于 DAO 的 WHERE type=0/1 过滤），详见交付回报第 2 条。
        // 档位取与推荐行同款 CustomRowPresenter(16)：KeepPresenter 用的就是 adapter_vod_rect 竖版海报卡。
        selector.addPresenter(ListRow.class, new CustomRowPresenter(16, FocusHighlight.ZOOM_FACTOR_NONE), KeepPresenter.class);   // R93（手测⑥ 审计）：收藏行同病同修（海报卡走 Holder 1.05）
        selector.addPresenter(ListRow.class, new CustomRowPresenter(16, FocusHighlight.ZOOM_FACTOR_NONE, HorizontalGridView.FOCUS_SCROLL_ALIGNED), HistoryPresenter.class);   // R78（§9）：同上
        // R47（TV 3.0.0-beta5）：首页轮播行（v4 三图走马灯）——HomeHero 唯一实例恒挂 index 0，
        // 横版海报=off／轮播=关／来源空＝不挂（联动收口见 refreshHero）；被挂起来源的原行由 getHistory/getKeep 互斥隐藏。
        selector.addPresenter(HomeHero.class, new HomeHeroPresenter(this));
        // A 裁定 §一要求的「改后有 presenter」正向证据：注册表建好即自证一次；
        // 与 CustomSelector 的反向证据（err=NoPresenter 不再出现）配对，C 真机 dump 两个字段任一即可判定。
        Log.d("FireFlyFav", "registered rows=ListRow{Vod|Func|Keep|History} keep=ListRow->KeepPresenter");
        mBinding.recycler.setAdapter(new ItemBridgeAdapter(mAdapter = new ArrayObjectAdapter(selector)));
        // β19 / T-308 同步紧凑：行标题 24sp→14sp 后标题行盒自己收了约 27px，若行与行之间仍留 16dp，
        // 视觉上就是刘先生说的「字小了、行还那么高」⇒ 行距 16dp→10dp（≈20px），与标题一起收约 47px/行。
        // R84（③）：10dp→6dp（≈12px）＝「轮播与下方容器间多余空档」收拢主闸——首屏账（density 2，
        // hero 612＋s1 12＋标题 44＋s2 12＋行1 [310+52]＋s3 12＝1054）⇒ 第二排海报头露出 26px ∈20–40 ✓；
        // ⑧由标题 elevation 承载（行距不因此回涨）。
        // R89（β24·R5）：6dp→5dp（10px）＝配合 hero 306→321dp 的新首屏账——行1 底 1072（距屏底 8px
        // ∈8–12）、第二排顶 1082＞屏底＝露头 0px（历史态验收口径）；行距不区分态，推荐态行1 同账。
        mBinding.recycler.setVerticalSpacing(ResUtil.dp2px(5));
        // R68（手测④）：轮播边列选中卡向屏心外放大≈18px，放行 RV padding/child 裁剪（TV 列表通行口径）；
        mBinding.recycler.setClipChildren(false);
        mBinding.recycler.setClipToPadding(false);
        com.firefly.tv.ui.custom.RatingWatch.attach(mBinding.recycler);   // R93（手测⑦）：首页推荐/历史/收藏行评分预刷新
    }

    private void setViewModel() {
        mViewModel = new ViewModelProvider(this).get(SiteViewModel.class);
        mViewModel.getResult().observe(this, result -> {
            // β49 / 裁决2（A）：占位行现在是可聚焦落点（ProgressPresenter），若此刻焦点就在它上面，
            // 数据到位把它移除时会连焦点一起摘掉 ⇒ 这里做**同一次回调里的焦点转移**（事件驱动，由"数据到了"触发，
            // 不是对那把 DOWN 的补投/延时重试）。新行要等本帧 layout 才存在，所以转移挂在一次性 pre-draw
            // （排在 layout 之后、draw 之前）上——这是唯一能拿到真实子行的时机，post 会跑在 layout 之前。
            boolean focusOnPlaceholder = isProgressFocused();
            mAdapter.remove("progress");
            addVideo(mResult = result);
            HomeResult.put(result);
            Cache.clear().put(result);
            refreshHero();   // R47：推荐数据到位后同步轮播（历史/收藏源到达时由 getHistory/getKeep 各自再同步）
            if (focusOnPlaceholder) transferFocusFromPlaceholder();
            recRecover(result);   // R103（round103-3）：空结果（TLS reset 等）＝有界自愈排程；非空即清零
        });
    }

    private void setAdapter() {
        mHistoryAdapter = new ArrayObjectAdapter(mPresenter = new HistoryPresenter(this, heroEnabled() ? 7 : 0));   // R130（round130-项①）：轮播启用＝历史竖区强制 7 列小档（与推荐容器同尺）；轮播=关/横版=off＝0 用户档
        // 标题与行按数据有无动态插拔（规格 §3.1：无内容整行隐藏），顺序=历史→收藏→推荐
    }

    /** R78（§1）：标题插入位置——首页收藏容器退役后仅剩 历史→推荐 两级锚（历史⇒heroOffset；推荐⇒历史之后）。 */
    private int titleIndexFor(int titleRes) {
        // R47：轮播恒占 index 0 ⇒ 无锚点时的落位从 0 改为「轮播之后」（heroOffset）
        if (titleRes == R.string.home_history) return heroOffset();
        int anchor = mAdapter.indexOf(R.string.home_history);
        if (anchor < 0) return heroOffset();
        int idx = anchor + 1;
        if (idx < mAdapter.size() && mAdapter.get(idx) instanceof ListRow) idx++;
        return idx;
    }

    private void setNav() {
        mBinding.navBar.topNav.setCurrent(R.id.nav_home);
    }

    // T-137（spec v1.10 拍板 43）：撤销一级导航"点播"二级直出——原 navSub 浮层
    // （onNavHover/showNavSub/hideNavSub/enterVod/SubAdapter）整体移除；
    // 点播分类（二级）与筛选（三级）由点播页承载，一级导航只做页面跳转。
    private void initConfig() {
        VodConfig.get().init().load(getCallback());
        LiveConfig.get().init().load();
    }

    private Callback getCallback() {
        return new Callback() {
            @Override
            public void success() {
                // R103（round103-6）阶段账；R111（项③）恢复原时序＝本回调是首屏唯一放开口
                Log.d("FireFlyHome", "firstscreen stage=config ok ms=" + (System.currentTimeMillis() - mInitAt));
                showContent();
            }

            @Override
            public void error(String msg) {
                Log.d("FireFlyHome", "firstscreen stage=config err ms=" + (System.currentTimeMillis() - mInitAt));
                Notify.show(msg);
                showContent();
            }
        };
    }

    // ── R103（round103-3）推荐 feed 有界自愈 ─────────────────────────────────────
    // C r99 实证：TLS reset 后 observer 收到 error→Result.empty()，addVideo 早退＝rec=0
    // 固化到重进为止。有界重试：空结果排程（单飞不叠）、指数退避 4→8→16→32s 封顶、
    // 4 次即弃（此后只认手动刷新）；配置 VOD 事件到达即清零（整链本来就会重驱）；
    // 重发走静默 homeContent＝不拆已装行不清已有数据；页面销毁摘除。账行前缀
    // `home rec recover`＝C 可逐次核对。
    private long mInitAt;                       // R103（round103-6）首屏计时基准
    private Intent mIntentShown;                // R103（round103-6）同一 intent 实例只消费一次
    private static final int REC_RETRY_MAX = 4;
    private static final long REC_RETRY_BASE_MS = 4000L;   // delay = base << (n-1)＝4/8/16/32s 封顶
    private int mRecAttempts;
    private Runnable mRecRetry;
    private final android.os.Handler mRecHandler = new android.os.Handler(android.os.Looper.getMainLooper());

    private void recRecover(Result result) {
        boolean empty = result == null || result.getList().isEmpty();
        if (!empty) {
            if (mRecRetry != null || mRecAttempts > 0) {
                Log.d("FireFlyHome", "home rec recover stop ok=true attempts=" + mRecAttempts);
            }
            cancelRecRetry();
            return;
        }
        if (mRecRetry != null) return;                     // 单飞：等待期不叠排
        if (mRecAttempts >= REC_RETRY_MAX) {
            Log.d("FireFlyHome", "home rec recover give up attempts=" + mRecAttempts);
            return;                                        // 封顶不再排＝禁风暴
        }
        final int n = ++mRecAttempts;
        long delay = REC_RETRY_BASE_MS << (n - 1);
        Log.d("FireFlyHome", "home rec recover schedule attempt=" + n + "/" + REC_RETRY_MAX + " delayMs=" + delay);
        mRecRetry = () -> {
            mRecRetry = null;
            if (isFinishing() || isDestroyed()) return;
            if (VodConfig.get().getSites().isEmpty()) {
                Log.d("FireFlyHome", "home rec recover fire skip n=" + n + " reason=site-not-ready");
                return;   // 配置未就绪＝不烧网，VOD 事件整链重驱时预算已清零
            }
            Log.d("FireFlyHome", "home rec recover fire n=" + n + " api=homeContent");
            mViewModel.homeContent();                      // 静默补拉：不动 adapter 现状
        };
        mRecHandler.postDelayed(mRecRetry, delay);
    }

    private void cancelRecRetry() {
        mRecAttempts = 0;
        if (mRecRetry != null) {
            mRecHandler.removeCallbacks(mRecRetry);
            mRecRetry = null;
        }
    }

    private void showContent() {
        showContent(true);
    }

    /** R109（round109-项④）：结束起始窗承接层＝幂等整层隐藏（无淡出）。等待层首帧落位
     *  （initView 的 progressLayout.post）与一切 showContent 路径都必须先经过这里，
     *  杜绝 LOGO 覆盖层残留在首页内容上方或在其上淡出。 */
    private void endSplash() {
        if (mBinding.splash.getVisibility() != View.GONE) {
            mBinding.splash.animate().cancel();
            mBinding.splash.setAlpha(1f);
            mBinding.splash.setVisibility(View.GONE);
        }
    }

    private void showContent(boolean consumeIntent) {
        endSplash();   // R109（项④）：内容就绪＝承接层立退（黑底静帧对黑底等待层，零闪零跳）
        mBinding.progressLayout.showContent();
        if (consumeIntent && getIntent() != mIntentShown) {
            mIntentShown = getIntent();
            checkAction(mIntentShown);
        }   // R103（round103-6）：首屏解耦后 showContent 多路重入（first-paint＋config 回调＋BACK），
            // intent 身份闸＝同一次深链至多消费一次（onNewIntent 直调路不受影响）
        setFocus();
        // T-152（问题 2 续修，C beta4 实测：3 次冷启动菜单栏始终隐藏、焦点空）：数据加载完成后强制 show()，
        // 覆盖数据刷新期 RecyclerView 选中位置瞬态回调触发的 conceal；仅首次内容加载做（之后恢复位置联动语义）
        if (!mFirstContentShown) {
            mFirstContentShown = true;
            // T-152 续修（C beta6 实测：冷启动 3/8/10/16s 菜单仍隐藏）：初始化抑制窗口延长到 2000ms
            // （C 观察 16s 内隐藏，600ms 不足以覆盖数据刷新期连续 position 回调）；
            // show 后位置联动的 conceal 在窗口内被忽略，窗口过后恢复"滚离首行收起"语义。
            mIgnoreConcealUntil = System.currentTimeMillis() + 2000;
            mOverlay.show();
            mBinding.recycler.post(() -> mOverlay.show());
            App.post(() -> mOverlay.show(), 500);
            Log.d("FireFlyHome", "showContent forceShow 3-layer (suppress 2000ms)");
        }
    }

    private void loadLive(String url) {
        LiveConfig.load(Config.find(url, 1), new Callback() {
            @Override
            public void success() {
                LiveActivity.start(getActivity());
            }
        });
    }

    private void setFocus() {
        mBinding.navBar.topNav.getBinding().navHome.setSelected(true);
        mBinding.navBar.topNav.getBinding().navHome.setFocusable(true);
        // post 兜底：数据加载/ProgressLayout 切换后焦点可能被内容区抢走
        mBinding.navBar.topNav.post(() -> {
            if (!mBinding.navBar.topNav.hasFocus() && getCurrentFocus() == null) mBinding.navBar.topNav.getBinding().navHome.requestFocus();
            if (!mBinding.navBar.topNav.hasFocus()) mBinding.navBar.topNav.getBinding().navHome.requestFocus();
            // T-152：焦点回导航即显示浮层（T-142 去掉 attach 后的配套，保证菜单不持续隐藏）
            mOverlay.show();
        });
    }

    // R60（刘先生手测②③，beta10 真机）：容器重复/标题丢失根治——行装配从「标题相邻假设」改为
    // **按 presenter 身份幂等重建**（dropSection 不分位置清掉本区标题与全部旧行，孤行/残行不可能存活），
    // 每条改路收尾打一行审计账 `home adapter titles=[..] rows=N size=M`，C 可用其断言不变量：
    // 轮播=历史 ⇒ [history 区不挂] keep 区恰一次 recommend 区恰一次；轮播=收藏 ⇒ 反之；关/横版=off ⇒ 三区各恰一次。

    /** R60：撤销某区块的全部残留（标题 int 重复出现＋该行适配器实例的任意 ListRow，不分相邻位置）。
     *  行只可能包着「插入当时的 mHistory/mKeepAdapter」，且 renew 必先过 drop（见 getHistory 次序）⇒
     *  适配器实例身份即区块身份，孤行/残行无从漏网。 */
    private void dropSection(int titleRes, ArrayObjectAdapter rowAdapter) {
        for (int i = mAdapter.size() - 1; i >= 0; i--) {
            Object o = mAdapter.get(i);
            boolean hit = (o instanceof Integer && (Integer) o == titleRes)
                    || (rowAdapter != null && o instanceof ListRow
                        && ((ListRow) o).getAdapter() == rowAdapter);
            if (hit) mAdapter.removeItems(i, 1);
        }
    }

    /** R80（①）：推荐轮播接管＝「推荐」标题与其后全部多排行整段幂等摘除（recommend 恒为尾段，
     *  hero/history 在前⇒removeItems(ti, end) 即全量）；addVideo 与 refreshHero 双路同调＝实时收敛
     *  [Hero(推荐), 历史行]，重复切换（推荐↔历史↔关）无残标题无孤行。锚随改版＝收紧非放宽。 */
    private void dropRecommendSection() {
        int ti = mAdapter.indexOf(R.string.home_recommend);
        if (ti >= 0) mAdapter.removeItems(ti, mAdapter.size() - ti);
    }

    /** R68 三态矩阵审计账 **R78（§1）改版**——轮播=推荐⇒[history]（推荐进轮播不再单挂）／
     *  轮播=历史⇒[recommend]／关或横版=off⇒[history,recommend]；收藏标题清零＝keep 恒 0；
     *  C 用 mode+titles+hist/keep/rec 断言矩阵终态（行标题各恰一次）。 */
    private void logSections(String from) {
        String mode = Setting.getHomeHeroMode();
        if (!heroEnabled()) mode = "off(forced)";
        StringBuilder t = new StringBuilder();
        int hist = 0, keep = 0, rec = 0;
        for (int i = 0; i < mAdapter.size(); i++) {
            Object o = mAdapter.get(i);
            if (o instanceof Integer) {
                int id = (Integer) o;
                if (id == R.string.home_history) { t.append(t.length() > 0 ? ",history" : "history"); hist++; }
                else if (id == R.string.home_keep) { t.append(t.length() > 0 ? ",keep" : "keep"); keep++; }
                else { t.append(t.length() > 0 ? ",recommend" : "recommend"); rec++; }
            }
        }
        Log.d("FireFlyHome", "home sections mode=" + mode + " titles=[" + t + "] hist=" + hist + " keep=" + keep + " rec=" + rec + " from=" + from);   // R82（②）：from 尾段＝事件瞬态账与 addVideo 终态账可分辨
    }

    /** R60：行装配审计账（只报结构不报片名/URL）。 */
    private void logAdapter(String from) {
        StringBuilder t = new StringBuilder();
        int rows = 0;
        for (int i = 0; i < mAdapter.size(); i++) {
            Object o = mAdapter.get(i);
            if (o instanceof Integer) {
                if (t.length() > 0) t.append(',');
                int id = (Integer) o;
                t.append(id == R.string.home_history ? "history"
                        : id == R.string.home_keep ? "keep" : "recommend");
            } else if (o instanceof ListRow) {
                rows++;
            }
        }
        Log.d("FireFlyHome", "home adapter from=" + from + " titles=[" + t + "] rows=" + rows + " size=" + mAdapter.size());
    }

    private void getVideo() {
        mResult = Result.empty();
        int titleIndex = mAdapter.indexOf(R.string.home_recommend);
        int index = titleIndex >= 0 ? titleIndex + 1 : mAdapter.size();
        boolean gone = mAdapter.indexOf("progress") == -1;
        if (titleIndex >= 0 && mAdapter.size() > index) mAdapter.removeItems(index, mAdapter.size() - index);
        if (gone) mAdapter.add("progress");
        mViewModel.homeContent();
    }

    private void addVideo(Result result) {
        if (result.getList().isEmpty()) return;
        // R78（§1/§5）＋R80（①）：轮播=推荐且本批**实有非 action 内容**＝推荐整体进轮播，页面不再挂
        //「推荐」标题与多排行＝**同点幂等 drop 残留**（实时切换即收敛，无需重启/重进）；全 action/空批＝
        // 轮播无料可挂⇒走下方原装配回落。首页永远只有历史/推荐两容器。
        boolean recCarry = false;
        for (Vod v : result.getList()) {
            if (!v.isAction()) { recCarry = true; break; }
        }
        if (heroWants(Setting.HERO_RECOMMEND, recCarry)) {
            dropRecommendSection();
            logAdapter("addVideo:hero-recommend");
            logSections("addVideo:hero-recommend");
            return;
        }
        // R60（手测②）：标题恒存在——缺失即补插（落位含 heroOffset 与锚点回退），存在即复用。
        if (mAdapter.indexOf(R.string.home_recommend) < 0) mAdapter.add(titleIndexFor(R.string.home_recommend), R.string.home_recommend);
        Style style = result.getStyle(getHome().getStyle());
        if (style.isList()) mAdapter.addAll(mAdapter.size(), result.getList());
        else addGrid(result.getList(), style);
        logAdapter("addVideo");   // R60
        // R82（②）：装配终态可审计——推荐→关/推荐→历史等实时切换的**收敛账**打在正常补路末尾
        // （事件即时账 rec=0 属回包前瞬态＝本账给出终态 rec=1；C 稳定后核对本行即可，无需重启）。
        logSections("addVideo");
    }

    private void addGrid(List<Vod> items, Style style) {
        List<ListRow> rows = new ArrayList<>();
        // R62（v10②＋刘先生确认）：轮播开启＝有效图片尺寸固定「小」档（7 列 233×310px）——
        // 仅覆写生效值，**不改 PlayerSetting 存储原值**；关轮播后恢复用户档位可调。
        int column = heroEnabled() ? 7 : Product.getColumn(style);
        int[] spec = heroEnabled() ? Product.getSpec(
                ResUtil.dp2px(48) + ResUtil.dp2px(16 * 6), 7, style) : null;
        VodPresenter presenter = new VodPresenter(this, style, spec);
        for (List<Vod> part : Lists.partition(items, column)) {
            ArrayObjectAdapter adapter = new ArrayObjectAdapter(presenter);
            adapter.addAll(0, part);
            rows.add(new ListRow(adapter));
        }
        mAdapter.addAll(mAdapter.size(), rows);
    }

    private void getHistory() {
        getHistory(false);
    }

    private void getHistory(boolean renew) {
        List<History> items = History.get();
        // R47 容器互斥（R78 §1 矩阵）：轮播=历史且历史非空 ⇒ 本行整体不挂；其余态历史行恒显示（推荐轮播下方＝历史容器）
        boolean heroCovers = heroWants(Setting.HERO_HISTORY, !items.isEmpty());
        dropSection(R.string.home_history, mHistoryAdapter);   // 先按旧适配器清场，再 renew（次序不可倒）
        if (renew) mHistoryAdapter = new ArrayObjectAdapter(mPresenter = new HistoryPresenter(this, heroEnabled() ? 7 : 0));   // R130（round130-项①）：轮播启用＝历史竖区强制 7 列小档（与推荐容器同尺）；轮播=关/横版=off＝0 用户档
        // T-163（拍板 50，beta7 重复多出一栏）之根治续：R60（手测③ beta10 真机重复/丢标题）改为
        // **按身份幂等重建**——先清掉本区标题与 HistoryPresenter 系全部旧行（不分相邻位置，孤行/残行
        // 无从残留），再按数据有无与互斥决定是否重挂；空数据＝整行隐藏（规格 §3.1）＝标题也不留。
        if (!heroCovers && !items.isEmpty()) {
            int titleIndex = titleIndexFor(R.string.home_history);
            mAdapter.add(titleIndex, R.string.home_history);
            mAdapter.add(titleIndex + 1, new ListRow(mHistoryAdapter));
        }
        mHistoryAdapter.setItems(items, new BaseDiffCallback<History>());
        refreshHero();   // R47
        logAdapter("getHistory");   // R60 审计账
    }

    private void getKeep() {
        // R78（§1）：首页「我的收藏」容器退役——标题与收藏行永不再挂（数据与收藏页不变，入口＝顶导收藏）；
        // 本方法只剩幂等清残留＋联动 refreshHero。T-186 兜底纪律沿保：任何异常绝不冒泡到冷启动。
        try {
            dropSection(R.string.home_keep, mKeepAdapter);
            FavLog.ui("home", true, null);
            refreshHero();   // R47
            logAdapter("getKeep");   // R60 审计账
        } catch (Throwable t) {
            FavLog.ui("home", false, t.getClass().getSimpleName());
        }
    }

    private void setHistoryDelete(boolean delete) {
        mPresenter.setDelete(delete);
        mHistoryAdapter.notifyArrayItemRangeChanged(0, mHistoryAdapter.size());
    }

    /** T-303：逐句照 :459-462 的 setHistoryDelete——同一重绑方式，不另造第二条刷新路径。 */
    private void setKeepDelete(boolean delete) {
        mKeepPresenter.setDelete(delete);
        mKeepAdapter.notifyArrayItemRangeChanged(0, mKeepAdapter.size());
    }

    private void clearHistory() {
        int titleIndex = mAdapter.indexOf(R.string.home_history);
        if (titleIndex >= 0) {
            mAdapter.removeItems(titleIndex + 1, 1);
            // 清空后整行隐藏
            mAdapter.removeItems(titleIndex, 1);
        }
        History.clear(VodConfig.getCid());
        mPresenter.setDelete(false);
        mHistoryAdapter.clear();
    }

    private void setLogo() {
        // 品牌统一：使用静态横版 LOGO（不再加载点播源配置的 logo，避免未配置时空白）
        mBinding.navBar.logo.setImageResource(R.drawable.logo_lockup);
        mBinding.navBar.logo.setFocusable(true);
        mBinding.navBar.logo.setFocusableInTouchMode(true);
        mBinding.navBar.logo.setOnFocusChangeListener((v, hasFocus) -> v.animate().scaleX(hasFocus ? ResUtil.FOCUS_SCALE : 1f).scaleY(hasFocus ? ResUtil.FOCUS_SCALE : 1f).setDuration(150).start()); // 与菜单项同款缩放反馈
        // T-211 扩围：首页也走全站唯一收口 NavDelegate.openHistory()（行为＝β1 的 HistoryDialog.vod()，
        // 只是把日志与回调注入统一到一个地方）；本类已 implements ConfigListener ⇒ 用宿主自身回调，
        // 保留原有的「加载后 showContent()」语义，不改首页刷新行为。
        mBinding.navBar.logo.setOnClickListener(v -> NavDelegate.openHistory(this));
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onConfigEvent(ConfigEvent event) {
        switch (event.type()) {
            case VOD:
                cancelRecRetry();   // R103（round103-3）：配置整链重驱＝自愈预算清零重新计episode
                RefreshEvent.history();
                RefreshEvent.home();
                RefreshEvent.keep();
                setLogo();
                break;
            case BOOT:
                LiveActivity.start(this);
                break;
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onRefreshEvent(RefreshEvent event) {
        switch (event.getType()) {
            case HOME:
                getVideo();
                break;
            case HISTORY:
                // R68（手测②）：轮播模式切换后互斥隐藏行必须恢复——HISTORY/KEEP 任一到达都成对重建
                // 两区（幂等 drop＋按当前 mode 挂/藏），矩阵终态与事件到达次序无关；账见 home sections。
                getHistory();
                getKeep();
                logSections("history-event");
                break;
            case KEEP:
                getHistory();
                getKeep();
                logSections("keep-event");
                break;
            case SIZE:
                getVideo();
                getHistory(true);
                getKeep();
                logSections("size-event");
                break;
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onServerEvent(ServerEvent event) {
        switch (event.type()) {
            case SEARCH:
                SearchActivity.start(this, event.text());
                break;
            case PUSH:
                VideoActivity.push(this, event.text());
                break;
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onCastEvent(CastEvent event) {
        if (VodConfig.get().getConfig().equals(event.config())) {
            VideoActivity.cast(this, event.history());
        } else {
            VodConfig.load(event.config(), getCallback(event));
        }
    }

    private Callback getCallback(CastEvent event) {
        return new Callback() {
            @Override
            public void success() {
                onCastEvent(event);
            }

            @Override
            public void error(String msg) {
                Notify.show(msg);
            }
        };
    }

    // ── R47（TV 3.0.0-beta5）首页轮播装配 ────────────────────────────────
    // 联动口径：横版海报（backdrop_mode）=off ⇒ 轮播强制不挂（home_hero_mode 所选项原样保留，恢复后自然生效）；
    // 轮播=off/来源空 ⇒ 不挂；挂载来源＝History.get()/Keep.loadVodSafe() 前 5 条（过滤规则与现有行同源）。
    private boolean heroEnabled() {
        return !BackdropDiscovery.MODE_OFF.equals(Setting.getBackdropMode())
                && !Setting.HERO_OFF.equals(Setting.getHomeHeroMode());
    }

    /** 本次刷新里该来源是否会被轮播接管（＝原行互斥隐藏的条件）；hasItems＝该来源当前非空。 */
    private boolean heroWants(String mode, boolean hasItems) {
        return heroEnabled() && mode.equals(Setting.getHomeHeroMode()) && hasItems;
    }

    private int heroOffset() {
        return mAdapter.size() > 0 && mAdapter.get(0) instanceof HomeHero ? 1 : 0;
    }

    private boolean mHeroInsetApplied;

    /**
     * R62（v10 硬账）＋R66（手测①）：Hero 挂载态把首页 recycler 顶部 inset 104px→0 **且右 padding
     * 24dp→0**——大图右缘直贴屏幕 x=1920（root 实测 [48,0][1920,600]，蒙版左侧过渡到页底）；
     * 行高 320→300dp 后首屏账 600+20+44+20+39+310＝1033≤1080，下方行较 v13 上移 40px 且仍完整露一行
     * 含片名；卸载即恢复 dimen/XML 原值（顶 104、右 48），其它页不触碰。行卡尺寸走 Product.getSpec
     * 屏宽公式＝padding 归零不改变卡图 233×310（生效值不变，仅右缘余量）。
     */
    private void setHeroInset(boolean hero) {
        if (mHeroInsetApplied == hero) return;
        mHeroInsetApplied = hero;
        int top = hero ? 0 : getResources().getDimensionPixelSize(R.dimen.content_top_inset);
        int end = hero ? 0 : ResUtil.dp2px(24);   // R66：挂载态贴右（activity_home paddingEnd 24dp 单源同值恢复）
        mBinding.recycler.setPadding(mBinding.recycler.getPaddingLeft(), top, end,
                mBinding.recycler.getPaddingBottom());
        Log.d("FireFlyHome", "hero inset top=" + top + " end=" + end);
    }

    private void refreshHero() {
        HomeHero hero = null;
        if (heroEnabled()) {
            String mode = Setting.getHomeHeroMode();
            List<HomeHero.Item> items = new ArrayList<>();
            if (Setting.HERO_HISTORY.equals(mode)) {
                // R84（⑥）：历史轮播全量进带＝与推荐一致（一屏仍 7 张、右翻/横滚浏览更多）——
                // 旧 7 截断退役（R68 口径随需求修订＝非放宽）；删除态/守卫/删空复行/回顶历史口径沿保。
                // R89（β24·R7）：源侧携带件补齐——History 表无年/区/型（＝空串，逐项回退自动落到
                // 缓存/隐藏），episode＝在播集号（Remarks 解析，解析不到 0＝省略「第z集」段）。
                for (History h : History.get()) {
                    items.add(new HomeHero.Item(h.getSiteKey(), h.getVodId(), h.getVodName(), h.getVodPic(), h.getVodRemarks(),
                            "", "", "", EpisodeOrder.parseNumber(h.getVodRemarks())));
                }
            } else if (Setting.HERO_RECOMMEND.equals(mode)) {
                // R78（§5）：推荐轮播＝**全部推荐海报**（多排全纳入、按推荐列表顺序；一屏仍 7 张横向翻页）；
                // 参数复用推荐卡进详情五元组（siteKey＝当前首页源，与 onItemClick(Vod) 同参）。
                for (Vod v : mResult.getList()) {
                    if (v.isAction()) continue;
                    items.add(new HomeHero.Item(getHome().getKey(), v.getId(), v.getName(), v.getPic(), "",
                            v.getYear(), v.getArea(), v.getTypeName(), 0));
                }
            }
            if (!items.isEmpty()) hero = new HomeHero(mode, items);
            // R80（①）：推荐挂载路统一收口——设置实时切换经 HISTORY/KEEP/SIZE 事件先到此处，先于数据
            // 回包也要把旧「推荐」标题与多排摘净（addVideo 路幂等复跑无害）。
            if (hero != null && Setting.HERO_RECOMMEND.equals(mode)) dropRecommendSection();
        }
        int idx = heroOffset();
        if (hero == null) {
            if (idx == 1) mAdapter.removeItems(0, 1);
            setHeroInset(false);     // R62：卸载态恢复 104px 顶 inset（无 Hero 页不回归）
            mBinding.recycler.setFocusScrollStrategy(BaseGridView.FOCUS_SCROLL_ALIGNED);   // R116（项③B）：卸载态＝外层对齐滚动原策略恢复（沿默认）
            logAdapter("refreshHero");   // R60 审计账
            return;
        }
        if (idx == 1) mAdapter.replace(0, hero);
        else mAdapter.add(0, hero);
        setHeroInset(true);          // R62（v10①）：通栏大横海报铺到顶——导航为浮层压海报顶部＝示意口径
        // R116（round116-项③现象A）：推荐轮播态历史行先按 top inset 70px 挂载布局，hero 后插行 0
        // 外层不会自动回顶＝首屏轮播被裁、需焦点移入 strip 才经 scrollSelfToTop 补全显。修＝挂载
        // 路显式回顶（冷启首帧与设置实时切换同路；行 0＝hero 恒顶行，回顶零副作用）。
        mBinding.recycler.scrollToPosition(0);
        Log.d("FireFlyHome", "refreshHero mount scroll=0");
        // R116（round116-项③现象B）：推荐轮播态内容总高≈视口（首屏账行 1 底 1072/1080），焦点自
        // strip 下移历史行触发外层（VerticalGridView）对齐滚动把 hero 顶起「一点」（内容总高≈视口
        // ＝滚动余量只有几十 px，对齐目标却把行顶拉向窗顶）。修＝推荐轮播态外层改 FOCUS_SCROLL_ITEM
        // ＝仅“必要可见”滚动（历史行本就完整可见＝零滚动＝hero 不被顶）；历史轮播多排态/卸载态
        // 沿 FOCUS_SCROLL_ALIGNED 原策略（下探深行必须滚动＝已 PASS 面零回退）。
        mBinding.recycler.setFocusScrollStrategy(Setting.HERO_RECOMMEND.equals(hero.mode)
                ? BaseGridView.FOCUS_SCROLL_ITEM : BaseGridView.FOCUS_SCROLL_ALIGNED);
        logAdapter("refreshHero");   // R60 审计账
    }

    @Override
    public void onHeroOpen(HomeHero.Item item) {
        // R84（①）：轮播=推荐＝打开行为与**推荐容器点击（onItemClick(Vod)）完全同源**——index 源走
        // CollectActivity（搜索聚合，Detail 直开在 index 源无有效线路＝起播失败根因），非 index 走
        // DetailActivity 同参同 key；轮播=历史维持原语义（与 onItemClick(History) 同参）不动。
        String mode = Setting.getHomeHeroMode();
        if (!Setting.HERO_HISTORY.equals(mode)) {
            boolean index = getHome().isIndex();
            Log.d("FireFlyHome", "hero open route=" + (index ? "collect" : "detail") + " mode=recommend");
            if (index) CollectActivity.start(this, item.name);
            else DetailActivity.start(this, getHome().getKey(), item.vodId, item.name, item.pic);
            return;
        }
        Log.d("FireFlyHome", "hero open route=detail mode=history");
        DetailActivity.start(this, item.siteKey, item.vodId, item.name, item.pic);
    }

    @Override
    public void onHeroDelete(HomeHero.Item item) {
        // R62 补充令：删除态短按＝按行侧同语义落库删除（无确认弹窗）；随后 getHistory/getKeep 重建，
        // 轮播 bind 以 clamp 页号接续相邻项；删空＝refreshHero 自动摘 Hero 并恢复原行与互斥口径。
        String mode = Setting.getHomeHeroMode();
        boolean removed = false;
        // R78（§5/§6）：推荐轮播**无删除态**（HV 长按支路已吞，此路兜底只走历史）；历史轮播删除口径沿 beta17/18/19。
        if (Setting.HERO_HISTORY.equals(mode)) {
            for (History h : History.get()) {
                if (h.getSiteKey().equals(item.siteKey) && h.getVodId().equals(item.vodId)) {
                    h.delete();
                    removed = true;
                    break;
                }
            }
            getHistory();
        }
        Log.d("FireFlyHome", "hero delete mode=" + mode + " removed=" + (removed ? 1 : 0));
    }

    @Override
    public void onItemClick(Vod item) {
        if (item.isAction()) mViewModel.action(getHome().getKey(), item.getAction());
        else if (getHome().isIndex()) CollectActivity.start(this, item.getName());
        else DetailActivity.start(this, getHome().getKey(), item.getId(), item.getName(), item.getPic());
    }

    @Override
    public boolean onLongClick(Vod item) {
        if (item.isAction()) return false;
        CollectActivity.start(this, item.getName());
        return true;
    }

    @Override
    public void onItemClick(History item) {
        DetailActivity.start(this, item.getSiteKey(), item.getVodId(), item.getVodName(), item.getVodPic());
    }

    @Override
    public void onItemDelete(History item) {
        mHistoryAdapter.remove(item.delete());
        if (mHistoryAdapter.size() > 0) return;
        int titleIndex = mAdapter.indexOf(R.string.home_history);
        if (titleIndex >= 0) {
            mAdapter.removeItems(titleIndex + 1, 1);
            mAdapter.removeItems(titleIndex, 1);
        }
        mPresenter.setDelete(false);
    }

    @Override
    public void onItemClick(Keep item) {
        Config config = Config.find(item.getCid());
        if (config == null) CollectActivity.start(this, item.getVodName());
        // T-212（β1）：原写法在这里 `VodConfig.load(config, …)` —— 用户点一下收藏就把全局片仓悄悄换掉了，
        // 正是 A 判据「不得默默换源」的违规路径。现在展示链已按「当前仓库 + 当前首页源」过滤
        // （Keep.getVodCurrent / History.get），跨仓收藏本不该进列表；此处保留为兜底，**只提示、不换仓**。
        else if (item.getCid() != VodConfig.getCid()) {
            Log.d("FireFlyHome", "keep crossRepo blocked itemCid=" + item.getCid() + " curCid=" + VodConfig.getCid());
            Notify.show(getString(R.string.home_keep_other_repo));
        } else DetailActivity.start(this, item.getSiteKey(), item.getVodId(), item.getVodName(), item.getVodPic());
    }

    /** T-303：照 onItemDelete(History) 同一份写法——删调用已有 Keep.delete()（落 KeepDao），删空即整行隐藏。 */
    @Override
    public void onItemDelete(Keep item) {
        mKeepAdapter.remove(item.delete());
        if (mKeepAdapter.size() > 0) return;
        int titleIndex = mAdapter.indexOf(R.string.home_keep);
        if (titleIndex >= 0) {
            mAdapter.removeItems(titleIndex + 1, 1);
            mAdapter.removeItems(titleIndex, 1);
        }
        mKeepPresenter.setDelete(false);
    }

    /**
     * T-303（A 派单）：收藏卡长按＝与历史同一机制（框架 setOnLongClickListener 默认阈值，
     * **不得新增自定义长按时长**）。
     * **「删除态再长按＝清空」本次不做**：历史侧那条是无确认直接 clear，收藏删了不可恢复，等刘先生拍板；
     * 所以已在删除态时这里 return false 不消费该手势（也不清空），交回默认路由。
     */
    @Override
    public boolean onLongClick(Keep item) {
        if (mKeepPresenter != null && mKeepPresenter.isDelete()) {
            Log.d("FireFlyHome", "keep longClick ignored (already delete mode, clear-not-authorized)");
            return false;
        }
        setKeepDelete(true);
        return true;
    }

    @Override
    public boolean onLongClick() {
        if (mPresenter.isDelete()) clearHistory();
        else setHistoryDelete(true);
        return true;
    }

    public void showDialog() {
        SiteDialog.create().show(this);
    }

    // TV 2.0 顶部胶囊导航路由（TopNavView.OnNavListener）
    @Override
    public void onNavHome() {
        // 首页页内：无跳转
    }

    @Override
    public void onNavSearch() {
        SearchActivity.start(this);
    }

    // 点播：进点播频道页，二级菜单=源分类（源返回什么就列什么）
    @Override
    public void onNavVod() {
        if (mResult == null) {
            Notify.show(getString(R.string.home_vod_empty));
            return;
        }
        VodActivity.start(this, mResult);
    }

    // R78（§2）：顶导第 5 项「片源」→「收藏」＝进收藏页；片源弹窗仍由 MENU 键承载（showDialog）。
    @Override
    public void onNavKeep() {
        KeepActivity.start(this);
    }

    @Override
    public void onNavLive() {
        // T-141（spec §3.5 拍板 9 + v1.10 拍板 44）：直播入口先进独立选台页（不再直达播放）
        LiveSelectActivity.start(this);
    }

    @Override
    public void onNavSetting() {
        SettingActivity.start(this);
    }

    public void onRefresh() {
        cancelRecRetry();   // R103（round103-3）：用户手动刷新＝新 episode（给满自愈预算）
        getVideo();
    }

    @Override
    public void setSite(Site item) {
        // T-210（扩围批准）：三个片源入口（首页导航 / 点播页 / 搜索页）统一打这条落库留痕，
        // 与 SiteDialog 的 `siteDialog host=… siteListener=…` 配对——C 只靠 logcat 就能判「回调真的进来了、写到哪个站」，
        // 站点键按脱敏口径只打长度。
        Log.d("FireFlyHome", "site set by=Home keyLen=" + (item == null ? 0 : item.getKey().length()));
        VodConfig.get().setHome(item);
    }

    /**
     * T-211：LOGO →「点播历史」选中一条配置后的落地，语义与 SettingActivity.setConfig 一致——
     * file:// 仓库先取存储权限，其余直接加载；成功/失败复用本页 getCallback()（showContent + Notify）。
     */
    @Override
    public void setConfig(Config config) {
        if (config.getUrl().startsWith("file")) {
            PermissionUtil.requestFile(this, allGranted -> VodConfig.load(config, getCallback()));
        } else {
            VodConfig.load(config, getCallback());
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // β8 / 取证 H1（A 裁定：本轮只取证、不改行为，零行为变更）：**每一个到达本页窗口的按键事件**先记一行。
        // C 的二轮数据＝失败三次全是 `not-armed` 且前后没有 `probe arm=clear` ⇒ 只剩两种解释：
        //   ①-a 这把 UP 的 ACTION_DOWN 根本没进 Home 窗口（还落在正在收尾的点播页）；
        //   或 Home 的 dispatchKeyEvent 在 DOWN 时压根没被调到。
        // 这一行就是“到没到”的唯一裁判：失败那次若**没有** `home key action=0 code=19`，①-a 坐实；
        // 有 action=0 而 UP 侧 `not-armed` ⇒ 说明 DOWN 到了但被别的东西抢先作废（另查）。
        // 带着 focus= 是为了同时回答 H3“DOWN 那一刻焦点在哪”。
        Log.d("FireFlyHome", "home key action=" + event.getAction() + " code=" + event.getKeyCode()
                + " t=" + System.currentTimeMillis() + " focus=" + pinViewName(getCurrentFocus()));
        // β10 / 组③第一步（替代 β9 的 mSawUpDown 记法）：按 A 的口径，**任何 ACTION_DOWN 到达本页**就把标记清掉；
        // 再加一道保险——**非 UP 的任意事件**（含 LEFT/RIGHT/MENU 的 UP）也清。语义＝用户的手已经落在这页 ⇒ 归位交回正常轨道。
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            clearReturnFlag("down");
        } else if (event.getKeyCode() != KeyEvent.KEYCODE_DPAD_UP) {
            clearReturnFlag("foreign-key");
        }
        // β4 / T-208：探针记账（只记 UP 的 ACTION_DOWN，长按 repeat>0 一律清空），不接管按键
        mOverlay.onKeyDown(event, getCurrentFocus());
        // β7 / ②让路闸（A 硬约束②）：本页一收到任意按键 DOWN，立刻停止恢复窗内的补钉——
        // 用户的手已经落在键盘上，焦点归属由这次键决定，不再由我们在半途拽回胶囊。
        if (event.getAction() == KeyEvent.ACTION_DOWN && mPinAttempt > 0 && !mPinStop) {
            mPinStop = true;
            Log.d("FireFlyHome", "navHome pin stop by=key code=" + event.getKeyCode() + " attempt=" + mPinAttempt);
        }
        if (KeyUtil.isMenuKey(event)) showDialog();
        // β15 / T-223 方案 A（A 裁定 2026-10-29）：**UP 的落点在这把键的 DOWN 阶段定死**——顶栏可见 ∧ 焦点在
        // 内容区 ∧ 已顶到边时直接 `requestFocusItem(nav_home)`，不再把键交给系统几何搜索，因此**不产生第一落点**；
        // 非首排（上方还有页内目标）时不改派 ⇒ 页内上移一行的旧语义不变。
        // 抬起由探针的 `already-on-nav` → `UP_EAT` 吃掉 ⇒ 一次键、一个落点（判据 `mode=up -> nav single`）。
        // 条件、长按护栏与"抢不到焦点就不吃键"全部在 `NavOverlay.revealOnDown()` 内一条口收口。
        // **只改首页**：其余 7 页（点播/搜索/合集/选台/直播/收藏/历史）仍走原两段式，下批统一（A 派单）。
        // 与组③不冲突：`orphanUp`（下面 :741-753 那段，已冻结）要求 **ACTION_UP** ∧ `mReturnedNoDown`；
        // 本档只吃 **ACTION_DOWN**，且 DOWN 一到上面 :690 已 `clearReturnFlag(down)` ⇒ 同一次按键不会两者都命中。
        if (mOverlay.revealOnDown(event, getCurrentFocus())) return true;
        if (KeyUtil.isActionDown(event) & KeyUtil.isDownKey(event)) {
            // 下键路由：导航/焦点丢失 → 内容区首个可聚焦项（T-137 撤销二级直出，点播分类由点播页承载）
            // T-147（C 实测：导航聚焦时连按 DOWN 焦点不动、DOWN 被吞）根因：原实现只对
            // recycler.getChildAt(0) 调 requestFocus——首个子项是非聚焦表头时失败且 return false 吞键；
            // 改为深度优先找首个可聚焦后代，找不到则回落 super 不吞键。
            View focus = getCurrentFocus();
            // β31 修：旧条件 `focus.getParent() == topNav` 对胶囊**恒 false**（胶囊父级是
            // view_top_nav.xml 的内层根；本文件 773-775 行注释早已点明这条守卫失真）。
            // ⇒ 导航上按 DOWN 永远进不了"落内容区首项"分支，交给系统 focusSearch 又无候选，
            // 表现为"焦点钉在导航条、只能左右"（刘先生 2026-10-31 实测）。
            // 现改为**向上找祖先**判是否属于导航条（含胶囊/内层根/LOCAL 位）。
            if (focus == null || isInsideNavBar(focus)) {
                // β48 / 新5（C 实测：冷启第一下 DOWN 不动、第二下才落卡；二级页退回首页一次就落）：
                // 行为**一字未改**（仍是"交得出就吃、交不出放行系统"），只把这一拍的四个事实打出来，用来分辨两种成因——
                // ①rows=0 或 target=none＝冷启时内容区还没有可聚焦行（数据未到、只有 progress 占位），放行给系统后
                //   导航条本身没有向下候选（view_top_nav.xml 的 nextFocus 连线实测为 0），于是"没有可见结果"；
                // ②rows>0 且 target 有值而 gave=false＝交不出去（另一类问题，须单独查）。
                // 另留一个读码事实：findFirstFocusable（本文件下方）在**搜索过程中就对候选调 requestFocus**，
                // 它返回的 target 已是它自己试着聚焦过的那个 ⇒ 这里的 gave 是第二次聚焦的结果，不是纯探测。
                View target = findFirstFocusable(mBinding.recycler);
                boolean gave = target != null && target.requestFocus();
                Log.d("FireFlyHome", "home down nav focus=" + focusTag(focus)
                        + " rows=" + mBinding.recycler.getChildCount()
                        + " target=" + focusTag(target) + " gave=" + gave);
                if (gave) return true;
                return super.dispatchKeyEvent(event);
            }
        }
        // β4 / T-208（A 裁定 1）：上键顶边判定**整体换成共享探针**（NavOverlay#probeUp + revealToPage）。
        // 删掉的三条旧守卫：`canReveal()`（T-188-b 起恒真，已是死前提）、`focus.getParent()==topNav`
        // （胶囊的父级是 view_top_nav.xml 的内层根，不是 TopNavView ⇒ 恒 false）、
        // `NavOverlay.isTopPosition(recycler)`（VerticalGridView 的 position 里**标题行占独立位**，
        // 首排卡片恒 ≥1 ⇒ 恒 false）。三条同时失真，UP 才会落到系统几何搜索：
        // 靠左命中同水平带 LOGO、靠右命中 点播/直播 邻项（刘先生实测）。
        int verdict = mOverlay.probeUp(event, getCurrentFocus());
        if (verdict == NavOverlay.UP_EAT) return true;
        if (verdict == NavOverlay.UP_REVEAL) return mOverlay.revealToPage();
        // β10 / 组③第二步（H1 的正当修复，判据从计时改成状态）：
        // 能走到这里说明探针对本把 UP 的判定是 UP_NONE＝**没武装**，而唯一能造成"没武装"的成因
        // 已由 C 坐实（失败样本只有 action=1、没有 action=0 ⇒ 这把 UP 的 DOWN 落在正在收尾的子页窗口）。
        // 三条约束怎么满足：①**标记为真**才补 ⇒ DOWN 正常到达的按键一律走 β4 探针链路（标记早就被清了）；
        // ②**一次即消**＝命中后 clearReturnFlag("consume")，同一个返回不重复劫持；
        // ③**不设时间上限**（A 明令默认无上限；若加，代价见交包 §五）⇒ 用户隔 1s/3s/10s 再按都接得住。
        // 落点仍走与正常顶边**同一条** `revealToPage()`，不新增落点逻辑；抢不到焦点就不吃键（β26 教训）。
        if (event.getAction() == KeyEvent.ACTION_UP && event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP) {
            if (mReturnedNoDown) {
                clearReturnFlag("consume");
                boolean moved = mOverlay.revealToPage();
                Log.d("FireFlyHome", "no-arm orphanUp -> nav since=" + (System.currentTimeMillis() - mReturnAt)
                        + " moved=" + moved + " clearedBy=consume");
                return moved;
            }
            // 同一条 UP 没接住时留一行为什么（C 用它区分「被按键清了」和「压根没返回过」）。
            // 这条只在 UP_NONE 分支里打，正常按键到不了 ⇒ 不产生刷屏。
            Log.d("FireFlyHome", "no-arm orphanUp skipped since=" + (mReturnAt > 0 ? System.currentTimeMillis() - mReturnAt : -1)
                    + " clearedBy=" + mReturnClearedBy);
        }
        return super.dispatchKeyEvent(event);
    }

    /**
     * β10 / 组③：状态标记的唯一清除口（A 派单 §二）。
     * 只在标记**当前为真**时打留痕，避免每把键都刷一行；by 只用于日志与事后判读，不参与判定。
     */
    private void clearReturnFlag(String by) {
        if (!mReturnedNoDown) return;
        mReturnedNoDown = false;
        mReturnClearedBy = by;
        Log.d("FireFlyHome", "return flag clear by=" + by + " since=" + (System.currentTimeMillis() - mReturnAt));
    }

    /** β31：焦点是否在导航条内（胶囊父级是 view_top_nav 的内层根，不能只比一层父子）。 */
    private boolean isInsideNavBar(View v) {
        View navRoot = mBinding.navBar.getRoot();
        while (v != null) {
            if (v == navRoot || v == mBinding.navBar.topNav) return true;
            android.view.ViewParent p = v.getParent();
            v = (p instanceof View) ? (View) p : null;
        }
        return false;
    }

    /** T-147：深度优先取首个可聚焦后代（跳过表头/不可聚焦行），用于"下键进内容"兜底 */
    /**
     * β49 / 裁决2：焦点当前是否落在"加载中"占位行上（占位行本身，或其内部任意子 View）。
     * 只在结果回调**移除占位之前**调用；判据走 adapter 位置→itemView，比对持有焦点的行，不靠类名或 id。
     */
    private boolean isProgressFocused() {
        int position = mAdapter.indexOf("progress");
        if (position < 0) return false;
        View focus = getCurrentFocus();
        if (focus == null) return false;
        RecyclerView.ViewHolder holder = mBinding.recycler.findViewHolderForAdapterPosition(position);
        if (holder == null || holder.itemView == null) return false;
        return holder.itemView == focus || holder.itemView.hasFocus();
    }

    /**
     * β49 / 裁决2：把焦点从被移除的占位行交给内容区首个可聚焦行（一次性 pre-draw，同一次数据回调内注册）。
     * 落空时**不让焦点丢失**：交回导航「首页」胶囊（可见结果，不算丢键），并留痕一行给 C 对账。
     */
    private void transferFocusFromPlaceholder() {
        mBinding.recycler.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                mBinding.recycler.getViewTreeObserver().removeOnPreDrawListener(this);
                View target = findFirstFocusable(mBinding.recycler);
                boolean gave = target != null && target.requestFocus();
                if (!gave) gave = mBinding.navBar.topNav.requestFocusItem(R.id.nav_home);
                Log.d("FireFlyHome", "home placeholder transfer target=" + focusTag(target) + " gave=" + gave);
                return true;
            }
        });
    }

    /** β48 / 新5：`类名#资源entry名[左,上][右,下]`——与选台页 viewTag 同形式，便于和 uiautomator dump 的 bounds 直接对。 */
    private String focusTag(View v) {
        if (v == null) return "none";
        String name = "";
        int id = v.getId();
        if (id != View.NO_ID && (id & 0xFF000000) == 0x7F000000) {
            try {
                name = "#" + getResources().getResourceEntryName(id);
            } catch (Throwable ignored) {
                name = "";
            }
        }
        int[] loc = new int[2];
        v.getLocationInWindow(loc);
        return v.getClass().getSimpleName() + name + "[" + loc[0] + "," + loc[1] + "]["
                + (loc[0] + v.getWidth()) + "," + (loc[1] + v.getHeight()) + "]";
    }

    private View findFirstFocusable(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            if (child.isFocusable() && child.isEnabled() && child.requestFocus()) return child;
            if (child instanceof ViewGroup) {
                View found = findFirstFocusable((ViewGroup) child);
                if (found != null) return found;
            }
        }
        return null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        mClock.start();
        mNotice.recheck(this);
        // T-152（第三时机）：返回首页时幂等兜底显示浮层（show 不抢焦点、幂等）
        if (mOverlay != null) {
            mOverlay.show();
            Log.d("FireFlyHome", "onResume show");
        }
        // T-188-c：从其他页面 BACK 回首页 ⇒ 菜单焦点与高亮立刻归「首页」（不等系统焦点恢复，
        // 也不管上一页遗留在哪个 nav 项上）。（β47 / 新3：原先这里还会武装一次 BACK 缓冲 `mHomeBackAbsorbed`，
        // 那一次缓冲正是刘先生"第二下没反应"的元凶，现已整条删除，见 onBackInvoked 上方注释。）
        boolean returning = mLeavingHome;   // β7 / ②：先取，再消费（focusNavHome 靠它决定要不要开重钉窗）
        if (mLeavingHome) {
            mLeavingHome = false;
            // β10 / 组③：只有"从子页返回"才置标记（冷启动不置 ⇒ 组①链路一字不变；A 的「冷启动不得走」仍成立）
            mReturnAt = System.currentTimeMillis();
            mReturnedNoDown = true;
            mReturnClearedBy = "none";
            Log.d("FireFlyHome", "return flag on t=" + mReturnAt + " clearedBy=none");
        }
        // β7 / ②：只有“从别的页面返回”这一次恢复才开重钉窗（冷启动不钉，避免动到已验收的组①）。
        // R105（round105-B5）：返回先按离开卡身份恢复焦点——成功＝顶导只切高亮不抢焦（重钉窗不武装，
        // 防与恢复抢焦相撞）；身份缺失/找回失败＝原口径（focusNavHome：顶导首页项＋首下 UP 滚回第 0 行）。
        if (returning && tryRestoreLeaveFocus()) mBinding.navBar.topNav.setCurrent(R.id.nav_home);
        else focusNavHome("onResume", returning);
    }

    /**
     * T-188-c：把焦点与当前页高亮一起交回「首页」项。
     * setCurrent 只写 selected 态（T-162 起 selected 无底色，高亮视觉＝焦点态），
     * 所以判据"焦点=首页项"由 requestItem 直接保证；from 仅用于日志区分调用时机。
     * β7 / ②新增第二个参数：{@code armPins=true} 时在同步抢焦＋一帧复核之后，再按"有界多次钉"补钉
     * （上限 3 次、500ms 窗内、只针对焦点落进本页 recycler 子树的情形；本页一收到任意按键 DOWN 立即停）。
     */
    private void focusNavHome(String from, boolean armPins) {
        mBinding.navBar.topNav.setCurrent(R.id.nav_home);
        mBinding.navBar.topNav.requestItem(R.id.nav_home);
        // 与 setFocus() 同款 post 兜底：窗口重新获焦时系统可能把上一页遗留的焦点重新派发回来，
        // 一帧后复核——焦点不在导航条上才补，不在导航条内乱抢邻项。
        mBinding.navBar.topNav.post(() -> {
            View focus = getCurrentFocus();
            // β5 / 首页项①：这里原先写 `focus.getParent() == mBinding.navBar.topNav` —— **恒 false**
            // （胶囊的父级是 `view_top_nav.xml` 的内层 LinearLayoutCompat，不是 TopNavView 本身，
            // 见 TopNavView.isNavItem 的注释）。恒 false ⇒ `!onNav` 永远成立 ⇒ 这一帧后**又无条件抢一次**
            // nav_home，与①onResume 的首次抢焦、②系统重新派发上一页遗留焦点撞在一起，
            // 造成"BACK 回首页后第一把 UP 被判 moved-in-page 吃掉、第二把才回"。
            // 改判为"真的不在导航条 6 颗胶囊上才补抢"，其余行为不变。
            // 注：同一写法还残在 `:665`（DOWN 进内容分支），那是**行为变更**（现在靠系统几何已完成且已验收），
            // 本批按 A 裁定只修死条件、不动它，避免两个变量同时改。
            boolean onNav = mBinding.navBar.topNav.isNavItem(focus);
            if (!onNav) mBinding.navBar.topNav.requestItem(R.id.nav_home);
            // β47 / 新3：`backAbsorb=` 字段随该标记一起删除（旧串 `navHome focus from=… backAbsorb=…` 有意变更）
            Log.d("FireFlyHome", "navHome focus from=" + from + " recheck=" + !onNav);
        });
        if (armPins) armHomePins(from);
    }

    /** β7 / ②：开一个有界重钉窗（A 硬约束①上限 3 次／500ms；②本页收到任意 DOWN 即停）。 */
    private void armHomePins(String from) {
        mPinDeadline = System.currentTimeMillis() + PIN_WINDOW_MS;
        mPinStop = false;
        mPinAttempt = 0;
        startFocusChain();
        scheduleHomePin(from, 1);
    }

    /**
     * β8 / 取证 H3：恢复窗内的焦点迁移序列（A 要的答案是“onResume 后 500ms 里焦点是怎么从胶囊跑到内容行容器的”）。
     * 只在窗口开着（含 300ms 尾巴）时打，避免把整晚的焦点变化刷进日志；**不改变任何焦点走向**，纯观察者。
     */
    private void startFocusChain() {
        if (mChainVto != null || mChainListener != null) return;
        try {
            mChainVto = getWindow().getDecorView().getViewTreeObserver();
            mChainListener = (oldFocus, newFocus) -> {
                if (System.currentTimeMillis() > mPinDeadline + 300) return;
                Log.d("FireFlyHome", "focus chain t=" + System.currentTimeMillis()
                        + " old=" + pinViewName(oldFocus) + " v=" + pinViewName(newFocus));
            };
            mChainVto.addOnGlobalFocusChangeListener(mChainListener);
        } catch (Throwable t) {
            // 取证设施自身绝不把页面带崩
            mChainVto = null;
            mChainListener = null;
        }
    }

    private void stopFocusChain() {
        try {
            if (mChainVto != null && mChainListener != null && mChainVto.isAlive()) {
                mChainVto.removeOnGlobalFocusChangeListener(mChainListener);
            }
        } catch (Throwable ignored) {
        }
        mChainVto = null;
        mChainListener = null;
    }

    /**
     * β7 / ②：一次补钉。三条硬约束逐条落地——
     * · **只在本子树**：焦点必须落在 {@code mBinding.recycler} 子树内才抢；焦点已在胶囊、
     *   或在 LOGO／其它区域 ⇒ 一律不动（不"抢回已到导航/已到其它区域的焦点"）；
     * · **有界**：次数与时间窗双闸，任一超限即打 `pin giveup n=…` 并停；
     * · **让路**：{@code mPinStop} 为真（本页已收到任意按键 DOWN，或已 onPause 离开）⇒ 立即停，只留痕。
     * 每次结果都如实回报（`ok=` 由"重钉后焦点是否真在胶囊上"决定，不假装成功）。
     */
    private void scheduleHomePin(String from, int attempt) {
        mPinAttempt = attempt;
        mBinding.navBar.topNav.postDelayed(() -> {
            if (mPinStop) {
                Log.d("FireFlyHome", "navHome pin attempt=" + attempt + " stop=byKey focus=" + pinViewName(getCurrentFocus()));
                return;
            }
            View focus = getCurrentFocus();
            if (mBinding.navBar.topNav.isNavItem(focus)) {
                Log.d("FireFlyHome", "navHome pin attempt=" + attempt + " already=nav focus=" + pinViewName(focus) + " ok=true from=" + from);
                return;
            }
            boolean inContent = isDescendantOf(focus, mBinding.recycler);
            boolean expired = System.currentTimeMillis() > mPinDeadline;
            if (!inContent || expired) {
                Log.d("FireFlyHome", "navHome pin giveup n=" + attempt + " focus=" + pinViewName(focus)
                        + " inContent=" + inContent + " expired=" + expired + " from=" + from);
                return;
            }
            // β8 / 取证 H2（零行为变更）：C 的二轮实据是 `pin attempt=3 ok=false`——`requestItem` 抢不回焦点。
            // 这条探针把“抢不回”的四种可能一次分开：胶囊不可聚焦／被禁用／自身或父链不可见／菜单层还没归位。
            // 注意 `rf=`：原来调的 `requestItem(R.id.nav_home)` 内部就是 `navItemOf(nav_home).requestFocus()`
            // （TopNavView.navItemOf 默认分支返回的正是 binding.navHome 这同一个对象），
            // 这里改成直接对同一个 View 调 `requestFocus()` 只为**拿到返回值**，动作次数与顺序一字未加 ⇒ 行为等价。
            View home = mBinding.navBar.topNav.getBinding().navHome;
            View homeParent = (View) home.getParent();
            Log.d("FireFlyHome", "navHome pin probe attempt=" + attempt
                    + " focusable=" + home.isFocusable() + " fInTouch=" + home.isFocusableInTouchMode()
                    + " enabled=" + home.isEnabled() + " vis=" + home.getVisibility()
                    + " parent=" + (homeParent == null ? "null" : homeParent.getClass().getSimpleName())
                    + " parentVis=" + (homeParent == null ? -1 : homeParent.getVisibility())
                    + " barVis=" + mBinding.navBar.navMenu.getVisibility()
                    + " barTransY=" + mBinding.navBar.navMenu.getTranslationY()
                    + " windowFocus=" + hasWindowFocus());
            boolean rf = home.requestFocus();
            boolean ok = mBinding.navBar.topNav.isNavItem(getCurrentFocus());
            Log.d("FireFlyHome", "navHome pin attempt=" + attempt + " focus=" + pinViewName(focus)
                    + " rf=" + rf + " ok=" + ok + " from=" + from);
            if (!ok && attempt < PIN_MAX_ATTEMPTS) scheduleHomePin(from, attempt + 1);
        }, PIN_STEP_MS);
    }

    /** β7 / ②：焦点是否落在指定容器子树内（含自身）。 */
    private boolean isDescendantOf(View v, View ancestor) {
        for (View p = v; p != null; ) {
            if (p == ancestor) return true;
            if (!(p.getParent() instanceof View)) return false;
            p = (View) p.getParent();
        }
        return false;
    }

    /** β7 / ②：与探针同一口径的视图名（共享层已把 `null` 与"无 id 的内容卡"分开，不再一律 `none`）。 */
    private String pinViewName(View v) {
        return NavOverlay.probeViewName(v, getResources());
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // T-152（第一时机）：窗口获焦（首帧后）时幂等兜底显示浮层——此时 navMenu 已完成布局，
        // show 才真正把菜单层 translationY 归零（setOverlay 里的 post 可能早于布局完成）
        if (hasFocus && mOverlay != null) {
            mOverlay.show();
            Log.d("FireFlyHome", "onWindowFocus show");
        }
    }

    @Override
    protected void onPause() {
        // R107（热修时机加固）：捕获移到 super.onPause() **之前**＝此刻窗口焦点必在（之后 window
        // 可能已失焦→getCurrentFocus 归零＝恢复失据）；captureLeave 全路径 null 防护不抛（HOME/切应用/
        // BACK/深链离开一律安全）。
        captureLeave();   // R105（round105-B5）：离开前记内容卡身份（历史条目优先），返回时按身份恢复焦点
        super.onPause();
        mClock.stop();
        mLeavingHome = true;  // T-188-c：下一次 onResume 属"从别的页面返回"
        mPinStop = true;      // β7 / ②：离开首页即停掉未跑完的补钉（已 post 的那次会在回调里看到 stop 直接返回）
    }

    // ===== R105（round105-B5）：返回首页恢复离开时焦点（历史条目身份优先） =====

    /** 记录＝焦点卡若解析到 Vod（历史/收藏行同绑 VodTag keyed tag）存 name+site+id 三元身份；
     *  顶导/轮播/行标题等无身份焦点一律清空＝返回走原口径，不新增恢复面。 */
    private void captureLeave() {
        mLeaveName = null;
        mLeaveSite = null;
        mLeaveId = null;
        mLeaveFromHero = false;   // R118：与身份同批清零
        if (mAdapter == null) return;
        // R107（round105-B5 P0 崩溃热修）：绝不拿焦点子 View 直调外层取位（LP 类型必抛 ClassCastException）
        // ＝防崩父链上溯保留；行位仅对 recycler 直接子项取（LP 类型面天然安全）。
        // R114（round114-项④）：C round113 uiautomator 直证＝真机全树仅 2 个 GridView、零 RecyclerView 节点，
        // v9/v11 靠 `instanceof RecyclerView`（含 findCardRow 递归）恒不命中＝身份从未捕获。改＝不再猜容器
        // 类型：卡 Presenter bind 时给卡根绑 keyed tag（VodTag），此处从焦点沿父链（到 recycler 为界）
        // 取第一个带 tag 的视图；顶导/轮播/标题/非卡焦点无 tag＝自然不记；任何路径 null 返回零抛。
        View focus = getCurrentFocus();
        VodTag tag = null;
        boolean inHero = false;   // R118（round118-项①）：离页焦点源自轮播小横海报条（类型闸＝视图类非容器猜测＝真机可用）
        View v = focus;
        // R120（round120-项①死代码修，C round119 直证）：命中 tag_vod 不再 break＝记 tag 后继续上溯到
        // recycler 为界走完整祖先链——hero 卡根在 HomeHeroView **之下**，旧 break 令 inHero 恒 false＝
        // hero 分支死代码＝四笔全跨区。tag 取父链第一个命中（最贴焦点的卡根），后续祖先再带 tag 不覆盖。
        while (v != null && v != mBinding.recycler) {
            if (v instanceof HomeHeroView) inHero = true;
            Object t = v.getTag(R.id.tag_vod);
            if (tag == null && t instanceof VodTag) tag = (VodTag) t;
            android.view.ViewParent parent = v.getParent();
            v = (parent instanceof View) ? (View) parent : null;
        }
        if (tag == null || tag.name == null) return;
        mLeaveName = tag.name;
        mLeaveSite = tag.site;
        mLeaveId = tag.id;
        mLeaveFromHero = inHero;   // R118：来源区随身份同批记录（tag 无效＝不记＝恢复走原口径）
        View row = recyclerChildOf(focus);
        int rowPos = row == null ? -1 : mBinding.recycler.getChildAdapterPosition(row);   // 行＝recycler 直接子项＝LP 安全
        int[] rc = findLeaveCell();
        Log.d("FireFlyHome", "leave cap row=" + rowPos + " cell=" + (rc == null ? -1 : rc[1]));   // 纯位账零片名
    }

    /** R107：焦点 view 上溯父链求 recycler 直接子项（＝其所属卡）；不在内容树/无父可上＝null。 */
    private View recyclerChildOf(View focus) {
        View v = focus;
        while (v != null && v != mBinding.recycler) {
            android.view.ViewParent parent = v.getParent();
            if (parent == mBinding.recycler) return v;
            if (!(parent instanceof View)) return null;
            v = (View) parent;
        }
        return null;
    }

    /** 扁平行序换算：ItemBridgeAdapter 把 ListRow 展平成连续格位，逐行累加还原全局 pos 的 item。 */
    /** R109（round109-项①）：找回＝行内格位对 (i,j)，不再做「展平格位」换算（ItemBridgeAdapter
     *  不展平，旧 gpos 域错位＝身份恒空/落点错行双混淆）。site+id 全等优先（历史条目身份），
     *  其次同名片段（换源后 id 变仍尽量回原条目）；行结构已变（推荐整行重排）两者皆无＝null。
     *  R114（round114-项④）：格身份统一走 VodTag.of＝覆盖 Vod（推荐）/History（历史）/Keep（收藏）
     *  三容器（旧 `instanceof Vod` 单判＝历史/收藏行格永不匹配的第二处恒空根因）。 */
    private int[] findLeaveCell() {
        if (mLeaveName == null) return null;
        VodTag want = VodTag.identity(mLeaveName, mLeaveSite, mLeaveId);
        int[] fallback = null;
        for (int i = 0; i < mAdapter.size(); i++) {
            Object row = mAdapter.get(i);
            if (!(row instanceof ListRow)) continue;
            ObjectAdapter cells = ((ListRow) row).getAdapter();
            if (cells == null) continue;
            for (int j = 0; j < cells.size(); j++) {
                VodTag t = VodTag.of(cells.get(j));
                if (t == null || !t.same(want)) continue;
                if (t.full(want)) return new int[]{i, j};
                if (fallback == null) fallback = new int[]{i, j};
            }
        }
        return fallback;
    }

    private boolean tryRestoreLeaveFocus() {
        if (mLeaveName == null) {
            Log.d("FireFlyHome", "restore none (leave not captured)");
            mBinding.recycler.scrollToPosition(0);   // R111（项②）：无法恢复＝统一先置顶再 navHome（C 实测不置顶回归）
            return false;
        }
        // R118（round118-项①）：按离页来源分区恢复＝离开时焦点在 hero 小横海报条 → **只回 hero**
        // （同名竖卡不得抢走——C round117 实测美顺/明日乐园被 ListRow 抢位、梦响年代竖卡 miss 后不再回 hero）；
        // hero 源＝hero 行已卸载按 miss 口径；ListRow 源＝只回本区竖卡，miss 不跨区落 hero＝失败统一置顶＋navHome。
        if (mLeaveFromHero) {
            int hp = heroRowIndex();
            if (hp >= 0) {
                mBinding.recycler.setSelectedPosition(hp);
                restoreHeroStep(hp, VodTag.identity(mLeaveName, mLeaveSite, mLeaveId), 1);
                return true;
            }
            Log.d("FireFlyHome", "restore miss pos=-1 name=" + mLeaveName);
            mBinding.recycler.scrollToPosition(0);
            return false;
        }
        int[] rc = findLeaveCell();
        if (rc == null) {
            Log.d("FireFlyHome", "restore miss pos=-1 name=" + mLeaveName);
            mBinding.recycler.scrollToPosition(0);   // R111（项②）：找回失败同路＝置顶＋navHome
            return false;
        }
        Log.d("FireFlyHome", "restore leave pos=" + rc[0] + "/" + rc[1] + " name=" + mLeaveName);
        mBinding.recycler.setSelectedPosition(rc[0]);
        restoreLeaveStep(rc[0], rc[1], 1);
        return true;
    }

    /** R109（项①）：恢复落焦＝外层 setSelectedPosition(行位) 把行滚入视口，再最多复核 3 拍拿
     *  行 ViewHolder 抢焦（内层懒载，行到位后格才绑定）；拿不到＝回落原口径并滚回顶部
     *  （B5 失败态＝顶导首页项＋内容最上）。
     *  R114（round114-项④）：格定位＝从外层行 itemView 子树递归找 keyed tag 身份匹配（site+id
     *  全等优先、同名兜底）且可聚焦的卡根＝不再依赖内层容器类型（真机仅 GridView 节点）。 */
    private void restoreLeaveStep(int row, int cell, int attempt) {
        RecyclerView.ViewHolder rvh = mBinding.recycler.findViewHolderForAdapterPosition(row);
        View target = null;
        if (rvh != null && rvh.itemView instanceof ViewGroup) {
            VodTag want = VodTag.identity(mLeaveName, mLeaveSite, mLeaveId);
            ViewGroup root = (ViewGroup) rvh.itemView;
            target = findTaggedCard(root, want, true);            // 全等优先
            if (target == null) target = findTaggedCard(root, want, false);   // 同名兜底
        }
        if (target != null && target.requestFocus()) return;
        if (attempt < 3) {
            mBinding.recycler.post(() -> restoreLeaveStep(row, cell, attempt + 1));
            return;
        }
        Log.d("FireFlyHome", "restore miss pos=" + row + "/" + cell);
        mBinding.recycler.scrollToPosition(0);
        focusNavHome("onResume-restoreFail", false);
    }

    /** R116（round116-项①）：hero 行定位＝扫 mAdapter 找 HomeHero 项（恒 0 行，防未来位次变）。 */
    private int heroRowIndex() {
        if (mAdapter == null) return -1;
        for (int i = 0; i < mAdapter.size(); i++) {
            if (mAdapter.get(i) instanceof HomeHero) return i;
        }
        return -1;
    }

    /** R116（round116-项①）：hero 恢复＝行 VH itemView 即 HomeHeroView，按 tag 身份取卡下标
     *  （全等优先/同名兜底在其内）→切页＋可见＋抢焦；3 拍有界（strip 懒重建/未 bind）；
     *  拿不到＝miss 账＋置顶＋navHome＝与 ListRow 路失败口径逐字同。 */
    private void restoreHeroStep(int rowPos, VodTag want, int attempt) {
        RecyclerView.ViewHolder rvh = mBinding.recycler.findViewHolderForAdapterPosition(rowPos);
        View iv = rvh != null ? rvh.itemView : null;
        if (iv instanceof HomeHeroView) {
            HomeHeroView hv = (HomeHeroView) iv;
            int idx = hv.taggedCardIndex(want);
            if (idx >= 0 && hv.focusTaggedCard(idx)) {
                Log.d("FireFlyHome", "restore leave pos=" + rowPos + "/" + idx + " name=" + mLeaveName);
                return;
            }
        }
        if (attempt < 3) {
            mBinding.recycler.post(() -> restoreHeroStep(rowPos, want, attempt + 1));
            return;
        }
        Log.d("FireFlyHome", "restore miss pos=" + rowPos + "/-1");
        mBinding.recycler.scrollToPosition(0);
        focusNavHome("onResume-restoreFail", false);
    }

    /** R114（round114-项④）：子树递归找带 keyed tag 身份匹配且可聚焦的卡根；无＝null（不猜容器）。 */
    private View findTaggedCard(ViewGroup root, VodTag want, boolean full) {
        for (int i = 0; i < root.getChildCount(); i++) {
            View c = root.getChildAt(i);
            Object t = c.getTag(R.id.tag_vod);
            if (t instanceof VodTag && c.isFocusable() && (full ? ((VodTag) t).full(want) : ((VodTag) t).same(want))) {
                return c;
            }
            if (c instanceof ViewGroup) {
                View found = findTaggedCard((ViewGroup) c, want, full);
                if (found != null) return found;
            }
        }
        return null;
    }

    @Override
    protected void onBackInvoked() {
        // β47 / 新3（A 单一指令）：**T-188-c 的 `mHomeBackAbsorbed` 缓冲层整条删除**。
        // C 的真机原文（`Test/evidence/round3-beta73/b73-runB.log:3/5/7/9`）显示：从二级页起，BACK#1 回首页、
        // BACK#2 被这一层吃掉只做归位（`home back absorb=navHome`）、BACK#3 才弹框——就是刘先生数的"三次"。
        // 现在的链固定为 `非导航态 → 导航态（焦点交 nav_home）→ 退出弹框`，**第二下必弹框、不留空按**。
        // 回滚点：本注释以下、`if (mBinding.progressLayout.isProgress())` 以上，恢复
        // `if (mHomeBackAbsorbed) { … focusNavHome("backAbsorb", true); … return; }`（β47 快照前的 :1024-1033）。
        if (mBinding.progressLayout.isProgress()) {
            showContent();
        } else if (mPresenter.isDelete()) {
            setHistoryDelete(false);
        } else if (mKeepPresenter != null && mKeepPresenter.isDelete()) {
            // T-303：BACK 退出收藏删除态，与历史侧同一条链上的第二个判据（一次 BACK 退一个，先历史后收藏）
            setKeepDelete(false);
        } else if (!mBinding.navBar.topNav.isNavItem(getCurrentFocus())) {
            // β46 / 新3（**最终口径＝A 15:40 最终指令「代码态 r7 就是最终态」**；此前两轮相反裁决按该指令作废）：
            // 现象＝焦点在海报里要按三次 BACK 才出退出提示。根因实测：链里那层
            // `getSelectedPosition() != 0 → scrollToPosition(0)` 把第一下变成"内容滚回第 0 行"（刘先生认可这一下），
            // 但 leanback 的 `selectedPosition` 要下一拍才归 0 ⇒ 第二下常常还停在这一层（再滚一次＝看着没反应），
            // 第三下才走到弹框——正好对上他数的三次。
            // 现按 A 的口径改：**第一下把焦点交给导航「首页」项，页面内容不动**（不跳历史、不滚列表），
            // 第二下焦点已在导航条上 ⇒ 直接落到"服务在跑→后台化 / 否则→弹退出框"。交不出去时**不吞这一键**，
            // 继续往下走同一链，保证任何一次 BACK 都有可见结果（刘先生铁律：不得吃键）。
            // 判据只看**在不在导航条**（6 颗胶囊任一，`isNavItem` 按视图身份比较），不看具体哪一颗。
            // 我按 16:01 那轮"先回首页"临时加过的 `isHomeNavFocused()` 已按最终指令删除；回退点＝同目录
            // `dev-ledger-b73.md` 第一节，改回只动这一个条件表达式。
            mBinding.navBar.topNav.setCurrent(R.id.nav_home);
            View from = getCurrentFocus();
            boolean moved = mBinding.navBar.topNav.requestFocusItem(R.id.nav_home);
            Log.d("FireFlyBack", "home back -> nav home focus moved=" + moved
                    + " from=" + (from == null ? "null" : from.getId())
                    + " row=" + mBinding.recycler.getSelectedPosition());
            if (moved) return;
        } else if (PlaybackService.isRunning()) {
            // β44 / B1（A 定稿第 3 点「播放服务在跑时保持现状」）：在看直播/播放时按 BACK，要的是
            // "回后台继续播"，不是退出 ⇒ 这一支**不弹确认**、仍走 moveToBackground。
            Util.moveToBackground(this);
            // β45 / 缺陷2：这条路径原先零日志（C 无从判"是走了后台化还是漏按了"），补一条 FireFlyBack 留痕。
            Log.d("FireFlyBack", "home back -> moveToBackground (service running, no dialog)");
        } else {
            // β44 / B1（A 定稿第 2 点）：原先这里直接 finish＝退出，现改为**两键式确认框**（不借用更新公告那套
            // 自定义布局；样式照 SettingActivity:419 的 MaterialAlertDialog，自动吃 β21/T-331 的 16dp 圆角）。
            // β47 / 新3：原先这里写着"`mHomeBackAbsorbed` 那一次归位不吃退出（按 A 定稿原样保留）"——该层已删除，
            // 所以确认框现在就是"焦点已在导航条上的那一下"必出现（β44 的两键式确认语义不变）。
            showExitDialog();
        }
    }

    /** β44 / B1：首页退出确认框（仅无播放服务时到达）。BACK 关框不退出＝默认 cancelable。 */
    private void showExitDialog() {
        // β45 / 缺陷1＋2（C 真机 K9-K10）：日志 tag 从 `FireFlyHome` 换成 `FireFlyBack`——C 的抓法就是
        // `logcat -s FireFlyBack:*`，旧 tag 下这两条永远抓不到（K10 报"confirmed 命中 0"的一半原因是这个）。
        Log.d("FireFlyBack", "home back -> exitDialog show");
        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.exit_app_title)
                .setMessage(R.string.exit_app_msg)
                .setNegativeButton(R.string.dialog_negative, (d, which) -> Log.d("FireFlyBack", "home exit dialog cancel=button"))
                .setPositiveButton(R.string.dialog_positive, (d, which) -> {
                    Log.d("FireFlyBack", "home exit dialog confirm=finishAffinity");
                    // 改 `finish()` → `finishAffinity()`：`finish()` 只关**这一个**首页实例，而首页可能被外部入口
                    // 或 CLEAR_TOP 复用路径再叠一个实例在下面 ⇒ 关掉上面那个，`mCurrentFocus` 仍是 HomeActivity、
                    // 进程也还在（C 实测 act=HomeActivity、pid 不变）。`finishAffinity()` 一次收掉本任务里我方
                    // 全部 Activity ⇒ 与"退出应用"的字面语义一致。
                    finishAffinity();
                })
                .setOnCancelListener(d -> Log.d("FireFlyBack", "home exit dialog cancel=backDismiss"))
                .show();
        // β46 / 新4（A 派单，刘先生原话「退出提示的默认焦点在确定上，请移到取消上」）：TV 无触屏，弹框一出来
        // 焦点落在哪颗键＝遥控器 OK 就执行哪颗。β44 把焦点给了「确定」（当时为了"能验退出链路"），实际风险是
        // **误触直接退出**——现按 A/刘先生的要求改给「取消」（`dialog_negative`），确定仍可左右移焦后按 OK 执行。
        // 字段照旧全打，C 一眼能分辨"没绑上"还是"绑上了没拿到焦点"。
        android.view.View cancel = dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE);
        Log.d("FireFlyBack", "home exit dialog focus=cancel bound=" + (cancel != null)
                + " focusable=" + (cancel != null && cancel.isFocusable())
                + " clickable=" + (cancel != null && cancel.isClickable())
                + " requestFocus=" + (cancel != null && cancel.requestFocus()));
    }

    @Override
    protected void onDestroy() {
        mRecHandler.removeCallbacksAndMessages(null);   // R103（round103-3）：页面销毁取消在途自愈
        stopFocusChain();   // β8 / 取证 H3：观察者随页面注销（挂在窗口 VTO 上，不注销会留到窗口销毁）
        DLNARendererService.stop(this);
        LiveConfig.get().clear();
        VodConfig.get().clear();
        AppDatabase.backup();
        OkHttp.get().clear();
        Source.get().exit();
        Server.get().stop();
        super.onDestroy();
    }
}
