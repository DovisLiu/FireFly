package com.firefly.tv.ui.activity;

import android.text.SpannableStringBuilder;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import androidx.core.content.ContextCompat;
import android.view.KeyEvent;
import android.view.TextureView;
import android.view.ViewTreeObserver;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;
import androidx.viewbinding.ViewBinding;

import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.RequestOptions;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.target.Target;
import com.bumptech.glide.request.transition.Transition;
import com.firefly.tv.R;
import com.firefly.tv.api.config.VodConfig;
import com.firefly.tv.bean.DetailBg;
import com.firefly.tv.bean.DetailLog;
import com.firefly.tv.bean.Episode;
import com.firefly.tv.bean.EpisodeOrder;
import com.firefly.tv.bean.FavLog;
import com.firefly.tv.bean.Flag;
import com.firefly.tv.bean.History;
import com.firefly.tv.bean.Keep;
import com.firefly.tv.bean.Result;
import com.firefly.tv.bean.Site;
import com.firefly.tv.bean.Vod;
import com.firefly.tv.databinding.ActivityDetailBinding;
import com.firefly.tv.databinding.AdapterDetailEpisodeBinding;
import com.firefly.tv.databinding.AdapterDetailFlagBinding;
import com.firefly.tv.databinding.AdapterSourceBinding;
import com.firefly.tv.databinding.AdapterDetailCastBinding;   // R39-B：影片介绍弹窗演员卡
import com.firefly.tv.databinding.DialogDetailDescBinding;
import com.firefly.tv.databinding.DialogDetailPersonBinding;  // R39-B：点演员人物简介子层
import com.firefly.tv.event.RefreshEvent;
import com.firefly.tv.model.SiteViewModel;
import com.firefly.tv.player.config.EffectiveConfig;
import com.firefly.tv.player.exo.ExoMediaSourceFactory;
import com.firefly.tv.player.media.MediaItemFactory;
import com.firefly.tv.player.media.PlaySpec;
import com.firefly.tv.playback.vod.VodHistoryPolicy;
import com.firefly.tv.setting.Setting;   // β19 / T-313：点播预览开关
import com.firefly.tv.api.SiteApi;
import com.firefly.tv.ui.base.BaseActivity;
import com.firefly.tv.ui.custom.MetaRow;
import android.graphics.drawable.BitmapDrawable;
import com.firefly.tv.utils.ResUtil;   // β19 / T-311：换源列表的行内间距
import com.firefly.tv.utils.PosterWash;
import com.firefly.tv.utils.EpisodeNameUtil;   // β35 模块 B：选集显示名四步裁剪（TV 内部共用 util）
import com.firefly.tv.utils.BackdropDiscovery;
import com.firefly.tv.utils.TmdbKeyPool;   // 2.2.0-B2 rev3：有可用 Key 才尝试透明标题 Logo
import com.firefly.tv.utils.TmdbMeta;   // R39-A（TV 计划 §2.1）：共享 TMDB 元数据层（弹窗/元信息行数据源）
import com.firefly.tv.utils.ImgUtil;
import com.firefly.tv.utils.Notify;
import com.firefly.tv.utils.Task;

import org.json.JSONArray;   // R39-B：meta JSON 读取
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * TV 2.0 详情页（1.3.0-beta2，规格 tv-2.0-ui-spec.md §3.3 定稿）。
 * 单页两态：确认态（线路+选集）/ 换源态（顶部源选择行+线路+选集）。
 * 层级导航（v1.8/v1.9）：源行(≥2 源)/线路行(≥2 线路)/集数网格，单选项层隐藏；
 * 焦点在源/线路行=行内切值（去抖，下层跟随刷新，零预览请求）；OK=焦点下移；集数 OK=播放。
 * 背景锁定海报：换源永不刷新（拍板 11）。
 * 背景静音预览（v1.9）列入 beta3 与直播预览统一接入。
 */
public class DetailActivity extends BaseActivity {

    // T-301⑤（A 派单：源层下线）：确认态与换源态两枚状态常量随换源态一并删除，页面只余确认态。
    // β17 / T-301②：线路行选中态的局部刷新 payload（配合「关 change 动画」才保得住焦点，见 FlagAdapter#setSelected）
    private static final String PAYLOAD_SELECTION = "flag-selection";
    private static final String PAYLOAD_EPISODE_SELECTION = "episode-selection";

    // T-184（Round 39）建，β8 / 海报改：文字区判据与遮罩参数**必须与 res/drawable/shape_detail_scrim.xml 逐值对齐**
    // （证据行 dim 是用这组数算出来的，改 drawable 不改常量 = 日志失真）。
    // β8 水平档：左 #E6 → 全透明，止于屏宽 58%（旧三段 E0/CC/80 作废 ⇒ SCRIM_MID_A / SCRIM_RIGHT_A 删除）。
    private static final float SCRIM_LEFT_A = 0xE6 / 255f;
    private static final float SCRIM_STOP_FRACTION = 0.58f;
    private static final float SCRIM_BOTTOM_A = 0x99 / 255f;
    private static final float SCRIM_BOTTOM_DP = 120f;
    // β8 / 海报（A 裁定三条）：竖版时背景层退化为“同图模糊 ＋ 逐像素压暗 50%”的延展底。
    // **不再用 ImageView.setAlpha**：alpha 是与页面底色混合（整体发灰），乘算是把图本身压暗（才是效果图那种层次）。
    // 旧 FILL_DIM_ALPHA=0.30（T-187-b 的“铺底层强压暗”）随本批下线——它与新写法是同一位置的两种解法，不并存。
    // β11 / 组B 三轮（A 定位＝「问题不是过渡太窄，是背景内容与主体不同源」⇒ 改成接缝连续）：
    // 延展层不再模糊，改成「主体左缘那一列横向拉伸」，纵向映射与主体层完全一致 ⇒ 接缝处背景值＝主体首列值（构造性相等）。
    // 旧的 BLUR_*（同图 centerCrop 到 480×270 → 3× 盒式模糊 → ×0.50 压暗）与 FEATHER_*（接缝居中 32px／右覆反向渐隐 96px 的羽化带）
    // **整块下线**，连带 BlurUtil.java 与模糊图磁盘缓存（PNG＋LRU 50）一起删；理由与算式见 PosterWash 类注释与本轮 INDEX。
    private static final int WASH_WIDTH = 96;             // 延展小图列数（水平方向是常数，96 列足够表达斜坡；每列≈20 屏幕像素）
    private static final int WASH_PLATEAU_PX = 96;        // 贴接缝的全亮平台：k≡1，连续性的来源（这一段一压暗就破 ≤2/255）
    private static final int WASH_RAMP_PX = 320;          // 平台向左降到 kMin 的斜坡宽（推导：Δk≈0.6 摊到 320px≈0.002/px，不构成单列峰值）
    private static final float WASH_TARGET_RATIO = 0.50f; // 左区/全图 平均亮度目标（判据上限 0.55，留一档余量）
    // 判据文字区（A 第二节 = 1920×1080 上的 x≤1400、y320–900），按视图尺寸等比折算，非 1080p 也不跑偏
    private static final float TEXT_RIGHT_FRACTION = 1400f / 1920f;
    private static final float TEXT_TOP_FRACTION = 320f / 1080f;
    private static final float TEXT_BOTTOM_FRACTION = 900f / 1080f;
    // 缩样采样：长边 ≤96、网格步长 20px（1080p 文字区约 70×29=2030 点，主线程一次 <1ms 量级）
    private static final int SAMPLE_MAX = 96;
    private static final int SAMPLE_STEP = 20;

    private ActivityDetailBinding mBinding;
    private SiteViewModel mViewModel;
    // T-301⑤：顶部可切换源行的适配器随源层下线删除
    // T-301⑤：底部只读源行的适配器随源层下线删除
    private FlagAdapter mFlagAdapter;
    private final FlagBrowseState mFlagBrowse = new FlagBrowseState();
    // β19 / T-311：页内换源列表（数据仍是 mSourceList，不新增网络请求）；两个状态位只服务"展开/收起"
    private SourceRowAdapter mSourceRowAdapter;
    private boolean mSourceRowOpen;
    // R31 / 项 1：展开换源前记录 ScrollView scrollY，收起时回原位（－1＝未展开态）。
    private int mSourceOpenScrollY = -1;
    // R34 / FAIL①（C round33：Prada/唐伯虎 scrollDelta=−4、AV5=−35 恒负不滚）：beta10 的 delta 在 post 首帧
    // 测得，彼时换源行 RecyclerView 仅量到 ≈46px（终态 ≈96px）＝测量时机早于展开终态 ⇒ 恒被低估 ≈50px。
    // 改「布局稳定回算」：sourceRowWrap 尺寸每次变化都按**当前剩余溢出量**重算并补滚（幂等，不多滚），
    // 收起/重绑/代际变化即摘除监听（防旧片回调滚新片）。
    private View.OnLayoutChangeListener mSourceSettle;
    private int mSourceSettleGen;
    // β20 / T-322：选集单行的焦点记忆位（-1=无记忆）。只由选集卡焦点监听写入（C3：只记录不抢焦），
    // 换线路/换源重绑数据时在 selectFlag/switchSource 链里复位为 -1（新数据旧位置无意义）。
    private int mEpisodeFocusPos = -1;
    private int mFocusRequestSerial;
    // β20 / T-321：简介全文弹层的单实例闸（连点 OK 不叠第二层）。
    private boolean mDescDialogOpen;
    private EpisodeAdapter mEpisodeAdapter;
    private Vod mVideo;
    private String mKey;
    private String mId;
    private String mName;
    private String mPic;
    /** R93（手测②）：详情当前**已应用**的横版背景 URL（＝bgFill 上屏同源件）；起播 intent 传给
     *  缓冲页做「同底图」；竖版主体/失败即清空＝缓冲页自动回退竖版 pic。 */
    private String mBgWideUrl = "";
    private boolean mWide169Tried;   // R97（手测3）：非16:9 绕缓存重取的每-bind 有界闸
    private String mWaitWideUrl = "";   // R105（round105-B4）：进页等待横版底图幂等 URL
    // T-301④：切源前记下的「当前集名」，供新源 bind() 做同名优先保持；取用一次即清（不污染非换源的 bind）。
    private String mKeepEpisodeName;
    private final List<Vod> mSourceList = new ArrayList<>();
    private final Set<String> mSourceKeys = new HashSet<>();
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    // β13 / T-221（A 裁定"主修＋诊断一起上"）：那根"进入后约 1 秒消失"的偏白竖线有两个候选 x——
    // 1816（＝源行右边界，1920−52dp，本机 density 2.0）与 1138（海报接缝）。下面三组探针把首帧与 +1200ms
    // 的同三个量各打一行，一次看死：过滚动模式＋各滚动区右界（假设①）、预览指示可见性（假设②）、焦点落点（假设③）。
    private static final long EDGE_PROBE_LATE_MS = 1200;
    private Runnable mEdgeProbeLate;
    private boolean mEdgeProbeDone;
    private Runnable mSourcePending;
    // 实时预览（spec §3.3 v1.9）：焦点驱动，源/线路行零请求
    private ExoPlayer mPreviewPlayer;
    private Episode mPreviewEpisode;
    // T-302：预览保比例居中用的变换矩阵（TextureView.setTransform 专用，不新建视图、不改尺寸）
    private final Matrix mPreviewMatrix = new Matrix();
    private boolean mPreviewFitRetried;
    private int mPreviewToken;
    private Runnable mPreviewPending;
    private boolean mBoundOnce;
    private boolean mReturnedFromPlayer;
    // T-178（Round 37 真机回归）：首屏初始焦点兜底状态——tries 限制重试帧数，rescued 保证"窗口抢焦"只纠正一次
    private int mInitFocusTries;
    private boolean mInitFocusRescued;
    // T-178 兜底闸门：用户一旦按键（OK/方向/返回…），初始焦点纠正永久停止，绝不与用户抢焦点
    private boolean mKeySeen;
    // T-146（D-1 甲）：跨站点源搜索**全生命周期只发一次**的幂等标记（进页面即后台触发，
    // 换源弹窗与页面状态日志共用同一份名单，不重复请求、不阻塞主流程）
    private boolean mSourceSearched;
    // T-301⑤：原「名单未就绪先暂存焦点、喂完再落当前源卡」的挂起标记随换源态整段下线删除。
    // T-301③：源名单三态（loading＝名单未回、none＝无结果、only＝单站点）；只用于弹窗跳过原因与状态日志，不再驱动占位文案
    private static final int SOURCE_LOADING = 0;
    private static final int SOURCE_NONE = 1;
    private static final int SOURCE_ONLY = 2;
    private int mSourceState = SOURCE_LOADING;
    private final ExecutorService mPreviewExecutor = Executors.newSingleThreadExecutor();
    // β8 / 海报 P3：背景层状态（证据行要按“屏上此刻到底是哪张底图”来算，不能只按取图档位算）。
    private Drawable mBgResource;        // 主体层那张 Drawable（横竖版都一样），背景层变化后要重算证据行
    private Bitmap mBgWash;             // β11 竖版：屏上背景层实际显示的延展小图（主体左缘列横向拉伸＋逐列亮度斜坡）；横版＝null
    private boolean mBgSlide;            // 本次背景档位（true=横版真图直铺）
    private boolean mBgSlideFirst;       // β25/T-333：当前背景请求＝slide 首试（失败⇒探测 pic 降级一次）
    private String mFillTag = "pending"; // 证据行 fill= 取值：slideCrop / pending / wash / washNa（β11 起 blur50／rawCrop／cache 下线）
    private int mWashGen;                  // β11：取图代际号——换源后旧的后台延展结果必须作废（否则旧列贴到新图上）
    private Runnable mWashTask;            // β11：延展层在后台线程算；换源与销毁时作废
    // 2.2.0-B1（SRS §6.3.1）：横版背景发现/缓存链的代际与 watchdog（紧邻既有字段区，不动既有字段）。
    // mBindGen＝bind 代际（bind/onDestroy 无条件 ++）；mBgGen＝loadBg 入口代际（每次 ++，与 mWashGen 各自独立）；
    // mBgToken＝最近一次发现会话 token；mBgPending＝四参 loadBg 入口消费的后台链上下文。
    private int mBindGen;
    private int mBgGen;
    private int mBgToken;
    private Runnable mBgWatchdog;
    private BgTask mBgPending;
    private boolean mOriginalChainStarted;   // 2.2.0-B1：原链每 bind 最多启动一次（缓存失败补启也走这条闸）
    // 2.2.0-B2 rev3（新 SRS §1.3）：透明标题 Logo 链——bind 起 1200ms 定时、代际作废、命中/回退互斥。
    private int mLogoGen;                    // bind/超时/销毁 ++：旧 Glide 结果与迟到的发现结果凭此作废
    private int mLogoEpoch;                  // bind 时捕获的发现器 epoch（与 mLogoGen 双闸防串页）
    private Runnable mLogoTimer;
    private long mLogoStartMs;
    private boolean mLogoSettled;            // 已出终态行（hit/miss/error/stale 之一）⇒ 定时器不再补 timeout
    private boolean mLogoTimedOut;           // R43-A1：显示闸到点已打 timeout；同 bindGen/epoch 内迟到成功仍显示（state=late_hit）
    // R39-A/B（TV 计划 §2.1）：当前片 TMDB 元数据面（bind 缓存优先直灌；弹窗与元信息行的唯一数据源）。
    // mMetaJson＝裁剪后 JSON（null＝无）；mMetaId/Type/Poster＝本次生效身份（putMeta 迟到写回同款三元组）。
    private String mMetaJson;
    private int mMetaId;
    private String mMetaType = "";
    private String mMetaPoster = "";
    private boolean mMetaFetching;           // 每 bind 至多一次补查（含 stale 后台刷新）
    private double mDbRating;                // R43-A5：本 bind 豆瓣评分（0＝未取到；缓存优先/每 bind 一次补查）
    private boolean mRatingFetching;         // R43-A5：每 bind 至多一次评分补查
    private androidx.appcompat.app.AlertDialog mMetaDialog;      // 影片介绍弹窗单实例（mDescDialogOpen 闸）
    private DialogDetailDescBinding mMetaVb;                     // 弹窗视图引用＝元数据迟到时逐字段刷新用
    private final CastAdapter mCastAdapter = new CastAdapter();  // R39-B：弹窗演员表（数据随 bind 复位）
    private androidx.appcompat.app.AlertDialog mPersonDialog;    // R39-B：人物简介子层
    private int mPersonGen;                  // 人物弹窗代际（关窗/重开即作废在途回调）

    // R37 / 问题②之三（A 初判成立）：/original 大图（AV5 2992×992）真机冷下载 1200ms 常超时＝「底图能出、
    // 标题图不出」主因之一（底图有 4s watchdog）；显示预算提至 2000ms——文字标题全程在位不空白，
    // 超时仍回 GONE＋timeout 日志（本闸从发起加载起算口径不变，A 裁定 round25）。
    // R43-A1（TV 计划 beta3，刘先生「标题图经常不出」复核 b）：显示闸 2000→**3000ms** 与发现/底图预算对齐；
    // 且闸到点不再作废 gen——同 bindGen/epoch 内迟到成功仍显示（见 mLogoTimer/late_hit）。
    private static final long LOGO_BUDGET_MS = 3000L;

    /** 2.2.0-B1：后台链（发现命中替换／缓存直铺）一次取图的上下文；原链不走这里（onFail=null，行为零变化）。 */
    private static final class BgTask {
        final String src;
        final String url;
        final String name;
        final String year;
        final int bindGen;
        final int token;
        final long dispatchMs;
        final Runnable onFail;
        final String logo;       // rev3：TMDB 命中同带的 Logo（写入正缓存 logo 字段；可 null）
        // R39-A3：TMDB 命中身份三元组随背景一起写入同一正缓存条目（tmdb_id/tmdb_type/poster）。
        final int foundId;
        final String foundType;
        final String foundPoster;
        final boolean require169;   // R97（手测3）：宽 refresh 任务＝只接受解码 |iw/ih−16/9|≤0.05 的图（不合格＝保旧图不入层）
        boolean failed;
        boolean done;      // pass2 修复1：图片已合格应用——watchdog 迟到触发必须被此闸拦下（防缓存命中 4s 后被误杀回退原链）

        BgTask(String src, String url, String name, String year, int bindGen, int token, Runnable onFail, String logo,
               int foundId, String foundType, String foundPoster, boolean require169) {
            this.src = src;
            this.url = url;
            this.name = name;
            this.year = year;
            this.bindGen = bindGen;
            this.token = token;
            this.dispatchMs = System.currentTimeMillis();
            this.onFail = onFail;
            this.logo = logo;
            this.foundId = foundId;
            this.foundType = foundType;
            this.foundPoster = foundPoster;
            this.require169 = require169;
        }
    }


    public static void start(Activity activity, String key, String id, String name, String pic) {
        start(activity, key, id, name, pic, false);
    }

    // Round 38 / R2②：原 startForSource(...)（播放页"换源"按钮 → 直接展开换源态）随按钮一并删除，
    // 全工程已无调用方；autoSource 通道（下方私有 start + :156 读取）保留，
    // 换源统一改由底部「换源」按钮弹出源名单（T-301②③）。
    private static void start(Activity activity, String key, String id, String name, String pic, boolean autoSource) {
        Intent intent = new Intent(activity, DetailActivity.class);
        intent.putExtra("key", key);
        intent.putExtra("id", id);
        intent.putExtra("name", name);
        intent.putExtra("pic", pic);
        intent.putExtra("autoSource", autoSource);
        activity.startActivity(intent);
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityDetailBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        mKey = getIntent().getStringExtra("key");
        mId = getIntent().getStringExtra("id");
        mName = getIntent().getStringExtra("name");
        mPic = getIntent().getStringExtra("pic");
        if (mName == null) mName = "";
        mBinding.progressLayout.showProgress();
        // R105（round105-B4）：进详情等待双形态——已缓存横版＝横版图底＋「正在加载中」轮转点
        // （无圆转圈、无 LOGO 叠加）；无横版缓存＝品牌启动动画（纯黑＋25% 横版 LOGO）。横版判定
        // 沿用现有横版缓存/发现链（cachedByName 片名命中，与 bind 侧缓存判定同索引）。
        BackdropDiscovery.Result waitCache = BackdropDiscovery.cachedByName(mName);
        if (waitCache != null && waitCache.wide169 && !waitCache.url.isEmpty()) applyWideWait(waitCache.url);
        // β20 / T-316：播放图标 vector 固有 24dp，胶囊规格要 20px（10dp）⇒ 就地重设 compound drawable 的 bounds，
        // 不改 vector 本体（ic_widget_play 还被其他布局引用）。间距由布局 drawablePadding=@dimen/detail_btn_icon_gap 承担。
        android.graphics.drawable.Drawable playIcon = mBinding.play.getCompoundDrawablesRelative()[0];
        if (playIcon != null) {
            // R30 / 项 7 → R31（刘先生「beta8 仍不够大」）：detail_play_icon 20→24dp＝48px，且 drawableStart
            // 换满视口专用件 ic_detail_play（旧 ic_widget_play path 仅占 11/24×14/24＝放大不显大根因）；
            // 仍只重设 bounds，ic_widget_play 本体与他页引用不动；胶囊 80px 高居中、宽自适应、padding 16dp 不动。
            int icon = getResources().getDimensionPixelSize(R.dimen.detail_play_icon);
            playIcon.setBounds(0, 0, icon, icon);
            mBinding.play.setCompoundDrawablesRelative(playIcon, null, null, null);
        }
        setRecyclerView();
        setViewModel();
        mViewModel.detailContent(mKey, mId);
        // T-146（D-1 甲）：进页面即先让底部源行显示 loading 占位，再后台发起**一次**跨站点搜索；
        // 不阻塞详情主流程、不弹错、不加阻塞式 loading（A 派单 D-1 裁定理由）
        // T-301⑤：底部源行刷新与「进页面自动展开换源态」两条随源层下线删除。
        //（autoSource 的私有 start 早在全工程无调用方，见 :182 注释；intent 参数本轮不删，免得牵动 start 签名）
        searchSourcesOnce(false);
    }

    @Override
    protected void initEvent() {
        mBinding.play.setOnClickListener(v -> playCurrent());
        mBinding.keep.setOnClickListener(v -> toggleKeep());
        // T-301②（A 派单）：「换源」按钮不再进换源态，改为**弹源列表弹窗**（本方法成为唯一换源入口）
        mBinding.source.setOnClickListener(v -> toggleSourceRow());   // β19 / T-311：按钮只展开/收起列表，不切源
        // R39-B（TV 计划 §2.1.3，替代 β20/T-321 的 #desc 入口）：元数据行整体升格为「影片介绍」入口——
        // metaRow 可聚焦可点击（层表 L_META），ENTER/点击＝打开影片介绍弹窗（元数据/演员头像/完整简介）；
        // BACK 关闭后焦点回 metaRow（dismiss 监听保证，开/关零切源零切集）。
        mBinding.metaRow.setOnClickListener(v -> showMetaDialog());
        // 焦点态观感沿用旧 desc「去按钮化」口径（T-326）：无底色无边框，聚焦＝整行文字加粗＋行尾
        // 双箭头转显（selector_desc_arrow 由状态自身驱动）；Typeface.create 按当前字族解析，不重置字体。
        mBinding.metaRow.setOnFocusChangeListener((v, hasFocus) -> setMetaRowBold(hasFocus));
        // 播放按钮聚焦：单集立即预览；多集维持最后预览的集（v1.9 表）
        mBinding.play.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus && isSingleEpisode() && !currentEpisodes().isEmpty()) requestPreview(currentEpisodes().get(0), 0);
        });
        // β4 / 焦点一次性重写（A 裁定 1.3「旧轨真删」+ 冻结令 firefly-detail-focus-rewrite-freeze）：
        // 原先挂在这里的**三条按键路由**（play DOWN、rowToEpisode 供两条源行、flagRecycler DOWN）与
        // **一条抢焦**（desc 聚焦拽回 play，即 C 看到的 `initHold reason=desc`）全部删除，
        // UP/DOWN 的落点改由本页 `dispatchKeyEvent` 的一张层表统一分派（见 layerOf / layerTarget / routeUpDown）。
        // 删掉的是"挂在哪个视图上就归谁管"的分散接线——换源态首屏由 T-181 抢焦直接落在**卡片 itemView**，
        // 行容器上的监听够不着卡片 ⇒ 卡片 UP 无人接管 ⇒ 落回系统几何搜索（β29 失败项、也是三连回归的机制）。
        // 保留：`:192` play 聚焦起单集预览（v1.9 表，不是按键路由）、各 adapter 的聚焦预览与焦点日志。
        // desc 抢焦删除后，简介是层表上的合法一层（L1），焦点落它不再被拽回 play；
        // 初始焦点竞态只剩 `mKeySeen` 一重闸门（dispatchKeyEvent 记键、onWindowFocusChanged 只在未记键时介入）。
    }

    /**
     * T-196-a：方向链的统一步进（三步兜底 + 每步一条可区分日志）。
     * chain 只描述"要去哪一行"，dir 描述方向，日志里的 mode 用来分清确认态/换源态；
     * C 需要看到的三种路径：行名本体、行名后加 :child（落到行内首个可聚焦卡）、行名后加 :posted（下一帧才抢到的兜底）。
     */
    private boolean focusStep(String chain, String dir, View target) {
        if (target == null || target.getVisibility() != View.VISIBLE) {
            Log.d("FireFlyDetail", "focusMove chain=none dir=" + dir + " reason=gone mode=confirm");
            return false;
        }
        if (target == mBinding.flagRecycler) return focusCommittedFlag(chain, dir);
        if (target == mBinding.episodeRecycler) {
            int position = mEpisodeFocusPos >= 0 ? mEpisodeFocusPos : currentEpisodeIndex();
            return focusAdapterPosition(mBinding.episodeRecycler, position, chain, dir);
        }
        View landed = target.requestFocus() ? target.findFocus() : null;
        if (landed == null || landed == target) {
            View child = focusFirstDescendant(target);
            if (child != null) {
                landed = child;
                chain = chain + ":child";
            }
        }
        if (landed == null) {
            final View t = target;
            final String c = chain;
            target.post(() -> {
                View card = focusFirstDescendant(t);
                boolean ok = card != null;
                Log.d("FireFlyDetail", "focusMove chain=" + c + " dir=" + dir + " retry=true ok=" + ok
                        + " to=" + nameOf(ok ? card : null) + " mode=confirm");
                if (ok) DetailLog.focus(dir, card.getId());
            });
            landed = target;
            chain = chain + ":posted";
        }
        Log.d("FireFlyDetail", "focusMove chain=" + chain + " dir=" + dir
                + " to=" + nameOf(landed) + " mode=confirm");
        DetailLog.focus(dir, landed.getId());
        return true;
    }

    /**
     * T-195-a：在给定容器的**后代**里找第一个可聚焦且可见的节点，并就地让它拿到焦点（⑥/⑦ 源卡行、线路行的兜底）。
     * 只看后代、不看传入的容器本身——否则"行容器自己已 focusable 但没子卡拿到焦点"时会原地打转。
     */
    private boolean focusCommittedFlag(String chain, String dir) {
        int position = mFlagBrowse.getCommitted();
        if (position < 0) {
            Log.d("FireFlyDetail", "focusMove chain=" + chain + " dir=" + dir + " reason=noCommittedFlag");
            return false;
        }
        DetailLog.flagState(position, position, "enter", true);
        return focusAdapterPosition(mBinding.flagRecycler, position, chain, dir);
    }

    private static int sameLineEpisodeFocus(int selectedPosition, int rememberedPosition, int count) {
        if (selectedPosition >= 0 && selectedPosition < count) return selectedPosition;
        if (rememberedPosition >= 0 && rememberedPosition < count) return rememberedPosition;
        return count > 0 ? 0 : -1;
    }

    private boolean focusCurrentEpisode() {
        int position = currentEpisodeIndex();
        if (position < 0 && mEpisodeFocusPos >= 0) position = mEpisodeFocusPos;
        if (position < 0 || position >= mEpisodeAdapter.getItemCount()) return false;
        mEpisodeFocusPos = position;
        mBinding.episodeRecycler.scrollToPosition(position);
        return focusAdapterPosition(mBinding.episodeRecycler, position, "episode", "ok");
    }

    private boolean focusAdapterPosition(RecyclerView row, int position, String chain, String dir) {
        RecyclerView.Adapter<?> adapter = row.getAdapter();
        if (adapter == null || position < 0 || position >= adapter.getItemCount()) return false;
        RecyclerView.ViewHolder holder = row.findViewHolderForAdapterPosition(position);
        if (holder != null && holder.itemView.requestFocus()) {
            Log.d("FireFlyDetail", "focusMove chain=" + chain + " dir=" + dir + " pos=" + position + " mode=direct");
            return true;
        }
        row.scrollToPosition(position);
        int requestSerial = ++mFocusRequestSerial;
        ViewTreeObserver observer = row.getViewTreeObserver();
        if (!observer.isAlive()) return false;
        observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (row.getViewTreeObserver().isAlive()) row.getViewTreeObserver().removeOnPreDrawListener(this);
                if (requestSerial != mFocusRequestSerial) {
                    Log.d("FireFlyDetail", "focusMove chain=" + chain + " dir=" + dir + " pos=" + position
                            + " mode=nextFrame result=stale");
                    return true;
                }
                RecyclerView.ViewHolder target = row.findViewHolderForAdapterPosition(position);
                boolean ok = target != null && target.itemView.requestFocus();
                Log.d("FireFlyDetail", "focusMove chain=" + chain + " dir=" + dir + " pos=" + position
                        + " mode=nextFrame ok=" + ok + " to=" + nameOf(ok ? target.itemView : null));
                return true;
            }
        });
        return true;
    }

    private View focusFirstDescendant(View root) {
        if (!(root instanceof android.view.ViewGroup)) return null;
        android.view.ViewGroup group = (android.view.ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) continue;
            if (child.isFocusable() && child.requestFocus()) return child;
            View deeper = focusFirstDescendant(child);
            if (deeper != null) return deeper;
        }
        return null;
    }

    /** T-195-a：日志用的可读节点名（资源名优先，取不到退回数字，绝不为取名字抛异常）。 */
    private String nameOf(View v) {
        if (v == null) return "null";
        if (v.getId() != View.NO_ID) {
            try {
                return getResources().getResourceEntryName(v.getId());
            } catch (Exception ignored) {
                // 系统 id 没有 entry name，退回下面的数字形式
            }
        }
        return "id/" + v.getId();
    }

    private void setRecyclerView() {
        mBinding.flagRecycler.setLayoutManager(new LinearLayoutManager(this, RecyclerView.HORIZONTAL, false));
        // β17 / T-301②（真机 5/5 焦点漂回简介）：RecyclerView 默认的 change 动画会**另绑一个 ViewHolder
        // 做交叉淡入**，正持有焦点的那颗 text 随之离开窗口 ⇒ 系统把焦点交给下一个 focusable＝简介 desc。
        // 关掉 change 动画后，notifyItemChanged(payload) 走**原地重绑**（同一颗 view），焦点不掉。
        RecyclerView.ItemAnimator flagAnimator = mBinding.flagRecycler.getItemAnimator();
        if (flagAnimator instanceof SimpleItemAnimator) {
            ((SimpleItemAnimator) flagAnimator).setSupportsChangeAnimations(false);
        }
        mBinding.flagRecycler.setAdapter(mFlagAdapter = new FlagAdapter());
        // β19 / T-311：装配换源列表——与 1.1.0 `@id/quick` 同一套（HorizontalGridView 自带水平 LayoutManager，
        // 只需 spacing/rowHeight/adapter；见 619e991 的 VideoActivity:357-359）
        mBinding.sourceRow.setHorizontalSpacing(ResUtil.dp2px(8));
        mBinding.sourceRow.setRowHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
        mBinding.sourceRow.setAdapter(mSourceRowAdapter = new SourceRowAdapter());
        // β20 / T-322：选集改**固定单行横向模块**（8 列网格下线，旧判据作废）——集数多少不再影响页面高度，
        // 左右逐集移动、到缘吃键不跳区（边界判定见 routeLeftRight）、焦点记忆与进场定位见 layerEntry/bind。
        // β28 / T-329 第六刀：选集行换 leanback HorizontalGridView（与源行同款）——GridLayoutManager 自带
        // "焦点接近边缘即带入下一项、并保住持焦 child" 的能力；只需 spacing/rowHeight/adapter，不设 LM
        // （与 619e991 的 VideoActivity:357-359 同写法）。
        mBinding.episodeRecycler.setHorizontalSpacing(ResUtil.dp2px(8));
        mBinding.episodeRecycler.setRowHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
        mBinding.episodeRecycler.setAdapter(mEpisodeAdapter = new EpisodeAdapter());
    }

    private void setViewModel() {
        mViewModel = new androidx.lifecycle.ViewModelProvider(this).get(SiteViewModel.class);
        mViewModel.getResult().observe(this, this::setDetail);
        mViewModel.getSearch().observe(this, this::onSearchObserved);
    }

    // ================= β4 / 焦点唯一权威：层表 + 单一 dispatch 路由（A 裁定 1.3、2、冻结令） =================

    /** 层名＝日志里的行名；`LAYERS` 的下标即 `focusMove row=`（C 判据可直接读序号）。
     *  R39-B（TV 计划 §2.1.3）：原 L_DESC（#desc/#credits 双入口）随两行文字块移除，改挂 **L_META**
     *  ＝元数据行「影片介绍>>」入口（row1 名从 `desc` 变 `meta`，C 对账按新行名读）。 */
    private static final String L_META = "meta";
    private static final String L_BUTTONS = "buttons";
    private static final String L_FLAG = "flag";
    private static final String L_EPISODE = "episode";
    // β19 / T-311：换源列表是**层表上的合法一层**（A 派单"暂名 rowSource"）——收进同一张 LAYERS、
    // 同一个 edgeFrom 决定者（R7），不为它另开第二条路由；收起时 layerVisible 返回 false ⇒ 上下键自动跳过它。
    private static final String L_SOURCE_ROW = "rowSource";
    // T-301①（A 派单）：源层下线 ⇒ 层表曾收敛为四层 desc→buttons→flag→episode。
    // β19 / T-311 起为**五层**（末位追加 rowSource，见下）；β23 审计订正本注释与数组一致——**只改注释，行为未动**。
    // 2.2.0-beta5 / R27（按钮组与标题同排）⇒ buttons 顶置；R97（手测2，β24 v4）＝按钮组**移出标题行**，
    // 落 metaRow 之下、flagRow 之上 ⇒ 视觉/焦点序**meta→buttons→flag→episode→rowSource**
    // （日志 row= 序号随之：row0=meta、row1=buttons；C 判据按新序读）。
    // `LAYERS` 下标＝日志 row=。
    private static final String[] LAYERS = {L_META, L_BUTTONS, L_FLAG, L_EPISODE, L_SOURCE_ROW};

    /**
     * T-178 兜底闸门（记"用户已按键"）＋ β4 层表分派。
     * 详情页方向键的**唯一权威**在这里：不再有第二个视图级监听参与判定（A 硬要求③「旧轨真删」）。
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            mKeySeen = true;
            mFocusRequestSerial++;
        }
        if (routeUpDown(event)) return true;
        // β20 / T-322：选集单行后左右到缘**吃键不跳区**（与上下到缘吃键同族语义）；决定者仍是本 dispatch（R7）。
        if (routeLeftRight(event)) return true;
        return super.dispatchKeyEvent(event);
    }

    /**
     * 层表分派（与设置页 β3 同法：表 + 实时可见性 + 单一 dispatch）。
     * · 边（{@link #edgeFrom}）随 R27 视觉序重排（buttons→desc→flag→episode→rowSource）：
     * · 旧 T-196-a「play DOWN 直达源卡行」与 T-301①「buttons↓=flag」口径**被 R27 取代**——
     *   buttons（页顶）DOWN 先落 desc（GONE 逐级跳 flag/episode）；
     * · `源行 UP → 线路行（可见且有项）否则按钮行`＝**欠账①「换源态源卡 UP 能进线路行」**，
     *   且这一条现在对**卡片 itemView** 同样生效（旧实现只挂在行容器上，抢焦落在卡片时够不着）；
     * · R27 起顶行改 buttons：`buttons UP → 吃键`（标题行已是页顶，不再回 desc）／
     *   `episode DOWN → 吃键`（source 收起时）＝顶/底不外溢（R3 同口径，放行系统搜索就是逃逸路径）；
     * · 覆盖式（A 裁定 2，R27 重排）：确认态链依次到达 play→desc→源行容器→源卡——
     *   play↓=desc、desc↑=play、desc↓=flag、episode↑=flag、source↑=episode。
     * 长按护栏同全站：`repeatCount>0` 不接管（交回默认路由做行内移动）。
     */
    private boolean routeUpDown(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN || event.getRepeatCount() > 0) return false;
        boolean up = event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP;
        if (!up && event.getKeyCode() != KeyEvent.KEYCODE_DPAD_DOWN) return false;
        View focus = getCurrentFocus();
        String from = layerOf(focus);
        if (from == null) return false;                       // 不在层表上（预览窗/进度层）⇒ 默认路由
        // β20 / T-322：选集改**固定单行**后，行内没有"上下移动"这回事——焦点在选集层时 UP 恒出层、DOWN 恒到底/源列表，
        // 旧 8 列网格的"首行/末行才接管"边界判定（isEpisodeOnEdge）随网格一并下线。
        String to = edgeFrom(from, !up);
        if (to == null) {                                     // 到顶/到底：吃键，不外溢
            logMove(focus, null, null, up, false, "eaten");
            return true;
        }
        View target = layerEntry(to);
        if (target == null) {
            logMove(focus, null, to, up, false, "noEntry");
            return true;
        }
        boolean moved = focusStep(chainName(to), up ? "up" : "down", target);
        logMove(focus, moved ? target : null, to, up, moved, moved ? "table" : "failed");
        return moved;                                         // 落位失败就放行默认路由（绝不"按了没反应"）
    }

    /** 层 → 下一层（down=true 向下）；候选按优先级列出，第一个**实时可见**的胜出＝R5「焦点跳过不可见行」。 */
    private String edgeFrom(String layer, boolean down) {
        // R27 / 2.2.0-beta5：按钮组与标题同排（页顶）⇒ 双向路由按新视觉序重排：
        // buttons↑＝吃键（顶）；buttons↓＝desc（GONE 则 flag/episode）；desc↑＝buttons；desc↓＝flag（否则 episode）；
        // flag↑＝desc（GONE 则 buttons）；flag↓＝episode；episode↑＝flag（GONE 则 desc/buttons）；
        // episode↓＝source（展开时，收起吃键不外溢，T-311 原语义）；source↑＝episode（缺档逐级回退）；source↓＝吃键（底）。
        // R97（手测2）＝按钮行下移 meta 之后：顶行吃键界从 buttons 移到 meta；buttons↔meta↔flag 邻接重排，
        // 其余层候选链按新视觉序同步（GONE 逐级回退语义沿 R39-B/T-301①/T-311 不动）。
        switch (layer) {
            case L_META:
                // R97：meta 顶行（UP＝吃键，页顶沿 buttons 旧语义）；DOWN 先落 buttons（缺档逐级跳）。
                return down ? nextVisible(L_BUTTONS, L_FLAG, L_EPISODE) : null;
            case L_BUTTONS:
                return down ? nextVisible(L_FLAG, L_EPISODE) : nextVisible(L_META);
            case L_FLAG:
                return down ? nextVisible(L_EPISODE) : nextVisible(L_BUTTONS, L_META);
            case L_EPISODE:
                // T-311：集数行 DOWN 在**换源列表展开时**进它（它就在集数之下），收起时 nextVisible 返回 null
                // ⇒ 行为与 β47 一致（吃掉这把 DOWN，不外溢）。
                return down ? nextVisible(L_SOURCE_ROW) : nextVisible(L_FLAG, L_BUTTONS, L_META);
            case L_SOURCE_ROW:
                // 判据②：首项 UP 回集数行；DOWN 到底（本页最末层）＝吃键，不出页。
                return down ? null : nextVisible(L_EPISODE, L_FLAG, L_BUTTONS, L_META);
            default:
                return null;
        }
    }

    private String nextVisible(String... layers) {
        for (String layer : layers) if (layerVisible(layer)) return layer;
        return null;
    }

    /**
     * β20 / T-322：三个横排行（线路／选集／源列表）的左右键统一路由。
     * 决定者唯一：本方法与 routeUpDown 同在本页 dispatch（R7），布局不写任何 nextFocusLeft/Right 静态连线。
     * <p>
     * β21 第一刀（长按出栏）：删 `repeatCount>0` 排除 ⇒ 到缘连发也吃（保持现状，审计确认）。
     * β22 第二刀（右缘逃逸）：edge 判据从"适配器末位"起曾放行依赖系统 focusSearch，实测被 FocusFinder
     * traversal 绝对回退接走给了简介 ⇒ 改三分（inRowPass/scrollIn/eatenLR）。
     * <p>
     * β23 / T-329 第三刀（C 真机 beta51，24 集片：`scrollIn ok=true pos=13` 后**焦点仍落到简介**，
     * 死循环 10→11→12→13→简介→10，3/16）。审计定案（对 `d4e0eb5`，两条都落地）：
     * ① **真因是时序不是吃键**——`scrollToPositionWithOffset` 只排了**异步 relayout**，
     *    而 `r.post` 挂普通消息队列、与 relayout **无先后保证**：post 先跑 ⇒ 拿到旧 holder、
     *    requestFocus 瞬时成功（ok=true 只代表"抢到"不代表"落位"）；随后 relayout 把持焦 view scrap 重绑、
     *    焦点被清 ⇒ 系统按 traversal 序回退到简介。**修法**＝改在**下一帧布局完成后**（OnPreDrawListener，
     *    一次性、自移除）取 target 的 itemView `requestFocus`，抢完**再核对一次** `getCurrentFocus()`，
     *    不符重试 1 次；仍不符 ⇒ `result=stuck`，焦点收回原卡/行内，**绝不落 desc**。
     * ② **三条静默 return 必须留痕**——`count==0 / vh==null / pos<0` 原来零日志放行；
     *    `vh==null` 最可疑（上一把 relayout 把持焦 holder 弄离窗后，下一把键直接落这里，
     *    这正是"两轮改了仍看不出为什么"的原因）。现全部打 `mode=lrSkip reason=noAdapter|noHolder|badPos`。
     *    **吃键判定保持放行**（理由：拿不到行内位置时，放行让系统兜底好过按键无响应——β26 口径；
     *    但每次放行都有日志可查，C 若在某条 lrSkip 后看到跳区，即可锁定现场）。
     * ③ `inRowPass`（下一卡 attach 且**完整在视口**）**维持放行**——审计明确：这是唯一靠"放行"工作的
     *    已通过路径（C beta51 实测行内 9/9），RV 原生处理移动/滚动跟随/marquee 启动/`mEpisodeFocusPos` 记忆位；
     *    搬进 dispatch 会把时序陷阱扩大到每一次行内移动。派单要求③的"边缘"＝目标不完整/未 attach，
     *    正是 `scrollIn` 接管的场景，与本条不冲突。
     * <p>
     * 日志四态：`eatenLR`（真首/末位吃键）／`inRowPass`（行内放行）／`scrollIn scheduled→result=ok|retry|stuck`
     * （接管带入）／`lrSkip reason=`（无法定位的留痕放行）。C 靠 `result=` 判（要求④）。
     * 线路行/选集行/源列表行同一函数（源行 GridLayoutManager 是 LinearLayoutManager 子类，走同路径）。
     */
    private boolean routeLeftRight(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        boolean left = event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT;
        if (!left && event.getKeyCode() != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
        View focus = getCurrentFocus();
        String from = layerOf(focus);
        if (!L_FLAG.equals(from) && !L_EPISODE.equals(from) && !L_SOURCE_ROW.equals(from)) return false;
        String dir = left ? "left" : "right";
        RecyclerView row = L_FLAG.equals(from) ? mBinding.flagRecycler
                : L_EPISODE.equals(from) ? mBinding.episodeRecycler : mBinding.sourceRow;
        // β24 / T-329 第四刀（刘先生实感：「按左键后可能丢失焦点；再回到选集后右翻就翻不动」）：
        // 焦点若停在**行容器本身**（beta52 收回失败的残留形态：原卡 detach ⇒ requestFocus false ⇒
        // ViewRootImpl 回退分配落在容器上），findContainingViewHolder(容器)==null ⇒ 只会走 lrSkip 放行，
        // 而容器已持焦、系统又找不到下一站 ⇒ "翻不动"。现就地救援：按方向把焦点送进行内**具体 item**
        // （RIGHT→末个可见、LEFT→首个可见），吃键并打 `mode=lrRescue`——绝不把焦点留在容器上。
        if (focus == row) {
            int n = row.getChildCount();
            View child = n == 0 ? null : (left ? row.getChildAt(0) : row.getChildAt(n - 1));
            boolean rescued = child != null && child.requestFocus();
            Log.d("FireFlyFocus", "lrMove dir=" + dir + " mode=lrRescue focus=row ok=" + rescued
                    + " pos=" + (rescued ? row.getChildAdapterPosition(child) : -1) + " layer=" + from);
            return true;
        }
        RecyclerView.Adapter<?> adapter = row.getAdapter();
        int count = adapter == null ? 0 : adapter.getItemCount();
        if (count == 0) {
            Log.d("FireFlyFocus", "lrMove dir=" + dir + " mode=lrSkip reason=noAdapter"
                    + " focus=" + viewName(focus) + " layer=" + from);
            return false;
        }
        RecyclerView.ViewHolder vh = row.findContainingViewHolder(focus);
        if (vh == null) {
            Log.d("FireFlyFocus", "lrMove dir=" + dir + " mode=lrSkip reason=noHolder"
                    + " focus=" + viewName(focus) + " layer=" + from + " count=" + count);
            return false;
        }
        int pos = vh.getAbsoluteAdapterPosition();
        if (pos < 0) {
            Log.d("FireFlyFocus", "lrMove dir=" + dir + " mode=lrSkip reason=badPos"
                    + " focus=" + viewName(focus) + " layer=" + from + " pos=" + pos);
            return false;
        }
        int nextPos = left ? pos - 1 : pos + 1;
        if (nextPos < 0 || nextPos >= count) {
            logMove(focus, null, from, left, false,
                    "eatenLR repeat=" + (event.getRepeatCount() > 0) + " pos=" + pos + "/" + count);
            return true;
        }
        RecyclerView.ViewHolder nh = row.findViewHolderForAdapterPosition(nextPos);
        // β24 / 诊断①（C 真机 beta52 片A 22 集：`inRowPass pos=7/22` 但焦点实落 desc）：
        // 旧判据 `fullyInViewport` 是几何自算（child 左右缘 vs 行内缘），在"目标卡只露出十几像素"时
        // 曾给出 true ⇒ 放行后系统 focusSearch 拿不到完整目标 ⇒ traversal 回退到 desc。
        // 现改用 **LayoutManager 权威的"完全可见"区间**判定：nextPos 必须落在
        // [findFirstCompletelyVisibleItemPosition, findLastCompletelyVisibleItemPosition] 才允许 inRowPass；
        // **部分可见一律走 scrollIn 接管**。日志补 `firstComplete= lastComplete=` 供 C 对账。
        // （源行是 leanback GridLayoutManager，非 androidx LinearLayoutManager 子类 ⇒ 走几何兜底。）
        boolean completelyVisible;
        String completeInfo;
        RecyclerView.LayoutManager lm = row.getLayoutManager();
        // β28：选集/源行若为 leanback HorizontalGridView ⇒ 交给它的 GridLayoutManager 自己带入
        // （它会在焦点接近边缘时滚动并保住持焦 child），这里只要有下一项就放行，不再自己抢滚动。
        if (row instanceof androidx.leanback.widget.HorizontalGridView) {
            if (nh != null) {
                Log.d("FireFlyFocus", "lrMove from=" + viewName(focus) + " dir=" + dir
                        + " mode=inRowPass pos=" + nextPos + "/" + count + " layer=" + from
                        + " grid=true firstComplete=na lastComplete=na");
                return false;
            }
        }
        if (lm instanceof LinearLayoutManager) {
            LinearLayoutManager llm = (LinearLayoutManager) lm;
            int firstComplete = llm.findFirstCompletelyVisibleItemPosition();
            int lastComplete = llm.findLastCompletelyVisibleItemPosition();
            completelyVisible = nh != null && nextPos >= firstComplete && nextPos <= lastComplete;
            completeInfo = " firstComplete=" + firstComplete + " lastComplete=" + lastComplete;
        } else {
            completelyVisible = nh != null && fullyInViewport(row, nh.itemView);
            completeInfo = " firstComplete=na lastComplete=na";
        }
        if (completelyVisible) {
            Log.d("FireFlyFocus", "lrMove from=" + viewName(focus) + " dir=" + dir
                    + " mode=inRowPass pos=" + nextPos + "/" + count + " layer=" + from + completeInfo);
            return false;
        }
        final View fallback = focus;
        // β25 / T-329 第五刀（A 定案：位置式滚动在 wrap_content 宽 item 上行没必要保障 ⇒ 按像素推进）：
        // 第一步仍 scrollToPositionWithOffset(target, 0) 把 target 带到左缘，其后**逐帧看实际 bounds 推进**。
        scrollRowTo(row, nextPos, left);
        Log.d("FireFlyFocus", "lrMove from=" + viewName(focus) + " dir=" + dir
                + " mode=scrollIn scheduled pos=" + nextPos + "/" + count + " layer=" + from);
        pxScrollIn(row, nextPos, 0, fallback, dir, count, from, left);
        return true;
    }

    /** β25 第五刀（A 步骤①）：第一步＝scrollToPositionWithOffset(target, 0)（target 贴左缘）；
     *  源行（leanback GridLM 非 androidx LMS 子类）兜底 scrollToPosition。推进交给 pxScrollIn。 */
    private void scrollRowTo(RecyclerView row, int target, boolean left) {
        // β27：**先松开持焦子项再滚**。真机证据（beta56，19 集片 pos=14/19）：
        // 焦点仍在当前集时调 scrollBy/scrollToPositionWithOffset，布局阶段
        // `requestChildRectangleOnScreen` 会把持焦 child 拉回可视区 ⇒ 滚动被自己抵掉，
        // 表现就是 advance 执行了却每键 stuck、位置纹丝不动。
        // 清焦点后本帧无持焦子项，滚动才不被回拉；随后 OnPreDraw 里再落到目标卡。
        View cur = getCurrentFocus();
        if (cur != null && row.findContainingViewHolder(cur) != null) cur.clearFocus();
        RecyclerView.LayoutManager lm = row.getLayoutManager();
        if (lm instanceof LinearLayoutManager) {
            ((LinearLayoutManager) lm).scrollToPositionWithOffset(target, 0);
        } else if (lm != null) {
            lm.scrollToPosition(target);
        }
    }

    /**
     * β24 / T-329 第四刀（A 要求②＋诊断②）：**任何"收回"都必须落到行内的具体 item**，绝不落回 RecyclerView 容器。
     * 顺序＝原卡（还 attach 就回原位）→ **当前可见、且离目标 pos 最近的那颗**
     * （C 片B：`kept=true` 但焦点没落到任何 item——原卡 detach 时旧版退到"首/末项"，现按距离取最近，
     *  语义更贴"留在行内继续翻"）；连一个 child 都没有 ⇒ 返回 false（焦点保持现状，
     *  **绝不 `row.requestFocus()`**——容器持焦就是"翻不动"的病灶）。
     */
    private boolean focusRowItem(RecyclerView row, View preferred, int target) {
        if (preferred != null && preferred.isAttachedToWindow() && preferred.requestFocus()) {
            return true;
        }
        View best = null;
        int bestDist = Integer.MAX_VALUE;
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child == null || !child.isFocusable()) continue;
            RecyclerView.ViewHolder cvh = row.getChildViewHolder(child);
            int p = cvh == null ? -1 : cvh.getAbsoluteAdapterPosition();
            if (p < 0) continue;
            int dist = Math.abs(p - target);
            if (dist < bestDist) {
                bestDist = dist;
                best = child;
            }
        }
        return best != null && best.requestFocus();
    }

    /**
     * β25 / T-329 第五刀（A 给定做法，逐字执行）：**布局完成后**先试交焦点，交不成**按像素推进**。
     *  · attempt＝推进预算 **2 步**（A：粗推最多 2 次；细推同样计入，预算用尽不再推、直接按焦点结果定性）；
     *  · 推进一律 row.scrollBy（A：位置式滚动不可靠，废重发）；
     *  · 每步都打 scrollIn probe tgtL=.. tgtR=.. rowW=.. scrolledX=..（A 要求④；holder 未知时 tgt=-1 如实打）。
     */
    private void pxScrollIn(RecyclerView row, int target, int attempt,
                            View fallback, String dir, int count, String from, boolean left) {
        if (!row.getViewTreeObserver().isAlive()) {
            boolean kept0 = focusRowItem(row, fallback, target);
            Log.d("FireFlyFocus", "lrMove dir=" + dir + " mode=scrollIn result=stuck kept=" + kept0
                    + " reason=vtoDead pos=" + target + "/" + count + " layer=" + from);
            return;
        }
        row.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (row.getViewTreeObserver().isAlive()) row.getViewTreeObserver().removeOnPreDrawListener(this);
                RecyclerView.ViewHolder h = row.findViewHolderForAdapterPosition(target);
                if (h != null && h.itemView.requestFocus()) {
                    verifyFocusFrame(row, h, target, attempt, fallback, dir, count, from, left, false);
                } else if (attempt < 2) {
                    Log.d("FireFlyFocus", "lrMove dir=" + dir + " mode=scrollIn step=advance reason=focusMiss"
                            + " attempt=" + attempt + " pos=" + target + "/" + count + " layer=" + from);
                    probeAndAdvance(row, target, attempt, fallback, dir, count, from, left);
                } else {
                    boolean kept = focusRowItem(row, fallback, target);
                    Log.d("FireFlyFocus", "lrMove dir=" + dir + " mode=scrollIn result=stuck kept=" + kept
                            + " reason=budget pos=" + target + "/" + count + " layer=" + from);
                }
                return true;
            }
        });
    }

    /** A 步骤②：布局完成后看**实际 bounds**。拿不到 holder ⇒ scrollBy(row.width/2, 0) 粗推；
     *  拿到 ⇒ 按屏上几何算 delta 精推（RIGHT：dx=tgtR-rowW+8，>0 才推；LEFT：dx=tgtL-8，<0 才推）；
     *  dx==0（已完整可见但焦点没递上）⇒ 不再推，交由下一帧焦点验证定性 ok/stuck。 */
    private void probeAndAdvance(RecyclerView row, int target, int attempt,
                                 View fallback, String dir, int count, String from, boolean left) {
        RecyclerView.ViewHolder h = row.findViewHolderForAdapterPosition(target);
        View child = h == null ? null : h.itemView;
        int rowW = row.getWidth();
        int scrolled = row.computeHorizontalScrollOffset();
        if (child == null) {
            // β29：粗推必须**分成键方向**且**按一张卡宽**推（B 复核指出：旧写法恒向右、
            // 半屏≈964px 远大于卡宽≈106px ⇒ LEFT 反向、且两步预算内来回抖动）。
            int cardW = row.getChildCount() > 0 && row.getChildAt(0) != null
                    ? Math.max(1, row.getChildAt(0).getWidth())
                    : Math.max(1, rowW / 2);
            int push = left ? -cardW : cardW;
            Log.d("FireFlyFocus", "scrollIn probe tgt=-1 rowW=" + rowW + " scrolledX=" + scrolled
                    + " push=" + push + " step=coarse attempt=" + attempt
                    + " pos=" + target + "/" + count + " layer=" + from);
            row.scrollBy(push, 0);
        } else {
            int tgtL = child.getLeft();
            int tgtR = child.getRight();
            int dx = left ? (tgtL - 8) : (tgtR - rowW + 8);
            Log.d("FireFlyFocus", "scrollIn probe tgtL=" + tgtL + " tgtR=" + tgtR + " rowW=" + rowW
                    + " scrolledX=" + scrolled + " dx=" + dx + " step=" + (dx == 0 ? "none" : "fine")
                    + " attempt=" + attempt + " pos=" + target + "/" + count + " layer=" + from);
            if (dx != 0) {
                row.scrollBy(dx, 0);
            }
        }
        pxScrollIn(row, target, attempt + 1, fallback, dir, count, from, left);
    }

    /**
     * A 步骤③：焦点验证帧（result=ok 的**唯一出口**＝getCurrentFocus() 实符）。
     *  β23 定案"ok=true 不是终态"在此闭环：交焦点后 RV 布局期 save/restoreFocus 仍可能抢走 ⇒
     *   · 相符 ⇒ ok；
     *   · 不符 ⇒ 当场收回一次（recovered=1）；
     *   · 收回仍不成 ⇒ 若 target 已 attach 且本轮未试过补推 ⇒ **补推一步再验**（postScrap，总预算 2 不变）；
     *     否则 stuck，经 focusRowItem 收回**与目标最近的可见 item**
     *     （A 第五刀原话"不是第 13 集固定位，而是与目标最近的那个"；第四刀语义保持）。
     */
    private void verifyFocusFrame(RecyclerView row, RecyclerView.ViewHolder h, int target, int attempt,
                                  View fallback, String dir, int count, String from, boolean left, boolean retried) {
        row.post(() -> {
            if (getCurrentFocus() == h.itemView) {
                Log.d("FireFlyFocus", "lrMove dir=" + dir + " mode=scrollIn result=ok"
                        + " attempt=" + attempt + " pos=" + target + "/" + count + " layer=" + from);
                return;
            }
            RecyclerView.ViewHolder h2 = row.findViewHolderForAdapterPosition(target);
            boolean again = h2 != null && h2.itemView.requestFocus();
            if (again && getCurrentFocus() == h2.itemView) {
                Log.d("FireFlyFocus", "lrMove dir=" + dir + " mode=scrollIn result=ok recovered=1"
                        + " pos=" + target + "/" + count + " layer=" + from);
                return;
            }
            // β26：h2 == null ＝ 目标在本次布局里被回收（右缘外），**不能直接判 stuck**——
            // 真机证据：pos=13/24 处 h 在 preDraw 时存在、post 帧里已被回收 ⇒ 旧条件（h2 != null）
            // 使推进分支永远进不去，表现为“每键 stuck、原位不动”。h2 为 null 同样要推进一次。
            if (attempt < 2 && !retried) {
                Log.d("FireFlyFocus", "lrMove dir=" + dir + " mode=scrollIn step=advance reason=postScrap"
                        + " attempt=" + attempt + " pos=" + target + "/" + count + " layer=" + from
                        + " h2=" + (h2 != null));
                probeAndAdvance(row, target, attempt, fallback, dir, count, from, left);
                return;
            }
            boolean inRow = row.hasFocus();
            boolean kept = focusRowItem(row, fallback, target);
            // β30（B 复核的结构性风险）：`scrollRowTo` 里的 clearFocus 只“摘”不移交，
            // 若慢路径整链失败且行内取不到可聚焦 child ⇒ 页面进入“无焦点态”，
            // 下一把键由系统 focusSearch 兜底，可能落到行外（简介）——违反铁律②。
            // 兜底：宁可让**行容器**持焦（下一次 LEFT/RIGHT 会走 lrRescue 送回行内），也不留无焦点。
            if (!kept) kept = row.requestFocus();
            Log.d("FireFlyFocus", "lrMove dir=" + dir + " mode=scrollIn result=stuck recovered=0"
                    + " inRow=" + inRow + " kept=" + kept + " pos=" + target + "/" + count + " layer=" + from);
        });
    }

    /** 卡片是否**完整**落在行的可视区内（左右各按 padding 内缘算）。 */
    private static boolean fullyInViewport(RecyclerView row, View child) {
        return child.getLeft() >= row.getPaddingLeft() && child.getRight() <= row.getWidth() - row.getPaddingRight();
    }

    /** 层的实时可见性（不缓存——行的显隐只由 setDetail 运行期改）。 */
    private boolean layerVisible(String layer) {
        switch (layer) {
            case L_META:
                // R39-B：层可见性＝metaRow 可见**且可聚焦**（计划 §2.1.3：元数据/简介/演员全空时 bind 判
                // focusable=false 且整行 GONE ⇒ 本层自动从层表摘除，上下键跳过，不占层不空白）。
                return mBinding.metaRow.getVisibility() == View.VISIBLE && mBinding.metaRow.isFocusable();
            case L_BUTTONS:
                return mBinding.play.getVisibility() == View.VISIBLE;
            case L_FLAG:
                // β20：线路标题与行同在一个 flagRow（T-317 同行），显隐整行控 ⇒ 层可见性也认整行。
                return mBinding.flagRow.getVisibility() == View.VISIBLE && mFlagAdapter.getItemCount() > 0;
            case L_EPISODE:
                return mBinding.episodeRecycler.getVisibility() == View.VISIBLE
                        && mBinding.episodeRecycler.getAdapter() != null
                        && mBinding.episodeRecycler.getAdapter().getItemCount() > 0;
            case L_SOURCE_ROW:
                // β33 / 详情页 v2 第一条的 **P0 连带**：源列表被包进 `sourceRowWrap`（带「换源」标题，比照 flagRow），
                // 显隐只控容器 ⇒ 内层 GridView 恒为 VISIBLE。若这里仍读 `sourceRow.getVisibility()`，
                // 面板藏起时该层会被判成"可见"⇒ 上下键能翻进一张看不见的源卡（正是 T-329 反复禁的"层表与视觉不一致"）。
                // 判据：认容器，item 数照旧。
                return mBinding.sourceRowWrap.getVisibility() == View.VISIBLE
                        && mSourceRowAdapter != null && mSourceRowAdapter.getItemCount() > 0;
            default:
                return false;
        }
    }

    /** 层的落位目标：按钮行取 play（与旧 `bindReadOnly` 的 UP 目标一致），其余取行容器（由 focusStep 下钻到卡片）。
     *  β20 / T-322 选集**焦点记忆**：离开选集层再回来（上下键往返）落"上次聚焦的那集"，而不是行首；
     *  记忆位由 EpisodeAdapter 的焦点监听**只记录不抢焦**（规范 C3）写入 {@link #mEpisodeFocusPos}；
     *  记忆位失效（换线路/换源重绑后越界、holder 未布局）⇒ 回落行容器（focusStep 下钻到当前滚动位首卡）。 */
    private View layerEntry(String layer) {
        switch (layer) {
            // R39-B：落点＝metaRow 本身（单一 TextView 容器入口，focusStep 直接持焦，不再下钻）
            case L_META: return mBinding.metaRow;
            case L_BUTTONS: return mBinding.play;
            case L_FLAG: return mBinding.flagRecycler;
            case L_EPISODE: return episodeEntry();
            case L_SOURCE_ROW: return mBinding.sourceRow;
            default: return null;
        }
    }

    private View episodeEntry() {
        if (mEpisodeFocusPos >= 0) {
            RecyclerView.ViewHolder vh = mBinding.episodeRecycler.findViewHolderForAdapterPosition(mEpisodeFocusPos);
            if (vh != null) return vh.itemView;
        }
        return mBinding.episodeRecycler;
    }

    /** 焦点归层：容器自身、行内卡片、卡片内文字都算同一层（沿父链找，不看 position，见根因第二节）。 */
    private String layerOf(View focus) {
        if (focus == null) return null;
        // R39-B：metaRow 归 L_META（行容器自身持焦；子 TextView 均 focusable=false ⇒ 无需沿父链）。
        // 不归层的话，焦点停在入口行上时 layerOf 返回 null ⇒ 本行的 UP/DOWN 路由整块失效（按键外溢到页面级）。
        if (focus == mBinding.metaRow) return L_META;
        if (focus == mBinding.play || focus == mBinding.keep || focus == mBinding.source) return L_BUTTONS;
        if (within(mBinding.flagRecycler, focus)) return L_FLAG;
        if (within(mBinding.sourceRow, focus)) return L_SOURCE_ROW;
        if (within(mBinding.episodeRecycler, focus)) return L_EPISODE;
        return null;
    }

    private boolean within(View row, View v) {
        if (row == null || v == null) return false;
        for (View p = v; p != null; ) {
            if (p == row) return true;
            if (!(p.getParent() instanceof View)) return false;
            p = (View) p.getParent();
        }
        return false;
    }

    /** 沿用 C 已认的链路名（flag/episode/desc/buttons）；原顶部／底部源行两条链路随源层下线作废。 */
    private String chainName(String layer) {
        if (L_BUTTONS.equals(layer)) return "play";
        return layer;
    }

    /** A 口径的一条日志（tag=FireFlyFocus，与设置页同字段）：C 只靠它判"这一跳走了哪条规则、第几层、真落位没有"。 */
    private void logMove(View from, View to, String toLayer, boolean up, boolean moved, String why) {
        Log.d("FireFlyFocus", "focusMove from=" + viewName(from) + " to=" + viewName(to)
                + " row=" + layerIndex(toLayer) + " vis=" + moved + " mode=" + (up ? "up" : "down") + " " + why
                + " state=confirm path=" + layerOf(from) + "->" + toLayer);
    }

    private int layerIndex(String layer) {
        if (layer == null) return -1;
        for (int i = 0; i < LAYERS.length; i++) if (LAYERS[i].equals(layer)) return i;
        return -1;
    }

    /**
     * β13 / T-221 探针（**零行为**：只读 bounds/visibility/alpha/焦点名）。判读口径：
     *  · `edge probe` 的 `osc=`＝`View.getOverScrollMode()`：**0＝OVER_SCROLL_ALWAYS、1＝OVER_SCROLL_IF_CONTENT_SCROLLS（默认）、2＝OVER_SCROLL_NEVER**；β13 主修之后详情页这 5 个视图应当全是 **2**。取值口径不是背来的：同包里源码写 `never` 且本轮未改的对照页（`activity_history.xml:18`）编译值也＝2（`aapt2 dump xmltree` 实测 ⇒ 包内路径被 path shortening 改成 `res/XY.xml`，见本轮 INDEX）。
     *    `][1816,` 出现即＝该滚动区右边界正是刘先生说的"源列表最右边" ⇒ 假设①（EdgeEffect 画在那里）；
     *  · `loading probe` 的 `vis=4`＝VISIBLE、`vis=8`＝GONE：首帧亮、1.2 秒灭 ⇒ 假设②（容器右边距同为 52dp）；
     *  · `focus probe` 首帧若是 `source_card`／`episode*`、1.2 秒后变 `play` ⇒ 假设③（源卡焦点态是 2dp **纯白**描边）；
     *  · 三条都不动、而线仍在 ⇒ 剩下的解释是海报接缝那根（x≈1138），按 A 令底图不动。
     */
    private void logEdgeProbe(String t) {
        Log.d(DetailLog.TAG, "edge probe t=" + t + " scroll=" + probeView(mBinding.scroll)
                + " flag=" + probeView(mBinding.flagRecycler)
                + " srcRow=removed"
                + " epi=" + probeView(mBinding.episodeRecycler));
        Log.d(DetailLog.TAG, "loading probe t=" + t + " loading=" + probeView(mBinding.previewLoading)
                + " preview=" + probeView(mBinding.preview));
        Log.d(DetailLog.TAG, "focus probe t=" + t + " v=" + viewName(getCurrentFocus()) + " mode=confirm");
    }

    /** 探针用的只读格式化：左/右上/右下＋可见性＋alpha＋过滚动模式。未布局返回 na:unlaid（仍是有效信息：说明那一刻还没测量）。 */
    private static String probeView(View v) {
        if (v == null) return "null";
        if (v.getWidth() <= 0) return "na:unlaid(vis=" + v.getVisibility() + ")";
        return "[" + v.getLeft() + "," + v.getTop() + "][" + v.getRight() + "," + v.getBottom()
                + "] vis=" + v.getVisibility() + " alpha=" + v.getAlpha() + " osc=" + v.getOverScrollMode();
    }

    private String viewName(View v) {
        if (v == null || v.getId() == View.NO_ID) return "none";
        try {
            return getResources().getResourceEntryName(v.getId());
        } catch (Throwable t) {
            return "noid";
        }
    }

    /**
     * T-178 兜底②（与帧时序无关的一层）：窗口获得焦点时，若整页焦点为空、或焦点正落在 desc 上
     * （这正是本次缺陷的表现特征），且用户尚未按键 → 把焦点交给 play。
     * 用于覆盖"内容比 window focus 早到/晚到"两种时序下，框架把初始焦点给 traversal 首个 focusable 的情况。
     */
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        // β13 / T-221：只在本 Activity 首次真正获焦时打一轮（首帧＋1.2 秒），且只读不改 ⇒ 零行为
        if (hasFocus && !mEdgeProbeDone) {
            mEdgeProbeDone = true;
            mBinding.progressLayout.post(() -> logEdgeProbe("first"));
            mEdgeProbeLate = () -> logEdgeProbe("late");
            mHandler.postDelayed(mEdgeProbeLate, EDGE_PROBE_LATE_MS);
        }
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus || mKeySeen) return;
        if (!mBinding.progressLayout.isContent()) return;
        View focus = getCurrentFocus();
        if (focus != null && focus != mBinding.metaRow) return;   // R39-B：desc 已移除，救援认 metaRow
        // β4 欠账②的正面证据：desc 抢焦监听已删除，**唯一**还会把焦点交给 play 的地方就是这一处，
        // 且它被 `mKeySeen` 闸门挡住——用户按过任何键之后绝不再介入。C 只要看到
        // `FireFlyFocus focusInit gate=keySeen=true` 而没有后续 focusMove，即证明"不再与用户抢焦点"。
        Log.d("FireFlyFocus", "focusInit gate=keySeen=" + mKeySeen + " window=true current=" + viewName(focus)
                + " state=confirm mode=init hold only-before-first-key");
        if (mBinding.play.requestFocus()) DetailLog.focus("init", mBinding.play.getId());
    }

    private void setDetail(Result result) {
        Vod vod = result == null ? null : result.getVod();
        if (vod == null || vod.getName().isEmpty()) {
            mBinding.progressLayout.showContent();
            Notify.show(getString(R.string.detail_error));
            return;
        }
        mBinding.progressLayout.showContent();
        mVideo = vod;
        bind();
    }

    private void bind() {
        mBindGen++;
        final int bindGen = mBindGen;
        // round29 / 问题3（刘先生「原本的换源容器是不点换源不出现」）：bind 开头强制收起悬浮层并复位标志——
        // 进详情/换源重绑/换片后 sourceRowWrap **恒为 GONE**、mSourceRowOpen=false；唯一可见路径仍是
        // 用户点「换源」→ toggleSourceRow（C 报「进详情自动展开」的残留入口就此封死）。
        // 【R30 勘正】sourceRowWrap 已移回 ScrollView 内容流（覆盖层撤销），复位语义不变：不点恒 gone。
        mBinding.sourceRowWrap.setVisibility(View.GONE);
        mSourceRowOpen = false;
        mSourceOpenScrollY = -1;   // R31 / 项 1：重绑复位连同展开前 scrollY 一起清
        mWide169Tried = false;     // R97（手测3）：每次 bind 允许一次有界绕缓存重取
        detachSourceSettle();      // R34：连同稳定回算监听一起摘（旧片回调不得滚新片）
        setSourceScrollPad(false);   // R37 / 问题①之二：重绑复位底部余量归 0（关闭态不放大可滚域）
        // 2.2.0-B1（SRS §6.3.2）：发现/缓存链按模式驱动；**不得因缓存命中提前 return**，其后 UI 绑定照常。
        mOriginalChainStarted = false;
        Vod vod = mVideo;
        // 锁定海报：进入时缓存，换源永不刷新（拍板 11）
        // T-149（拍板 47）：intent 未带图时改用 getBgPic()（横版 vod_pic_slide 优先 → 竖版 vod_pic 裁切 → null 回落锁定海报）；
        // 注意只改"背景取图"这一处，列表卡片等仍走 getPic()（实施清单 R-2：getPic() 全站 20+ 调用点，语义不动）。
        if (mPic == null || mPic.isEmpty()) mPic = vod.getBgPic();
        // β25 / T-333：`pic pick` 行移交三级链回调内打（口径字面不变，chosen=slide/pic/none；
        // 链是异步的，bind 时刻已无法确定档位——留此注释供 C 对账）。
        // T-203A（β1）：背景一律走 getBgPic()＝横版 vod_pic_slide 优先 → 竖版 vod_pic → null，
        // **不再复用 mPic**。mPic 同时是收藏入库图（setVodPic）与播放页传参，语义必须保持竖版海报——
        // 按清单字面去改 7 处调用方传 getBgPic()，会让首页收藏/历史行的海报变成横版图（且违反拍板 47
        // 「只改背景取图这一处，列表卡片等仍走 getPic()」）。此处取图与 vod.isBgSlide() 档位天然一致，
        // 顺带修掉「slide 存在但背景实际是 intent 传来的竖版」的旧不一致。
        // β25 / T-333：背景三级链＝slide（无条件优先，不验比例）→ 横向 vod_pic（宽/高≥1.3，
        // 只解头探测 inJustDecodeBounds）→ 竖版兑底（poster，才走 β11 PosterWash 延展）。
        // slide 首试**加载失败**⇒ 探测 pic 降级并打 `pick=slideFail->widePic|poster`（A 边界②）。
        // mPic 语义一行未动（竖版海报：收藏入库 setVodPic 与播放页传参仍用它，T-203A 约束在位）；
        // 异步仅"无 slide 需探测 pic"的起点；链的每次回调都先作废旧请求（loadBg 内 mWashGen++），
        // 换源重 bind 时旧探测/旧加载的结果一律不得贴到新图上。
        // β26 修 P0：`getPicSlide()` 允许为 null（T-149 语义），而 `ImgUtil.getUrl` 入口无空值防护
        // （内部 `UrlUtil.convert` 后直接 `startsWith`）⇒ 必须在调用点先兜空，别把 null 递进共享工具。
        // —— 2.2.0-B1：以上整段原链构造原样移入 startOriginalBgChain()（内容逐字不变），bind 只留模式分派。
        // rev3（新 SRS §1.3）→ round25 口径修正（A 裁定，覆盖 SRS「1200ms 从 bind 起算」）：
        // bind 只做代际重置与文字置前；1200ms 定时器改在**拿到 logoUrl 时**启动/重置（applyTitleLogo 内），
        // 不再被 bind→API 的 ~1.5s 吃掉（C 真机实测：bind 起算会让发现链 Logo 几乎必超时）。
        mLogoGen++;
        mLogoEpoch = BackdropDiscovery.epoch();
        if (mLogoTimer != null) {
            mHandler.removeCallbacks(mLogoTimer);
            mLogoTimer = null;
        }
        mLogoStartMs = System.currentTimeMillis();
        mLogoSettled = false;
        mLogoTimedOut = false;
        mBinding.name.setVisibility(View.VISIBLE);
        mBinding.nameLogo.setVisibility(View.GONE);
        String mode = Setting.getBackdropMode();
        // R39-B：片名/年份上提分支外（背景链与元数据链共用同一对键，缓存条目同一份）。
        String bgName = vod.getName().isEmpty() ? mName : vod.getName();
        String bgYear = vod.getYear();
        // R43-A1（TV 计划 beta3，刘先生「数据获取与横版海报设置解耦」）：logoWatch 语义从「仅 tmdb 模式」
        // 改为「非 off 且有可用 Key」——tmdb/douban 两种横版模式都取 TMDB Logo/元数据；仅 off 不取、布局不变
        // （变量名沿用＝r39 链断言与既有分支结构零改动面最小）。
        boolean logoWatch = !BackdropDiscovery.MODE_OFF.equals(mode) && TmdbKeyPool.hasAnyConfigured();
        if (BackdropDiscovery.MODE_OFF.equals(mode)) {
            startOriginalBgChain(vod);
            DetailLog.backdrop(BackdropDiscovery.SRC_NONE, "off", 0, null);
        } else {
            BackdropDiscovery.Result cachedHit = BackdropDiscovery.cached(bgName, bgYear);
            if (cachedHit != null && !cachedHit.url.isEmpty()) {
                // SRS §6.4：缓存命中补打原链同格式三行再直铺；**不 return**，UI 绑定照常；不启动原链
                // R39-A3：`cached` 现可返回「只有元数据、无背景」的壳条目（url 空）——背景链按未命中走
                // （else 分支原链＋发现），元数据面照常直读，两不混淆。
                logOriginalChainLines(vod);
                loadBackdrop(ImgUtil.preferGoodHost(cachedHit.url), bgName, bgYear,
                        BackdropDiscovery.SRC_CACHE, bindGen, 0,
                        () -> onCachedBackdropFailed(vod, bgName, bgYear, bindGen), cachedHit.logo.isEmpty() ? null : cachedHit.logo,
                        // R39-A3：cache 层不重写条目，身份字段照抄既有条目（防后续 put 丢字段无从取）
                        cachedHit.tmdbId, cachedHit.tmdbType, cachedHit.poster.isEmpty() ? null : cachedHit.poster);
                if (cachedHit.stale) startBackdropDiscovery(vod, bgName, bgYear, bindGen);
                // R97（手测3）：缓存横图非16:9/未证实＝旧图继续显示（不空白）＋同 bind 一次有界绕缓存重取
                if (!cachedHit.wide169) startWide169Refresh(bgName, bgYear, cachedHit.url, bindGen);
                if (logoWatch && !cachedHit.logo.isEmpty()) {
                    applyTitleLogo(cachedHit.logo, bindGen);   // §1.2：缓存带 logo＝直接加载（round25：1200ms 从发起加载起算）
                } else if (logoWatch && !cachedHit.stale) {
                    startLogoFetch(bgName, bgYear, bindGen);   // logo 为空＝允许一次 logo-only 补查（成功走同一 1200ms 闸）
                }
            } else {
                startOriginalBgChain(vod);
                startBackdropDiscovery(vod, bgName, bgYear, bindGen);
            }
        }
        mBinding.name.setText(vod.getName().isEmpty() ? mName : vod.getName());
        // R39-B（TV 计划 §2.1.3／§2.1.4，替代 β20/β33/β34 的 credits＋desc 两行绑定与双入口）：
        // ①元数据复位＝每 bind 清空 TMDB 面，随后**缓存优先同步直灌**（有 meta＝立即渲染不等网络，
        //   ms=0/host=none）；缺失/版本不符＝一次性补查（stale-while-revalidate：metaStale 只后台静默刷新）；
        //   R43-A1 解耦后闸＝logoWatch（非 off 且有 Key）——**tmdb/douban 都发起**，仅 off/无 Key 不取；
        // ②renderMetaRow＝逐字段回落渲染（rating/year/area/genres ← meta，缺则 vod_remarks/typeName/
        //   year/area；两源皆空项隐藏不空白）；meta/简介/演员/源 credits 全空 ⇒ 入口 GONE 且不可聚焦（不占层）。
        mMetaJson = null;
        mMetaId = 0;
        mMetaType = "";
        mMetaPoster = "";
        mMetaFetching = false;
        if (logoWatch) {
            BackdropDiscovery.Result mh = BackdropDiscovery.cached(bgName, bgYear);
            if (mh != null && !mh.meta.isEmpty()) {
                applyMeta(mh.meta, mh.tmdbId, mh.tmdbType, mh.poster, bindGen, 0, "none");
                if (mh.metaStale) startMetaFetch(bgName, bgYear, mh.tmdbId, mh.tmdbType, bindGen);
            } else {
                startMetaFetch(bgName, bgYear, mh == null ? 0 : mh.tmdbId,
                        mh == null ? "" : mh.tmdbType, bindGen);
            }
        }
        // R43-A5（TV 计划 beta3）：豆瓣评分＝模式解耦数据面（**不需 TMDB Key**）——tmdb/douban 都取，
        // 仅 off 不取、布局不变；缓存优先直灌（dbRating>0），dbStale＝后台静默刷新；缺＝每 bind 一次补查。
        mDbRating = 0d;
        mRatingFetching = false;
        if (!BackdropDiscovery.MODE_OFF.equals(mode)) {
            BackdropDiscovery.Result rd = BackdropDiscovery.cached(bgName, bgYear);
            if (rd != null && rd.dbRating > 0) {
                mDbRating = rd.dbRating;
                if (rd.dbStale) startRatingFetch(bgName, bgYear, bindGen);
            } else {
                startRatingFetch(bgName, bgYear, bindGen);
            }
        }
        renderMetaRow(vod);
        // R43-B（C round42 上报①复核口径）：entry 行追加 key8＋year——year 漂移样本可判「键不同＝合理 miss」；
        // 只打哈希前 8 位与 year，不打片名/URL/Key。
        Log.d(DetailLog.TAG, "meta entry=" + (mBinding.metaRow.isFocusable() ? "meta" : "none")
                + " metaHit=" + (mMetaJson != null ? 1 : 0) + " mode=" + mode
                + " key8=" + BackdropDiscovery.cacheKey(bgName, bgYear).substring(0, 8)
                + " year=" + (bgYear == null || bgYear.isEmpty() ? "none" : bgYear));
        // 层级导航：线路行 ≥2 条才显示（v1.8-35）；β20 起标题与行同在一个 flagRow 里，显隐整行控（间距不留空洞）。
        boolean multiFlag = vod.getFlags().size() >= 2;
        mBinding.flagRow.setVisibility(multiFlag ? View.VISIBLE : View.GONE);
        Task.awaitSerial();
        History history = History.find(historyKey());
        String keep = mKeepEpisodeName;
        mKeepEpisodeName = null;
        if (!vod.getFlags().isEmpty()) {
            int flagIndex = 0;
            EpisodeOrder.MatchResult selected = EpisodeOrder.MatchResult.miss("no_history");
            if (keep != null && !keep.isEmpty()) {
                for (int i = 0; i < vod.getFlags().size() && !selected.found(); i++) {
                    for (Episode episode : vod.getFlags().get(i).getEpisodes()) {
                        if (keep.equals(episode.getName())) {
                            flagIndex = i;
                            selected = EpisodeOrder.MatchResult.hit(episode, "name", false, "");
                            break;
                        }
                    }
                }
            }
            if (!selected.found() && history != null) {
                EpisodeOrder.FlagMatch resolved = EpisodeOrder.resolveHistory(vod.getFlags(), history.getVodFlag(),
                        history.getEpisodeUrl(), history.getVodRemarks(), history.getEpisode().getNumber());
                selected = resolved.match();
                if (resolved.found()) flagIndex = resolved.flagIndex();
            }
            if (!selected.found()) {
                String historyName = history == null ? "" : history.getVodRemarks();
                String historyFlag = history == null ? "" : history.getVodFlag();
                String historyUrl = history == null ? "" : history.getEpisodeUrl();
                selected = EpisodeOrder.defaultForNewHistory(vod.getFlags().get(flagIndex).getEpisodes(),
                        historyFlag, historyUrl, keep != null && !keep.isEmpty() ? keep : historyName);
                if (!selected.found()) Notify.show(R.string.detail_select_episode_first);
            }
            for (Flag flag : vod.getFlags()) {
                for (Episode episode : flag.getEpisodes()) episode.setSelected(false);
                EpisodeOrder.OrderResult order = EpisodeOrder.sort(flag.getEpisodes(), false);
                DetailLog.episodeOrder(order.orderMode(), false, order.positions());
            }
            if (selected.found()) selected.episode().setSelected(true);
            mFlagAdapter.setItems(vod.getFlags());
            mFlagBrowse.reset(flagIndex, vod.getFlags().size());
            selectFlag(flagIndex, false);
            mEpisodeFocusPos = selected.found() ? vod.getFlags().get(flagIndex).getEpisodes().indexOf(selected.episode())
                    : (vod.getFlags().get(flagIndex).getEpisodes().isEmpty() ? -1 : 0);
            DetailLog.episodeResolution("detail_bind", history == null ? null : history.getEpisode(), selected.episode(), selected,
                    history == null ? "" : history.getEpisodeUrl(), selected.found() ? selected.episode().getUrl() : "",
                    history == null ? -1 : history.getEpisode().getNumber(), selected.found() ? selected.episode().getNumber() : -1);
            mBinding.flagRecycler.scrollToPosition(flagIndex);
            Log.d(DetailLog.TAG, "flags mode=confirm site=" + currentSourceName() + " count=" + vod.getFlags().size()
                    + " sel=" + flagIndex + " names=" + flagNames(vod));
        } else {
            mFlagAdapter.setItems(new ArrayList<>());
            mEpisodeAdapter.setItems(new ArrayList<>());
            // 分支必打：该源一条线路都没有（或站点未回 flags）时线路块整段隐藏，也要留一行自证
            Log.d(DetailLog.TAG, "flags mode=confirm site=" + currentSourceName() + " count=0 sel=na names=none");
        }
        // T-301⑤：换源态「单集立即预览新源默认集」随该态一并下线（弹窗换源后由常规 bind→setInitialFocus 链接手）。
        mBoundOnce = true;
        checkKeep();
        // T-301⑤：底部源行对勾重算删除。detailState 的 mode 字段在换源态下线后恒为 confirm
        //（保留字段本身 ⇒ C 既有的 state=confirm 期望串不破）
        DetailLog.detailState("confirm", mSourceList.size(), currentSourceName(), null);
        // T-178（Round 37）：内容已 setText、progressLayout 已 showContent() → 首屏初始焦点显式给 play
        setInitialFocus();
    }

    /**
     * T-178（Round 37 真机回归，A 定案 2/2 复现）：详情页首屏初始焦点必须落 play。
     * 根因：activity_detail.xml 里 desc 是 focusable=true 且排在 play 之前，窗口首次分配焦点时
     * 按 focus traversal 顺序给了 desc → 简介聚焦监听自动展开全文（582px）→ play 被顶到屏底裁掉 20px、
     * 底部"播放源"行整体出屏（直接违反拍板 49"常显"）。
     * 时机：在 bind() 末尾（setText 已完成、progressLayout.showContent() 已执行）用 play.post 等一帧再抢焦，
     * 避免 setText 触发的重排在同帧内把焦点又给 desc。
     * 兜底（两层）：①requestFocus 返回 false（view 尚未可聚焦/未 attach）→ 逐帧重试，最多 3 帧；
     * ②拿到焦点后**再核对一帧**：若窗口把焦点重新分配给了 desc（本次缺陷的唯一表现特征），
     *   且用户这一帧内还没按键，则收回一次（mInitFocusRescued 保证只纠一次，绝不与用户抢焦点）。
     * 边界（T-301 之后）：换源态已下线，不再有「名单未就绪不抢焦」守卫与换源态落焦分工——
     *   autoSource 参数仍留在 intent 里（不删是为不动 start 签名）但不再触发展开；换源统一由底部「换源」按钮弹窗（T-301②③）；
     * 禁止项（A 派单）：不改 desc 的 focusable/展开逻辑，不给任何卡片绑 setRightListener，不动其它页面焦点。
     *   （maxLines 例外：Round 39 派单按文档 §3.3 明确把折叠行数定为 3，见 initEvent 注释。）
     */
    private void setInitialFocus() {
        mBinding.play.post(this::applyInitialFocus);
    }

    private void applyInitialFocus() {
        // T-301⑤：换源态已下线 ⇒ 「换源态不抢焦」守卫随之删除（本方法只剩确认态一条路径）
        if (mBinding.play.requestFocus()) {
            DetailLog.focus("init", mBinding.play.getId());
            mBinding.play.post(this::verifyInitialFocus);
        } else if (mInitFocusTries < 3) {
            mInitFocusTries++;
            mBinding.play.post(this::applyInitialFocus);
        }
    }

    private void verifyInitialFocus() {
        if (mInitFocusRescued || mKeySeen || mBinding.play.hasFocus()) return;
        // 只认"焦点被窗口分配给文字入口块"这一种缺陷表现（R39-B：原 desc/credits 双形态随两行移除，
        // 唯一落点改 metaRow），其它焦点状态一律不动（本行原语义是"救回 play"，不是排除入口）。
        if (!mBinding.metaRow.hasFocus()) return;
        mInitFocusRescued = true;
        if (mBinding.play.requestFocus()) DetailLog.focus("init", mBinding.play.getId());
    }

    // ── 2.2.0-B1 横版背景链──────────────────────────────────────

    /**
     * T-184（Round 39）建双层管线，β8 / 海报改各层职责（取图优先级一行未动：{@code Vod.getBgPic()} 横版优先→竖版）：
     * <p>
     * · <b>主体层 {@code bg}</b>：竖版＝**整高、右贴边、不裁不放大**（{@code adjustViewBounds}＋
     *   {@code wrap_content}＋{@code layout_gravity=end|center_vertical}，几何在 activity_detail.xml）；
     *   横版 ≈16:9 时恰好铺满。两层里它**永远零模糊**——拍板 47 排除的是"主体区模糊"，本批只糊背景。
     * · <b>背景层 {@code bgFill}</b>：横版真图在 ⇒ {@code centerCrop} 直铺（原行为）；
     *   只有竖版在 ⇒ 走本地构图（centerCrop 到 480×270 → 3×box blur → 逐像素 ×0.50 压暗 → {@code fitXY} 放大铺满），
     *   于是左侧得到一块"同色调但没有内容纹理"的延展，右侧海报不被抢画面。
     *   旧写法（T-187-b 的 {@code setAlpha(0.30)} 退成暗底补边）随本批下线——它治的"一横一竖两张海报打架"已不存在。
     * <p>
     * 遮罩 {@code shape_detail_scrim}：β8 起＝水平 左 #E6 → 透明、止于屏宽 58%（右侧不再压暗）＋底部 120dp 渐隐保留。
     * ⚠ 口径变更：旧判据"文字区 dim ≤58"是**靠全屏遮罩算出来的**，新方案遮罩变浅、靠背景压暗补 ⇒ 证据行的
     * dim/raw 仍按屏上实际两层自算，A/C 复核以"左右亮度比"与真机截图为准（见 round1-poster-design-B.md §五）。
     * 证据行 bgEvidence 由代码自算（缩样采样＋与 drawable 同组的遮罩 α），不依赖真机截图。
     */

    /** 原链（slide→widePic→poster 三级）＝2.1.1 现网逐字搬移；每 bind 最多启动一次（缓存失败补启同闸）。 */
    private void startOriginalBgChain(Vod vod) {
        if (mOriginalChainStarted) return;
        mOriginalChainStarted = true;
        Object slideUrl = (vod.getPicSlide() == null || vod.getPicSlide().isEmpty()) ? null : ImgUtil.getUrl(vod.getPicSlide());
        Object picUrl = (vod.getPic() == null || vod.getPic().isEmpty()) ? null : ImgUtil.getUrl(vod.getPic());
        DetailBg.pickStart(this, vod, slideUrl, picUrl, (url, tag, ratio) -> {
            String u = url != null ? url : mPic;
            boolean slideFirst = DetailBg.TIER_SLIDE.equals(tag) && url != null;
            boolean wide = DetailBg.isWide(tag) && url != null;
            Log.d(DetailLog.TAG, "bg pick=" + tag + " ratio=" + ratio);
            DetailLog.pick(DetailLog.len(vod.getPicSlide()), DetailLog.len(vod.getPic()),
                    url == null ? "none" : (wide ? "slide" : "pic"));
            DetailLog.bgSrc(vod.getPicSlide(), vod.getPic(), url == null ? "intent" : (wide ? "slide" : "pic"), tag);
            loadBg(u != null ? u : mPic, wide, slideFirst);
        });
    }

    /** SRS §6.4：缓存命中不走原链取图，但要补打原链同格式三行，保证 2.1.1 日志对账口径不缺行。 */
    private void logOriginalChainLines(Vod vod) {
        Log.d(DetailLog.TAG, "bg pick=slide ratio=na");
        DetailLog.pick(DetailLog.len(vod.getPicSlide()), DetailLog.len(vod.getPic()), "slide");
        DetailLog.bgSrc(vod.getPicSlide(), vod.getPic(), "slide", "slide");
    }

    /**
     * R97（手测3）：非16:9 缓存横图的**有界绕缓存重取**——每 bind 一次（mWide169Tried 闸）＋BD 侧同键在飞≤1；
     * 命中候选（URL 与旧值不同）＝经 loadBackdrop169 严格 16:9 复核：合格→应用＋put 带解码尺寸（RMW 保
     * meta/logo/poster/评分并刷 w169）；不合格/失败/同 URL＝保旧图不循环、不写负缓存。off 模式不经此分支。
     */
    private void startWide169Refresh(String name, String year, String oldUrl, int bindGen) {
        if (mWide169Tried) return;
        mWide169Tried = true;
        BackdropDiscovery.refreshWide169(name, year, BackdropDiscovery.SIZE_TV,
                (src, url, id, type, poster, logo) -> {
                    if (isFinishing() || bindGen != mBindGen || url == null || url.isEmpty()
                            || url.equals(oldUrl)) return;
                    Log.d(DetailLog.TAG, "bg wide169 refresh fire src=" + src);
                    loadBackdrop169(ImgUtil.preferGoodHost(url), name, year, src, bindGen,
                            () -> Log.d(DetailLog.TAG, "bg wide169 keep old src=" + src),
                            logo, id, type, poster);
                });
    }

    /** 启动发现会话；回调全部过四重代际闸（bindGen／token／epoch／isFinishing），不符即 stale 丢弃。 */
    private void startBackdropDiscovery(Vod vod, String name, String year, int bindGen) {
        final int epoch = BackdropDiscovery.epoch();
        final String size = BackdropDiscovery.SIZE_TV;
        mBgToken = BackdropDiscovery.fetch(name, year, size, bindGen, new BackdropDiscovery.Callback() {
            @Override
            public void onHit(int token, String url, String src, String logo,
                              int id, String type, String posterPath) {
                if (token != mBgToken || bindGen != mBindGen || epoch != BackdropDiscovery.epoch() || isFinishing()) {
                    DetailLog.backdrop(src, "stale", 0, url);
                    return;
                }
                // rev3（新 SRS §1.2）：TMDB 命中同带的 Logo 与背景应用解耦——发现即应用；round25 起 1200ms
                // 从收到 onHit 的此刻起算（A 口径修正）。TMDB 命中但无 Logo＝本片确认无透明标题图：
                // 直接落 miss 终态行（此时未起定时器，不会与 timeout 双行）。
                if (BackdropDiscovery.SRC_TMDB.equals(src)) {
                    if (logo != null && !logo.isEmpty()) applyTitleLogo(logo, bindGen);
                    else if (bindGen == mBindGen && !mLogoSettled) {
                        mLogoSettled = true;
                        DetailLog.backdrop("tmdb_logo", "miss", System.currentTimeMillis() - mLogoStartMs, null);
                    }
                }
                // R39-A3：身份三元组随候选下发（豆瓣层＝0/""/null，写缓存时空值不覆盖）
                loadBackdrop(url, name, year, src, bindGen, token,
                        () -> BackdropDiscovery.onImageFailed(bindGen, token), logo, id, type, posterPath);
            }

            @Override
            public void onMiss(int token) {
                // 保持原链；终态 src=none 行由发现器自打，这里不重复（SRS §7）
            }
        });
    }

    /**
     * rev3（新 SRS §1.1）：mode=tmdb 且有可用 Key 时由 bind 起计时；此方法只发起一次 logo-only 补查
     * （缓存命中但 logo 为空）。请求异常/无 Logo＝回 null，落 miss 行、保持文字，绝不阻塞背景链。
     */
    private void startLogoFetch(String name, String year, int bindGen) {
        final int logoGen = mLogoGen;
        BackdropDiscovery.fetchLogo(name, year, logoUrl -> {
            // R37b / C round36（30s 内重进仍 timeout＝迟到结果被丢弃、未写回）：**写回与显示解耦**——
            // 结果无论迟到与否都按本次请求的 (name, year) putLogo 读改写（url/src/ts 不动）；
            // 页面作废只影响“本次显示”，不再浪费这次网络结果。
            if (logoUrl != null && !logoUrl.isEmpty()) {
                BackdropDiscovery.putLogo(name, year, logoUrl);
            }
            if (logoGen != mLogoGen || bindGen != mBindGen || mLogoEpoch != BackdropDiscovery.epoch() || isFinishing()) {
                return;   // 已换 bind/超时作废：静默丢弃本次显示，timeout 行由定时器负责
            }
            if (logoUrl == null || logoUrl.isEmpty()) {
                if (bindGen == mBindGen && !mLogoSettled) {
                    mLogoSettled = true;
                    DetailLog.backdrop("tmdb_logo", "miss", System.currentTimeMillis() - mLogoStartMs, null);
                }
                return;
            }
            applyTitleLogo(logoUrl, bindGen);   // R37b：写回已提到回调开头（迟到也写），本处只管显示
        });
    }

    /**
     * round25 修 C-r24-B1（真机阻塞：Logo 永不显示）：pass2/rev3 把 Glide 目标设成 GONE＋wrap_content 的
     * `nameLogo`，ViewTarget$SizeDeterminer 对 GONE 子视图永不 measure ⇒ 尺寸永不就绪 ⇒ 双回调都不触发（挂起）。
     * 修复双保险：①加载前 `INVISIBLE`（参与 measure/layout，成功 VISIBLE、失败/超时回 GONE）；
     * ②{@code override(Target.SIZE_ORIGINAL)}——Glide 对该请求跳过 View 尺寸探测（C javap 5.0.9 实证的首选口径）。
     * （R31 追加：该 override 改为 detail_logo_max_* 定尺寸框——/original 大图降采样解码，仍跳过 View 探测。）
     * 时间口径（R43-A1 改版）：3000ms 从**本方法拿到 logoUrl 起算**（定时器在此启动/重置，与发现/底图预算对齐）；
     * 到点回 GONE、打 timeout 但**不作废 gen**——同 bindGen/epoch 内迟到成功仍显示（state=late_hit）；
     * 成功闸＝mLogoGen／bindGen／mLogoEpoch／!isFinishing 四重＋未 settled，任何路径不出空白标题。
     */
    private void applyTitleLogo(String logoUrl, int bindGen) {
        if (mLogoSettled || logoUrl == null || logoUrl.isEmpty()) return;
        final int logoGen = mLogoGen;
        mLogoStartMs = System.currentTimeMillis();   // 新口径计时起点＝发起加载
        mBinding.nameLogo.setVisibility(View.INVISIBLE);   // 修复①：可 measure，不再挂起；尚不可见
        if (mLogoTimer != null) mHandler.removeCallbacks(mLogoTimer);
        mLogoTimer = () -> {
            mLogoTimer = null;
            // R43-A1：到点**不再 mLogoGen++ 作废**——文字标题原地兜底，同 bindGen/epoch 内迟到成功
            // 仍经 onResourceReady 显示（state=late_hit）；换 bind/页面销毁仍由 bind 处 mLogoGen++ 作废。
            if (!mLogoSettled) {
                mLogoTimedOut = true;
                mBinding.nameLogo.setVisibility(View.GONE);   // 超时回 GONE：不占位、不上 uiautomator 树
                DetailLog.backdrop("tmdb_logo", "timeout", LOGO_BUDGET_MS, null);
            }
        };
        mHandler.postDelayed(mLogoTimer, LOGO_BUDGET_MS);
        Glide.with(this).load(ImgUtil.getUrl(logoUrl)).dontTransform()
                .override(getResources().getDimensionPixelSize(R.dimen.detail_logo_max_width),
                        getResources().getDimensionPixelSize(R.dimen.detail_logo_max_height))
                        // 修复②保留（定尺寸 override 同样跳过 View 测量）；R31 追加＝SIZE_ORIGINAL→1152×192 框：
                        // logo 换 /original 后 AV5 原图 2992×992，全尺寸解码 ≈11MB 不可接受；CENTER_OUTSIDE
                        // 保宽高比降采样出 ≈1152×382（不裁切），fitCenter 显示 577×192＝恰好命中上限。
                .listener(new RequestListener<Drawable>() {
                    @Override
                    public boolean onLoadFailed(@Nullable GlideException e, Object model, Target<Drawable> target, boolean isFirstResource) {
                        if (logoGen == mLogoGen && bindGen == mBindGen && !mLogoSettled) {
                            mLogoSettled = true;
                            mBinding.nameLogo.setVisibility(View.GONE);
                            if (!mLogoTimedOut) {   // R43-A1：timeout 行已打的不再补 error（每闸单终态行口径）
                                DetailLog.backdrop("tmdb_logo", "error", System.currentTimeMillis() - mLogoStartMs, logoUrl);
                            }
                        }
                        return false;   // 失败＝不 setImage，文字标题原地保留
                    }

                    @Override
                    public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
                        if (logoGen != mLogoGen || bindGen != mBindGen || mLogoEpoch != BackdropDiscovery.epoch() || isFinishing()) {
                            if (logoGen == mLogoGen && !mLogoSettled) {
                                mLogoSettled = true;
                                mBinding.nameLogo.setVisibility(View.GONE);
                                DetailLog.backdrop("tmdb_logo", "stale", System.currentTimeMillis() - mLogoStartMs, logoUrl);
                            }
                            return true;   // 拦截 Glide 自动 set，绝不让旧结果贴新片
                        }
                        if (mLogoSettled) return true;
                        mLogoSettled = true;
                        if (mLogoTimer != null) {
                            mHandler.removeCallbacks(mLogoTimer);
                            mLogoTimer = null;
                        }
                        mBinding.nameLogo.setImageDrawable(resource);
                        mBinding.nameLogo.setVisibility(View.VISIBLE);
                        mBinding.name.setVisibility(View.GONE);
                        DetailLog.backdrop("tmdb_logo", mLogoTimedOut ? "late_hit" : "hit", System.currentTimeMillis() - mLogoStartMs, logoUrl);
                        return true;
                    }
                })
                .into(mBinding.nameLogo);
    }

    /** 后台链入口（发现替换／缓存直铺共用）：登记上下文后走四参 loadBg（slide=true、slideFirst=false）。 */
    private void loadBackdrop(String resolvedUrl, String name, String year, String src,
                              int bindGen, int token, Runnable onFail, String logo,
                              int foundId, String foundType, String foundPoster) {
        mBgPending = new BgTask(src, resolvedUrl, name, year, bindGen, token, onFail, logo,
                foundId, foundType, foundPoster, false);
        loadBg(resolvedUrl, true, false, onFail);
    }

    /** R97（手测3）：宽 refresh 装载＝同 loadBackdrop 链，另把 require169 闸带进任务复核分支。 */
    private void loadBackdrop169(String resolvedUrl, String name, String year, String src,
                                 int bindGen, Runnable onFail, String logo,
                                 int foundId, String foundType, String foundPoster) {
        mBgPending = new BgTask(src, resolvedUrl, name, year, bindGen, 0, onFail, logo,
                foundId, foundType, foundPoster, true);
        loadBg(resolvedUrl, true, false, onFail);
    }

    /** SRS §6.3.2＋A 复检修正③：缓存图失败/超时 ⇒ 删该缓存条目＋补启动原链（每 bind 一次）＋启动发现。 */
    private void onCachedBackdropFailed(Vod vod, String name, String year, int bindGen) {
        // R39-A3：缓存图失败只摘背景面（dropUrl），**保住同条目 meta/logo/poster**（计划 §三.2 读改写）
        BackdropDiscovery.dropUrl(name, year);
        startOriginalBgChain(vod);
        startBackdropDiscovery(vod, name, year, bindGen);
    }

    /** 后台链失败统一收口：取消 watchdog、只回调一次 onFail（原链行为完全不进这里）。 */
    private void failBackdropTask(BgTask task, int gen) {
        // pass2 修复1：done＝图片已合格应用——watchdog 迟到触发在这里被闸掉（不删缓存、不补原链、不打 timeout）
        if (task == null || task.failed || task.done || gen != mBgGen) return;
        task.failed = true;
        if (BackdropDiscovery.SRC_CACHE.equals(task.src)) {
            // 发现层的 timeout 行由 BackdropDiscovery.onImageFailed 统一打，这里只补缓存层，避免双行
            DetailLog.backdrop(task.src, "timeout", System.currentTimeMillis() - task.dispatchMs, task.url);
        }
        if (mBgWatchdog != null) {
            mHandler.removeCallbacks(mBgWatchdog);
            mBgWatchdog = null;
        }
        task.onFail.run();
    }

    /** R105（round105-B4）：进页等待横版底图——attachEarlyBackdrop 哨兵层（三态切换不隐藏）＋
     *  centerCrop 装载；同 URL 幂等不重挂；取图失败＝等待层回退品牌动画形态（不留黑屏）。 */
    private void applyWideWait(String url) {
        mBinding.progressLayout.setPlainWait(true);
        if (url.equals(mWaitWideUrl)) return;
        mWaitWideUrl = url;
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mBinding.progressLayout.attachEarlyBackdrop(iv);
        Glide.with(iv).load(ImgUtil.preferGoodHost(url)).centerCrop()
                .listener(new RequestListener<Drawable>() {
                    @Override
                    public boolean onLoadFailed(GlideException e, Object model, Target<Drawable> target, boolean isFirstResource) {
                        runOnUiThread(() -> mBinding.progressLayout.setPlainWait(false));
                        return false;
                    }

                    @Override
                    public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
                        return false;
                    }
                })
                .into(iv);
    }

    private void loadBg(String url, boolean slide, boolean slideFirst) {
        loadBg(url, slide, slideFirst, null);
    }

    private void loadBg(String url, boolean slide, boolean slideFirst, Runnable onImageFail) {
        // 2.2.0-B1（SRS §6.3.3）：入口首行 mBgGen++（无条件，原链同样作废在途后台结果）；
        // onImageFail≠null ＝后台链（发现替换/缓存直铺），消费 bind 侧预置的 mBgPending；原链行为零变化。
        mBgGen++;
        final int gen = mBgGen;
        final BgTask task = onImageFail != null ? mBgPending : null;
        mBgPending = null;
        if (mBgWatchdog != null) {
            mHandler.removeCallbacks(mBgWatchdog);
            mBgWatchdog = null;
        }
        if (url == null || url.isEmpty()) {
            DetailLog.picLoaded(false);
            DetailLog.bgEvidence("none", "na", "na", "na", -1, -1, -1, "na");
            mBinding.bg.setImageDrawable(null);
            mBinding.bgFill.setImageDrawable(null);
            // β9 / 组B：无图＝没有接缝，羽化带与两层状态一起收（顺带把证据行要用的缓存字段清掉，防串到下一条）
            mBgWash = null;
            mBgResource = null;
            return;
        }
        // β8 / 海报（A 额外要求①：横版优先兜底规则）。取图优先级本身没动（`Vod.getBgPic()`＝slide→pic，见 Vod.java:174-181），
        // 本批把“命中哪一档、有没有回落本地构图”显式留痕：
        //   · 横版真图在 ⇒ 背景层直铺（centerCrop，原行为不变），**不做本地构图**；
        //   · 只有竖版在 ⇒ 背景层走「同图 centerCrop → 480×270 → 3×box blur → ×0.50 压暗」，再 fitXY 放大铺满
        //     （小图本身 16:9 ⇒ 放大无形变；不分配 1920×1080 位图，放大交给 GPU）。
        // 旧的“竖版把铺底层 setAlpha(0.30) 退成暗底补边”（T-187-b）随本批下线：它解决的是“两张不同裁法的海报互相打架”，
        // 新方案改成一层“同图模糊延展”，打架的前提没了，所以不再需要 alpha 压低；压暗改在**像素内**（×0.50）。
        // `shot=` 字段如实写 na:no-field：全仓 grep `screenshot` 命中 0 ⇒ Vod bean 没有 vod_pic_screenshot 字段、
        // Gson 也不会解析该键；要“未来源站填了图就自动变好”必须先在 main 的 bean 加字段（触公共层，需 A 批），我不假装支持。
        Log.d(DetailLog.TAG, "bg pick slide=" + (slide ? "hit" : "none") + " shot=na:no-field fallback=" + (slide ? "none" : "stretch"));
        // β25 / T-333：slide 参数语义扩为"横版构图"（slide 档或 widePic 档）；widePic 与 slide 同路直铺、不做 wash。
        mBgSlideFirst = slideFirst;
        mBinding.bgFill.setScaleType(slide ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_XY);
        mBgSlide = slide;
        mBgWash = null;
        mBgResource = null;
        mFillTag = slide ? "slideCrop" : "pending";
        // 换源/重进时会再走一次 loadBg：上一条未决的 80ms 兜底必须作废，否则旧图的 rawCrop 会贴到新图上
        // β11：延展层改到后台线程算（原来那条 80ms「未模糊先出图」的兜底随模糊一起下线——
        // 它防的是“模糊要几十毫秒”，现在要防的是“换源后旧列贴到新图上”，所以只保留作废动作）
        if (mWashTask != null) {
            mHandler.removeCallbacks(mWashTask);
            mWashTask = null;
            mWashGen++;   // β11：本条 loadBg 作废所有在途结果
        }
        // disallowHardwareConfig：证据行要读像素（getPixel / software Canvas 都不接受硬件位图），
        // Glide5 在 API28+ 默认可能交回 HARDWARE 配置，这里显式禁用（一张海报的内存代价可接受）。
        // T-203A（β1）：走 ImgUtil.getUrl 解析内联鉴权头（@Headers/@Cookie/@Referer/@User-Agent）——
        // 卡片/历史/台标早走这条路，背景此前是裸 load(url)，含标记的源会把鉴权串连同路径一起请求 ⇒ 防盗链必 403。
        // 2.2.0-B1（SRS §6.3.4）：模型构造改 `getUrl(preferGoodHost(url))`——坏域首发走镜像（β61 入口改写语义），
        // hostOf 在 `@` 前截停 ⇒ 宏尾巴逐字保留（T12 判据）。
        Object model = ImgUtil.getUrl(ImgUtil.preferGoodHost(url));
        RequestBuilder<Drawable> request = Glide.with(this).load(model).dontTransform().disallowHardwareConfig();
        if (slide && task == null) {
            // 2.2.0-B1：后台链（发现/缓存）不再预铺 fill 层——复核不合格时防坏图先上屏（见 onResourceReady 合格分支）
            request.clone().into(mBinding.bgFill);
        } else {
            // β11：竖版延展层不再单独发起取图，改由主体图解码完成那一刻从**同一张位图**取列（见 onResourceReady）
        }
        request.listener(new RequestListener<Drawable>() {
            @Override
            public boolean onLoadFailed(@Nullable GlideException e, Object model, Target<Drawable> target, boolean isFirstResource) {
                if (gen != mBgGen) return true;   // 2.2.0-B1（SRS §6.3.3）：旧请求结果直接作废
                if (task != null) {               // 后台链失败：不触发 onSlideFailed、不重打证据行，只推进下一层/补启原链
                    failBackdropTask(task, gen);
                    return true;
                }
                DetailLog.picLoaded(false);
                DetailLog.bgEvidence(slide ? "slide" : "pic", "na", "na", "na", -1, -1, -1, mFillTag);
                // β25 / T-333：slide 首试失败⇒探测 pic 降级（A 边界②）；widePic/poster 档失败不降级（防循环）。
                if (mBgSlideFirst) {
                    mBgSlideFirst = false;
                    onSlideFailed(mVideo);
                }
                return false;
            }

            @Override
            public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
                if (gen != mBgGen) return true;   // 2.2.0-B1（SRS §6.3.3）：代际不符即丢（防旧图贴新片）
                if (task != null) {
                    // SRS §3 硬约束3＋§6.3.3：intrinsic 宽高复核横版门槛（1.3／宽≥800）；不合格拒图（不写缓存、不替换），
                    // 等同本层图片失败走 onImageFail 推进下一层；合格才取消 watchdog、写缓存（cache 层不重写）、打 hit 行并应用。
                    int iw = resource.getIntrinsicWidth();
                    int ih = resource.getIntrinsicHeight();
                    boolean wide = ih > 0 && iw / (double) ih >= 1.3 && iw >= 800;
                    // R97（手测3）：宽 refresh 任务另过 16:9 严格闸（解码像素 |iw/ih−16/9|≤0.05）——
                    // 不合格＝保旧图不应用、不入缓存、不循环（fail 回调为空操作）。
                    boolean w169 = ih > 0 && Math.abs(iw / (double) ih - 16.0 / 9.0) <= 0.05;
                    if (!wide || (task.require169 && !w169)) {
                        failBackdropTask(task, gen);
                        return true;
                    }
                    if (BackdropDiscovery.SRC_CACHE.equals(task.src)) {
                        DetailLog.backdrop(task.src, "hit", 0, task.url);
                    } else {
                        DetailLog.backdrop(task.src, "hit", System.currentTimeMillis() - task.dispatchMs, task.url);
                        // R39-A3：背景合格应用＝同条目读改写（meta 面保留）＋写入发现身份三元组
                        BackdropDiscovery.put(task.name, task.year, task.url, task.src, task.logo,
                                task.foundId, task.foundType, task.foundPoster, iw, ih);   // R97：解码尺寸随写入持久化
                    }
                    // pass2 修复1（A 阻塞1）：合格应用＝task 终结——必须立刻摘 watchdog 并置 done，
                    // 否则 4s 后迟到触发会把已上屏的缓存/发现命中误判为失败（删缓存＋盖回原链，T9/T10 必败）。
                    task.done = true;
                    if (mBgWatchdog != null) {
                        mHandler.removeCallbacks(mBgWatchdog);
                        mBgWatchdog = null;
                    }
                    // R103（round103-2 P0 崩溃根治）：本行旧写法是**无闸别名**——把主体请求
                    // （into(mBinding.bg)）的 Glide 托管位图直接贴到 bgFill。该请求被下一次
                    // loadBg 解除、或页面 onTrimMemory/池淘汰回收这张位图时，bgFill 上的引用
                    // 无人摘除，resume 重绘即 "Canvas: trying to use a recycled bitmap"
                    // （r100 实证栈：播放页 BACK→详情 resume 重绑，47.415 Glide 新 into 解除
                    // 旧请求 → 47.583 ImageView.onDraw←BitmapDrawable.draw FATAL）。改法＝给
                    // bgFill 发**自己的受管请求**：同 model 命中 Glide 活跃资源＝同步零网络零
                    // 二次解码，位图生命周期归 Glide 按 target 管（解除只摘 bgFill 自己的图，
                    // 不悬空、也不提前回收仍绑着 view 的位图）。Glide5 纪律：回调内禁 into()，
                    // 故 post 一帧；带代际＋销毁双闸＝旧代结果不误贴新片。
                    final Object fillModel = model;
                    final int fillGen = gen;
                    mBinding.bgFill.post(() -> {
                        if (fillGen != mBgGen || isFinishing() || isDestroyed()) return;
                        try {
                            Glide.with(DetailActivity.this).load(fillModel).dontTransform()
                                    .disallowHardwareConfig().into(mBinding.bgFill);
                        } catch (Throwable ignored) {
                        }
                    });
                }
                // 主体层（bg）＝竖版整高不裁不放大、右贴边（几何见 activity_detail.xml β8 P1）；横版 ≈16:9 时恰好铺满
                DetailLog.picLoaded(true);
                Log.d(DetailLog.TAG, "bg mode=" + (slide ? "slideFit" : "mainHeightRight") + " w=" + resource.getIntrinsicWidth() + " h=" + resource.getIntrinsicHeight());
                // T-203（β1，C 建议）：解码尺寸与来源留痕，供下轮判"图本来就这么小"还是"被缩小了"
                DetailLog.bgImg(resource.getIntrinsicWidth(), resource.getIntrinsicHeight(), mBinding.bg.getWidth(), mBinding.bg.getHeight(), dataSource == null ? "na" : dataSource.name());
                mBgResource = resource;
                // R93（手测②）：横版合格上屏＝记录当前应用 URL（起播缓冲页同底图数据源）。
                mBgWideUrl = slide ? nz(url) : "";
                if (!slide) applyWashFrom(resource);   // β11：与主体层同源＝接缝同值的前提
                logBgEvidence(resource, slide, mFillTag);
                return false;
            }
        }).into(mBinding.bg);
        if (task != null) {
            // SRS §3：图片 4s watchdog；成功/失败/新 loadBg/onDestroy 均移除（入口已 remove，这里只挂新的）
            mBgWatchdog = () -> {
                mBgWatchdog = null;
                if (gen == mBgGen) failBackdropTask(task, gen);
            };
            mHandler.postDelayed(mBgWatchdog, BG_WATCHDOG_MS);
        }
    }

    private static final long BG_WATCHDOG_MS = 4000L;

    /**
     * β25 / T-333：slide 首试**加载失败**的降级（A 边界②）——探测 vod_pic 后打
     * `bg pick=slideFail-&gt;widePic|poster` ＋ `bg pick=… ratio=…`（口径同 bind 起链），再按档位重载。
     * 无 pic（url=null）⇒ 回退"锁定海报 mPic 按竖版兑底"（ratio=na），与既有空图分支同形。
     * 只在 `mBgSlideFirst` 为真且未作废时进入；降级请求 slideFirst=false ⇒ 不再二次降级（防循环）。
     */
    private void onSlideFailed(Vod vod) {
        if (vod == null) return;
        DetailBg.fallbackFromSlide(this, vod, ImgUtil.getUrl(vod.getPic()), (url, tag, ratio) -> {
            Log.d(DetailLog.TAG, "bg pick=slideFail->" + (url == null ? "poster" : tag));
            String u = url != null ? url : mPic;
            boolean wide = url != null && DetailBg.isWide(tag);
            Log.d(DetailLog.TAG, "bg pick=" + tag + " ratio=" + ratio);
            DetailLog.pick(DetailLog.len(vod.getPicSlide()), DetailLog.len(vod.getPic()),
                    url == null ? "none" : (wide ? "slide" : "pic"));
            DetailLog.bgSrc(vod.getPicSlide(), vod.getPic(), url == null ? "intent" : (wide ? "slide" : "pic"), tag);
            loadBg(u, wide, false);
        });
    }

    /**
     * β11 / 组B 三轮（A 方案 A 的「接缝严格连续」变体）：竖版背景延展层＝**主体左缘那一列**横向拉伸。
     * 三点与 β8–β10 的实质差别：
     *   · **同源**：直接从正在显示的这张位图取第 0 列（不再另发一次 centerCrop 480×270 的取图）
     *     ⇒ 接缝处背景与主体首列来自同一批像素，「接缝列与主体首列 RGB 平均差 ≤2/255」是**构造性成立**，不是调参调出来的；
     *   · **不模糊**：纵向模糊会把接缝值变成“该列的邻域均值”，与上面那条硬指标直接冲突；
     *     而“没有内容纹理”这个目的本来就由“水平方向只有一列”天然满足（横向是常数 ⇒ 不可能出现可辨内容或单列峰值）；
     *   · **压暗改成逐列亮度斜坡**：贴接缝的 {@link #WASH_PLATEAU_PX} 平台 k≡1（一压暗就破 ≤2），
     *     再向左 {@link #WASH_RAMP_PX} 线性降到 kMin，更左恒 kMin。kMin 由「左区平均亮度 ≈ {@link #WASH_TARGET_RATIO} × 全图平均亮度」
     *     闭式解出（内容从“整图均值”变成了“左缘列”，沿用旧的固定 ×0.50 会让左右亮度比随源漂移）。
     * 遮罩 {@code shape_detail_scrim} 一行未动：它水平止于屏宽 58%，恰好不压接缝平台。
     * 取不到位图、或主体本就铺满（无接缝）⇒ 背景层留空并打 {@code wash ms=na}，主体显示不受影响。
     */
    private void applyWashFrom(Drawable resource) {
        Bitmap src = bitmapOf(resource);
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int iw = resource.getIntrinsicWidth();
        int ih = resource.getIntrinsicHeight();
        int posterW = iw > 0 && ih > 0 ? Math.round(iw * (dm.heightPixels / (float) ih)) : dm.widthPixels;
        int seamX = dm.widthPixels - posterW;
        if (src == null || seamX <= 2) {
            mBgWash = null;
            mFillTag = "washNa";
            mBinding.bgFill.setImageDrawable(null);
            Log.d(DetailLog.TAG, "wash ms=na reason=" + (src == null ? "noBitmap" : "noSeam")
                    + " seam=" + seamX + " posterW=" + posterW);
            if (mBgResource != null) logBgEvidence(mBgResource, mBgSlide, mFillTag);
            return;
        }
        final int screenW = dm.widthPixels;
        final int seam = seamX;
        final Bitmap input = src;
        final long t0 = System.currentTimeMillis();
        final int gen = mWashGen;   // β11：取本条的代际号，回来时比对 ⇒ 换源即丢
        mWashTask = () -> Task.execute(() -> {
            PosterWash.Wash w = PosterWash.build(input, WASH_WIDTH, screenW, seam,
                    WASH_PLATEAU_PX, WASH_RAMP_PX, WASH_TARGET_RATIO);
            long ms = System.currentTimeMillis() - t0;
            mHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (gen != mWashGen) {
                    // 换源/重进：这条结果属于上一条海报 ⇒ 直接丢（β8 用 80ms 兜底作废防的就是同一件事）
                    Log.d(DetailLog.TAG, "wash ms=na reason=stale gen=" + gen + " now=" + mWashGen);
                    return;
                }
                mWashTask = null;   // β11：确认这条结果仍是“当前任务”才清句柄
                if (w == null) {
                    // 延展层是观感增强，失败只留空背景，绝不因为它影响主体海报
                    mFillTag = "washNa";
                    Log.d(DetailLog.TAG, "wash ms=" + ms + " reason=buildFailed seam=" + seam);
                    if (mBgResource != null) logBgEvidence(mBgResource, mBgSlide, mFillTag);
                    return;
                }
                mBgWash = w.bitmap;
                mFillTag = "wash";
                mBinding.bgFill.setImageBitmap(w.bitmap);
                Log.d(DetailLog.TAG, "wash ms=" + ms + " px=" + w.bitmap.getWidth() + "x" + w.bitmap.getHeight()
                        + " seam=" + w.seamX + " plateau=" + WASH_PLATEAU_PX + " ramp=" + WASH_RAMP_PX
                        + " kMin=" + String.format(java.util.Locale.US, "%.3f", w.kMin)
                        + " avgK=" + String.format(java.util.Locale.US, "%.3f", w.avgK)
                        + " colMean=" + w.colMean + " srcMean=" + w.srcMean + " target=" + WASH_TARGET_RATIO);
                if (mBgResource != null) logBgEvidence(mBgResource, mBgSlide, mFillTag);
            });
        });
        mHandler.post(mWashTask);
    }

    /** β11：延展层必须用**正在显示的这张位图**（同源是接缝同值的前提）；非位图型 Drawable 才回退成离屏绘制一份。 */
    private Bitmap bitmapOf(Drawable d) {
        try {
            if (d instanceof BitmapDrawable) return ((BitmapDrawable) d).getBitmap();
            int w = d.getIntrinsicWidth();
            int h = d.getIntrinsicHeight();
            if (w <= 0 || h <= 0 || (long) w * h > 4000000L) return null;
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            d.setBounds(0, 0, w, h);
            d.draw(c);
            return b;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * T-184 背景证据行（一次加载只打一行，C grep "FireFlyDetail.*bg src="）：
     * src=取图档位 / fit=主体层适配档 / anchor=主体层锚位 / scale=主体层放大倍率 / dim·raw·alpha=文字区采样。
     * 亮度口径：Rec.601 luma（0.299R+0.587G+0.114B，γ 编码值直接取平均，0–255），与截图取色的"平均亮度"同口径、
     * **不是** WCAG 相对亮度；判据 4.5:1 由"dim ≤58 ⇒ 对白字（≈245）≥8:1"覆盖，无需另算。
     * 采样全程不依赖真机：整图缩进 ≤96×96 的 software 位图，再按两层各自的等比变换反查图内坐标（20px 网格）。
     */
    private void logBgEvidence(Drawable resource, boolean slide, String fillTag) {
        String src = slide ? "slide" : "pic";
        int iw = resource.getIntrinsicWidth();
        int ih = resource.getIntrinsicHeight();
        // β8 P1 之后主体层是 wrap_content 的“右贴边一条”，**视图宽 ≠ 屏宽** ⇒ 两个坐标必须分开取：
        // 屏幕尺寸用于文字区判据框，主体视图尺寸用于算它盖到屏幕的哪一块。
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int mvw = mBinding.bg.getWidth() > 0 ? mBinding.bg.getWidth() : screenW;
        int mvh = mBinding.bg.getHeight() > 0 ? mBinding.bg.getHeight() : screenH;
        // 整高不裁 ⇒ 缩放只由高度决定；>1.005 就是“放大了”（A 裁“不放大”⇒ 期望恒 ≤1.00，C 可据此抓违反）
        float mainScale = ih > 0 ? mvh / (float) ih : 0f;
        int mainW = mainScale > 0 ? Math.round(iw * mainScale) : mvw;
        int mainX = Math.max(0, screenW - mainW);       // layout_gravity=end ⇒ 右贴边
        int mainY = Math.round((screenH - mvh) / 2f);   // center_vertical
        String fit = "na";
        if (mainScale > 0) {
            fit = mainScale > 1.005f ? "heightUp" : (Math.abs(mainW / (float) screenW) - 1f <= 0.02f ? "fill" : "height");
        }
        String anchor = mainScale > 0 ? (mainX <= 2 ? "full" : "end") : "na";
        String scale = mainScale > 0 ? String.format(java.util.Locale.US, "%.2f", mainScale) : "na";
        int[] area = mainScale > 0 ? measureTextArea(resource, iw, ih, screenW, screenH, mainScale, mainX, mainY) : null;
        DetailLog.bgEvidence(src, fit, anchor, scale,
                area == null ? -1 : area[0], area == null ? -1 : area[1], area == null ? -1 : area[2], fillTag);
    }

    /**
     * 文字区（设计值 x≤1400、y320–900 @屏幕坐标）平均亮度自算。
     * β8 起两层的几何各自独立：
     * · 主体层＝整高、右贴边（由入参 {@code mainScale/mainX/mainY} 给出，不再假设居中）；
     * · 背景层＝竖版时的延展小图（主体左缘列横向拉伸）以 **fitXY 铺满**（{@link #mBgWash} 非空 ⇒ 按屏幕线性映射回小图，
     *   亮度斜坡已烘进像素、不再叠 setAlpha）；横版时仍是同图 centerCrop 且完全不透明（{@code mBgWash==null}）。
     * 图源自带透明时按页面底色合成（{@link #baseLuma()} 保留），口径与 T-187-b 一致。
     * 遮罩 α 用与 shape_detail_scrim.xml 同组的常量（β8：左 E6 止于 0.58），避免"日志一套、屏上一套"。
     *
     * @return {@code {dim 遮罩后, raw 遮罩前, alpha 最小采样值}}；任何异常返回 null（证据行打 na，不影响显示）
     */
    private int[] measureTextArea(Drawable resource, int iw, int ih, int vw, int vh, float mainScale, int mainX, int mainY) {
        try {
            // 取一份独立副本再设 bounds：直接把 bounds 改到 0,0,iw,ih 会污染正在显示的这张 Drawable
            Drawable copy = resource.getConstantState() == null ? null : resource.getConstantState().newDrawable();
            if (copy == null) return null;
            copy.setBounds(0, 0, iw, ih);
            float imageAr = iw / (float) ih;
            int sw = Math.max(1, Math.round(SAMPLE_MAX * imageAr));
            int sh = SAMPLE_MAX;
            if (sw > SAMPLE_MAX) {
                sw = SAMPLE_MAX;
                sh = Math.max(1, Math.round(SAMPLE_MAX / imageAr));
            }
            Bitmap tiny = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(tiny);
            canvas.scale(sw / (float) iw, sh / (float) ih);
            copy.draw(canvas);

            float mainW = iw * mainScale;
            float mainH = ih * mainScale;
            // 背景层 centerCrop 兜底（横版支路）：等比放大到铺满再居中裁切
            float fillScale = Math.max(vw / (float) iw, vh / (float) ih);
            float fillX = (vw - iw * fillScale) / 2f;
            float fillY = (vh - ih * fillScale) / 2f;
            Bitmap fillTiny = mBgWash;   // β11 竖版支路：非空＝屏上现在是这张延展小图 fitXY 铺满（水平常数＋逐列亮度斜坡）

            int right = Math.min(Math.round(vw * TEXT_RIGHT_FRACTION), vw);
            int top = Math.min(Math.round(vh * TEXT_TOP_FRACTION), vh);
            int bottom = Math.min(Math.round(vh * TEXT_BOTTOM_FRACTION), vh);
            int band = Math.round(SCRIM_BOTTOM_DP * getResources().getDisplayMetrics().density);

            long sumRaw = 0;
            long sumDim = 0;
            int minAlpha = 255;
            int count = 0;
            float base = baseLuma();
            for (int px = 0; px < right; px += SAMPLE_STEP) {
                float horizontal = xAlpha(px / (float) vw);
                for (int py = top; py < bottom; py += SAMPLE_STEP) {
                    boolean inMain = px >= mainX && px < mainX + mainW && py >= mainY && py < mainY + mainH;
                    int color;
                    if (inMain) {
                        int ix = clampInt((int) ((px - mainX) / mainScale * sw / iw), 0, sw - 1);
                        int iy = clampInt((int) ((py - mainY) / mainScale * sh / ih), 0, sh - 1);
                        color = tiny.getPixel(ix, iy);
                    } else if (fillTiny != null) {
                        int fx = clampInt((int) (px / (float) vw * fillTiny.getWidth()), 0, fillTiny.getWidth() - 1);
                        int fy = clampInt((int) (py / (float) vh * fillTiny.getHeight()), 0, fillTiny.getHeight() - 1);
                        color = fillTiny.getPixel(fx, fy);
                    } else {
                        int ix = clampInt((int) ((px - fillX) / fillScale * sw / iw), 0, sw - 1);
                        int iy = clampInt((int) ((py - fillY) / fillScale * sh / ih), 0, sh - 1);
                        color = tiny.getPixel(ix, iy);
                    }
                    int alpha = Color.alpha(color);
                    float luma = 0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color);
                    if (alpha < 255) luma = base + (luma - base) * alpha / 255f;
                    if (alpha < minAlpha) minAlpha = alpha;
                    sumRaw += luma;
                    sumDim += luma * (1f - combinedAlpha(horizontal, py, vh, band));
                    count++;
                }
            }
            tiny.recycle();
            // 图源自带透明时，透明处实际合成的是"页面底色 + 底层图"而非纯黑 ⇒ dim 是被低估的下界，
            // 由 alpha 字段告知 C 本行属"下界"，不用另开日志
            if (count == 0) return null;
            return new int[]{(int) Math.round((double) sumDim / count), (int) Math.round((double) sumRaw / count), minAlpha};
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * T-187-b：页面底色（{@code ?android:attr/colorBackground}）的 Rec.601 luma，
     * 供"铺底层被压暗后露出的底"参与合成。浅色/深色两套主题各自的底色由资源系统给出；
     * 取不到就按纯黑算（判据方向更严，不会虚报达标）。
     */
    private float baseLuma() {
        try {
            android.util.TypedValue tv = new android.util.TypedValue();
            boolean ok = getTheme().resolveAttribute(android.R.attr.colorBackground, tv, true);
            if (ok && (tv.type == android.util.TypedValue.TYPE_INT_COLOR_ARGB8
                    || tv.type == android.util.TypedValue.TYPE_INT_COLOR_RGB8)) {
                int color = tv.data;
                return 0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color);
            }
        } catch (Throwable ignored) {
            // 证据行宁可少一项，也不能因为取底色把显示流程带崩
        }
        return 0f;
    }

    /**
     * 遮罩①水平档（β8 / 海报改，与 drawable 逐值对齐）：x=0 处 α=SCRIM_LEFT_A(0.902)，
     * 线性衰减到 {@code SCRIM_STOP_FRACTION=0.58} 处为 0，0.58 之后**不再遮**（右侧海报本体不被压暗）。
     */
    private static float xAlpha(float xFraction) {
        if (xFraction >= SCRIM_STOP_FRACTION) return 0f;
        return SCRIM_LEFT_A * (1f - xFraction / SCRIM_STOP_FRACTION);
    }

    /** 遮罩②底部 120dp（判据 240px @density320）由 0 线性升到 0.6，与水平层按常规 over 叠加后返回总 α。 */
    private static float combinedAlpha(float horizontal, int py, int vh, int bandPx) {
        float vertical = 0f;
        int bandTop = vh - bandPx;
        if (bandPx > 0 && py > bandTop) vertical = SCRIM_BOTTOM_A * (py - bandTop) / (float) bandPx;
        return 1f - (1f - horizontal) * (1f - vertical);
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }


    private Site getSite() {
        Site site = VodConfig.get().getHome();
        return site == null ? new Site() : site;
    }

    private boolean selectFlag(int position, boolean commit) {
        if (mVideo == null || mVideo.getFlags().isEmpty()) return false;
        position = Math.max(0, Math.min(position, mVideo.getFlags().size() - 1));
        if (!commit) {
            mFlagAdapter.setSelected(position);
            mEpisodeAdapter.setItems(mVideo.getFlags().get(position).getEpisodes());
            mBinding.episodeRecycler.scrollToPosition(currentEpisodeIndex());
            return true;
        }
        if (mVideo.getFlags().get(position).getEpisodes().isEmpty()) {
            Notify.show(R.string.error_episode_unavailable);
            return false;
        }
        int previous = mFlagAdapter.selected;
        FlagBrowseState.ConfirmResult confirmed = mFlagBrowse.confirm(mVideo.getFlags().size());
        DetailLog.flagState(confirmed.committed(), mFlagBrowse.getFocus(), confirmed.changed() ? "switch" : "same", false);
        if (!confirmed.changed()) {
            int focusPosition = sameLineEpisodeFocus(currentEpisodeIndex(), mEpisodeFocusPos, mEpisodeAdapter.getItemCount());
            if (focusPosition < 0) return false;
            mEpisodeFocusPos = focusPosition;
            mBinding.episodeRecycler.scrollToPosition(focusPosition);
            return focusAdapterPosition(mBinding.episodeRecycler, focusPosition, "episode", "ok");
        }
        Flag from = mVideo.getFlags().get(previous);
        Episode fromEpisode = null;
        for (Episode episode : from.getEpisodes()) if (episode.isSelected()) fromEpisode = episode;
        Flag target = mVideo.getFlags().get(position);
        // β11 R1b/R1c：没有当前选中集就不调 inherit（不落首集），按继承失败处理。
        EpisodeOrder.MatchResult match = fromEpisode == null ? EpisodeOrder.MatchResult.miss("from_episode_missing")
                : EpisodeOrder.inherit(fromEpisode, target.getEpisodes());
        if (!match.found()) {
            // β12 P1：详情页换线路同样要把当前线路切过去并渲染新线路选集，否则用户无任何一集可点；
            // 继承失败时新线路全部集不置选中、不写历史、不起播（play() 按 mFlagAdapter.selected 取线路）。
            DetailLog.episodeResolution("detail_line_switch_rejected", fromEpisode, null, match,
                    fromEpisode == null ? "" : fromEpisode.getUrl(), "",
                    fromEpisode == null ? -1 : fromEpisode.getNumber(), -1);
            for (Episode item : target.getEpisodes()) item.setSelected(false);
            mFlagAdapter.setSelected(position);
            mEpisodeAdapter.setItems(target.getEpisodes());
            mBinding.flagRecycler.scrollToPosition(position);
            Notify.show(missingInLineMessage(fromEpisode));
            return false;
        }
        Episode episode = match.episode();
        for (Flag flag : mVideo.getFlags()) {
            for (Episode item : flag.getEpisodes()) item.setSelected(false);
        }
        episode.setSelected(true);
        mFlagAdapter.setSelected(position);
        mEpisodeAdapter.setItems(target.getEpisodes());
        mEpisodeFocusPos = target.getEpisodes().indexOf(episode);
        mBinding.flagRecycler.scrollToPosition(position);
        mBinding.episodeRecycler.scrollToPosition(mEpisodeFocusPos);
        History history = History.find(historyKey());
        if (history != null) {
            VodHistoryPolicy policy = new VodHistoryPolicy();
            policy.updateEpisode(history, target, episode);
            policy.saveCurrent(history);
        }
        cancelPreview();
        DetailLog.episodeResolution("detail_line_switch", fromEpisode, episode, match,
                fromEpisode == null ? "" : fromEpisode.getUrl(), episode.getUrl(),
                fromEpisode == null ? -1 : fromEpisode.getNumber(), episode.getNumber());
        focusCurrentEpisode();
        return true;
    }

    /** β11 R1b＋β12 P3：换线路继承失败提示。无当前集／有当前集但集号解析不出／有集号但新线路无此集，三种文案。 */
    private String missingInLineMessage(Episode from) {
        if (from == null) return getString(R.string.detail_select_episode_first);
        int number = from.getNumber();
        return number > 0 ? getString(R.string.error_episode_missing_in_line, number)
                : getString(R.string.error_episode_unmatched_in_line);
    }

    /** T-187-e 日志字段：最多前 3 条线路名，竖线分隔；名称来自站点 playFrom，不含 URL，可直打。 */
    private String flagNames(Vod vod) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(3, vod.getFlags().size()); i++) {
            if (i > 0) sb.append("|");
            sb.append(vod.getFlags().get(i).getShow());
        }
        return vod.getFlags().size() > 3 ? sb.append("|+").toString() : sb.toString();
    }

    private int currentEpisodeIndex() {
        if (mVideo == null) return -1;
        List<Episode> episodes = currentEpisodes();
        for (int i = 0; i < episodes.size(); i++) if (episodes.get(i).isSelected()) return i;
        return -1;
    }

    private List<Episode> currentEpisodes() {
        if (mVideo == null || mVideo.getFlags().isEmpty() || mFlagAdapter.selected >= mVideo.getFlags().size()) return new ArrayList<>();
        return mVideo.getFlags().get(mFlagAdapter.selected).getEpisodes();
    }

    private boolean isSingleEpisode() {
        return currentEpisodes().size() == 1;
    }

    /** 预览节流（v1.9 表）：单集=立即；单线路多集=3s；常规=1s */
    private long previewDelay() {
        if (isSingleEpisode()) return 0;
        if (mVideo != null && mVideo.getFlags().size() == 1) return 3000;
        return 1000;
    }

    private void playCurrent() {
        List<Episode> episodes = currentEpisodes();
        Episode target = null;
        for (Episode episode : episodes) if (episode.isSelected()) target = episode;
        if (target == null) {
            Notify.show(R.string.detail_select_episode_first);
            return;
        }
        play(target);
    }

    private void play(Episode episode) {
        if (mVideo == null || episode == null || mVideo.getFlags().isEmpty()) return;
        Flag flag = mVideo.getFlags().get(mFlagAdapter.selected);
        Episode target = null;
        for (Episode candidate : flag.getEpisodes()) {
            if (candidate == episode || (candidate.getUrl().equals(episode.getUrl())
                    && candidate.getName().equals(episode.getName()))) {
                target = candidate;
                break;
            }
        }
        if (target == null) return;
        int oldPosition = -1;
        for (int i = 0; i < flag.getEpisodes().size(); i++) {
            if (flag.getEpisodes().get(i).isSelected()) {
                oldPosition = i;
                break;
            }
        }
        for (Episode candidate : flag.getEpisodes()) candidate.setSelected(false);
        target.setSelected(true);
        mEpisodeFocusPos = flag.getEpisodes().indexOf(target);
        mEpisodeAdapter.refreshSelection(oldPosition, mEpisodeFocusPos);
        stopPreview(true);
        mReturnedFromPlayer = true;
        // Round 38 / R2③：改走 startFromDetail（写入 fromDetail 标记）——播放页 BACK 判定"栈下已有详情页"，
        // 只回这张详情页，不再补开第二张。
        // R93（手测②）：bgPic＝详情当前已应用横版背景（覆盖播放按钮/选集/换源后点集全部起播路＝play 单点）
        VideoActivity.startFromDetail(this, mKey, mId, mName, mPic, target.getName(), flag.getFlag(), target.getUrl(), mBgWideUrl);
    }

    /**
     * T-146（D-1 甲）：跨站点源搜索**只发一次**（进页面即后台触发；换源态若尚未搜过则补发）。
     * 复用既有 searchContent 链路，不新增网络层代码；失败/为空只影响底部源行占位，
     * **不弹错、不阻塞详情主流程、不加阻塞式 loading**（A 派单 D-1 理由）。
     *
     * @param reset true=清空已知名单重新收集（换源态重进时）；false=首次收集
     */
    private void searchSourcesOnce(boolean reset) {
        if (!reset && mSourceSearched) return;
        List<Site> sites = VodConfig.get().getSites();
        if (sites == null || sites.size() <= 1 || mName.isEmpty()) {
            // 单站点源 / 无片名：无"换源"可言，底部行显示"仅当前源"（不算失败，不打 err）
            mSourceSearched = true;
            mSourceState = SOURCE_ONLY;
            if (reset) {
                mSourceList.clear();
                mSourceKeys.clear();
            }
            DetailLog.detailState("confirm", 0, currentSourceName(), "empty");
            // T-301⑤：底部行刷新与「等名单落卡」标记随源层／换源态删除；
            // 名单与 mSourceState 保留——换源弹窗要靠它们判「单源不弹空列表」
            return;
        }
        if (reset) {
            mSourceList.clear();
            mSourceKeys.clear();
        }
        mSourceSearched = true;
        mSourceState = SOURCE_LOADING;
        mViewModel.searchContent(sites, mName, true);
    }

    /** 当前源名（日志口径 4 的 cur= 字段；站点名取不到时回落 key）。 */
    private String currentSourceName() {
        Site site = VodConfig.get().getSite(mKey);
        return site == null || site.isEmpty() ? String.valueOf(mKey) : site.getName();
    }

    private void onSearchObserved(Result result) {
        // T-146（D-1 甲）：原来只允许换源态消费搜索结果；现确认态底部源行也要用同一份名单，
        // 故放宽到"任意态都收集"，但**只喂只读适配器**，不会因此产生预览/切源副作用。
        mSourceSearched = true;
        if (result == null) {
            mSourceState = SOURCE_NONE;
            DetailLog.detailState("confirm", mSourceList.size(), currentSourceName(), "err");
            return;
        }
        for (Vod vod : result.getList()) {
            if (vod.getSite() == null || vod.getId() == null) continue;
            // β35 模块 C：去重键改纯站点键（与手机侧 dedupeBySiteKey 同一条口径）——
            // 原来 uniq = getKey()+"@"+getId()，同一站点返回多条不同 id 时全部放行，源行/换源弹窗出现重复站点。
            String uniq = vod.getSite().getKey();
            if (!mSourceKeys.add(uniq)) continue;
            String vodName = vod.getName();
            if (vodName == null || !vodName.contains(mName) && !mName.contains(vodName)) continue;
            mSourceList.add(vod);
        }
        // 有数据时状态位不参与占位文案判定（占位已隐藏），保留 LOADING 语义即可
        mSourceState = mSourceList.isEmpty() ? SOURCE_NONE : SOURCE_LOADING;
        // T-301⑤：两条源行的灌数据／刷新／「等名单落卡」全部删除——名单现在只服务换源弹窗
        DetailLog.detailState("confirm", mSourceList.size(), currentSourceName(), mSourceList.isEmpty() ? "empty" : null);
    }

    /**
     * T-301②③（A 派单）：源层下线后**唯一**的换源入口——「换源」按钮弹源列表。
     *  · 名单还没回来 ⇒ 先补发一次搜索，仍不足两条就**不弹空列表**（只留一行日志，C 按 state 判原因）；
     *  · 选中即调既有 switchSource（不新增第二条切源路径）；
     *  · 弹窗关闭（选中或 BACK）后焦点回「换源」按钮。
     */
    /**
     * β19 / T-311（B 定稿）：「换源」按钮**只负责展开/收起**页内底部横排源列表。四条硬约束都在这一条口里：
     *  ①**不自动切源**——本方法与其焦点/收起路径全程不调 `switchSource`（日志带 switched=none 可证）；
     *  ②展开后焦点进**首项**（post 一帧等布局完成，`focusFirst=` 可核）；
     *  ③**单源不展开空列表**并提示（`detail_source_only`）；
     *  ④按钮再点一次＝收起，页面回到原高度（选集区不被挤压）。
     */
    private void toggleSourceRow() {
        if (mSourceRowOpen) {
            closeSourceRow("button");
            return;
        }
        if (!mSourceSearched) searchSourcesOnce(false);
        if (mSourceList.size() <= 1) {
            Notify.show(getString(R.string.detail_source_only));
            Log.d(DetailLog.TAG, "source row open count=" + mSourceList.size()
                    + " state=" + sourceStateName() + " expanded=false switched=none");
            return;
        }
        mSourceRowAdapter.setAll(mSourceList);
        // β33 / 详情页 v2 第一条：显隐改对**容器** `sourceRowWrap` 下（"源不显示时也不要出现换源文字"⇒ 标题与列表同进同退）。
        // R27b / round27 追加令（P0）：本容器已移出 ScrollView 改**底部悬浮覆盖层**⇒ 此处首项取焦不再触发
        // ScrollView 自动滚动，展开/收起前后标题/meta/简介/按钮/flag/episode 各块 bounds **逐项不变**（id 与层路由未动）。
        // 【R30 勘正】覆盖层已撤销回内容流（episodeRow 之下）：展开后页面高度增加，首卡取焦允许整体下翻（刘先生明确要求）；层路由不变。
        mSourceOpenScrollY = mBinding.scroll.getScrollY();   // R31 / 项 1：收起回位锚点
        setSourceScrollPad(true);   // R37 / 问题①之二：展开态才加底部可滚余量（收起归 0）
        mBinding.sourceRowWrap.setVisibility(View.VISIBLE);
        mSourceRowOpen = true;
        // R30 / 项 8（刘先生「换源展开选中＝红色实心漏斗」）：与列表显形同步换 ic_vod_filter_on＋红 tint。
        mBinding.source.setImageResource(R.drawable.ic_vod_filter_on);
        mBinding.source.setImageTintList(ContextCompat.getColorStateList(this, R.color.detail_state_active));
        // item= ＝名单里字段完整（站点对象非空且站点名非空）的条数；count≠item 即说明有降级卡在渲染
        Log.d(DetailLog.TAG, "source row open count=" + mSourceList.size() + " item=" + countRenderable()
                + " cur=" + currentSourceName() + " expanded=true switched=none");
        attachSourceSettle();   // R34：先挂稳定回算，再走 post（首帧即便只量到半截高，终帧布局回调会补滚到位）
        final int settleGen = mBindGen;
        mBinding.sourceRowWrap.post(() -> {
            // R32 / FAIL① 修（C beta9 实测 scrollDelta 恒 −586＝恰等于 paddingTop 586px）：beta9 的 delta 把
            // 「父坐标 wrap.getBottom()（内容系，不含 ScrollView padding 偏移）」与「scrollY＋视口高（屏幕系）」相减，
            // 坐标系混算恒偏 −paddingTop ⇒ 永不补滚。改 **getLocationInWindow 同系相减**（抽至
            // sourceScrollOverflow()）：delta＝(容器屏底＋16dp gap) − ScrollView 屏底，>0 即溢出量。顺序也改为
            // **先整体滚到位、再取焦首卡**（容器已完整可见 ⇒ 取焦滚动＝0，与 smoothScrollBy 不打架）；
            // 配合 paddingBottom 32dp 扩可滚域。
            if (!mSourceRowOpen || settleGen != mBindGen) return;   // R34：快速收起/重绑后的旧 post 作废
            int delta = sourceScrollOverflow();
            if (delta > 0) mBinding.scroll.smoothScrollBy(0, delta);
            Log.d(DetailLog.TAG, "source row open scrollDelta=" + delta + " scrollY=" + mBinding.scroll.getScrollY());
            RecyclerView.ViewHolder h = mBinding.sourceRow.findViewHolderForAdapterPosition(0);
            boolean first = h != null && h.itemView.requestFocus();
            Log.d(DetailLog.TAG, "source row focusFirst=" + first
                    + " via=" + (h == null ? "noHolder" : "itemView"));
        });
    }

    /**
     * R37 / 问题①之二：ScrollView 底部可滚余量**只在展开态挂**（收起/重绑归 0），
     * 关闭态可滚域恢复 beta9 账面（焦点下移不会多滚出空白）；展开态余量账与 R32 静态版等值（32dp＝64px）。
     */
    private void setSourceScrollPad(boolean open) {
        int bottom = open ? getResources().getDimensionPixelSize(R.dimen.detail_source_scroll_pad) : 0;
        if (mBinding.scroll.getPaddingBottom() != bottom) {
            mBinding.scroll.setPadding(mBinding.scroll.getPaddingLeft(), mBinding.scroll.getPaddingTop(),
                    mBinding.scroll.getPaddingRight(), bottom);
        }
    }

    /**
     * R34：窗口同系剩余溢出量（>0＝还需向下滚的像素；每次按**当前**屏幕坐标重算＝幂等，重复回调不会过滚）。
     */
    private int sourceScrollOverflow() {
        int gap = getResources().getDimensionPixelSize(R.dimen.detail_source_scroll_gap);
        int[] wrap = new int[2];
        int[] view = new int[2];
        mBinding.sourceRowWrap.getLocationInWindow(wrap);
        mBinding.scroll.getLocationInWindow(view);
        return wrap[1] + mBinding.sourceRowWrap.getHeight() + gap - (view[1] + mBinding.scroll.getHeight());
    }

    /**
     * R34 / FAIL①：换源容器展开的「布局稳定回算」挂接——sourceRowWrap 每次 layout 变化（首帧 ≈46px→终态 ≈96px）
     * 都重算剩余溢出并补滚＋留痕；收起、重绑（mBindGen 变化）即自摘，同一展开只挂一个监听实例。
     */
    private void attachSourceSettle() {
        detachSourceSettle();
        mSourceSettleGen = mBindGen;
        mSourceSettle = (v, l, top, r, b, ol, ot, or, ob) -> {
            if (!mSourceRowOpen || mSourceSettleGen != mBindGen) {
                detachSourceSettle();
                return;
            }
            Log.d(DetailLog.TAG, "source row settle h=" + (b - top)
                    + " gridH=" + mBinding.sourceRow.getHeight());
            int delta = sourceScrollOverflow();
            if (delta > 0) mBinding.scroll.smoothScrollBy(0, delta);
            Log.d(DetailLog.TAG, "source row open scrollDelta=" + delta + " scrollY=" + mBinding.scroll.getScrollY());
        };
        mBinding.sourceRowWrap.addOnLayoutChangeListener(mSourceSettle);
    }

    private void detachSourceSettle() {
        if (mSourceSettle != null) {
            mBinding.sourceRowWrap.removeOnLayoutChangeListener(mSourceSettle);
            mSourceSettle = null;
        }
    }

    /** 收起换源列表（BACK 或再点按钮）：焦点回「换源」按钮，**不动当前源**（判据②③）。 */
    private void closeSourceRow(String from) {
        // β33 / 详情页 v2 第一条：收起＝GONE 容器（连同「换源」标题一起消失），内层 GridView 实例与 id 一字未动，
        // 故 :490 routeLeftRight / :773 layerEntry / :792 layerOf / :1582 focusFirst 这些**按实例取行**的引用不需要改。
        mBinding.sourceRowWrap.setVisibility(View.GONE);
        mSourceRowOpen = false;
        detachSourceSettle();   // R34：收起即摘稳定回算，防残留回调在回位/重绑后再滚
        // R30 / 项 8：收起回常态＝空心漏斗 ic_detail_source_idle＋默认 tint（与 XML 初值一致）。
        mBinding.source.setImageResource(R.drawable.ic_detail_source_idle);
        mBinding.source.setImageTintList(ContextCompat.getColorStateList(this, R.color.detail_button_text));
        // R31 / 项 1（刘先生「收起不残留滚动偏移」）：先回展开前 scrollY 再回焦 source（source 在上部，回焦不自滚）。
        // R32 / FAIL①配套：日志给实测两端值（from＝收起即时 scrollY，to＝展开前锚点）；未发生滚动时 restored=false
        // 语义明确（from==to 即无需回位），不再只报布尔。
        int curY = mBinding.scroll.getScrollY();
        int anchor = mSourceOpenScrollY;
        boolean restored = false;
        // R37 / 问题①之三（A 初判成立）：收起时若展开的 smoothScrollBy 动画在途，OverScroller 后续帧会覆盖
        // scrollTo ⇒ 先 `smoothScrollBy(0, 0)` 就地中止（新 scroller abortAnimation 即停），再归零动态底
        // padding、回锚点；layout 之后 post 复核一次 scrollY（只补一次，不循环）。
        mBinding.scroll.smoothScrollBy(0, 0);
        setSourceScrollPad(false);
        if (anchor >= 0 && mBinding.scroll.getScrollY() != anchor) {
            mBinding.scroll.scrollTo(0, anchor);
            restored = true;
        }
        mSourceOpenScrollY = -1;
        Log.d(DetailLog.TAG, "source row scrollRestored=" + restored + " from=" + curY + " to=" + anchor);
        final int closeGen = mBindGen;
        final int wantY = Math.max(anchor, 0);
        mBinding.scroll.post(() -> {
            if (closeGen == mBindGen && !mSourceRowOpen && mBinding.scroll.getScrollY() != wantY) {
                mBinding.scroll.scrollTo(0, wantY);
                Log.d(DetailLog.TAG, "source row close scrollYFixed=" + mBinding.scroll.getScrollY());
            }
        });
        boolean back = mBinding.source.requestFocus();
        Log.d(DetailLog.TAG, "source row closed focusBack=" + back + " from=" + from + " switched=none");
    }

    /**
     * 3.0.0-beta1 / R39-B（TV 计划 §2.1.3，替代 β20/T-321 简介全文弹层）：「影片介绍」弹窗。
     * 宿主仍是 MaterialAlertDialog（β19/T-315 统一主题＋leanback dialog_corner_radius 16dp 容器圆角）；
     * 内容＝dialog_detail_desc.xml（标题→完整元数据行→导演→演员表横滑（头像 w185 circleCrop/首字圆占位）
     * →完整影片介绍），全部**先显示缓存/源数据**，TMDB 元数据迟到经 applyMeta→fillMetaDialog 逐字段刷新
     * （bindGen 代际防串片）。**打开/关闭不触发切源/切集/预览**；BACK 关闭焦点回 #metaRow 入口。
     * 早退判据＝弹窗无任何可渲染内容（元数据/简介/演员/源 credits 全空）——与入口可聚焦判据同源。
     */
    private void showMetaDialog() {
        if (mDescDialogOpen || mVideo == null) return;
        if (!dialogContentPresent(mVideo, parseMeta())) return;
        DialogDetailDescBinding vb = DialogDetailDescBinding.inflate(getLayoutInflater());
        mMetaVb = vb;
        fillMetaDialog(vb);
        androidx.appcompat.app.AlertDialog dialog =
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setView(vb.getRoot()).create();
        dialog.setOnDismissListener(d -> {
            mDescDialogOpen = false;
            mMetaDialog = null;
            mMetaVb = null;
            // R39-B：关窗回焦＝本次入口 metaRow（层表 L_META，focusStep 直接持焦）
            boolean back = mBinding.metaRow.requestFocus();
            Log.d(DetailLog.TAG, "meta dialog closed focusBack=" + back
                    + " metaHit=" + (mMetaJson != null ? 1 : 0));
        });
        mDescDialogOpen = true;
        mMetaDialog = dialog;
        Log.d(DetailLog.TAG, "meta dialog open metaHit=" + (mMetaJson != null ? 1 : 0)
                + " cast=" + (mCastAdapter.getItemCount()));
        dialog.show();
    }

    /** 弹窗内容填充（开窗即调一次；元数据迟到 applyMeta 再调一次——同一绑定视图逐字段刷新，不重建窗）。 */
    private void fillMetaDialog(DialogDetailDescBinding vb) {
        Vod vod = mVideo;
        if (vod == null) return;
        JSONObject meta = parseMeta();
        String siteTitle = !vod.getName().isEmpty() ? vod.getName() : (mName == null ? "" : mName);
        String title = !siteTitle.isEmpty() ? siteTitle : (meta == null ? "" : meta.optString("title", ""));
        vb.dlgTitle.setText(title);
        // R89（β24·R7）：弹窗元信息段＝与详情行同口径同顺序（唯一串单源 MetaRow）；
        // 站点名保留为段尾附加项（β33 口径），旧「★+豆瓣文字+年+区+型+总集数+remarks」拼串退役＝改版非放宽。
        String bgName = vod.getName().isEmpty() ? mName : vod.getName();
        boolean off = BackdropDiscovery.MODE_OFF.equals(Setting.getBackdropMode());
        BackdropDiscovery.Result rd = off ? null : BackdropDiscovery.cached(bgName, vod.getYear());
        MetaRow.Data md = MetaRow.from(this, rd, vod.getYear(), vod.getArea(), vod.getTypeName(), vod.getRemarks(), 0, off);
        if (mDbRating > 0) md.doubanRating = mDbRating;
        CharSequence line = MetaRow.detailLine(this, md, ResUtil.sp2px(14));
        // R93（手测①）：旧 new StringBuilder(line) 拷贝只取 toString＝BadgeSpan（DynamicDrawableSpan）
        // 全被摊平成 \\uFFFC 纯文本＝弹窗徽标消失根因。改 SpannableStringBuilder 保 Span 续接站点名。
        SpannableStringBuilder mt = new SpannableStringBuilder(line);
        Site site = vod.getSite();
        metaPart(mt, site == null ? "" : nz(site.getName()));   // 站点仅入弹窗（β33 主界面去源名口径不变）
        vb.dlgMeta.setText(mt);
        vb.dlgMeta.setVisibility(mt.length() == 0 ? View.GONE : View.VISIBLE);
        // 导演行：TMDB credits.crew 优先，回落 vod.getDirector()
        String director = meta == null ? "" : joinJsonArray(meta.optJSONArray("director"));
        if (director.isEmpty()) director = nz(vod.getDirector());
        vb.dlgDirector.setText(director.isEmpty() ? "" : getString(R.string.detail_director) + director);
        vb.dlgDirector.setVisibility(director.isEmpty() ? View.GONE : View.VISIBLE);
        // 演员表：TMDB cast 有＝头像横滑；无＝**完整源文本**（导演/主演合并一行，不空白）
        JSONArray cast = meta == null ? null : meta.optJSONArray("cast");
        if (cast != null && cast.length() > 0) {
            if (vb.castRow.getAdapter() == null) {
                vb.castRow.setHorizontalSpacing(ResUtil.dp2px(8));
                vb.castRow.setRowHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
                vb.castRow.setAdapter(mCastAdapter);
            }
            mCastAdapter.setCast(cast);
            vb.dlgCastTitle.setVisibility(View.VISIBLE);
            vb.castRow.setVisibility(View.VISIBLE);
            vb.dlgCastFallback.setVisibility(View.GONE);
        } else {
            mCastAdapter.setCast(null);   // R39-B：无 TMDB cast＝清残卡（弹窗不显示上一片演员）
            vb.dlgCastTitle.setVisibility(View.GONE);
            vb.castRow.setVisibility(View.GONE);
            StringBuilder head = new StringBuilder();
            String actor = nz(vod.getActor());
            if (!actor.isEmpty()) head.append(getString(R.string.detail_actor)).append(actor);
            vb.dlgCastFallback.setText(head);
            vb.dlgCastFallback.setVisibility(head.length() == 0 ? View.GONE : View.VISIBLE);
        }
        // 完整介绍：TMDB overview 优先，回落 vod_content（T-180 "&nbsp;" 清洗口径不变），全文不截断
        String overview = meta == null ? "" : nz(meta.optString("overview", ""));
        if (overview.isEmpty()) overview = nz(vod.getContent()).replace("&nbsp;", " ");
        boolean hasOv = !overview.isEmpty();
        vb.dlgOverviewTitle.setVisibility(hasOv ? View.VISIBLE : View.GONE);
        vb.descFull.setText(overview);
        vb.descFull.setVisibility(hasOv ? View.VISIBLE : View.GONE);
    }

    /** 点演员看人物简介（计划 §2.1.3）：fetchPerson 缓存/1800ms 预算；失败/超时仅保留姓名（占位文案清除）。 */
    private void showPersonDialog(int personId, String name) {
        mPersonGen++;
        final int gen = mPersonGen;
        final long start = System.currentTimeMillis();
        DialogDetailPersonBinding pb = DialogDetailPersonBinding.inflate(getLayoutInflater());
        pb.personName.setText(name);
        // R43-A4（刘先生命名口径「只留演员姓名、不显示饰演角色」）：人物弹窗角色行同样不显示（资源保留不复用）
        pb.personRole.setVisibility(View.GONE);
        pb.personBio.setText(getString(R.string.detail_person_loading));
        if (mPersonDialog != null && mPersonDialog.isShowing()) mPersonDialog.dismiss();
        androidx.appcompat.app.AlertDialog dialog =
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setView(pb.getRoot()).create();
        dialog.setOnDismissListener(d -> {
            mPersonGen++;
            if (mPersonDialog == dialog) mPersonDialog = null;
        });
        mPersonDialog = dialog;
        dialog.show();
        BackdropDiscovery.fetchPerson(personId, bio -> {
            if (gen != mPersonGen || isFinishing()) return;   // 关窗/重开即作废
            pb.personBio.setText(bio == null || bio.isEmpty() ? "" : bio);
            DetailLog.metaPerson(bio == null ? "miss" : "hit", System.currentTimeMillis() - start,
                    bio == null ? 0 : bio.length());
        });
    }

    /** 弹窗是否有可渲染内容（＝入口可聚焦判据，计划 §2.1.3：三者全空入口不聚焦不占层）。 */
    private boolean dialogContentPresent(Vod vod, JSONObject meta) {
        if (meta != null && (meta.has("overview") || meta.has("cast") || meta.has("rating")
                || meta.has("genres") || meta.has("director") || meta.has("year") || meta.has("area"))) {
            return true;
        }
        return !nz(vod.getContent()).isEmpty() || !nz(vod.getDirector()).isEmpty() || !nz(vod.getActor()).isEmpty();
    }

    /**
     * R89（β24·R7）：元信息全面改版（详情页单行口径，弹窗同串）——
     * {@code [TMDB徽标] TMDB评分 · [豆瓣徽标] 豆瓣评分 · 上映年份 · 中文地区 · 中文类型 · 集数/已完结 · 时长(仅电影)}；
     * 旧「备注评分+★+type+年区」四段分列渲染整体退役（随需求修订非放宽：数据面只增不减，取消项＝分辨率/
     * 源备注标签按规格不再上屏）。逐字段回退＝设置优先序缓存→另一项→源侧→隐藏；off 设置＝仅源侧字段。
     * bind 直调＋applyMeta 迟到重调沿 R39-B。
     */
    private void renderMetaRow(Vod vod) {
        JSONObject meta = parseMeta();
        String bgName = vod.getName().isEmpty() ? mName : vod.getName();
        boolean off = BackdropDiscovery.MODE_OFF.equals(Setting.getBackdropMode());
        BackdropDiscovery.Result rd = off ? null : BackdropDiscovery.cached(bgName, vod.getYear());
        MetaRow.Data md = MetaRow.from(this, rd, vod.getYear(), vod.getArea(), vod.getTypeName(), vod.getRemarks(), 0, off);
        if (mDbRating > 0) md.doubanRating = mDbRating;   // 本 bind 实时评分优先（缓存迟到窗口的现值）
        CharSequence line = MetaRow.detailLine(this, md, ResUtil.sp2px(14));
        mBinding.meta.setText(line);
        mBinding.meta.setVisibility(line.length() == 0 ? View.GONE : View.VISIBLE);
        mBinding.score.setVisibility(View.GONE);
        mBinding.tmdbScore.setVisibility(View.GONE);
        mBinding.type.setVisibility(View.GONE);
        // 入口显隐/可聚焦（计划 §2.1.3）：弹窗有内容才可聚焦；整行空且入口无效 ⇒ GONE 不占层。
        boolean entry = dialogContentPresent(vod, meta);
        mBinding.metaRow.setFocusable(entry);
        mBinding.metaRow.setFocusableInTouchMode(entry);
        mBinding.metaRow.setClickable(entry);
        mBinding.metaRow.setVisibility(line.length() > 0 || entry ? View.VISIBLE : View.GONE);
    }

    /** R39-B：入口行聚焦态＝整行文字加粗（替代旧 desc 聚焦加粗；失焦还原，T-326 去按钮化观感延续）。 */
    private void setMetaRowBold(boolean bold) {
        android.graphics.Typeface tf = android.graphics.Typeface.create(
                mBinding.meta.getTypeface(), bold ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        mBinding.score.setTypeface(tf);
        mBinding.tmdbScore.setTypeface(tf);
        mBinding.type.setTypeface(tf);
        mBinding.meta.setTypeface(tf);
        mBinding.metaMore.setTypeface(tf);
    }

    private JSONObject parseMeta() {
        if (mMetaJson == null || mMetaJson.isEmpty()) return null;
        try {
            return new JSONObject(mMetaJson);
        } catch (Exception e) {
            return null;
        }
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static void metaPart(SpannableStringBuilder sb, String part) {
        if (part == null || part.isEmpty()) return;
        if (sb.length() > 0) sb.append(" \u00b7 ");
        sb.append(part);
    }

    private static String joinJsonArray(JSONArray arr) {
        if (arr == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            String s = arr.optString(i, "");
            if (s.isEmpty()) continue;
            if (sb.length() > 0) sb.append(" / ");
            sb.append(s);
        }
        return sb.toString();
    }

    /** R39-B：元数据补查发起（每 bind 一次闸）；回调＝**写回在守卫之前（迟到也写，同 R37b putLogo 纪律）**。 */
    private void startMetaFetch(String name, String year, int knownId, String knownType, int bindGen) {
        if (mMetaFetching) return;
        mMetaFetching = true;
        final long start = System.currentTimeMillis();
        // R43-B（C round42 上报①）：补查发起行带 key8/year/mode——year 漂移（2026/空）可直接对账键差
        Log.d(DetailLog.TAG, "meta fetch key8=" + BackdropDiscovery.cacheKey(name, year).substring(0, 8)
                + " year=" + (year == null || year.isEmpty() ? "none" : year)
                + " mode=" + Setting.getBackdropMode());
        BackdropDiscovery.fetchMeta(name, year, knownId, knownType, (metaJson, id, type, poster, state) -> {
            if (metaJson != null && !metaJson.isEmpty()) {
                BackdropDiscovery.putMeta(name, year, id, type, poster, metaJson);   // 守卫之前：迟到也写
                Log.d(DetailLog.TAG, "meta write key8=" + BackdropDiscovery.cacheKey(name, year).substring(0, 8)
                        + " len=" + metaJson.length());   // R43-B：写回行（不打片名/值）
            }
            long ms = System.currentTimeMillis() - start;
            if (!"hit".equals(state)) {
                DetailLog.meta(state, ms, "api.tmdb.org", 0);
                // 计划 §2.1.2 回落账：TMDB 不可用/无内容＝逐字段回落现有源（renderMetaRow 已按缺省渲染）
                DetailLog.meta("fallback", 0, "source", 0);
                return;
            }
            if (bindGen != mBindGen || metaJson == null || metaJson.isEmpty() || isFinishing()) {
                return;   // 页面作废＝本次显示不刷新（写回已完成，下次进入缓存直出）
            }
            applyMeta(metaJson, id, type, poster, bindGen, ms, "api.tmdb.org");
        });
    }

    /**
     * R43-A5：豆瓣评分补查发起（每 bind 一次闸）；回调＝**写回在守卫之前（迟到也写，同 R37b/R39 纪律）**，
     * 显示闸＝bindGen/isFinishing；成功后行与在途弹窗即时刷新（fillMetaDialog 逐字段重灌同 applyMeta 口径）。
     */
    private void startRatingFetch(String name, String year, int bindGen) {
        if (mRatingFetching) return;
        mRatingFetching = true;
        BackdropDiscovery.fetchDoubanRating(name, year, rating -> {
            if (rating > 0) {
                BackdropDiscovery.putDoubanRating(name, year, rating);   // 守卫之前：迟到也写
            }
            if (bindGen != mBindGen || rating <= 0 || isFinishing()) return;   // 页面作废＝显示不刷新（写回已完成）
            mDbRating = rating;
            if (mVideo == null) return;
            renderMetaRow(mVideo);
            if (mDescDialogOpen && mMetaVb != null) fillMetaDialog(mMetaVb);
        });
    }

    /** R39-B：元数据入位（缓存直灌 ms=0/host=none；网络 ms=实测/host=api.tmdb.org）＋行/弹窗即时刷新。 */
    private void applyMeta(String metaJson, int id, String type, String poster, int bindGen, long ms, String host) {
        mMetaJson = metaJson;
        mMetaId = id;
        mMetaType = type;
        mMetaPoster = poster;
        DetailLog.meta("hit", ms, host, metaJson.length());
        if (bindGen != mBindGen || mVideo == null || isFinishing()) return;
        renderMetaRow(mVideo);
        if (mDescDialogOpen && mMetaVb != null) fillMetaDialog(mMetaVb);   // 弹窗在途＝逐字段刷新
    }

    /**
     * R39-B（计划 §2.1.3）：演员横滑卡适配器——圆形头像（w185＋Glide circleCrop，磁盘缓存复用）、
     * 姓名（R43-A4：不再显示「饰 角色」行）；无头像＝首字圆占位（shape_cast_avatar）；
     * 点卡＝人物简介子层（showPersonDialog）。R43-A3（刘先生命名口径「去掉整卡圆底，聚焦只在圆形头像外画框」）：
     * 根容器**不再挂 selector_detail_pill 底**；焦点环＝castFocusRing（shape_cast_focus_ring 椭圆描边，
     * 仅套头像 64dp 框、不含姓名文字），随 itemView 持焦显隐；复用回收时先按当前持焦态复位。
     */
    private class CastAdapter extends RecyclerView.Adapter<CastAdapter.Holder> {
        private final List<JSONObject> mItems = new ArrayList<>();

        void setCast(JSONArray cast) {
            mItems.clear();
            if (cast != null) {
                for (int i = 0; i < cast.length(); i++) {
                    JSONObject o = cast.optJSONObject(i);
                    if (o != null) mItems.add(o);
                }
            }
            notifyDataSetChanged();
        }

        @Override
        public int getItemCount() {
            return mItems.size();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup group, int viewType) {
            return new Holder(AdapterDetailCastBinding.inflate(
                    LayoutInflater.from(group.getContext()), group, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            JSONObject o = mItems.get(position);
            String name = nz(o.optString("name", ""));
            h.vb.castName.setText(name);
            h.vb.castName.setVisibility(name.isEmpty() ? View.GONE : View.VISIBLE);
            h.vb.castFocusRing.setVisibility(h.itemView.hasFocus() ? View.VISIBLE : View.GONE);   // R43-A3 回收复位
            h.vb.castInitial.setText(name.isEmpty() ? "?" : name.substring(0, 1));
            h.vb.castInitial.setVisibility(View.VISIBLE);
            String profile = nz(o.optString("profile", ""));
            if (profile.isEmpty()) {
                h.vb.castAvatar.setImageDrawable(null);
            } else {
                Glide.with(h.itemView.getContext())
                        .load(TmdbMeta.avatarUrl(profile))
                        .transform(new com.bumptech.glide.load.resource.bitmap.CircleCrop())
                        .into(h.vb.castAvatar);
            }
            final int pid = o.optInt("id", 0);
            // R43-A3：聚焦/选中＝只点亮头像外圈描边（不包文字）
            h.itemView.setOnFocusChangeListener((v, focused) ->
                    h.vb.castFocusRing.setVisibility(focused ? View.VISIBLE : View.GONE));
            h.itemView.setOnClickListener(v -> {
                if (pid > 0) showPersonDialog(pid, name);
            });
        }

        class Holder extends RecyclerView.ViewHolder {
            final AdapterDetailCastBinding vb;

            Holder(AdapterDetailCastBinding b) {
                super(b.getRoot());
                vb = b;
            }
        }
    }

    /** 弹窗跳过原因的可读串（only＝单站点、none＝搜索无结果、loading＝名单还没回）。 */
    /** P0 日志字段：名单里数据完整（site 非空＋站点名非空）的条数，其余走弹窗内的降级卡。 */
    private int countRenderable() {
        int n = 0;
        for (Vod vod : mSourceList) {
            if (vod == null) continue;
            Site site = vod.getSite();
            if (site != null && site.getName() != null && !site.getName().isEmpty()) n++;
        }
        return n;
    }

    private String sourceStateName() {
        return mSourceState == SOURCE_ONLY ? "only" : mSourceState == SOURCE_NONE ? "none" : "loading";
    }

    /** 换源：选源后立即同步新源线路/集数（v1.5-22），可直接点集数播放 */
    private void switchSource(int position) {
        if (position < 0 || position >= mSourceList.size()) return;
        Vod target = mSourceList.get(position);
        if (target.getSite().getKey().equals(mKey) && target.getId().equals(mId)) return;
        // T-301④：切源前记下「现在正在看的这一集」的名字，交给 bind() 做同名优先保持（无选中集则留空＝按原口径）
        List<Episode> before = currentEpisodes();
        if (!before.isEmpty()) {
            int idx = currentEpisodeIndex();
            if (idx >= 0 && idx < before.size()) mKeepEpisodeName = before.get(idx).getName();
        }
        mKey = target.getSite().getKey();
        mId = target.getId();
        mName = target.getName();
        if (target.getPic() != null && !target.getPic().isEmpty()) {
            // 底图锁定：换源不刷新海报（拍板 11），仅更新收藏用的 pic 引用
            mPic = mPic == null || mPic.isEmpty() ? target.getPic() : mPic;
        }
        mBinding.progressLayout.showProgress();
        // R105（round105-B4）：换源等待形态——前源已应用横版（mBgWideUrl 非空）＝保留既有底图层
        // 透出＋轮转点（等待层转透明隐 LOGO）；未应用横版＝复位品牌动画形态（黑底＋LOGO，防上轮
        // plain 态残留；bind 后由内容层自然覆盖）。
        mBinding.progressLayout.setPlainWait(!mBgWideUrl.isEmpty());
        mViewModel.detailContent(mKey, mId);
    }

    // ================= 实时预览（spec §3.3 v1.9） =================

    /** 预览请求：token 防过期回调；未出画保留锁定海报绝不黑屏 */
    private void requestPreview(Episode episode, long delay) {
        // β19 / T-313（点播「预览」开关，门禁落在唯一入口上）：关掉后**不排请求、不建播放器、不出
        // `preview aspect=` 一类的预览日志**，海报底图与锁定图完全照旧（判据③；开启时行为与现在一致＝判据④）。
        // 这里只留一条可核对的日志，C 用它区分「是开关关了」与「预览失败回落海报」。
        if (!Setting.isVodPreview()) {
            Log.d(DetailLog.TAG, "preview off by=vodPreview player=none");
            cancelPreview();
            return;
        }
        if (episode == null || mVideo == null) return;
        if (episode == mPreviewEpisode) return; // 同集已在预览（重试需焦点移开再回）
        mPreviewToken++;
        final int token = mPreviewToken;
        if (mPreviewPending != null) mHandler.removeCallbacks(mPreviewPending);
        mPreviewEpisode = episode;
        if (delay > 0) {
            mBinding.previewLoading.setVisibility(View.GONE);
            mPreviewPending = () -> loadPreview(token, episode);
            mHandler.postDelayed(mPreviewPending, delay);
        } else {
            mBinding.previewLoading.setVisibility(View.VISIBLE);
            loadPreview(token, episode);
        }
    }

    private void loadPreview(int token, Episode episode) {
        if (mVideo == null || mVideo.getFlags().isEmpty() || mFlagAdapter.selected >= mVideo.getFlags().size()) return;
        Flag flag = mVideo.getFlags().get(mFlagAdapter.selected);
        String key = mKey;
        String flagName = flag.getFlag();
        String url = episode.getUrl();
        String historyKey = historyKey();
        mPreviewExecutor.execute(() -> {
            boolean ok = false;
            Result result = null;
            PreviewStart previewStart = null;
            try {
                previewStart = resolvePreviewStart(historyKey, flag, episode);
                logPreviewResume(previewStart);
                result = SiteApi.playerContent(key, flagName, url);
                // 预览仅走直链：需 parse/嗅探/DRM 的源自动回落海报（绝不黑屏）
                ok = result != null && !result.hasMsg() && !result.needParse() && !result.getRealUrl().isEmpty() && result.getDrm() == null;
            } catch (Throwable ignored) {
            }
            final boolean ready = ok;
            final Result payload = result;
            final long startPositionMs = previewStart == null ? 0L : previewStart.startPositionMs();
            mHandler.post(() -> {
                if (token != mPreviewToken) return;
                if (ready) startPreviewPlayer(key, payload, episode, startPositionMs);
                else previewUnavailable();
            });
        });
    }

    private PreviewStart resolvePreviewStart(String historyKey, Flag flag, Episode episode) {
        History history = null;
        try {
            Task.awaitSerial();
            if (historyKey != null && !historyKey.isEmpty()) history = History.find(historyKey);
        } catch (Throwable ignored) {
            return PreviewStart.miss(C.TIME_UNSET, C.TIME_UNSET, "history_read_failed");
        }
        long position = history == null ? C.TIME_UNSET : history.getPosition();
        long duration = history == null ? C.TIME_UNSET : history.getDuration();
        if (history == null) return PreviewStart.miss(position, duration, "no_history");
        if (flag == null || episode == null) return PreviewStart.miss(position, duration, "identity_missing");
        String line = flag.getFlag();
        if (line.isEmpty() || !line.equals(history.getVodFlag())) {
            return PreviewStart.miss(position, duration, "line_mismatch");
        }
        EpisodeOrder.FlagMatch match = EpisodeOrder.resolveHistory(Collections.singletonList(flag), line,
                history.getEpisodeUrl(), history.getVodRemarks(), history.getEpisode().getNumber());
        if (!match.found()) return PreviewStart.miss(position, duration, match.match().fallbackReason());
        if (match.episode() != episode) return PreviewStart.miss(position, duration, "episode_mismatch");
        long startPositionMs = Math.max(history.getOpening(), position);
        // 与 VodHistoryPolicy.startPositionMs 同口径：进度不可信≠片头设置无效。position／duration 无效但
        // opening 已设（>0）时，预览起点取 opening，不再因 position<0 直接回 0L（否则详情页预览也不跳片头）。
        boolean invalidProgress = position < 0 || duration <= 0;
        if (invalidProgress && startPositionMs < 0) {
            return new PreviewStart(0L, true, position, duration, match.match().matchMode(), "invalid_progress");
        }
        if (duration > 0 && startPositionMs >= duration) {
            return new PreviewStart(0L, true, position, duration, match.match().matchMode(), "progress_at_end");
        }
        return new PreviewStart(startPositionMs, true, position, duration, match.match().matchMode(),
                invalidProgress ? "opening_only" : "");
    }

    private void logPreviewResume(PreviewStart previewStart) {
        Log.d(DetailLog.TAG, "stage=preview_resume historyHit=" + previewStart.historyHit()
                + " startPositionMs=" + previewStart.startPositionMs()
                + " historyPositionMs=" + previewStart.historyPositionMs()
                + " historyDurationMs=" + previewStart.historyDurationMs()
                + " matchMode=" + previewStart.matchMode()
                + " fallbackReason=" + previewStart.fallbackReason());
    }

    private record PreviewStart(long startPositionMs, boolean historyHit, long historyPositionMs,
                                long historyDurationMs, String matchMode, String fallbackReason) {
        private static PreviewStart miss(long position, long duration, String reason) {
            return new PreviewStart(0L, false, position, duration, "none", reason);
        }
    }

    private void startPreviewPlayer(String key, Result result, Episode episode, long startPositionMs) {
        releasePreviewPlayer();
        try {
            PlaySpec spec = PlaySpec.from(result, key, null).checkUa();
            MediaItem item = MediaItemFactory.from(spec);
            mPreviewPlayer = new ExoPlayer.Builder(this).setMediaSourceFactory(new ExoMediaSourceFactory(EffectiveConfig.fromCurrentSettings())).build();
            mPreviewPlayer.setVolume(0f); // 静音预览
            mPreviewPlayer.setVideoTextureView(mBinding.preview);
            mPreviewPlayer.addListener(new Player.Listener() {
                @Override
                public void onPlaybackStateChanged(int state) {
                    if (state == Player.STATE_READY) fadePreviewIn();
                    else if (state == Player.STATE_IDLE || state == Player.STATE_ENDED) previewUnavailable();
                }

                @Override
                public void onPlayerError(PlaybackException error) {
                    previewUnavailable();
                }

                // T-302：视频尺寸/旋转/像素宽高比变化 ⇒ 重算等比变换；surface 尺寸变化同理
                @Override
                public void onVideoSizeChanged(VideoSize size) {
                    applyPreviewFit();
                }

                @Override
                public void onSurfaceSizeChanged(int width, int height) {
                    applyPreviewFit();
                }
            });
            mPreviewPlayer.setMediaItem(item, startPositionMs);
            mPreviewPlayer.prepare();
            mPreviewPlayer.setPlayWhenReady(true);
            // T-302：先按当前已知的视频尺寸铺一次（READY 前 view 还没尺寸会在方法内自留一次重试）
            applyPreviewFit();
        } catch (Throwable ignored) {
            previewUnavailable();
        }
    }

    /** 出画淡入（v1.3：alpha 过渡，不生硬跳变） */
    private void fadePreviewIn() {
        mBinding.previewLoading.setVisibility(View.GONE);
        mBinding.preview.setVisibility(View.VISIBLE);
        // T-302：可见之后才有真实宽高 ⇒ 这里补算一次，保证首帧就是等比居中（不会先拉伸再收）
        applyPreviewFit();
        mBinding.preview.animate().alpha(1f).setDuration(300).start();
    }

    /**
     * T-302（A 派单限定的做法）：背景静音预览**保持原始宽高比＋居中留边**（letterbox / pillarbox），
     * 只走 `TextureView.setTransform(Matrix)` 这一条等比变换路径。三条禁止项都守住：
     *  · **不改** `preview` 的 layout_width/height（动了就会进 ScrollView 的测量链，牵首屏 bounds 判据）；
     *  · **不碰** `main/res/values/styles.xml` 的 `@style{Player}` 的 resize_mode（公共层，改了连带手机包）；
     *  · **不碰** bg / bgFill / PosterWash（β41 冻结链）与 scrim 遮罩层。
     * scale = min(视图宽/内容宽, 视图高/内容高)；rotation 90/270 时显示宽高互换；像素宽高比计入显示宽。
     * 日志 `preview aspect=WxH view=WxH scale=… mode=fit … align=top`（C 用它量比例：aspect 与 view 两组的宽高比一致即未拉伸；R39-C 起预览框贴顶，新增 fitH=等比框高）。
     * R39-C：等比 fit 不变（不拉伸不裁切），垂直改**贴屏幕顶边**（多出的留边只留底部，水平仍居中）；bg/bgFill/PosterWash/scrim 与淡入取消逻辑一行未动。
     */
    private void applyPreviewFit() {
        TextureView view = mBinding.preview;
        if (mPreviewPlayer == null) return;
        int vw = view.getWidth();
        int vh = view.getHeight();
        VideoSize size = mPreviewPlayer.getVideoSize();
        if (vw <= 0 || vh <= 0 || size == null || size.width <= 0 || size.height <= 0) {
            Log.d(DetailLog.TAG, "preview aspect=none view=" + vw + "x" + vh + " scale=1.000 mode=fit pending"
                    + " videoSize=" + (size == null ? "null" : size.width + "x" + size.height)
                    + " rotation=" + rotOf(size));
            if ((vw <= 0 || vh <= 0) && !mPreviewFitRetried) {   // 未布局：只补一帧，不轮询
                mPreviewFitRetried = true;
                view.post(this::applyPreviewFit);
            }
            return;
        }
        mPreviewFitRetried = false;
        int rot = rotOf(size);
        // 帧自身的显示尺寸（像素宽高比计入宽）；旋转 90/270 后**显示框**宽高互换
        float fw = size.width * size.pixelWidthHeightRatio;
        float fh = size.height;
        boolean swap = rot == 90 || rot == 270;
        float dw = swap ? fh : fw;
        float dh = swap ? fw : fh;
        float scale = Math.min(vw / dw, vh / dh);
        // TextureView 默认已把整帧**拉伸**铺满视图框，所以这里必须先按 x/y 两轴分别把拉伸量除回去，
        // 再乘目标等比尺寸——单用 setScale(scale, scale) 会把「拉伸后的框」再等比缩，比例仍是错的。
        mPreviewMatrix.reset();
        mPreviewMatrix.postScale(fw * scale / vw, fh * scale / vh, vw / 2f, vh / 2f);
        if (rot != 0) mPreviewMatrix.postRotate(rot, vw / 2f, vh / 2f);
        // R39-C（A 补料 round39，刘先生「点播预览贴屏幕顶边」）：fit 框**顶对齐**——
        // 上述两式都以视图中心为基准（旋转 0/90/180/270 后外接框恒居中于视图中心），等比框
        // bw×bh（bh≤vh）整体上移 (vh−bh)/2 即贴视图顶边＝屏幕顶（preview 为 match_parent 覆盖层），
        // 多余留边只落底部；水平仍居中（dx=0）。scale 由高度受限时 dy=0，天然等价原居中效果。
        float bh = dh * scale;
        mPreviewMatrix.postTranslate(0f, (bh - vh) / 2f);
        view.setTransform(mPreviewMatrix);
        Log.d(DetailLog.TAG, "preview aspect=" + Math.round(dw) + "x" + Math.round(dh) + " view=" + vw + "x" + vh
                + " scale=" + String.format(java.util.Locale.US, "%.3f", scale) + " mode=fit"
                + " frame=" + Math.round(fw) + "x" + Math.round(fh)
                + " rotation=" + rot + " par=" + String.format(java.util.Locale.US, "%.3f", size.pixelWidthHeightRatio)
                + " align=top fitH=" + Math.round(bh));
    }

    /** media3 给的是**未施加**的旋转角；归一到 [0,360) 以便与 90/270 比较。 */
    private static int rotOf(VideoSize size) {
        if (size == null) return 0;
        int rot = size.unappliedRotationDegrees % 360;
        return rot < 0 ? rot + 360 : rot;
    }

    /** 预览不可用/失败：收回预览层，回落锁定海报模糊图 */
    private void previewUnavailable() {
        mBinding.previewLoading.setVisibility(View.GONE);
        mBinding.preview.animate().alpha(0f).setDuration(150).withEndAction(() -> mBinding.preview.setVisibility(View.GONE)).start();
    }

    /** 焦点回源/线路行：零预览请求，撤预览层回海报 */
    private void cancelPreview() {
        mPreviewToken++;
        if (mPreviewPending != null) mHandler.removeCallbacks(mPreviewPending);
        releasePreviewPlayer();
        mPreviewEpisode = null;
        previewUnavailable();
    }

    /** 进播放页前释放预览；toPlayer=true 时标记返回后静音续播当前集 */
    private void stopPreview(boolean toPlayer) {
        mPreviewToken++;
        if (mPreviewPending != null) mHandler.removeCallbacks(mPreviewPending);
        releasePreviewPlayer();
        mPreviewEpisode = null;
        previewUnavailable();
    }

    private void releasePreviewPlayer() {
        if (mPreviewPlayer != null) {
            try {
                mPreviewPlayer.stop();
                mPreviewPlayer.release();
            } catch (Throwable ignored) {
            }
            mPreviewPlayer = null;
        }
    }

    // ================= 收藏 =================

    private String historyKey() {
        if (mKey == null || mId == null) return "";
        return mKey.concat(com.firefly.tv.db.AppDatabase.SYMBOL).concat(mId).concat(com.firefly.tv.db.AppDatabase.SYMBOL) + VodConfig.getCid();
    }

    private void toggleKeep() {
        if (mVideo == null) return;
        String key = historyKey();
        if (key.isEmpty()) {
            //T-186：key 缺段等于没有身份，写进库既读不回也修不了，只能拒写并留证（push_agent 直进详情可能没带 key/id）
            FavLog.write("add", false, key, mPic, "emptyKey");
            return;
        }
        Keep keep = Keep.find(key);
        if (keep != null) {
            keep.delete();
            FavLog.write("remove", true, key, keep.getVodPic(), null);
            RefreshEvent.keep();
        } else {
            keep = new Keep();
            keep.setKey(key);
            keep.setCid(VodConfig.getCid());
            // C 复现链核查第 2 问的落码：type 过去靠 int 默认值 0 隐式成立（KeepDao 的 getVod 是 WHERE type=0），
            // 换源态走的是同一个 toggleKeep、同一组字段来源，type 不会取到别的值；但"隐式默认"不该是判据依赖，
            // 这里显式写 0，保证任何路径（含 push_agent 直进详情）落库的点播收藏都能被首页收藏行读到。
            // 注意 type 只用于 DAO 过滤，不参与 presenter 选择——presenter 由行的 child presenter 类型决定。
            keep.setType(0);
            //T-186 第 3 条：mPic 为空也要能收藏——空串占位入库，绝不把 null 写进库
            //(null 会让下次冷启动的 DiffUtil 内容比对 NPE，整机进不去，正是本轮 P0 的根因)
            keep.setVodPic(mPic == null ? "" : mPic);
            String name = mVideo.getName();
            keep.setVodName(name == null || name.isEmpty() ? mName : name);
            Site site = getSite();
            keep.setSiteName(site.getName() == null ? "" : site.getName());
            // β18 / T-213：收藏落库时把站点给的更新进度一起存下（mVideo 此刻必非 null，:1419 已有早退守卫）
            keep.setVodRemarks(mVideo.getRemarks() == null ? "" : mVideo.getRemarks());
            // β35 模块 A：新列存同一份备注**原文**（旧列写入一律不动）；收藏卡左上优先显它，空则回落旧列解析集号
            keep.setVodShowRemarks(mVideo.getRemarks() == null ? "" : mVideo.getRemarks());
            keep.setCreateTime(System.currentTimeMillis());
            keep.save();
            FavLog.write("add", true, key, keep.getVodPic(), null);
            RefreshEvent.keep();
        }
        checkKeep();
    }

    private void checkKeep() {
        boolean exist = Keep.find(historyKey()) != null;
        // R30 / 项 8（刘先生「收藏选中＝实心星＋红色」）：图＝实心星（原逻辑不变），选中态叠加
        // detail_state_active（浅/深成对 token）红 tint；未选中回 XML 默认 detail_button_text。收藏数据零改动。
        mBinding.keep.setImageResource(exist ? R.drawable.ic_detail_keep_on : R.drawable.ic_detail_keep_off);
        mBinding.keep.setImageTintList(ContextCompat.getColorStateList(
                this, exist ? R.color.detail_state_active : R.color.detail_button_text));
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 播放页返回=确认态静音续播当前画面（v1.5-24；v1 重新拉起当前集预览）
        if (mReturnedFromPlayer && mVideo != null && !currentEpisodes().isEmpty()) {
            mReturnedFromPlayer = false;
            syncDetailFromLatestHistory();
        }
    }

    private void syncDetailFromLatestHistory() {
        Task.awaitSerial();
        int oldNumber = -1;
        for (Episode episode : currentEpisodes()) if (episode.isSelected()) {
            oldNumber = episode.getNumber();
            break;
        }
        History history = History.find(historyKey());
        if (history == null) {
            DetailLog.detailResume(null, null, oldNumber, -1, true, "unsynced", "history_missing");
            return;
        }
        EpisodeOrder.FlagMatch resolved = EpisodeOrder.resolveHistory(mVideo.getFlags(), history.getVodFlag(),
                history.getEpisodeUrl(), history.getVodRemarks(), history.getEpisode().getNumber());
        if (!resolved.found()) {
            DetailLog.detailResume(history, null, oldNumber, -1, true, "unsynced", resolved.match().fallbackReason());
            return;
        }
        Flag targetFlag = mVideo.getFlags().get(resolved.flagIndex());
        Episode target = resolved.episode();
        for (Flag flag : mVideo.getFlags()) flag.setSelected(targetFlag);
        for (Episode episode : targetFlag.getEpisodes()) episode.setSelected(false);
        target.setSelected(true);
        mFlagAdapter.setSelected(resolved.flagIndex());
        mFlagBrowse.reset(resolved.flagIndex(), mVideo.getFlags().size());
        mEpisodeAdapter.setItems(targetFlag.getEpisodes());
        mEpisodeFocusPos = targetFlag.getEpisodes().indexOf(target);
        mBinding.flagRecycler.scrollToPosition(resolved.flagIndex());
        mBinding.episodeRecycler.scrollToPosition(mEpisodeFocusPos);
        DetailLog.detailResume(history, target, oldNumber, target.getNumber(), true, "synced", "");
        focusCurrentEpisode();
        requestPreview(target, 0);
    }

    /** β19 / T-311 判据②：BACK **先收换源列表**并把焦点交回「换源」按钮；列表已收起后才走系统退页（第二下）。 */
    @Override
    public void onBackPressed() {
        if (mSourceRowOpen) {
            closeSourceRow("back");
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // 离开页面暂停预览渲染与网络
        if (mPreviewPlayer != null) mPreviewPlayer.setPlayWhenReady(false);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // 2.2.0-B1（SRS §6.3.4-4）：销毁即作废全部在途代际并摘除 4s watchdog
        mBindGen++;
        mBgGen++;
        // rev3（新 SRS §1.3）：Logo 链同步作废——定时器摘除、代际 ++（在途 Glide 结果凭此丢弃）
        mLogoGen++;
        if (mLogoTimer != null) {
            mHandler.removeCallbacks(mLogoTimer);
            mLogoTimer = null;
        }
        if (mBgWatchdog != null) {
            mHandler.removeCallbacks(mBgWatchdog);
            mBgWatchdog = null;
        }
        mPreviewToken++;
        if (mPreviewPending != null) mHandler.removeCallbacks(mPreviewPending);
        // β8 / 海报：页面销毁后 80ms 兜底那条不能再回来贴图（后台线程那边另有 isDestroyed 双闸）
        if (mWashTask != null) mHandler.removeCallbacks(mWashTask);
        if (mEdgeProbeLate != null) mHandler.removeCallbacks(mEdgeProbeLate);
        mEdgeProbeLate = null;
        mWashTask = null;
        releasePreviewPlayer();
        mPreviewExecutor.shutdownNow();
    }

    /**
     * β19 / T-311：页内换源列表的适配器。
     *  · 渲染口径沿用原弹窗那一份（站点名缺失→回落片名→回落占位串；备注 null→隐藏该行；
     *    当前源＝site.key ＋ vod.id 双等 ⇒ selected ＋ 左上对勾角标），**不新增第二套卡片样式**（复用 adapter_source.xml）；
     *  · **聚焦零副作用**（判据③）：不设 OnFocusChangeListener 去切源，只有点击才 switchSource（日志 pick）；
     *  · 整批换数据用 notifyDataSetChanged 是可以的（这里刷的是"列表内容"，刷完立刻显式把焦点交给首项；
     *    与 C2 管的"选中态原地刷新"不是同一场景，见规范 08 §三 C2）。
     */
    private class SourceRowAdapter extends RecyclerView.Adapter<SourceRowAdapter.Holder> {

        private final List<Vod> items = new ArrayList<>();

        void setAll(List<Vod> list) {
            items.clear();
            if (list != null) items.addAll(list);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(AdapterSourceBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            Vod item = position >= 0 && position < items.size() ? items.get(position) : null;
            Site site = item == null ? null : item.getSite();
            String name = site != null && !isEmptyText(site.getName()) ? site.getName()
                    : (item != null && !isEmptyText(item.getName()) ? item.getName() : BLANK_SITE_NAME);
            String remark = item == null || item.getRemarks() == null ? "" : item.getRemarks();
            holder.binding.name.setText(name);
            holder.binding.remark.setText(remark);
            holder.binding.remark.setVisibility(remark.isEmpty() ? View.GONE : View.VISIBLE);
            boolean current = site != null && site.getKey().equals(mKey) && item.getId().equals(mId);
            holder.binding.getRoot().setSelected(current);
            holder.binding.badge.setVisibility(current ? View.VISIBLE : View.GONE);
            holder.binding.getRoot().setOnClickListener(v -> {
                int pos = holder.getBindingAdapterPosition();
                Log.d(DetailLog.TAG, "source row pick pos=" + pos + " site=" + name
                        + " current=" + current + " count=" + items.size() + " autoSwitch=false");
                if (pos < 0 || pos >= items.size()) return;
                // 选中才切源（判据④），切源走 β16 那条既有链：重建线路/集数并尽力保持当前集（keepEpisode=hit|miss）。
                // R37 / 问题①之一（A 初判成立，刘先生「关换源后位置不对、空出很多」）：**先收起回位、再切源**——
                // switchSource 触发的重绑走 bind() 复位会把 mSourceOpenScrollY 清成 −1，closeSourceRow 后行就
                // 拿不到锚点不回位，页面停在展开滚动位（46/121）留底部大片空白。换源保集语义与时机不受此换序影响。
                closeSourceRow("pick");
                switchSource(pos);
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class Holder extends RecyclerView.ViewHolder {

            private final AdapterSourceBinding binding;

            Holder(AdapterSourceBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }

    /** β19 / T-311：站点名与片名都取不到时的占位卡名（沿用原弹窗那一档口径，不出现空卡）。 */
    private static final String BLANK_SITE_NAME = "未命名站点";

    private static boolean isEmptyText(String s) {
        return s == null || s.isEmpty();
    }

    // ================= Adapter：线路行 =================

    private class FlagAdapter extends RecyclerView.Adapter<FlagAdapter.Holder> {

        private final List<Flag> items = new ArrayList<>();
        private int selected;

        public void setItems(List<Flag> list) {
            items.clear();
            if (list != null) items.addAll(list);
            selected = Math.min(selected, Math.max(0, items.size() - 1));
            notifyDataSetChanged();
        }

        /**
         * β17 / T-301② 的**抢夺源**就在这里：旧写法 `selected = position; notifyDataSetChanged();`
         * 把整行 item view 全部作废重绑，而这条链正是「线路项获焦 → 300ms 去抖 → selectFlag → 本方法」，
         * 于是焦点刚落在线路项上就被自己拆掉 ⇒ C 看到的 0.4s/1.8s/2.0s 全部漂到 desc。
         * 派单要求「改掉抢夺源，不是加守卫硬顶」⇒ 这里改成**只刷新旧选中两项**（带 payload，原地重绑）；
         * 选中态变化本来也只有这两项需要重画，语义不变、刷新量更小。
         */
        public void setSelected(int position) {
            if (position == selected) return;
            int old = selected;
            selected = position;
            changeSelection(old);
            changeSelection(selected);
        }

        private void changeSelection(int position) {
            if (position < 0 || position >= getItemCount()) return;
            notifyItemChanged(position, PAYLOAD_SELECTION);
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            // β20 / T-317：详情页线路 chip 改专属布局 adapter_detail_flag（单行 30px 高、12sp、统一 token、
            // 无静态 nextFocusDown 连线——R7 单一决定者）；adapter_filter.xml 留给点播分类页与手机端。
            return new Holder(AdapterDetailFlagBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            bindFlag(holder, position, null);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position, @NonNull List<Object> payloads) {
            bindFlag(holder, position, payloads);
        }

        /**
         * payloads 非空＝只变选中态：原地 setChecked 就够，**不重设监听、不 setText**
         * （重设 focus listener 会让 RecyclerView 走整绑路径，正是 β17 要消除的拆 view 行为）。
         */
        private void bindFlag(@NonNull Holder holder, int position, List<Object> payloads) {
            if (payloads != null && !payloads.isEmpty()) {
                holder.binding.text.setSelected(position == selected);
                return;
            }
            Flag item = items.get(position);
            holder.binding.text.setText(item.getShow());
            holder.binding.text.setSelected(position == selected);
            // 左右移动只记录浏览焦点；确定键才提交线路。
            holder.binding.text.setOnFocusChangeListener((v, hasFocus) -> {
                if (!hasFocus) return;
                int adapterPosition = holder.getBindingAdapterPosition();
                if (adapterPosition < 0 || !mFlagBrowse.browse(adapterPosition, mFlagAdapter.getItemCount())) return;
                DetailLog.flagState(mFlagBrowse.getCommitted(), adapterPosition, "browse", true);
                cancelPreview();
            });
            holder.binding.text.setOnKeyListener((v, keyCode, event) -> {
                boolean confirm = keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER;
                if (!confirm || event.getAction() != KeyEvent.ACTION_DOWN || event.getRepeatCount() > 0) return false;
                int adapterPosition = holder.getBindingAdapterPosition();
                if (adapterPosition < 0) return false;
                if (!mFlagBrowse.browse(adapterPosition, mFlagAdapter.getItemCount())) return false;
                return selectFlag(adapterPosition, true);
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class Holder extends RecyclerView.ViewHolder {

            private final AdapterDetailFlagBinding binding;

            public Holder(@NonNull AdapterDetailFlagBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }

    // β35 模块 B：选集显示名的四步裁剪原是本件私有拷贝，现下沉到 leanback 源集 utils/EpisodeNameUtil
    //（TV 内部共用：本件＋播放页选集面板 EpisodeAdapter＋历史/收藏角标）。
    // 为何不复用 main 的 Util.getNumber：其兜底 replaceAll("\\D+","") 会把预告集名里的年份当集号
    //（真机实测 [1.20GB] DASHI2026 预告.mkv ⇒ 第2026集），故 util 只在有显式集号标记时造号、不留裸数字兜底。

    // ================= Adapter：集数网格 =================

    private class EpisodeAdapter extends RecyclerView.Adapter<EpisodeAdapter.Holder> {

        private final List<Episode> items = new ArrayList<>();

        public List<Episode> getItems() {
            return items;
        }

        public void setItems(List<Episode> list) {
            items.clear();
            if (list != null) items.addAll(list);
            // β20 / T-322：数据整体换掉（换线路/换源/首绑）⇒ 旧焦点记忆位作废，回落"进场定位当前集"口径。
            mEpisodeFocusPos = -1;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            // β20 / T-322：详情页选集卡改专属布局 adapter_detail_episode（单行 38px 高、11sp、marquee、
            // 宽自适应只设上限）；adapter_episode.xml 留给播放页选集面板（ui/adapter/EpisodeAdapter）。
            return new Holder(AdapterDetailEpisodeBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        public void refreshSelection(int oldPosition, int newPosition) {
            if (oldPosition >= 0 && oldPosition < getItemCount()) notifyItemChanged(oldPosition, PAYLOAD_EPISODE_SELECTION);
            if (newPosition >= 0 && newPosition < getItemCount() && newPosition != oldPosition) {
                notifyItemChanged(newPosition, PAYLOAD_EPISODE_SELECTION);
            }
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position, @NonNull List<Object> payloads) {
            if (payloads.contains(PAYLOAD_EPISODE_SELECTION)) {
                holder.binding.text.setSelected(items.get(position).isSelected());
                return;
            }
            onBindViewHolder(holder, position);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            Episode item = items.get(position);
            // β35 模块 B：显示走 utils/EpisodeNameUtil.episodeLabel（四步裁剪，见该 util）。
            // **只改 setText 的入参**——`Episode.name` 一字不动：换源同名保持读的是 switchSource() 里的
            // `mKeepEpisodeName = before.get(idx).getName()`，改字段会让它回退（故此处不写死行号，防漂移）。
            holder.binding.text.setText(EpisodeNameUtil.episodeLabel(item.getName()));
            holder.binding.text.setSelected(item.isSelected());
            holder.binding.text.setOnClickListener(v -> play(item));
            // 集数网格焦点=预览跟随（节流见 previewDelay，v1.9 表）
            // β20 / T-322：同监听里**只记录**焦点位置供焦点记忆用（规范 C3：焦点回调里不 requestFocus）。
            holder.binding.text.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus) {
                    mEpisodeFocusPos = holder.getBindingAdapterPosition();
                    requestPreview(item, previewDelay());
                }
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class Holder extends RecyclerView.ViewHolder {

            private final AdapterDetailEpisodeBinding binding;

            public Holder(@NonNull AdapterDetailEpisodeBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }
}
