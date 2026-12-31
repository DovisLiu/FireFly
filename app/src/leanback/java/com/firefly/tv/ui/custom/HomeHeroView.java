package com.firefly.tv.ui.custom;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.firefly.tv.R;
import com.firefly.tv.databinding.AdapterHomeHeroBinding;
import com.firefly.tv.setting.Setting;
import com.firefly.tv.ui.base.VodTag;
import com.firefly.tv.ui.presenter.HomeHeroPresenter;
import com.firefly.tv.utils.BackdropDiscovery;
import com.firefly.tv.utils.ImgUtil;
import com.firefly.tv.utils.PicLog;
import com.firefly.tv.utils.ResUtil;
import com.firefly.tv.utils.TmdbBackdrop;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * R62（TV 3.0.0-beta12，v10 定案＝刘先生确认 research/design/tv-home-carousel-mockup-v10；补充令＝
 * 长按删除沿用既有历史/收藏删除态口径、不做确认弹窗）：首页轮播改爱奇艺式版式——
 * 大横海报（通栏 1824×640px，centerCrop 裁宽，1280×520 级降采样）＋主题多层渐变蒙版
 * （{@link HomeHeroMaskView}，四层终点色＝当前 @color/bg_page，深浅主题随 Activity 重建自适应）＋
 * 左侧文案区（图形艺术字 Logo **原色优先不染色**，无 Logo/加载失败才主题前景色文字标题，任一时刻恰一个；
 * 简介 overview≤2 行；无 overview 回退清洗后元信息行；都无＝该项 GONE 不留空；eyebrow＝
 * （R66 起 eyebrow/overview 删除）＋底部一排横版 16:9 小海报（≤9 张 200×112px 固定小档、圆角 5dp、
 * 间距 18dp、一屏约 7 张超量横向滚动；不受「图片尺寸」设置影响；选中＝1.15×＋描边（深主题白/浅主题深灰），
 * 未选 0.76α×0.97）。
 *
 * 交互（round62 令＋补充令）：
 * ①焦点在小海报行＝自动轮播停表（hero auto stop focus=strip）并停在当前项；LEFT/RIGHT 逐项移动
 *   （同步切大图/蒙版/文案；行首/行尾＝hero key edge 吸收不逃逸）；ENTER＝详情；
 * ②长按＝进入删除态（沿用 History/Keep 海报卡口径：全卡叠 black_50＋ic_vod_delete 垃圾桶，无确认弹窗）；
 *   删除态 ENTER＝删当前记录（onHeroDelete→HomeActivity 落库＋重建，相邻项接续＝bind clamp 页号）；
 *   BACK＝退出删除态不删（hero delete off 账）；删除态下自动轮播暂停不抢焦（turn 闸）；
 * ③两级 DOWN（**A 更正令 round68：B14 口径正确＝沿 R62 原样**）：行内 DOWN＝仅下方首屏已完整露出
 *   的收藏/推荐行首卡整卡可见才移焦（hero down hop），否则吸收（hero down blocked）；R68 唯一新增＝
 *   自下方行回入轮播行时 scrollSelfToTop 回顶归位（hero up to top 账）＝hero 完整 600 呈现；
 * ④焦点离开本行（顶导/下方行）＝5s 自动钟恢复（hero auto start reason=focus-out），自动仍 n→1 循环。
 * 状态机沿承 R51：WHAT_ANIM 看门狗×代际互斥、12s deadline 两轮 hits force 清态、ready/deadline 续排
 * （visible/attach/detach 复位路）、mPageGen 迟到作废、meta 清洗链（cleanGenres/cnArea/meaningfulRemarks
 * ＝R58 逐字沿用）。
 * R66（TV 3.0.0-beta14，刘先生手测 beta13 八项改良）：大图压窄右靠 720dp（1440px＝2.4:1，root 随
 * recycler paddingEnd 归零贴屏 x1920）＋行高 300dp；蒙版实心段加宽覆满文字区（HomeHeroMaskView 停靠表随改）；
 * 文案区删 overview/eyebrow 只留片名（Logo 互斥沿 R54）＋元信息一行；文字改 hero_ink_* 成对主题色
 * （浅色页底深墨可读）；小海报改横版 16:9 200×112px 圆角 5dp 间距 18dp，一屏约 7 张、超量横向滚动
 * （heroStripScroll），图源＝缓存横版→本站横图→TMDB 竖版 centerCrop→渐变占位，无横版缓存异步沿发现链
 * 取横版并回写（≤9 条不阻塞首屏）。R64/R62 机制全沿保。
 * R68（TV 3.0.0-beta15，刘先生手测 beta13/14 新提＋round67 B2）：小海报改 **7 列对齐推荐区**
 * （233×131px、gap 32、列位 x＝48+265i、上限 7 张静止不露半卡）；
 * R70（TV 3.0.0-beta16，round69 D/E 修）：7 列公式纠正为**与 Product.getSpec 同源**＝
 *   space＝dp48＋dp16×6＝288（R68 初稿把 dp2px(48)×2 双计＝219×123/步长 251 根因）；选中放大改
 *   **layout 尺寸切换**（picWrap 固定槽 233×151，pic/del 槽内 233×131↔268×151 底缘居中切换；
 *   scale/pivot 机制退役＝uiautomator bounds 不反映自身 scale 的歧义根治，dexdump 曾证 1.15f 在包）；
 * 选中态**去描边只放大**（去框/加粗/压暗沿保）；
 * 滚动面**按 A 更正令回退 B14 原口径**（两级 DOWN 逐字保留＝B14 真机表现被裁定为正确），仅新增
 *   自下方行回入轮播行的回顶归位（scrollSelfToTop＋hero up to top 账）；
 * 蒙版停靠表随 B2 修（HomeHeroMaskView）。R66/R64/R62 其余机制全沿保。
 * R74（TV 3.0.0-beta18，round73 C 退修＋手测）：选中 1.15×→**1.10×**（256×144，未选 233×131 不动）；
 *   卡宽＝mSelW＋lm −11/rm 20 保 pitch 265＝uiautomator bounds 沿父链求交裁回根因修（r73 像素已展开
 *   而直读 233）＝直读与渲染一致确定化；片名 14sp 统一；Logo 容器 216dp/max 208×72dp 放大＋
 *   heroTitle minHeight 72dp＝meta 恒在片名/艺术字下方不重叠（r73 FAIL②列塌缩修）。
 * R76（TV 3.0.0-beta19，round75 C 退修①＋手测）：①Logo/文字互斥改 **INVISIBLE 占位**（GONE 不参与
 *   measure＝minHeight 72dp 占位落空、文案列塌缩 meta 横穿 Logo 的真根因，r73/r75 两退同因）＋
 *   艺术字带 marginTop 100→**48dp** 上移（屏 96..240，大海报上半部；中心 264±4＝A 认可口径）；
 *   ②删除遮罩**随海报尺寸全覆**（选中 mSelW×mSelH／未选 pw×ph，与 pic 同源同位无亮边），垃圾桶图标
 *   独立定尺寸子件＝底锚＋水平居中恒定不放大不移位（r72「遮罩也固定」随刘先生裁定修订）；
 *   ③大图偏上取景在 ×0.3 基线上**再上移 ≤5%**（额外位移＝0.05×min(超出量, 视口高, 缩放后图高)，
 *   裁切窗起点 ≥0.25×超出量恒不越源图顶边）。
 * R72（TV 3.0.0-beta17，round71 FAIL E②＋手测四项）：选中槽宽改 **mSelW 定值**（beta16 槽 EXACTLY 233
 *   被 getChildMeasureSpec 截回＝宽放大不生效根因；卡宽定 pw＝pitch 265 不动）＋圆角轮廓随尺寸刷新；
 *   删除态**连续删除**（同模式重绑保持入态＋右邻自动接焦）＋入态 800ms **误删防抖闸**（长按余波/
 *   键积压单击一律消费＝round71 事故根因修）；垃圾桶固定非选尺寸不放大不移位；片名 11sp→**16sp**
 *   （推荐卡同源）；大图 **偏上取景**（MATRIX 超出量 70% 裁底，横竖同规）；Logo 独立容器
 *   ** opaque 带内水平居中（屏心 ≈240），title/meta 位置不动。R70/R68/R64/R62 其余机制全沿保。
 * R64（TV 3.0.0-beta13，round63 C 真机根因修）：①makeCard 必登记 mCards（漏登记＝行内 RIGHT 越界崩＋
 * 选中/删除叠层全空转）；②冷启自动钟必起——bind 收尾 rearmClock＋showPage 清表后重建兜底＋rearmClock
 * 先撤后排（双 mount 竞态下新 gen 永不断钟，静默 Glide 回调路由 12s deadline 自愈）；③设置内嵌面板
 * 「图片尺寸」同款锁定闸见 SettingActivity（守卫在两处入口，不改存储）。
 * 退役件（v4 三图走马灯）：heroStage/heroBand/heroLeft/heroRight/heroCenter/heroPortrait/heroDots/heroMore
 * 与「更多」入口、圆点、R60 焦点描边环整体删除；无整行模糊底图/遮罩红线沿 §33；日志不打片名/URL/Key。
 * R78（beta20 首页大修 §4/§5/§8）：新增 mDeletable——轮播=推荐（recommend）＝**无删除态**（长按吞掉不进态、
 * 遮罩永不显示、垃圾桶不出现）；轮播=历史（history）维持 b17/18/19 删除全链（R84⑥：历史亦全量进带，
 * 一屏仍 7 张、横向滚动浏览更多）；艺术字 Logo Glide 目标档随 §8 放大 416×144→**432×166px**。
 */
public class HomeHeroView extends FrameLayout {

    private static final String TAG = "FireFlyHome";
    // R84（⑥）：MAX_ITEMS=7 历史截断退役——历史轮播全量进带＝与推荐一致（一屏仍 7 张，横滚浏览更多）。
    private static final int SIDE_DISCOVER_CAP = 14;    // R78（§5）：推荐轮播大批量＝无缓存补发现只主动发起前 14 项（≈2 屏），其余走本站横图/占位（R84②：预热带同闸）
    private static final long STAY_MS = 5000L;          // 就绪后停留
    private static final long DEADLINE_MS = 12000L;     // 兜底强制推进
    private static final long PREFETCH_MS = 800L;       // 翻页稳定后预取
    /**
     * R91（β24 返修·r90 R4-P0）：Logo **有界加载**看门狗。r90 现场＝优汐版《我不是大师》页
     * logoReady（缓存有 Logo）⇒ title 依 R84⑤ 置 INVISIBLE 占位，但该 Logo 域在 TMDB 不可达环境
     * 挂起（Glide 既不 success 也不 fail）⇒ 文字/艺术字双不可见 10s+（树无 heroTitle＝INVISIBLE 不进
     * 可及树、heroLogoWrap 空壳）。修：Logo 请求 postDelayed 一次性 2500ms 看门狗——到点仍未显形＝
     * 落回文字（GONE+VISIBLE）；success/fail 回调先到互相作废（幂等）＝「任何情况不得标题+Logo 双空」
     * 硬保证；2500ms＝缓存域可达时正常加载远快于此（优先观感保留），仅挂起域被切除。
     */
    private static final long LOGO_WATCHDOG_MS = 2500L;
    @Nullable
    private Runnable mLogoWatch;
    /**
     * R93（手测⑤·CATTV stablePath 借鉴）：已成功显形的 Logo＝URL＋Drawable 双件 pin。同名双条目
     * 二次绑页（r92 page=2 艺术字不出根因组合之一）命中 pin＝同步就地显形不等 Glide 异步/挂起；
     * pin 存在时刷新失败不回退文字（防换图闪动＝「稳定已显示图 pin」口径）。
     */
    @Nullable
    private String mLogoPinUrl;
    // R105（round105-C12）：艺术字**显形身份**三件套＝页 idx＋条目名＋Logo URL——bindCaption 幂等闸
    // 单源（meta/评分/补查/预读四路重绑同页同 Logo 已显形＝不清空不重发不重装狗＝闪烁/空白根因修）。
    private int mLogoShownIdx = -1;
    private String mLogoShownName = "";
    private String mLogoShownUrl = "";
    @Nullable
    private android.graphics.drawable.Drawable mLogoPinD;
    private static final long ANIM_MS = 260L;           // R62：大图交叉淡入（无三图滑移）
    private static final int WHAT_ADVANCE = 1;
    private static final int WHAT_FALLBACK = 2;
    private static final int WHAT_PREFETCH = 3;
    private static final int WHAT_ANIM = 4;             // 动画收尾看门狗（必达兜底，arg1＝动画代际）
    private static final int WHAT_LONGPRESS = 5;        // R82（①P0）：选择键长按入态窗（arg1＝手势号；超时后松手仍吞＝根治 800ms 窗失守）
    private static final long PREWARM_DELAY_MS = 1500L; // R84（②）：挂载后让位首帧装配/发现链再开预热（EXECUTOR_META 单线程串行＝无风暴）
    private static final long ANIM_TIMEOUT_MS = ANIM_MS + 900L;
    private static final long DELETE_TAP_GUARD_MS = 800L;   // R72（手测④）：入态后误删防抖窗（长按余波/键积压单击）

    private final AdapterHomeHeroBinding vb;
    private HomeHeroPresenter.OnClickListener mListener;
    private final List<HomeHero.Item> mItems = new ArrayList<>();
    private final List<View> mCards = new ArrayList<>();
    private int mPw, mPh, mSelW, mSelH;                    // R70：卡面/选中几何（layout 切换单源）
    private final List<ImageView> mPics = new ArrayList<>();
    private final List<View> mDeletes = new ArrayList<>();
    private String mMode = "";
    private int mIdx;
    private int mPageGen;               // 页代际：迟到回调一律按它作废
    private int mFetchToken;            // 本页发现会话 token
    private boolean mFetchInFlight;     // 本页是否在等发现结果
    private boolean mReady;
    private long mDeadlineAt;           // 兜底绝对时刻
    private boolean mAnimating;         // 动画中（看门狗/withEndAction 互斥收敛）
    private int mAnimGen;               // 动画代际
    private int mDeadlineHits;          // 连续兜底计数（第二轮仍无就绪＝强制清态）
    private boolean mUnbound;
    private boolean mStripFocused;      // R62：焦点在小海报行＝自动轮播闸门
    private boolean mDeleteMode;        // R62 补充令：行内删除态（沿用 History/Keep 视觉/语义）
    private boolean mDeletable = true;  // R78（§5）：推荐轮播无删除态＝bind 按 mode 设定；长按/遮罩/尺寸切换全守卫
    private long mDeleteAt;             // R72（手测④）：入态时刻（uptimeMillis）＝防抖闸单源（R82 起＝附加层，不再唯一防线）
    // R82（①P0）：手势身份闸单源——触摸 DOWN 与键 DOWN 同一递增计数；入态手势号记录在案，
    // 其松手/余波 click/UP **无论按住多久、间隔多久**一律吞掉；删除/开详情只认**新独立手势**。
    private int mGestureId;
    private int mDeleteEnterGesture = -1;
    private boolean mCenterPending;     // 键路选择键 DOWN 已被接管（等本手势 UP 配对消费）
    // R84（②）：带内主动刷新——每项每 bind 生命周期一次 meta 补查闸（重绑清零）＋延迟预热任务。
    private final Set<String> mPrewarmNames = new HashSet<>();
    // R89（β24·R4-①）：Logo 补查同闸（每项每 bind 一次；bindCaption 消费）。
    private final Set<String> mLogoNames = new HashSet<>();
    // R97（手测⑥）：当前页缺档补查「每项每 bind 一次」闸（重绑清零＝有界；BD 侧 inflight 按键合并防双发）。
    private final Set<String> mPageFillNames = new HashSet<>();
    private final Runnable mPrewarm = this::prewarmBand;

    private final Handler mHandler = new Handler(Looper.getMainLooper()) {
        @Override
        public void handleMessage(@NonNull Message msg) {
            if (mUnbound || mItems.size() < 2) return;
            if (msg.what == WHAT_ADVANCE) {
                if (mReady && !mStripFocused && !mDeleteMode) turn(1);   // 行内焦点/删除态＝双保险不推进
            } else if (msg.what == WHAT_FALLBACK) {
                if (!mReady) {          // 12s 兜底：坏页/慢页照常推进不卡死（行内同样不静默停摆）
                    // R89（β24·R4）：焦点在小海报带内或删除态＝deadline **暂停**——C round88 实测
                    // 12.000s deadline 切页 + wasStrip 焦点同步移 ＝ 首卡「自动右移」观感（用户停留期间
                    // 坏页抢焦点）。hold＝不推进不记 hits；离带/delete-off 的 rearmClock 按剩余窗重排。
                    if (mStripFocused || mDeleteMode) {
                        Log.d(TAG, "hero page=" + (mIdx + 1) + "/" + mItems.size()
                                + " state=deadline-hold strip=" + (mStripFocused ? 1 : 0) + " del=" + (mDeleteMode ? 1 : 0));
                        return;
                    }
                    mDeadlineHits++;
                    Log.d(TAG, "hero page=" + (mIdx + 1) + "/" + mItems.size() + " state=deadline hits="
                            + mDeadlineHits + " anim=" + (mAnimating ? 1 : 0) + " strip=" + (mStripFocused ? 1 : 0));
                    if (mAnimating && mDeadlineHits >= 2) {
                        Log.d(TAG, "hero page=" + (mIdx + 1) + "/" + mItems.size() + " force=anim_reset anim=1");
                        mAnimGen++;
                        mHandler.removeMessages(WHAT_ANIM);
                        settleAnim();
                        mAnimating = false;
                    }
                    turn(1);            // deadline 两轮必离本页（anim 态已清＝必执行）
                }
            } else if (msg.what == WHAT_PREFETCH) {
                prefetchAdjacent();
            } else if (msg.what == WHAT_LONGPRESS) {   // R82（①）：长按窗到＝入态（或推荐态吞掌），本手势后续 UP 全吞
                enterDeleteGesture(msg.arg1);
            } else if (msg.what == WHAT_ANIM) {
                if (mAnimating && msg.arg1 == mAnimGen) {
                    Log.d(TAG, "hero anim_timeout gen=" + mAnimGen + " page=" + (mIdx + 1) + "/" + mItems.size());
                    settleAnim();
                    turnSettled();
                }
            }
        }
    };

    public HomeHeroView(@NonNull Context context) {
        this(context, null);
    }

    public HomeHeroView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        // R85（⑧真修）：本类＝RecyclerView itemView（ItemBridgeAdapter 未设 Wrapper＝无包装层，
        // leanback 1.2.0 字节码实证），bounds 沿父链从 recycler paddingStart 起＝[48..1920]，而
        // XML clipChildren=false 挂在内层 homeHeroRoot（match_parent 同矩形＝裁不裁都不改变它）＝
        // 真正裁 x<48 的是**本 View 自身**的默认 clipChildren=true——r84 ⑦ −24/24 成对把 strip 拉到
        // 屏 0 后首卡选中左溢 11px 仍在 48 裁回（C 像素实证 x33–47 纯底）即此层。构造期放行一次＝
        // 幂等；沿链上 recycler clipChildren/ToPadding=false 已在（HomeActivity R68 口径），本层补上
        // 即全链贯通；仅影响越界绘制（heroWide/mask/文案均在界内零视觉变化），布局与命中不受触及。
        setClipChildren(false);
        vb = AdapterHomeHeroBinding.inflate(LayoutInflater.from(context), this, false);
        addView(vb.getRoot(), new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        assertClipPassThrough();   // R95（N4）：构造期即复宣四层放行（幂等，见方法注释）
    }

    /**
     * R95（N4 防御层）：放行层运行期复宣——r90 像素 x35 在位 → r92/r94 像素 x48 直切，而布局算术
     * 全对（槽 [37..293]＝树右缘 293＋宽 256、scrollX=0＝列位 48+265i、XML 旗标在位、合并产物零漂移）
     * ＝唯一未证伪候选是运行期某层裁剪仍生效（未知复位）。逐层 clipChildren=false＋clipToPadding=false
     * ＋自裁清零；构造＋attach 双挂点幂等。零布局/命中变化。
     */
    private void assertClipPassThrough() {
        setClipChildren(false);
        setClipToPadding(false);
        setClipBounds(null);
        vb.getRoot().setClipChildren(false);
        vb.getRoot().setClipToPadding(false);
        vb.heroStripScroll.setClipChildren(false);
        vb.heroStripScroll.setClipToPadding(false);
        vb.heroStrip.setClipChildren(false);
        vb.heroStrip.setClipToPadding(false);
    }

    /** R95（N4 只读几何账）：分层绝对左缘＋scrollX＋槽左＋裁剪旗实况＝裁层定位唯一实证（C 复验取此行）。 */
    private void logGeom48(String from) {
        int[] p = new int[2];
        getLocationInWindow(p);
        int hvL = p[0];
        vb.getRoot().getLocationInWindow(p);
        int rootL = p[0];
        vb.heroStripScroll.getLocationInWindow(p);
        int svL = p[0];
        int c0 = mCards.isEmpty() ? -999 : mCards.get(0).getLeft();
        // getClipChildren/getClipToPadding 系 API 26 getter（minSdk 24＝lintVital 只拦 FATAL 不报）＝版本闸防 7.x NoSuchMethodError
        String fl = "na";
        if (Build.VERSION.SDK_INT >= 26) {
            fl = "" + (getClipChildren() ? 1 : 0) + (vb.getRoot().getClipChildren() ? 1 : 0)
                    + (vb.heroStripScroll.getClipChildren() ? 1 : 0) + (vb.heroStrip.getClipChildren() ? 1 : 0)
                    + (vb.heroStrip.getClipToPadding() ? 1 : 0);
        }
        Log.d(TAG, "hero geom48 from=" + from + " hv=" + hvL + " root=" + rootL + " sv=" + svL
                + " sx=" + vb.heroStripScroll.getScrollX() + " c0=" + c0
                + " padS=" + vb.heroStrip.getPaddingLeft()
                + " flags=" + fl);
    }

    // ── 装配 ─────────────────────────────────────────────────────

    public void bind(HomeHero hero, HomeHeroPresenter.OnClickListener listener) {
        mListener = listener;
        boolean sameMode = mMode.equals(hero.mode);
        int keepIdx = mIdx;
        mUnbound = false;
        mMode = hero.mode;
        mDeletable = !Setting.HERO_RECOMMEND.equals(hero.mode);   // R78（§5）：recommend＝无删除态
        mItems.clear();
        // R84（⑥）：历史轮播**全量进带**＝与推荐一致（一屏仍 7 张、右翻/横滚可浏览更多；MAX_ITEMS
        // 截断随需求退役＝非放宽）；删除态/手势守卫/删空复行/回顶历史口径逐字沿保。
        mItems.addAll(hero.items);
        int n = mItems.size();
        // R62：删除当前项后的重绑＝停在相邻项（clamp 旧页号——删中＝后继顶上，删尾＝前邻）；冷启/换模式从 0
        mIdx = sameMode ? Math.min(keepIdx, Math.max(0, n - 1)) : 0;
        // R72（手测⑤）：删除一项后**不退出删除态**——同模式重绑且仍有项＝保持 mDeleteMode
        // （剩余遮罩保留、轮播仍暂停不抢焦＝turn/rearm 双闸沿保）；焦点自动接续右邻（clamp 页号
        // 自然指向后继，删尾＝前邻顶上），可连续删；BACK 退出沿 R62 口径；删空＝HomeActivity
        // refreshHero 摘行（hero==null 路）＝本件随回收解绑，删除态终结。
        boolean keepDelete = sameMode && mDeleteMode && n > 0;
        mDeleteMode = false;
        buildStrip();
        mFetchInFlight = false;
        mReady = false;
        mAnimating = false;
        mAnimGen++;                     // 作废旧页在途动画回调
        mHandler.removeMessages(WHAT_ANIM);
        settleAnim();
        mDeadlineHits = 0;
        showPage("mount");
        rearmClock("bind");               // R64（round63 根因②）：mount 收尾无条件按当前态续排（未就绪＝兜底，就绪＝5s 钟）
        if (keepDelete && !mCards.isEmpty()) {
            mDeleteMode = true;
            applyStripState();            // 剩余小海报垃圾桶遮罩恢复
            View focus = mCards.get(Math.min(mIdx, mCards.size() - 1));   // 右邻（删尾＝前邻）自动接焦＝可连续删
            focus.post(() -> focus.requestFocus());
            Log.d(TAG, "hero delete keep n=" + n + " focus=" + (mIdx + 1));
        }
        mPrewarmNames.clear();                              // R84（②）：每次装配重开一轮预热闸
        mPageFillNames.clear();                             // R97（⑥）：当前页补查闸同轮重开
        mLogoNames.clear();                                 // R89（①）：Logo 补查闸同轮重开
        mHandler.removeCallbacks(mPrewarm);
        mHandler.postDelayed(mPrewarm, PREWARM_DELAY_MS);   // 两态通用（历史全量后同样受益）
        Log.d(TAG, "hero mount mode=" + mMode + " n=" + n + " stay=" + STAY_MS + " deadline=" + DEADLINE_MS);
    }

    public void unbind() {
        mUnbound = true;
        mStripFocused = false;
        mDeleteMode = false;
        mCenterPending = false;                                   // R82（①）：解绑清键路瞬时态（手势号跨绑单调递增不复用）
        mHandler.removeCallbacks(mPrewarm);                       // R84（②）：解绑撤预热任务（在途回调由 mUnbound＋代际闸作废）
        if (mLogoWatch != null) {                                 // R91：解绑撤狗（不留悬挂消息）
            vb.heroLogo.removeCallbacks(mLogoWatch);
            mLogoWatch = null;
        }
        stopTimers();
        mHandler.removeMessages(WHAT_ANIM);
        mAnimGen++;                     // 回收即作废在途动画回调
        mAnimating = false;
        mItems.clear();
        mCards.clear();
        mPics.clear();
        mDeletes.clear();
        vb.heroStrip.removeAllViews();
    }

    private int wrap(int i) {
        int n = mItems.size();
        if (n == 0) return 0;
        return ((i % n) + n) % n;
    }

    private void stopTimers() {
        mHandler.removeMessages(WHAT_ADVANCE);
        mHandler.removeMessages(WHAT_FALLBACK);
        mHandler.removeMessages(WHAT_PREFETCH);
    }

    // ── 小海报行（R62 新） ────────────────────────────────────────

    private void buildStrip() {
        vb.heroStrip.removeAllViews();
        mCards.clear();
        mPics.clear();
        mDeletes.clear();
        for (int i = 0; i < mItems.size(); i++) vb.heroStrip.addView(makeCard(i));
        applyStripState();
    }

    private View makeCard(int i) {
        LinearLayout card = new LinearLayout(getContext());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setFocusableInTouchMode(true);

        // R70（FAIL D 修）：与推荐列**完全同源**＝Product.getSpec(Style) 的 space 公式
        // dp2px(48)＋dp2px(16×6)＝96+192＝288（R68 初稿把 dp2px(48)×2＝192 当左右边距双计＝真机
        // 219×123/步长 251 的根因，判 233×131/265 为预期＝修复非改口径）；width＝(屏宽−288)/7＝233、
        // 16:9 高＝pw×9/16＝131（round(233×9/16)）、pitch＝233+32＝265、列位 x＝48+265i。
        int pw = (ResUtil.getScreenWidth()
                - (ResUtil.dp2px(48) + ResUtil.dp2px(16 * 6))) / 7;
        int ph = pw * 9 / 16;
        mPw = pw;
        mPh = ph;
        mSelW = Math.round(pw * 1.10f);       // R74（刘先生改 1.10×）：256
        mSelH = Math.round(ph * 1.10f);       // 144
        // R74（C 退修①）：卡宽＝mSelW（beta17 卡定宽 233＝accessibility bounds 沿父链求交把溢出
        // 裁回 233×151＝dump 直读与渲染不一致根因，像素实证已真展开）；lm −11/rm +20 保 pitch
        // 265＝未选图心 48+116.5+265i 位移 ≤0.5px（列对齐/零半卡账不回退）；首卡左溢 11px 由
        // 贴左边界裁（像素与 a11y 同形），中段卡 bounds 直读＝渲染＝256×144±1 确定化。
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                mSelW, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = -((mSelW - pw) / 2);              // 233/256 半溢 −11px
        lp.rightMargin = ResUtil.dp2px(16) - (mSelW - pw) + (mSelW - pw) / 2;   // 32−23+11＝20：步长 256+20−11＝265 单源
        card.setLayoutParams(lp);

        // R72（FAIL E②修）槽宽直接取 mSelW＝256（1.10×，r74 改倍率；r72 时 268＝1.15×）——
        // beta16 槽 EXACTLY 233 使 getChildMeasureSpec 截回＝r71 宽不生效根因。
        // R74（C 退修①）卡宽同步 mSelW＋负 margin 回正 pitch＝a11y bounds 不再被卡裁回
        // （r73 实证像素已展开而 dump 直读 233＝父链求交裁剪）；card clipChildren=false 沿保。
        FrameLayout picWrap = new FrameLayout(getContext());
        picWrap.setClipChildren(false);                       // 未选图 233＜槽 256 沿保放行
        card.setClipChildren(false);                          // R72 沿保（r74 卡＝槽同宽后为兜底闸）
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(mSelW, mSelH);
        wl.gravity = Gravity.CENTER_HORIZONTAL;
        picWrap.setLayoutParams(wl);
        ImageView pic = new ImageView(getContext());
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(pw, ph);
        plp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;   // 底缘锚定＝向上/左右对称长大
        pic.setLayoutParams(plp);
        pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
        pic.setContentDescription(null);
        pic.setBackgroundResource(R.drawable.shape_home_hero_fallback);   // 渐变占位底（图源链末档＝零图直承托）
        final float radius = ResUtil.dp2px(5);                            // 圆角 5dp（≈10px 实测）
        pic.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
        pic.setClipToOutline(true);
        picWrap.addView(pic);
        mPics.add(pic);

        // R62 补充令：删除态视觉＝沿用历史/收藏卡同一份口径（black_50 遮罩＋ic_vod_delete 图标，默认 gone）
        // R76（手测③）：遮罩随海报尺寸**全覆**（applyStripState 与 pic 同源切 233×131↔256×144，底缘＋
        // 水平同位＝四角无亮边）；垃圾桶图标独立定尺寸子件（56dp 矢量＝固有 112px 不缩放），底锚＋
        // 水平居中、marginBottom＝(ph−112)/2 恒定＝与非选态同尺寸同底距，不随遮罩放大/移位。
        FrameLayout del = new FrameLayout(getContext());
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(pw, ph);
        dl.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;   // 与 pic 同锚＝bounds 恒等
        del.setLayoutParams(dl);
        del.setBackgroundColor(ContextCompat.getColor(getContext(), R.color.black_50));
        ImageView delIcon = new ImageView(getContext());
        FrameLayout.LayoutParams dil = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dil.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;   // 底锚恒定＝两态图标 bounds 逐字相同
        dil.bottomMargin = Math.max(0, (ph - ResUtil.dp2px(56)) / 2);
        delIcon.setLayoutParams(dil);
        delIcon.setImageResource(R.drawable.ic_vod_delete);
        del.addView(delIcon);
        del.setVisibility(GONE);
        picWrap.addView(del);
        mDeletes.add(del);
        card.addView(picWrap);

        TextView nm = new TextView(getContext());
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nl.gravity = Gravity.CENTER_HORIZONTAL;
        nl.topMargin = ResUtil.dp2px(3);
        nm.setLayoutParams(nl);
        nm.setMaxWidth(pw);
        nm.setMaxLines(1);
        nm.setEllipsize(TextUtils.TruncateAt.END);
        nm.setTextSize(14f);                              // R74（手测⑤）：统一收到 14sp（轮播＋历史/收藏/推荐/点播卡名同源缩档），单行省略
        nm.setTextColor(ContextCompat.getColor(getContext(), R.color.hero_ink_sub));   // R66：主题成对墨色
        nm.setText(mItems.get(i).name);
        card.addView(nm);

        loadSide(pic, i, pw, ph);   // R66 图源链沿保；R68：override 随卡面实测尺寸（233×131 屏宽公式同源）
        card.setOnClickListener(v -> {
            if (mListener == null) return;
            if (mDeleteMode) {           // 删除态短按＝删当前记录（无确认弹窗），落库/重绑在 HomeActivity
                // R72（手测④安全硬条件）：长按入态后的**首个 click/up**（长按松手竞态/键积压退化单击）
                // 一律消费不去删——入态后必须**再次独立按 ENTER**（800ms 防抖窗后）才执行删除。
                // round71 事故根因＝入态长按的余波 click 与首个试验单击不可分被当删除（removed=1 不可回滚）。
                // R82（①P0）根治：800ms 窗只是**附加层**——round79 实测按住 >800ms 松手的同手势 click 落窗外直通删除；
                // 真闸＝手势身份：入态手势（mDeleteEnterGesture）的任何 click 无条件吞，删除只认新独立手势。
                if (mDeleteEnterGesture == mGestureId) {
                    Log.d(TAG, "hero delete tap same-gesture page=" + (i + 1) + "/" + mItems.size());
                    return;
                }
                if (SystemClock.uptimeMillis() - mDeleteAt < DELETE_TAP_GUARD_MS) {
                    Log.d(TAG, "hero delete tap guarded page=" + (i + 1) + "/" + mItems.size());
                    return;
                }
                Log.d(TAG, "hero delete enter page=" + (i + 1) + "/" + mItems.size() + " mode=" + mMode);
                mListener.onHeroDelete(mItems.get(i));
            } else {
                Log.d(TAG, "hero open page=" + (i + 1) + "/" + mItems.size() + " mode=" + mMode);
                mListener.onHeroOpen(mItems.get(i));
            }
        });
        card.setOnLongClickListener(v -> {
            enterDeleteGesture(mGestureId);   // R82（①）：触摸长按入态统一走手势闸（推荐态吞掌/已入态幂等都在法内）
            return true;                      // 返回 true＝框架抑制同手势 click；mDeleteEnterGesture 再兜余波双保险
        });
        // R116（round116-项①）：strip 小海报卡根绑 keyed tag＝返回首页焦点恢复可按身份找回
        // 轮播小海报（C round113 后遗留路：v12 只绑三 presenter，hero 卡无 tag＝进详情返回落顶导）。
        // 每次 makeCard 新建卡无复用＝bind 即覆盖；身份三元组与竖海报/历史/推荐同源（name/siteKey/vodId）。
        card.setTag(R.id.tag_vod, VodTag.identity(mItems.get(i).name, mItems.get(i).siteKey, mItems.get(i).vodId));
        mCards.add(card);                 // R64（round63 根因①）：卡必登记——漏登记时 mCards 恒空＝RIGHT 越界崩＋applyStripState 全空转
        card.setOnFocusChangeListener((v, has) -> {
            if (has) {
                if (i == 0) card.post(() -> {             // R93：首卡获焦＝框架自动滚动可能后置，再 clamp 一次
                    if (mUnbound) return;
                    if (vb.heroStripScroll.getScrollX() != 0) vb.heroStripScroll.scrollTo(0, 0);
                    assertClipPassThrough();              // R95（N4）：选中帧再复宣一次
                    logGeom48("focus0");                  // R95（N4 只读账）：裁层定位证据行
                });
                boolean reenter = !mStripFocused;         // R70（观察项③）：仅自行外重入才归位账/归位滚
                mStripFocused = true;
                applyStripState();   // R107（追加②）：入区即重刷＝选中卡白框随焦点复位（i==mIdx 不 select 也刷）
                if (reenter) {
                    scrollSelfToTop();      // R68（A 更正令②）：自下方回入＝hero 回顶完整呈现
                }
                stopTimers();           // 焦点在行内＝自动钟停表，停在当前项
                Log.d(TAG, "hero auto stop focus=strip page=" + (i + 1) + "/" + mItems.size());
                if (i != mIdx) select(i, "focus");
            } else {
                post(this::resumeIfLeft);   // 可能只是移到行内邻卡——post 后统一复判
            }
        });
        return card;
    }

    /** R93（手测⑤）：预热/补查去重键＝条目标识（同名双条目各自独立）；发现层 inflight 仍按片名键合并＝防风暴不变。 */
    private static String itemKey(HomeHero.Item it) {
        return it.name + "|" + (it.year == null ? "" : it.year);
    }

    /** 失焦复判：焦点确实离开小海报行才续排自动钟（移向行内另一张＝仍停表）。 */
    private void resumeIfLeft() {
        if (mUnbound || mItems.size() < 2) return;
        View f = findFocus();
        if (f != null && ancestorOf(vb.heroStrip, f)) return;
        mStripFocused = false;
        applyStripState();   // R107（追加②）：焦点确实离开小海报行＝选中卡白框移除（只除帧不动尺寸/放大态）
        rearmClock("focus-out");
        Log.d(TAG, "hero auto start reason=focus-out page=" + (mIdx + 1) + "/" + mItems.size());
    }

    private static boolean ancestorOf(View anc, View child) {
        for (View v = child; v != null; ) {
            if (v == anc) return true;
            if (!(v.getParent() instanceof View)) return false;
            v = (View) v.getParent();
        }
        return false;
    }

    private void applyStripState() {
        for (int i = 0; i < mCards.size(); i++) {
            View card = mCards.get(i);
            boolean on = i == mIdx;
            View pic = mPics.get(i);
            View del = mDeletes.get(i);
            int w = on ? mSelW : mPw;             // R70（FAIL E 修）：放大＝layout 切换（槽内底缘居中），scale 退役
            int h = on ? mSelH : mPh;
            FrameLayout.LayoutParams plp = (FrameLayout.LayoutParams) pic.getLayoutParams();
            if (plp.width != w || plp.height != h) {
                plp.width = w;
                plp.height = h;
                pic.setLayoutParams(plp);
                pic.invalidateOutline();      // R72（手测②）：5dp 圆角轮廓随 layout 尺寸刷新（256×144 与 233×131 都完整）
            }
            // R76（手测③）：删除遮罩随海报同尺寸全覆（选中 256×144／未选 233×131，底锚同位＝无亮边）；
            // 垃圾桶图标是 del 的定尺寸底锚子件，不随本切换变 bounds。
            FrameLayout.LayoutParams dlp = (FrameLayout.LayoutParams) del.getLayoutParams();
            if (dlp.width != w || dlp.height != h) {
                dlp.width = w;
                dlp.height = h;
                del.setLayoutParams(dlp);
            }
            card.setAlpha(on ? 1f : 0.76f);
            View nm = ((ViewGroup) card).getChildAt(1);
            boolean delOn = mDeleteMode && mDeletable;
            del.setVisibility(delOn ? VISIBLE : GONE);   // R78（§5）：双闸——推荐态遮罩永不显示
            // R105（round105-A2 修「选中卡残留前遮罩」）：删除态聚焦卡＝去 black_50 遮罩（不暗化）
            // 保留垃圾桶（delIcon 子件恒显随 del）；未选卡＝遮罩＋垃圾桶；离态回 GONE 由 bind 收口。
            del.setBackgroundColor(delOn && !on ? ContextCompat.getColor(getContext(), R.color.black_50) : 0x00000000);
            // R105（round105-B8）：轮播小海报选中卡细白框（1dp≈2px、70% 白、圆角随本卡 5dp）——
            // 取代 R68「不加框」旧口径（本轮全站统一）；未选复位 null，布局/pitch 零改动。
            pic.setForeground(on && mStripFocused ? stripFrame() : null);   // R107（追加②）：白框只随实际焦点＝离区即除，回区随聚焦卡重现
            ((TextView) nm).setTextColor(ContextCompat.getColor(getContext(),
                    on && !mDeleteMode ? R.color.hero_ink_title : R.color.hero_ink_sub));   // R66：成对墨色
            ((TextView) nm).getPaint().setFakeBoldText(on && !mDeleteMode);
            nm.invalidate();
        }
    }

    /** R105（round105-B8）：strip 小海报白框单源（圆角＝R72 轮廓同源 5dp，stroke 1dp）。 */
    private android.graphics.drawable.GradientDrawable mStripFrame;

    private android.graphics.drawable.GradientDrawable stripFrame() {
        if (mStripFrame == null) {
            float d = getResources().getDisplayMetrics().density;
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            g.setCornerRadius(ResUtil.dp2px(5));
            g.setStroke(Math.max(1, Math.round(d)), 0xB3FFFFFF);
            mStripFrame = g;
        }
        return mStripFrame;
    }

    /** R116（round116-项①）：按 keyed tag 身份找 strip 卡下标＝site+id 全等优先、同名兜底（与
     *  HomeActivity findLeaveCell 同口径）；未命中＝-1。HomeActivity 恢复链 hero 分支专用。 */
    public int taggedCardIndex(VodTag want) {
        if (mUnbound || want == null || mCards.isEmpty()) return -1;
        for (int i = 0; i < mCards.size(); i++) {
            Object tg = mCards.get(i).getTag(R.id.tag_vod);
            if (tg instanceof VodTag && ((VodTag) tg).full(want)) return i;
        }
        for (int i = 0; i < mCards.size(); i++) {
            Object tg = mCards.get(i).getTag(R.id.tag_vod);
            if (tg instanceof VodTag && ((VodTag) tg).same(want)) return i;
        }
        return -1;
    }

    /** R116（round116-项①）：切到该卡所属页＋横滚可见＋抢焦（select/ensureVisible 既有单点复用，
     *  焦点监听会照常停钟并置 mStripFocused＝与手动点选同链）；失败＝false 由调用方走置顶回退。 */
    public boolean focusTaggedCard(int idx) {
        if (mUnbound || idx < 0 || idx >= mCards.size()) return false;
        select(idx, "restore");
        ensureVisible(idx);
        return mCards.get(idx).requestFocus();
    }

    private void select(int i, String from) {
        int old = mIdx;
        mIdx = wrap(i);
        if (old == mIdx) return;
        applyStripState();
        ensureVisible(mIdx);   // R66：横向行超量时选中卡随页滚动
        showPage(from);
    }

    /** R66（手测⑤）：小海报横版优先图源＝缓存横版 url→本站横图 pic→null（发现/竖版在 loadSide 分档）。 */
    private static String sideWideUrl(HomeHero.Item it, @Nullable BackdropDiscovery.Result r) {
        if (r != null && !r.url.isEmpty()) return r.url;
        if (!TextUtils.isEmpty(it.pic) && it.pic.startsWith("http")) return it.pic;
        return null;
    }

    /** 卡图分档载入（只读缓存起步，不阻塞首屏）：横版失败→竖版 centerCrop 回落；全程圆角卡内裁切。 */
    private void loadSide(ImageView pic, int i, int w, int h) {
        if (i >= mItems.size()) return;
        HomeHero.Item it = mItems.get(i);
        BackdropDiscovery.Result r = BackdropDiscovery.cachedByName(it.name);
        String poster = r != null && !r.poster.isEmpty() ? TmdbBackdrop.IMAGE_BASE + "/w500" + r.poster : null;
        boolean cachedWide = r != null && !r.url.isEmpty();
        String first = sideWideUrl(it, r);
        if (first != null) {
            final String fb = poster;
            // R93（手测⑤）：两档皆带 text＝挂起/失败必落首字母色块（黑卡根治，非纯黑）。
            GlideLoad.into(pic, first, w, h, it.name, ok -> {
                if (!ok && fb != null) GlideLoad.into(pic, fb, w, h, it.name, null);   // 横失败→竖版 centerCrop
            });
        } else if (poster != null) {
            GlideLoad.into(pic, poster, w, h, it.name, null);
        }
        // 无缓存横版＝异步沿发现链补横版并回写（R84⑥：历史全量后与推荐同闸＝只发起前 SIDE_DISCOVER_CAP=14
        // 项防批量风暴；历史条目多为已进详情项＝缓存命中为主，实际发起量远小于闸值）
        if (!cachedWide && i < SIDE_DISCOVER_CAP) discoverSide(pic, it, w, h);
    }

    /** R66：卡位补发现——命中回写同条目（name 索引随 put 登记，大图路下轮直接受益）；卡位换名即作废。 */
    private void discoverSide(ImageView pic, HomeHero.Item it, int w, int h) {
        if (BackdropDiscovery.MODE_OFF.equals(Setting.getBackdropMode())) return;
        BackdropDiscovery.fetch(it.name, "", BackdropDiscovery.SIZE_TV, mPageGen, new BackdropDiscovery.Callback() {
            @Override
            public void onHit(int token, String url, String src, String logo, int id, String type, String posterPath) {
                BackdropDiscovery.put(it.name, "", url, src, logo == null ? "" : logo, id, type, posterPath);
                if (mUnbound || pic == null || !it.name.equals(currentNameFor(pic))) return;
                GlideLoad.into(pic, url, w, h, it.name, null);   // R93：发现回写图同带色块兜底
            }

            @Override
            public void onMiss(int token) {
            }
        });
    }

    /** 卡→当前条目名（异步回写防串位）：按视图定位，找不到＝已重建。 */
    private String currentNameFor(ImageView pic) {
        int i = mPics.indexOf(pic);
        return i >= 0 && i < mItems.size() ? mItems.get(i).name : "";
    }

    /** R66：选中卡保持可见（横向滚动跟随；焦点移动由 requestFocus 自动卷动，此路兜底自动切页）。 */
    private void ensureVisible(int i) {
        vb.heroStrip.post(() -> {
            if (mUnbound || i >= mCards.size()) return;
            View c = mCards.get(i);
            int vw = vb.heroStripScroll.getWidth();
            if (vw <= 0) return;
            int x = vb.heroStripScroll.getScrollX();
            int slack = ResUtil.dp2px(12);
            if (i == 0) {
                // R93（手测④）：首卡 lm −11px 左溢（选中完整＝r74 设计），但 requestFocus 的框架
                // 自动滚动把卡推入 padding 缘（r92 树卡 [48,280]＝渲染 24..280 反推 scrollX≈13）＝
                // 首卡左沿视觉缺真根因。首卡＝行首，滚动一律 clamp 归零；邻卡逻辑逐字不变。
                if (x != 0) vb.heroStripScroll.smoothScrollTo(0, 0);
                return;
            }
            if (c.getRight() + slack > x + vw) {
                vb.heroStripScroll.smoothScrollTo(c.getRight() + slack - vw, 0);
            } else if (c.getLeft() - slack < x) {
                vb.heroStripScroll.smoothScrollTo(Math.max(0, c.getLeft() - slack), 0);
            }
        });
    }

    // ── 页装配（大图＋蒙版＋文案） ────────────────────────────────

    private void showPage(String from) {
        mPageGen++;
        mFetchInFlight = false;
        mReady = false;
        mHandler.removeMessages(WHAT_ADVANCE);
        mHandler.removeMessages(WHAT_PREFETCH);
        mHandler.removeMessages(WHAT_FALLBACK);
        if (mItems.isEmpty()) return;                     // 空表防护（bind 保证非空，回收竞态兜底）
        Log.d(TAG, "hero page=" + (mIdx + 1) + "/" + mItems.size() + " from=" + from
                + " gen=" + mPageGen + " strip=" + (mStripFocused ? 1 : 0));
        HomeHero.Item it = mItems.get(wrap(mIdx));
        BackdropDiscovery.Result r = BackdropDiscovery.cachedByName(it.name);
        bindCaption(it, r);
        bindBig(it, r);
        backfillCurrent(it, r);   // R97（手测⑥）：当前页缺档即时补查回填（不受 14 项预热上限约束）
        // R64（round63 根因②）：清旧表后必建新表——发现路 bindBig 已自排，其余在途/静默路此处兜底；
        // 同帧双 mount 时新 gen 的排程不因旧表清除而永远丢失（代际护栏只管作废回调，不管断钟）。
        if (!mReady && !mFetchInFlight) {
            mDeadlineAt = System.currentTimeMillis() + DEADLINE_MS;
            mHandler.removeMessages(WHAT_FALLBACK);
            mHandler.sendEmptyMessageDelayed(WHAT_FALLBACK, DEADLINE_MS);
        }
    }

    /**
     * R82（①P0）：入态唯一收口（触摸长按与键长按同路）。gen＝入态手势号；**推荐态（mDeletable=false）
     * 也记号吞掌**＝入态后同手势 UP/click 全吞、零动作不进态（R78 §5 沿）；已入态幂等。
     */
    private void enterDeleteGesture(int gen) {
        mDeleteEnterGesture = gen;
        mHandler.removeMessages(WHAT_LONGPRESS);
        mCenterPending = false;
        if (!mDeletable) {
            Log.d(TAG, "hero delete blocked not-deletable page=" + (mIdx + 1) + "/" + mItems.size() + " mode=" + mMode);
            return;
        }
        if (mDeleteMode) return;                                  // 已在删除态＝幂等（对齐行侧纪律）
        mDeleteMode = true;
        mDeleteAt = SystemClock.uptimeMillis();                   // R72：800ms 防抖＝附加层
        Log.d(TAG, "hero delete on page=" + (mIdx + 1) + "/" + mItems.size() + " mode=" + mMode + " gesture=" + gen);
        applyStripState();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            mGestureId++;                                         // R82（①）：触摸手势与键手势同游标＝余波可判
        }
        return super.dispatchTouchEvent(ev);
    }

    /**
     * R62 文案区：标题＝图形艺术字 Logo 原色优先（**不染色/不强制黑白**，Glide 原图直上），成功才将文字
     * 置 INVISIBLE 占位（R76：GONE 不参与 measure＝minHeight 占位落空＝meta 横穿 Logo 根因），失败/无 Logo＝
     * 维持主题前景色文字（图/文任一时刻恰一个可见；迟到回调按页代际作废——沿 R54 机制）；
     * 简介＝缓存 meta overview ≤2 行；无 overview 时元信息行兜底；都无＝GONE 不留空。
     */
    private void bindCaption(HomeHero.Item it, @Nullable BackdropDiscovery.Result r) {
        // R84（⑤）：艺术字**优先**——Logo 可得（缓存命中）时标题不再先露文字：Logo 请求期间 title
        // 直接置 INVISIBLE 占位（R76 占位纪律沿保＝两态列布局恒定、meta 顶 302 账不动），
        // 仅无 Logo／加载失败才落回文字＝「文字一闪再切艺术字」根因消灭。
        boolean logoReady = r != null && !r.logo.isEmpty();
        // R105（round105-C12 定稿项）：同页同名同 Logo URL 且已显形＝显示链**全幂等**——不清空、
        // 不重发 Glide、不重装 2.5s 狗（旧写法每次 bindCaption 无条件 GONE+null+重发＝r100 实证
        // meta/评分回填、fetchLogo、backfill 四路回调叠加重绑致闪烁/成批超时回落根因）；
        // 互斥纪律沿保（title 依 logoReady 定 INVISIBLE），meta/评分行照常随本绑刷新＝回调解耦。
        boolean logoSameShown = logoReady && mIdx == mLogoShownIdx && it.name.equals(mLogoShownName)
                && r.logo.equals(mLogoShownUrl) && vb.heroLogo.getVisibility() == VISIBLE && !mUnbound;
        vb.heroTitle.setText(it.name);
        vb.heroTitle.setVisibility(logoReady ? INVISIBLE : VISIBLE);
        final int gen = mPageGen;
        if (logoSameShown) {
            // 已显形且身份逐字一致＝零操作（pinned 保图律的显形侧扩展；迟到/刷新链不再触碰显示件）。
        } else if (logoReady) {
        vb.heroLogo.setVisibility(GONE);
        vb.heroLogo.setImageDrawable(null);
            // R93（手测⑤）：pin 命中（同 URL 曾成功显形）＝同步就地显形，不等 Glide——同名双条目
            // 第二页「有缓存艺术字却不显」根治；仍装狗/发请求作保活刷新（已 VISIBLE＝狗闸自落空）。
            final boolean pinned = r.logo.equals(mLogoPinUrl) && mLogoPinD != null;
            if (pinned) {
                vb.heroLogo.setImageDrawable(mLogoPinD);
                vb.heroLogo.setVisibility(VISIBLE);
                vb.heroTitle.setVisibility(INVISIBLE);
                mLogoShownIdx = mIdx; mLogoShownName = it.name; mLogoShownUrl = r.logo;   // R105（C12）
            }
            // R91：先撤上一笔看门狗，再为本笔装一次性有界狗（页代际＋同页名双闸后落回文字）。
            if (mLogoWatch != null) {
                vb.heroLogo.removeCallbacks(mLogoWatch);
                mLogoWatch = null;
            }
            final String logoName = it.name;
            final int logoIdx = mIdx;
            mLogoWatch = () -> {
                mLogoWatch = null;
                if (gen != mPageGen || mUnbound || mItems.isEmpty()) return;      // 翻页/重绑＝新绑自带新狗
                if (mIdx != logoIdx || !mItems.get(wrap(mIdx)).name.equals(logoName)) return;
                if (vb.heroLogo.getVisibility() == VISIBLE) return;               // 已显形＝回调赢线
                vb.heroLogo.setVisibility(GONE);
                vb.heroLogo.setImageDrawable(null);
                vb.heroTitle.setVisibility(VISIBLE);   // 挂起超时＝必落文字（r90 双空态根除）
                Log.d(TAG, "hero logo timeout page=" + (mIdx + 1) + "/" + mItems.size() + " fallback=text");
            };
            vb.heroLogo.postDelayed(mLogoWatch, LOGO_WATCHDOG_MS);
            GlideLoad.into(vb.heroLogo, r.logo, ResUtil.dp2px(432), ResUtil.dp2px(166), success -> {   // R74（手测⑥）目标档随容器放大；R78（§8）随艺术字 ×1.15：416×144→432×166px
                if (gen != mPageGen) return;
                if (mLogoWatch != null) {
                    vb.heroLogo.removeCallbacks(mLogoWatch);
                    mLogoWatch = null;
                }
                // R105（C12）：切页防旧 Logo 串片名＝名闸双判（同 gen 内翻页 edge 亦拦）。
                if (mItems.isEmpty() || !logoName.equals(mItems.get(wrap(mIdx)).name) || mIdx != logoIdx) return;
                if (success) {
                    mLogoPinUrl = r.logo;                           // R93：成功即 pin（URL＋当前显示件）
                    mLogoPinD = vb.heroLogo.getDrawable();
                    mLogoShownIdx = logoIdx; mLogoShownName = logoName; mLogoShownUrl = r.logo;   // R105（C12）
                    vb.heroLogo.setVisibility(VISIBLE);   // 原色原图，零滤镜
                    // R76（C 退修①根治）：互斥改 INVISIBLE 而非 GONE——GONE 不参与 LinearLayout
                    // measure＝minHeight 72dp 占位落空、文案列塌缩、meta 上提横穿 Logo（r73/r75 两退同因）；
                    // INVISIBLE 保留占位＝两态列布局逐字恒定，meta 顶恒 ≥ Logo 底＋20px。
                    vb.heroTitle.setVisibility(INVISIBLE);
                } else if (!pinned) {
                    vb.heroLogo.setVisibility(GONE);
                    vb.heroLogo.setImageDrawable(null);   // 失败兜底＝维持文字（不双空）
                    vb.heroTitle.setVisibility(VISIBLE);  // R84（⑤）：Logo 失败＝此刻才让文字露面
                }
                // R93：pinned 且刷新失败＝保 pin 图不回退（pin 已在列首显形；防回填闪动）
            });
        } else if (r != null && !BackdropDiscovery.MODE_OFF.equals(Setting.getBackdropMode())
                && mLogoNames.add(itemKey(it))) {   // R93：闸键＝条目标识（name|year），同名双条目各自独立补查
            // R89（β24·R4-①）：缓存有横版但缺 Logo＝bindCaption 主动补查 fetchLogo（CATTV 机制借鉴，
            // 库内独立 LOGO 线程＋3s 预算；每项每 bind 一次闸＝防风暴）；命中回写后按**当前页代际**
            // 重绑文案即时显形。r==null（连条目都没有）＝bindBig 发现链双产物已带 Logo，不重复补查。
            final String name = it.name;
            BackdropDiscovery.fetchLogo(name, it.year, logo -> {
                if (TextUtils.isEmpty(logo) || mUnbound) return;
                BackdropDiscovery.putLogo(name, it.year, logo);        // 迟到也写（R39-B 纪律）
                if (gen != mPageGen || mItems.isEmpty()) return;
                HomeHero.Item cur = mItems.get(wrap(mIdx));
                if (name.equals(cur.name)) bindCaption(cur, BackdropDiscovery.cachedByName(name));
            });
        } else {
            // R107（手测追加①）：切到**无艺术字**条目（无 Logo 缓存/r 空/mode off/补查闸已过在途）＝
            // 旧页艺术字即刻清除（GONE＋卸图），不得残留叠在新页文字/大图上；pending 狗同摘（其
            // idx/name/gen 三闸本已拦旧回调，摘除仅为状态干净）。pin 缓存与「同页同 URL 不重绑不清空／
            // pinned 保图／迟到成功覆盖」C12 规则零触碰＝仅页身份变化才落清除（shown 随 visible=false 失效）。
            if (mLogoWatch != null) {
                vb.heroLogo.removeCallbacks(mLogoWatch);
                mLogoWatch = null;
            }
            vb.heroLogo.setVisibility(GONE);
            vb.heroLogo.setImageDrawable(null);
        }
        // R89（β24·R7）：元信息全面改版——旧「★评分+年+区+型+备注」单串整体退役（随需求修订非放宽）：
        // 第 1 行＝年份 · 中文地区 · 中文类型 · 集数/已完结 · 第z集（仅历史剧集） · 时长（仅电影）；
        // 第 2 行＝[TMDB徽标] TMDB评分 · [豆瓣徽标] 豆瓣评分（各自缺则省，全缺整行 GONE）。
        // 逐项回退＝设置优先序缓存 → 另一项 → 源侧（Item.year/area/type/remarks）→ 隐藏；
        // 分辨率/源 remarks 标签不再上屏（源 remarks 仅作集数兜底数据）。
        boolean off = BackdropDiscovery.MODE_OFF.equals(Setting.getBackdropMode());
        MetaRow.Data md = MetaRow.from(getContext(), off ? null : r, it.year, it.area, it.type, it.remarks,
                Setting.HERO_HISTORY.equals(mMode) ? it.episode : 0, off);
        String line1 = MetaRow.heroLine1(md);
        vb.heroMeta.setText(line1);
        vb.heroMeta.setVisibility(line1.isEmpty() ? GONE : VISIBLE);
        CharSequence seg = MetaRow.ratingSegment(getContext(), md, ResUtil.dp2px(13));
        vb.heroRating.setText(seg == null ? "" : seg);
        vb.heroRating.setVisibility(seg == null ? GONE : VISIBLE);
    }

    /**
     * R72（手测⑦）：大横海报纵向**偏上取景**——centerCrop 居中裁会把头部靠上的横版图裁掉头；
     * 改 MATRIX：等比铺满不变形（仍 1440×600 视口），横向居中、纵向把超出量的 70% 裁在底部
     * （＝裁切窗起点偏上 30%，比居中多留上部画面）；无图/未布局＝维持 XML centerCrop 兜底。
     * 竖版回退图同规则（上段为主视觉）。post 取帧＝Glide 回调时 drawable 尚未落 view。
     * R76（手测④）：在 ×0.3 基线上**再上移 ≤5%**——额外位移＝0.05×min(纵向超出量, 视口高, 缩放后图高)
     * （三种「海报高」口径下恒 ≤5%）；窗起点＝0.3×超出量−额外位移 ≥0.25×超出量 ≥0＝必不越源图顶边；
     * 等比铺满 1440×600 不变形沿保。
     */
    private static void applyUpCrop(ImageView iv) {
        iv.post(() -> {
            Drawable d = iv.getDrawable();
            int iw = d == null ? 0 : d.getIntrinsicWidth();
            int ih = d == null ? 0 : d.getIntrinsicHeight();
            int vw = iv.getWidth();
            int vh = iv.getHeight();
            if (iw <= 0 || ih <= 0 || vw <= 0 || vh <= 0) return;
            float s = Math.max((float) vw / iw, (float) vh / ih);
            float excess = ih * s - vh;                       // 纵向超出量（等比铺满必 ≥0）
            float up = 0.05f * Math.min(excess, Math.min((float) vh, ih * s));   // R76：再上移 ≤5% 高
            iv.setScaleType(ImageView.ScaleType.MATRIX);
            Matrix m = new Matrix();
            m.setScale(s, s);
            m.postTranslate((vw - iw * s) / 2f, up - excess * 0.3f);   // R72 基线 −0.3×超出＋R76 上移
            iv.setImageMatrix(m);
            // R91（追加 1）：MATRIX 超界绘制必须**图内自裁**回 view bounds——R1 的 itemView 层
            // clipChildren=false（首卡左沿放行）连带放大了 heroWide 上/下溢出（整张海报露出、底超
            // 蒙版，r90 后手测现象）。修在视图自身 setClipBounds（与父层裁剪无关＝三路统一生效：
            // 缓存横版/竖版回退/发现命中都经本函数）；首卡选中带不经此路径＝R1 x≈35–37 不回退。
            iv.setClipBounds(new android.graphics.Rect(0, 0, vw, vh));
        });
    }

    /** 大横海报图源链：①缓存横版 →②无缓存联网发现（含回写）→③竖版 poster/vodPic →④渐变占位。 */
    /**
     * R118（round118-项②）：横版大海报**展示成功后的统一回写**＝取 heroWide 实际 Drawable 内在宽高走
     * 10 参 put（库内单源判定 |iw/ih−16/9|≤5% 才标 w169＋name 索引随 put 登记）。修＝此前仅发现链
     * onHit 回写带尺寸，缓存命中/TMDB/源图直出路走 8 参 put＝w169 恒未证实＝详情等待闸
     * （cachedByName∧wide169）恒 miss 仍走 LOGO 页（C round117 美顺直证）。无 Drawable/无尺寸＝安全
     * 跳过不误标；缓存键路与读改写守卫全在库内单源，本方法零新增键。
     */
    private void rememberWide(String name, String year, String url, String src, String logo,
                              int tmdbId, String tmdbType, String posterPath) {
        vb.heroWide.post(() -> {
            Drawable d = vb.heroWide.getDrawable();
            if (d == null) return;
            int iw = d.getIntrinsicWidth();
            int ih = d.getIntrinsicHeight();
            if (iw <= 0 || ih <= 0) return;
            BackdropDiscovery.put(name, year, url, src, logo, tmdbId, tmdbType, posterPath, iw, ih);
        });
    }

    private void bindBig(HomeHero.Item it, @Nullable BackdropDiscovery.Result r) {
        final int gen = mPageGen;
        final HomeHero.Item cur = it;
        final String name = it.name;
        vb.heroMask.setVisibility(VISIBLE);
        String wide = r != null && !r.url.isEmpty() ? r.url : null;
        String portrait = portraitUrl(it, r);
        if (wide != null) {
            // 缓存横版命中路径＝只读直上、不发发现请求（v4 口径）；缓存图失败＝dropUrl 只摘背景面（保 meta，
            // R47-④ 口径沿保）再沿降级链回竖版/占位，必达 ready。
            GlideLoad.into(vb.heroWide, wide, ResUtil.dp2px(640), ResUtil.dp2px(260), success -> {
                if (gen != mPageGen) return;
                if (!success) BackdropDiscovery.dropUrl(cur.name, "");
                if (success) {
                    applyUpCrop(vb.heroWide);       // R72：偏上取景（缓存横版）
                    // R118（round118-项②）：缓存命中直出（TMDB/源图）展示成功同走 10 参回写——
                    // 旧条目多为 8 参 put＝w169 恒未证实＝详情等待恒 miss（C round117 美顺直证）。
                    rememberWide(cur.name, cur.year, wide, r == null ? "" : r.src,
                            r == null || r.logo == null ? "" : r.logo, r == null ? 0 : r.tmdbId,
                            r == null ? "" : r.tmdbType, r == null || r.poster == null ? "" : r.poster);
                    markReady("cache", gen);
                } else if (portrait != null) {
                    GlideLoad.into(vb.heroWide, portrait, ResUtil.dp2px(640), ResUtil.dp2px(260), s2 -> {
                        if (gen == mPageGen) {
                            if (s2) applyUpCrop(vb.heroWide);   // R72：竖版回退同偏上
                            markReady(s2 ? "portrait" : "grad", gen);
                        }
                    });
                } else {
                    markReady("grad", gen);
                }
            });
            return;
        }
        if (portrait != null) {             // 先立竖版，联网命中后替换横版
            GlideLoad.into(vb.heroWide, portrait, ResUtil.dp2px(640), ResUtil.dp2px(260),
                    s -> { if (s) applyUpCrop(vb.heroWide); });   // R72：竖版先立也偏上取景
            // R89（β24·R4-③）：竖版兜底图**即时置 ready**——旧实现 ready 只认横版发现链，负缓存/慢网页
            // 每轮空等 12s deadline（C round87 现场）；此后发现/回填照常替换横版（markReady 重排钟幂等）。
            markReady("portrait", gen);
        } else {
            vb.heroWide.setImageDrawable(null);
        }
        if (!BackdropDiscovery.MODE_OFF.equals(Setting.getBackdropMode())) {
            mFetchInFlight = true;
            // R89（β24·R4-①）：发现/回写键路统一带源侧年份（检索排序透传；缓存键已归一＝单源库内）。
            mFetchToken = BackdropDiscovery.fetch(it.name, it.year, BackdropDiscovery.SIZE_TV, gen, new BackdropDiscovery.Callback() {
                @Override
                public void onHit(int token, String url, String src, String logo, int id, String type, String posterPath) {
                    if (token != mFetchToken || gen != mPageGen) return;
                    mFetchInFlight = false;
                    // R47-④ 回写口径沿保：发现成功＝同条目回写（name 索引随 put 登记；isSigned 守卫在库内）
                    BackdropDiscovery.put(name, it.year, url, src, logo == null ? "" : logo, id, type, posterPath);
                    // R89（β24·R4-①）：命中即回填当前页文案（缓存新带出 Logo/meta＝艺术字不再等
                    // 「切走再回来」；代际＋同名双闸＝不抢用户已翻走的页）。
                    if (mItems.isEmpty()) return;
                    HomeHero.Item cur = mItems.get(wrap(mIdx));
                    if (name.equals(cur.name)) bindCaption(cur, BackdropDiscovery.cachedByName(name));
                    GlideLoad.into(vb.heroWide, url, ResUtil.dp2px(640), ResUtil.dp2px(260), success -> {
                        if (gen != mPageGen) return;
                        if (!success) BackdropDiscovery.onImageFailed(gen, mFetchToken);
                        else {
                            applyUpCrop(vb.heroWide);            // R72：发现命中横版偏上取景
                            // R116（round116-项②）→R118 统一：发现命中横版展示成功同走 rememberWide
                            // （10 参 put 库内单源判定＝|iw/ih−16/9|≤5% 才标 w169；判定与索引登记零新键）。
                            rememberWide(name, it.year, url, src, logo == null ? "" : logo,
                                    id, type, posterPath);
                        }
                        markReady(success ? "fetch" : (portrait != null ? "portrait" : "grad"), gen);
                    });
                }

                @Override
                public void onMiss(int token) {
                    if (token != mFetchToken || gen != mPageGen) return;
                    mFetchInFlight = false;
                    markReady(portrait != null ? "portrait" : "grad", gen);   // 降级链耗尽＝照常推进
                }
            });
            mDeadlineAt = System.currentTimeMillis() + DEADLINE_MS;
            mHandler.sendEmptyMessageDelayed(WHAT_FALLBACK, DEADLINE_MS);
        } else {
            markReady(portrait != null ? "portrait" : "grad", gen);   // 双保险：off 态正常不挂本行
        }
    }

    private void markReady(String state, int gen) {
        if (gen != mPageGen) return;
        mReady = true;
        mDeadlineHits = 0;
        mHandler.removeMessages(WHAT_ADVANCE);
        mHandler.removeMessages(WHAT_PREFETCH);
        if (mItems.size() > 1 && !mStripFocused && !mDeleteMode) {   // R62：行内焦点/删除态＝不排自动钟
            mHandler.sendEmptyMessageDelayed(WHAT_ADVANCE, STAY_MS);
            mHandler.sendEmptyMessageDelayed(WHAT_PREFETCH, PREFETCH_MS);
        }
        Log.d(TAG, "hero page=" + (mIdx + 1) + "/" + mItems.size() + " ready=" + state);
    }

    private void turn(int delta) {
        if (mItems.size() < 2 || mDeleteMode) return;     // 删除态＝不自动切页不抢焦
        if (mAnimating) {
            Log.d(TAG, "hero turn folded target=" + (wrap(mIdx + delta) + 1) + "/" + mItems.size() + " anim=1");
            return;
        }
        mAnimating = true;
        final int gen = ++mAnimGen;
        mHandler.removeMessages(WHAT_ANIM);
        mHandler.sendMessageDelayed(mHandler.obtainMessage(WHAT_ANIM, gen, 0), ANIM_TIMEOUT_MS);
        Log.d(TAG, "hero turn from=" + (mIdx + 1) + " to=" + (wrap(mIdx + delta) + 1) + "/" + mItems.size());
        boolean wasStrip = mStripFocused;                 // deadline 在行内触发＝同步移焦点不跳格
        select(mIdx + delta, "auto");
        if (wasStrip && !mCards.isEmpty()) {
            mCards.get(Math.min(mIdx, mCards.size() - 1)).requestFocus();
        }
        vb.heroWide.animate().cancel();
        vb.heroWide.setAlpha(0.35f);
        vb.heroWide.animate().alpha(1f).setDuration(ANIM_MS)
                .withEndAction(() -> {
                    if (gen == mAnimGen) turnSettled();   // 看门狗先到＝本回调作废
                })
                .start();
    }

    private void settleAnim() {
        vb.heroWide.animate().cancel();
        vb.heroWide.setAlpha(1f);
    }

    private void turnSettled() {
        mHandler.removeMessages(WHAT_ANIM);
        mAnimating = false;
        Log.d(TAG, "hero turn settled page=" + (mIdx + 1) + "/" + mItems.size());
    }

    /**
     * R97（手测⑥）：**当前页**缺档补查——旧版靠 prewarmBand（前 SIDE_DISCOVER_CAP=14 项）＋
     * prefetchAdjacent 兜带尾，20 项推荐尾部翻到仍无 meta/评分/艺术字。现 showPage 即对当前条目
     * 按缺档发起补查（横版＋Logo 经 fetch 双产物／meta 经 fetchMeta／豆瓣评分经 fetchDoubanRating），
     * 回包写缓存后**同名当前页即时 bindCaption 补显**（代际丢弃沿律）。不受 14 项上限。
     * 有界性＝每项每 bind 一次（mPageFillNames，重绑清零）＋BD 侧同键 inflight 合并（与 bindBig/
     * prewarm 共享不双发）＋EXECUTOR_* 单线程串行＋TMDB 退避/熔断入口闸（candidates 空跳层、
     * 不写负缓存沿 R95 律）；MODE_OFF 直返。
     */
    private void backfillCurrent(HomeHero.Item it, @Nullable BackdropDiscovery.Result r) {
        if (BackdropDiscovery.MODE_OFF.equals(Setting.getBackdropMode())) return;
        if (!mPageFillNames.add(itemKey(it))) return;
        boolean missWide = r == null || r.url.isEmpty();
        boolean missMeta = r == null || r.meta.isEmpty();
        boolean missLogo = r == null || r.logo.isEmpty();
        boolean missRating = r == null || r.dbRating <= 0;
        if (!missWide && !missMeta && !missLogo && !missRating) return;
        Log.d(TAG, "hero page-fill wide=" + (missWide ? 1 : 0) + " logo=" + (missLogo ? 1 : 0)
                + " meta=" + (missMeta ? 1 : 0) + " rating=" + (missRating ? 1 : 0) + " gen=" + mPageGen);
        final String name = it.name;
        final String year = it.year;
        final int gen = mPageGen;
        if (missWide || missLogo) {
            BackdropDiscovery.fetch(name, year, BackdropDiscovery.SIZE_TV, gen, new BackdropDiscovery.Callback() {
                @Override
                public void onHit(int token, String url, String src, String logo, int id, String type, String posterPath) {
                    BackdropDiscovery.put(name, year, url, src, logo == null ? "" : logo, id, type, posterPath);
                    if (mUnbound || gen != mPageGen || mItems.isEmpty()) return;
                    HomeHero.Item cur = mItems.get(wrap(mIdx));
                    if (name.equals(cur.name)) bindCaption(cur, BackdropDiscovery.cachedByName(name));
                }

                @Override
                public void onMiss(int token) {
                }
            });
        }
        if (missRating) {
            BackdropDiscovery.fetchDoubanRating(name, year, rt -> {
                if (rt > 0) BackdropDiscovery.putDoubanRating(name, year, rt);   // 迟到也写（同纪律）
                if (mUnbound || gen != mPageGen || mItems.isEmpty()) return;
                HomeHero.Item cur = mItems.get(wrap(mIdx));
                if (name.equals(cur.name)) bindCaption(cur, BackdropDiscovery.cachedByName(name));
            });
        }
        if (missMeta) {
            BackdropDiscovery.fetchMeta(name, year, 0, "", (metaJson, id, type, poster, state) -> {
                if (metaJson != null && !metaJson.isEmpty()) {
                    BackdropDiscovery.putMeta(name, year, id, type, poster, metaJson);   // 迟到也写
                }
                if (mUnbound || gen != mPageGen || mItems.isEmpty()) return;
                HomeHero.Item cur = mItems.get(wrap(mIdx));
                if (name.equals(cur.name)) bindCaption(cur, BackdropDiscovery.cachedByName(name));
            });
        }
    }

    /**
     * R84（②）：轮播带**主动刷新＋提前缓存**——首批约 2 屏（前 SIDE_DISCOVER_CAP 项）逐项查共享缓存，
     * 缺 meta 即发 fetchMeta 补查并回写（EXECUTOR_META 单线程串行＋每项每 bind 一次闸＝有界防重复防风暴；
     * 横版/Logo 补发现沿 loadSide 既有闸）。当前页命中（同代际）＝即时重拼文案＝补显艺术字/meta，
     * 大图与小海报缩略图随之从缓存直受益；未命中/失败＝既有降级链兜底不阻塞。账只报结构计数。
     */
    private void prewarmBand() {
        if (mUnbound || mItems.isEmpty()) return;
        if (BackdropDiscovery.MODE_OFF.equals(Setting.getBackdropMode())) return;
        // R97（手测⑥）：推荐带＝**全部条目**预热（旧 14 项上限＝20 项推荐后 6 项永不预热的根因；
        // 有界性不靠截断靠闸：mPrewarmNames 每项每 bind 一次＋EXECUTOR 串行＋inflight 合并＋退避闸）。
        // 历史带沿前 14 项（A 口径「至少前 14」），当前/邻页由 backfillCurrent／prefetchAdjacent 按需补。
        int end = Setting.HERO_RECOMMEND.equals(mMode) ? mItems.size()
                : Math.min(SIDE_DISCOVER_CAP, mItems.size());
        int issued = 0;
        for (int i = 0; i < end; i++) {
            HomeHero.Item it = mItems.get(i);
            BackdropDiscovery.Result r = BackdropDiscovery.cachedByName(it.name);
            // R89（β24·R4-②）：预热从「只 meta」扩为**横版＋Logo＋元数据**三项覆盖（缺项才发）——
            // 发现链单请求双产物（Found＝横版+Logo+身份），故 缺横版/缺Logo 统一发一次 fetch 即同时
            // 补齐（会话 inflight 按 key 合并＝与 bindBig 当前页共享不双发）；meta 缺才发 fetchMeta。
            // 每项每 bind 一次闸不变（mPrewarmNames）；EXECUTOR_META/LOGO 单线程串行＝有界防风暴。
            // R93（追加 8）：预热四档全覆盖＝横版＋Logo＋元数据＋豆瓣评分（TMDB 评分随 meta 已含）。
            boolean missWide = r == null || r.url.isEmpty();
            boolean missMeta = r == null || r.meta.isEmpty();
            boolean missLogo = r == null || r.logo.isEmpty();
            boolean missRating = r == null || r.dbRating <= 0;
            if (!missWide && !missMeta && !missLogo && !missRating) continue;
            if (!mPrewarmNames.add(itemKey(it))) continue;          // R93：闸键＝name|year（同名双条目独立，非放宽）
            issued++;
            final String name = it.name;
            final String year = it.year;
            final int gen = mPageGen;
            if (missWide || missLogo) {
                BackdropDiscovery.fetch(name, year, BackdropDiscovery.SIZE_TV, gen, new BackdropDiscovery.Callback() {
                    @Override
                    public void onHit(int token, String url, String src, String logo, int id, String type, String posterPath) {
                        BackdropDiscovery.put(name, year, url, src, logo == null ? "" : logo, id, type, posterPath);
                        if (mUnbound || gen != mPageGen || mItems.isEmpty()) return;
                        HomeHero.Item cur = mItems.get(wrap(mIdx));
                        if (name.equals(cur.name)) bindCaption(cur, BackdropDiscovery.cachedByName(name));
                    }

                    @Override
                    public void onMiss(int token) {
                    }
                });
            }
            if (missRating) {
                BackdropDiscovery.fetchDoubanRating(name, year, rt -> {
                    if (rt > 0) BackdropDiscovery.putDoubanRating(name, year, rt);   // 迟到也写（同纪律）
                    if (mUnbound || gen != mPageGen || mItems.isEmpty()) return;
                    HomeHero.Item cur = mItems.get(wrap(mIdx));
                    if (name.equals(cur.name)) bindCaption(cur, BackdropDiscovery.cachedByName(name));
                });
            }
            if (missMeta)
            BackdropDiscovery.fetchMeta(name, year, 0, "", (metaJson, id, type, poster, state) -> {
                if (metaJson != null && !metaJson.isEmpty()) {
                    // 写回在守卫之前＝迟到也写（R39-B DetailActivity 同纪律；putMeta 原子 RMW 在库内）
                    BackdropDiscovery.putMeta(name, year, id, type, poster, metaJson);
                }
                if (mUnbound || gen != mPageGen || mItems.isEmpty()) return;
                HomeHero.Item cur = mItems.get(wrap(mIdx));
                if (name.equals(cur.name)) {
                    bindCaption(cur, BackdropDiscovery.cachedByName(name));     // 当前页即时补显（同代际）
                }
            });
        }
        Log.d(TAG, "hero prewarm end=" + end + " issued=" + issued + " of " + mItems.size());
    }

    /** R89（β24·R4-②）：翻页稳定 800ms 后预取邻页——横版/竖版 preload 沿保＋缺项补发发现（共享会话闸内）。 */
    private void prefetchAdjacent() {
        if (mItems.size() < 2 || mAnimating) return;
        boolean off = BackdropDiscovery.MODE_OFF.equals(Setting.getBackdropMode());
        for (int d : new int[]{1, -1}) {
            HomeHero.Item next = mItems.get(wrap(mIdx + d));
            BackdropDiscovery.Result r = BackdropDiscovery.cachedByName(next.name);
            String big = r != null && !r.url.isEmpty() ? r.url : portraitUrl(next, r);
            if (big != null) GlideLoad.preload(getContext(), big, ResUtil.dp2px(640), ResUtil.dp2px(260));
            if (off) continue;
            // 借同一「每项每 bind 一次」闸（mPrewarmNames，与 prewarmBand 共享）：预热带还没喂到的邻页
            // （超出前 14 项＝历史长尾）在此补发现；缺任意一档（横版/Logo/meta）才发。
            // R93（追加 8）：邻页预取同步补豆瓣评分档（缺才发；同闸）
            boolean miss = r == null || r.url.isEmpty() || r.meta.isEmpty() || r.logo.isEmpty() || r.dbRating <= 0;
            if (!miss || !mPrewarmNames.add(itemKey(next))) continue;   // R93：闸键随条目（双条目独立）
            final String name = next.name;
            final String year = next.year;
            // R97（手测⑥）：r==null（连条目都没有）同发评分——旧闸 `r != null &&` 把无缓存邻页的
            // 豆瓣档整体漏掉（A 定根的缺档之一）。
            if (r == null || r.dbRating <= 0) {
                BackdropDiscovery.fetchDoubanRating(name, year, rt -> {
                    if (rt > 0) BackdropDiscovery.putDoubanRating(name, year, rt);
                    if (mUnbound || mItems.isEmpty()) return;
                    HomeHero.Item cur = mItems.get(wrap(mIdx));
                    if (name.equals(cur.name)) bindCaption(cur, BackdropDiscovery.cachedByName(name));
                });
            }
            BackdropDiscovery.fetch(name, year, BackdropDiscovery.SIZE_TV, mPageGen, new BackdropDiscovery.Callback() {
                @Override
                public void onHit(int token, String url, String src, String logo, int id, String type, String posterPath) {
                    BackdropDiscovery.put(name, year, url, src, logo == null ? "" : logo, id, type, posterPath);
                    if (mUnbound || token != mPageGen || mItems.isEmpty()) return;   // R97：同代际当前页同名即时补显
                    HomeHero.Item cur = mItems.get(wrap(mIdx));
                    if (name.equals(cur.name)) bindCaption(cur, BackdropDiscovery.cachedByName(name));
                }

                @Override
                public void onMiss(int token) {
                }
            });
            // R97（手测⑥）：邻页四档补齐＝meta 档旧版根本没发（A 定根第二缺档）。缺才发、同闸同律。
            if (r == null || r.meta.isEmpty()) {
                BackdropDiscovery.fetchMeta(name, year, 0, "", (metaJson, mid, mtype, mposter, state) -> {
                    if (metaJson != null && !metaJson.isEmpty()) {
                        BackdropDiscovery.putMeta(name, year, mid, mtype, mposter, metaJson);   // 迟到也写
                    }
                    if (mUnbound || mItems.isEmpty()) return;
                    HomeHero.Item cur = mItems.get(wrap(mIdx));
                    if (name.equals(cur.name)) bindCaption(cur, BackdropDiscovery.cachedByName(name));
                });
            }
        }
    }

    /** 中心竖版回落图：缓存 TMDB poster（w500）优先，再本站 vodPic；都无＝null（渐变占位）。 */
    private static String portraitUrl(HomeHero.Item it, @Nullable BackdropDiscovery.Result r) {
        if (r != null && !r.poster.isEmpty()) return TmdbBackdrop.IMAGE_BASE + "/w500" + r.poster;
        if (!TextUtils.isEmpty(it.pic) && it.pic.startsWith("http")) return it.pic;
        return null;
    }

    // ── 键事件（R62：行内方向闸＋两级 DOWN＋删除态 BACK） ─────────

    /**
     * R82（①P0）：删除守卫根治——**键路选择键（DPAD_CENTER/ENTER/NUMPAD_ENTER）在本法内全接管**，
     * DOWN/UP 都不再下发给卡片＝框架不可能为入态手势合成 click（旧 800ms 时间窗失守根因＝长按按住
     * 超时后松手的同手势 click 落窗外直通删除，round79 `input keyevent --longpress` 实测 removed=1）：
     * · DOWN：新手势号 mGestureId++；带 isLongPress() 旗标（注入/系统判长）＝立即入态；否则起
     *   ViewConfiguration 长按窗（WHAT_LONGPRESS，arg1＝手势号）；repeat 不刷新不另起。
     * · UP：入态手势（mDeleteEnterGesture==当前号）**无条件吞**——按住 0.5s/1.5s/3s 后松手皆零删除；
     *   非入态手势的短按 UP＝独立新按键：删除态→删当前（连续删右邻沿 R72）；普通态→开详情。
     * 触摸路＝dispatchTouchEvent 同游标计数＋card 双 listener 同手势闸（:376/:391 区域）；
     * 800ms 防抖保留＝附加层非唯一防线。BACK 退态/推荐态 mDeletable=false 长按吞掌不进态（R78 §5 沿）。
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (mUnbound || mItems.isEmpty()) return super.dispatchKeyEvent(e);
        int kcode = e.getKeyCode();
        boolean selectKey = kcode == KeyEvent.KEYCODE_DPAD_CENTER || kcode == KeyEvent.KEYCODE_ENTER
                || kcode == KeyEvent.KEYCODE_NUMPAD_ENTER;
        if (selectKey && mStripFocused && mListener != null) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                if (e.getRepeatCount() > 0) return true;          // autorepeat＝同一手势，不另起窗
                mGestureId++;
                mCenterPending = true;
                if (e.isLongPress()) {                            // 注入/系统长按旗标：DOWN 即入态
                    enterDeleteGesture(mGestureId);
                    return true;
                }
                mHandler.removeMessages(WHAT_LONGPRESS);
                mHandler.sendMessageDelayed(mHandler.obtainMessage(WHAT_LONGPRESS, mGestureId, 0),
                        ViewConfiguration.getLongPressTimeout());
                return true;                                      // DOWN 接管＝框架不再合成长按/单击
            }
            if (e.getAction() == KeyEvent.ACTION_UP) {
                mHandler.removeMessages(WHAT_LONGPRESS);
                boolean wasPending = mCenterPending;
                mCenterPending = false;
                if (!wasPending) return true;                     // 孤儿 UP＝吞（同键连发残留不产生动作）
                if (mDeleteEnterGesture == mGestureId) {          // 入态手势的松手＝无条件吞（不论按住时长）
                    Log.d(TAG, "hero key enter-up swallowed page=" + (mIdx + 1) + "/" + mItems.size());
                    return true;
                }
                if (mDeleteMode) {
                    Log.d(TAG, "hero delete enter page=" + (mIdx + 1) + "/" + mItems.size() + " mode=" + mMode);
                    mListener.onHeroDelete(mItems.get(mIdx));     // 独立新按键＝可删（连续删沿保）
                } else {
                    Log.d(TAG, "hero open page=" + (mIdx + 1) + "/" + mItems.size() + " mode=" + mMode);
                    mListener.onHeroOpen(mItems.get(mIdx));       // 独立短按＝开详情
                }
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
        if (e.getAction() != KeyEvent.ACTION_DOWN) {
            return super.dispatchKeyEvent(e);
        }
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK && mDeleteMode) {
            mDeleteMode = false;                          // R62 补充令③：BACK＝退出删除态，不删
            Log.d(TAG, "hero delete off page=" + (mIdx + 1) + "/" + mItems.size());
            applyStripState();
            rearmClock("delete-off");
            return true;
        }
        if (!mStripFocused) return super.dispatchKeyEvent(e);
        int code = e.getKeyCode();
        int cur = mIdx;
        if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (cur < mItems.size() - 1) {
                Log.d(TAG, "hero key right k=" + (cur + 2) + "/" + mItems.size());
                mCards.get(cur + 1).requestFocus();
            } else {
                Log.d(TAG, "hero key edge side=right k=" + (cur + 1) + "/" + mItems.size());  // 行尾吸收不逃逸
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (cur > 0) {
                Log.d(TAG, "hero key left k=" + cur + "/" + mItems.size());
                mCards.get(cur - 1).requestFocus();
            } else {
                Log.d(TAG, "hero key edge side=left k=1/" + mItems.size());                   // 行首吸收
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_DOWN) return hopDown();
        if (code == KeyEvent.KEYCODE_DPAD_UP) return hopUp();
        return super.dispatchKeyEvent(e);
    }

    /**
     * R62 两级 DOWN 之一（**A 更正令 round68①：B14 上下滚动口径正确＝本段逐字回退 beta14 行为，
     * 方案 C 重构撤销**）：行内 DOWN＝只把焦点移到**首屏已完整露出**的收藏/推荐行首卡
     * （整卡可见判据：顶不出屏、底不出屏）；不满足＝吸收——绝不竖向滚动、不顶出轮播区。
     */
    private boolean hopDown() {
        View focused = findFocus();
        View hop = focused == null ? null : focused.focusSearch(View.FOCUS_DOWN);
        if (hop != null && isFullyVisible(hop)) {
            Log.d(TAG, "hero down hop page=" + (mIdx + 1) + "/" + mItems.size()
                    + " target=" + hop.getClass().getSimpleName());
            hop.requestFocus();
            return true;
        }
        Log.d(TAG, "hero down blocked page=" + (mIdx + 1) + "/" + mItems.size()
                + " hop=" + (hop == null ? "none" : "clip"));
        return true;      // 吸收＝行内 DOWN 永不交列表滚动
    }

    private boolean isFullyVisible(View v) {
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        int sh = getResources().getDisplayMetrics().heightPixels;
        return loc[1] >= 0 && loc[1] + v.getHeight() <= sh;
    }

    /**
     * R68（A 更正令②唯一新增硬要求）：焦点自下方行重入轮播小海报行＝回顶归位——列表平滑滚回
     * position 0（挂载态顶 inset=0 ⇒ hero 顶回到 y=0、整块 600px 完整呈现，不被滚动位置截掉）；
     * 焦点仍在触发卡上（小海报位于 hero 行内 0..600，归位后整行可见＝RV 焦点跟随不再反向卷动）；
     * 仅 offset>0 才滚（首屏态零动作＝B14 既有 DOWN/预览行为完全不受影响）。
     */
    private void scrollSelfToTop() {
        for (View p = this; p != null; ) {
            if (p instanceof RecyclerView) {
                final RecyclerView rv = (RecyclerView) p;
                final int off = rv.computeVerticalScrollOffset();
                // R70（观察项③修）：off>0＝本件归位；off=0＝系统焦点跟随先行归位完成——两种都打账
                // （r69 实测恒走系统先行路＝off 读到 0＝旧实现死分支零账；账＝「重入行时列表偏移」实证）。
                Log.d(TAG, "hero up to top scroll=" + off + (off > 0 ? "" : " already"));
                if (off > 0) {
                    rv.smoothScrollToPosition(0);
                }
                return;
            }
            if (!(p.getParent() instanceof View)) return;
            p = (View) p.getParent();
        }
    }

    /** 行内 UP：可去顶导/上层焦点位则正常移交，无可去＝吸收不乱焦（本件不拦成顶导死区）。 */
    private boolean hopUp() {
        View focused = findFocus();
        View hop = focused == null ? null : focused.focusSearch(View.FOCUS_UP);
        if (hop != null && hop != this && !ancestorOf(this, hop)) {
            Log.d(TAG, "hero up hop page=" + (mIdx + 1) + "/" + mItems.size());
            hop.requestFocus();
            return true;
        }
        return true;
    }

    // ── 生命周期续排（沿 R51 必达不卡死；R62 加行内/删除态闸门） ───

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (mUnbound || mItems.size() < 2) return;
        stopTimers();
        if (visibility == VISIBLE) {
            if (mAnimating) {
                Log.d(TAG, "hero anim reset on visible anim=1 page=" + (mIdx + 1) + "/" + mItems.size());
                mAnimGen++;
                settleAnim();
                mAnimating = false;
            }
            if (!mStripFocused) rearmClock("visible");
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        assertClipPassThrough();   // R95（N4）：回收再挂载后复位未知裁剪（幂等）
        if (mUnbound || mItems.size() < 2) return;
        stopTimers();
        if (mAnimating) {
            Log.d(TAG, "hero anim reset on attach anim=1 page=" + (mIdx + 1) + "/" + mItems.size());
            mAnimGen++;
            settleAnim();
            mAnimating = false;
        }
        if (!mStripFocused) rearmClock("attach");
    }

    /** 统一续排＝ready 且行内无焦点非删除态才排 5s 钟＋预取；未就绪一律重排兜底（在途按剩余下限 1s）。 */
    private void rearmClock(String from) {
        if (mReady) {
            mHandler.removeMessages(WHAT_ADVANCE);      // R64：先撤后排＝bind/可见/attach 多路 rearm 不叠表
            mHandler.removeMessages(WHAT_PREFETCH);
            if (!mStripFocused && !mDeleteMode) {
                mHandler.sendEmptyMessageDelayed(WHAT_ADVANCE, STAY_MS);
                mHandler.sendEmptyMessageDelayed(WHAT_PREFETCH, PREFETCH_MS);
            }
        } else {
            long remain = Math.max(1000L, mDeadlineAt - System.currentTimeMillis());
            if (!mFetchInFlight) remain = 1000L;
            mHandler.removeMessages(WHAT_FALLBACK);     // R64：同上，兜底不叠排（叠排＝hits 双倍速清）
            mHandler.sendEmptyMessageDelayed(WHAT_FALLBACK, remain);
        }
        Log.d(TAG, "hero clock from=" + from + " page=" + (mIdx + 1) + "/" + mItems.size()
                + " ready=" + (mReady ? 1 : 0) + " strip=" + (mStripFocused ? 1 : 0)
                + " del=" + (mDeleteMode ? 1 : 0) + " deadlineAt=" + mDeadlineAt);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopTimers();
        mHandler.removeMessages(WHAT_ANIM);   // detach 打断动画＝回调可能不到，清表待 onAttached 复位
    }

    /** R62：行几何单源——宽＝可用宽拉满 EXACTLY（1824 沿验）；高＝home_hero_height 定值（R84③＝306dp=612px）。 */
    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        int h = getResources().getDimensionPixelSize(R.dimen.home_hero_height);
        if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED || w <= 0) {
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
            return;
        }
        super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        if (getMeasuredWidth() != w || getMeasuredHeight() != h) setMeasuredDimension(w, h);
    }

    // ── R58 meta 清洗链（R89 起供 MetaRow 单源调用：genres 短语／国家中文化；
    //    备注过滤 meaningfulRemarks＋appendSep 拼接随 R7 元信息改版退役＝分辨率/源备注项取消，
    //    remarks 仅经 EpisodeOrder.parseNumber 作集数兜底＝随改版修订非放宽） ──

    /**
     * R58：genres 展示清洗——缓存里可为 JSONArray 原文（["科幻","动作","冒险"]）；解析为
     * 「科幻 / 动作 / 冒险」，去括号/引号；畸形 JSON 整段跳过（返回空）；普通串原样沿用。
     */
    static String cleanGenres(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return "";
        if (s.startsWith("[")) {
            StringBuilder out = new StringBuilder();
            try {
                JSONArray a = new JSONArray(s);
                for (int i = 0; i < a.length(); i++) {
                    String g = a.optString(i).trim();
                    if (g.isEmpty() || "null".equals(g)) continue;
                    if (out.length() > 0) out.append(" / ");
                    out.append(g);
                }
            } catch (Exception ignored) {
                return "";
            }
            return out.toString();
        }
        return s.matches("[\\p{Punct}\\s]+") ? "" : s;
    }

    /**
     * R58：area 英文名→中文（仅展示层，不改缓存字段）。多国按 / , 、 | 分段逐个映射，
     * 未知英文名保留原文（不臆造）；空/纯符号段返回空串＝不拼。
     */
    static String cnArea(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (String t : s.split("[/,、|]")) {
            String k = t.trim();
            if (k.isEmpty()) continue;
            if (out.length() > 0) out.append(" / ");
            out.append(areaCn(k));
        }
        return out.toString();
    }

    /** R91（β24 返修·r90 R7 注记）：地区中文映射全量化——TMDB production_countries 英文名全集＋
     *  origin_country alpha-2 码表＋历史别名（key 一律小写；未知保留原文不臆造＝口径沿 R58）。
     *  数据源＝TMDB 官方国家/地区清单静态内置（运行期零请求）；「norway|挪威」类笔误由单测针锁。 */
    private static final java.util.HashMap<String, String> AREA_CN = new java.util.HashMap<>();


    private static final String AREA_CN_PAIRS = "ae|阿联酋;af|阿富汗;al|阿尔巴尼亚;am|亚美尼亚;ao|安哥拉;ar|阿根廷;at|奥地利;au|澳大利亚;az|阿塞拜疆;ba|波黑;bb|巴巴多斯;bd|孟加拉国;be|比利时;bf|布基纳法索;bg|保加利亚;bh|巴林;bn|文莱;bo|玻利维亚;br|巴西;bt|不丹;by|白俄罗斯;bz|伯利兹;ca|加拿大;cd|刚果（金）;cf|中非;cg|刚果（布）;ch|瑞士;ci|科特迪瓦;cl|智利;cm|喀麦隆;cn|中国大陆;co|哥伦比亚;cr|哥斯达黎加;cu|古巴;cy|塞浦路斯;cz|捷克;de|德国;dk|丹麦;do|多米尼加;dz|阿尔及利亚;ec|厄瓜多尔;ee|爱沙尼亚;eg|埃及;es|西班牙;et|埃塞俄比亚;fi|芬兰;fr|法国;ga|加蓬;gb|英国;gd|格林纳达;ge|格鲁吉亚;gh|加纳;gm|冈比亚;gn|几内亚;gq|赤道几内亚;gr|希腊;gt|危地马拉;gw|几内亚比绍;gy|圭亚那;hk|中国香港;hn|洪都拉斯;hr|克罗地亚;ht|海地;hu|匈牙利;id|印度尼西亚;ie|爱尔兰;il|以色列;in|印度;iq|伊拉克;ir|伊朗;is|冰岛;it|意大利;jo|约旦;jp|日本;ke|肯尼亚;kg|吉尔吉斯斯坦;kh|柬埔寨;kr|韩国;kw|科威特;kz|哈萨克斯坦;la|老挝;lb|黎巴嫩;li|列支敦士登;lk|斯里兰卡;lr|利比里亚;ls|莱索托;lt|立陶宛;lu|卢森堡;lv|拉脱维亚;ly|利比亚;ma|摩洛哥;mc|摩纳哥;md|摩尔多瓦;me|黑山;mg|马达加斯加;mk|北马其顿;ml|马里;mm|缅甸;mn|蒙古;mr|毛里塔尼亚;mt|马耳他;mu|毛里求斯;mv|马尔代夫;mw|马拉维;mx|墨西哥;my|马来西亚;mz|莫桑比克;na|纳米比亚;ne|尼日尔;ng|尼日利亚;ni|尼加拉瓜;nl|荷兰;no|挪威;np|尼泊尔;nz|新西兰;om|阿曼;pa|巴拿马;pe|秘鲁;pg|巴布亚新几内亚;ph|菲律宾;pk|巴基斯坦;pl|波兰;pr|波多黎各;ps|巴勒斯坦;pt|葡萄牙;py|巴拉圭;qa|卡塔尔;ro|罗马尼亚;rs|塞尔维亚;ru|俄罗斯;rw|卢旺达;sa|沙特阿拉伯;sd|苏丹;se|瑞典;sg|新加坡;si|斯洛文尼亚;sk|斯洛伐克;sl|塞拉利昂;sn|塞内加尔;so|索马里;sr|苏里南;ss|南苏丹;sy|叙利亚;sz|斯威士兰;td|乍得;tg|多哥;th|泰国;tj|塔吉克斯坦;tm|土库曼斯坦;tn|突尼斯;tr|土耳其;tw|中国台湾;tz|坦桑尼亚;ua|乌克兰;ug|乌干达;us|美国;uy|乌拉圭;uz|乌兹别克斯坦;ve|委内瑞拉;vn|越南;ye|也门;za|南非;zm|赞比亚;zw|津巴布韦;united arab emirates|阿联酋;afghanistan|阿富汗;albania|阿尔巴尼亚;algeria|阿尔及利亚;andorra|安道尔;argentina|阿根廷;armenia|亚美尼亚;australia|澳大利亚;austria|奥地利;azerbaijan|阿塞拜疆;bangladesh|孟加拉国;belarus|白俄罗斯;belgium|比利时;belize|伯利兹;benin|贝宁;bolivia|玻利维亚;bosnia and herzegovina|波黑;botswana|博茨瓦纳;brazil|巴西;bulgaria|保加利亚;burkina faso|布基纳法索;burundi|布隆迪;cambodia|柬埔寨;cameroon|喀麦隆;canada|加拿大;chile|智利;china|中国大陆;mainland china|中国大陆;prc|中国大陆;colombia|哥伦比亚;costa rica|哥斯达黎加;croatia|克罗地亚;cuba|古巴;cyprus|塞浦路斯;czechia|捷克;czech republic|捷克;czechoslovakia|捷克;denmark|丹麦;dominican republic|多米尼加;dr congo|刚果（金）;democratic republic of the congo|刚果（金）;congo|刚果（布）;east timor|东帝汶;timor-leste|东帝汶;ecuador|厄瓜多尔;egypt|埃及;el salvador|萨尔瓦多;equatorial guinea|赤道几内亚;estonia|爱沙尼亚;eswatini|斯威士兰;swaziland|斯威士兰;ethiopia|埃塞俄比亚;fiji|斐济;finland|芬兰;france|法国;georgia|格鲁吉亚;germany|德国;ghana|加纳;greece|希腊;greenland|格陵兰;guatemala|危地马拉;guyana|圭亚那;haiti|海地;honduras|洪都拉斯;hungary|匈牙利;iceland|冰岛;india|印度;indonesia|印度尼西亚;iran|伊朗;iraq|伊拉克;ireland|爱尔兰;israel|以色列;italy|意大利;ivory coast|科特迪瓦;jamaica|牙买加;japan|日本;jordan|约旦;kazakhstan|哈萨克斯坦;kenya|肯尼亚;kosovo|科索沃;kuwait|科威特;kyrgyzstan|吉尔吉斯斯坦;laos|老挝;latvia|拉脱维亚;lebanon|黎巴嫩;libya|利比亚;lithuania|立陶宛;luxembourg|卢森堡;madagascar|马达加斯加;malawi|马拉维;malaysia|马来西亚;mali|马里;malta|马耳他;mauritania|毛里塔尼亚;mexico|墨西哥;mongolia|蒙古;montenegro|黑山;morocco|摩洛哥;mozambique|莫桑比克;myanmar|缅甸;namibia|纳米比亚;nepal|尼泊尔;netherlands|荷兰;new zealand|新西兰;nicaragua|尼加拉瓜;niger|尼日尔;nigeria|尼日利亚;north korea|朝鲜;democratic people's republic of korea|朝鲜;north macedonia|北马其顿;republic of macedonia|北马其顿;macedonia|北马其顿;norway|挪威;oman|阿曼;pakistan|巴基斯坦;palau|帕劳;palestine|巴勒斯坦;state of palestine|巴勒斯坦;panama|巴拿马;paraguay|巴拉圭;peru|秘鲁;philippines|菲律宾;poland|波兰;portugal|葡萄牙;puerto rico|波多黎各;qatar|卡塔尔;romania|罗马尼亚;russia|俄罗斯;russian federation|俄罗斯;rwanda|卢旺达;saudi arabia|沙特阿拉伯;senegal|塞内加尔;serbia|塞尔维亚;sierra leone|塞拉利昂;singapore|新加坡;slovakia|斯洛伐克;slovenia|斯洛文尼亚;somalia|索马里;south africa|南非;south korea|韩国;republic of korea|韩国;korea|韩国;south sudan|南苏丹;spain|西班牙;sri lanka|斯里兰卡;sudan|苏丹;suriname|苏里南;sweden|瑞典;switzerland|瑞士;syria|叙利亚;syrian arab republic|叙利亚;tajikistan|塔吉克斯坦;tanzania|坦桑尼亚;united republic of tanzania|坦桑尼亚;thailand|泰国;togo|多哥;trinidad and tobago|特立尼达和多巴哥;tunisia|突尼斯;turkey|土耳其;türkiye|土耳其;turkmenistan|土库曼斯坦;uganda|乌干达;ukraine|乌克兰;united kingdom|英国;great britain|英国;england|英国;united states|美国;usa|美国;u.s.a.|美国;united states of america|美国;u.s.s.r.|俄罗斯;soviet union|俄罗斯;uruguay|乌拉圭;uzbekistan|乌兹别克斯坦;venezuela|委内瑞拉;bolivarian republic of venezuela|委内瑞拉;vietnam|越南;viet nam|越南;yemen|也门;zambia|赞比亚;zimbabwe|津巴布韦;hong kong|中国香港;hong kong sar|中国香港;taiwan|中国台湾;taiwan, china|中国台湾;macau|中国澳门;china, hong kong|中国香港";

    static {
        for (String pair : AREA_CN_PAIRS.split(";")) {
            int bar = pair.indexOf('|');
            if (bar > 0) AREA_CN.put(pair.substring(0, bar), pair.substring(bar + 1));
        }
    }


    private static String areaCn(String name) {
        String v = AREA_CN.get(name.toLowerCase(java.util.Locale.ROOT).trim());
        return v == null ? name : v;
    }


    /**
     * Glide 收口（内聚于本类，不为轮播新开公共 API）：所有入图统一 override 降采样＋成功/失败回调
     * （失败也回调，喂给 ready 语义）；只经 ImgUtil.getUrl 既有鉴权头解析，不调任何发现函数——
     * 图片 CDN 资源载入≠榜单 API（首页零 TMDB/豆瓣 API 断言见链 §30）。
     */
    static final class GlideLoad {

        interface Done {
            void onDone(boolean success);
        }

        /** R93（手测⑤·R3 根治）：与 ImgUtil.PIC_TIMEOUT_MS 同值的有界收敛（挂起 URL 双回调皆不至）。 */
        private static final long LOAD_TIMEOUT_MS = 7000L;

        static void into(ImageView view, String url, int w, int h, @Nullable Done done) {
            into(view, url, w, h, null, done);
        }

        /**
         * R93（手测⑤＝r92 R3 FAIL 根因修）：旧直发路零账——9978 dnsPic 类挂起 URL 既不 success 也
         * 不 fail＝轮播竖/横卡纯黑无色块（7s 狗只装 ImgUtil.load，本路未武装）。现统一装狗：
         * 超时＝imgFail err=no-exception 账（与主 load 同形态可辨）＋text 非空落首字母色块（非纯黑）
         * ＋done(false) 喂降级链；成功/失败双回调与狗互斥幂等（settled 单闸）；tag＝本笔 url 防串位，
         * 重绑即作废。text=null（大图/Logo 路）＝不落色块，由调用侧既有降级链兜底。
         */
        static void into(final ImageView view, final String url, int w, int h,
                         @Nullable String text, @Nullable Done done) {
            // R105（round105-A1 同源闸）：同 URL 重绑且视图已持真图＝幂等跳过（不重发不装狗，
            // 同步补 done(true) 喂调用侧 ready 语义）——strip 删除态重保留 sameMode 重建全卡重载，
            // 低端机解码排队>7s＝狗批量误判落色块；ImgUtil.load 同闸（round105-A1）。
            if (url != null && url.equals(view.getTag())
                    && view.getDrawable() instanceof android.graphics.drawable.BitmapDrawable
                    && !((android.graphics.drawable.BitmapDrawable) view.getDrawable()).getBitmap().isRecycled()) {
                if (done != null) done.onDone(true);
                return;
            }
            final boolean[] settled = new boolean[1];
            final Runnable[] wd = new Runnable[1];
            view.setTag(url);
            // R103（round103-1）：bind-0s 早块删除＝与 ImgUtil.load 同步换代——不覆盖已有/已缓存真图、
            // 不先闪色块；r93 超时收敛色块（下方 wd，＝本内联链无找回级时的末级收口）沿保。
            wd[0] = () -> {
                if (settled[0]) return;
                if (!url.equals(view.getTag())) return;        // 已换绑＝旧请求作废（新绑自带新狗）
                settled[0] = true;
                PicLog.imgFail(url, text == null ? "" : text, null, true);
                if (text != null && !text.isEmpty()) ImgUtil.textBlock(text, view);
                if (done != null) done.onDone(false);
            };
            view.postDelayed(wd[0], LOAD_TIMEOUT_MS);
            try {
                Glide.with(view).load(ImgUtil.getUrl(url)).override(w, h)
                        .listener(new RequestListener<Drawable>() {
                            @Override
                            public boolean onLoadFailed(@Nullable GlideException e, Object m, Target<Drawable> t, boolean f) {
                                if (settled[0]) return false;
                                settled[0] = true;
                                view.removeCallbacks(wd[0]);
                                if (done != null) done.onDone(false);
                                return false;
                            }

                            @Override
                            public boolean onResourceReady(Drawable resource, Object m, Target<Drawable> t, DataSource s, boolean f) {
                                if (!settled[0]) {             // 狗已先行收敛＝不再补回调（迟到图照常上屏）
                                    settled[0] = true;
                                    view.removeCallbacks(wd[0]);
                                    if (done != null) done.onDone(true);
                                }
                                return false;
                            }
                        }).into(view);
            } catch (Exception e) {
                if (!settled[0]) {
                    settled[0] = true;
                    view.removeCallbacks(wd[0]);
                    if (done != null) done.onDone(false);
                }
            }
        }

        static void preload(Context context, String url, int w, int h) {
            try {
                Glide.with(context).load(ImgUtil.getUrl(url)).override(w, h).preload();
            } catch (Exception ignored) {
            }
        }
    }

    /** 供静态审计/探针取参：轮播时序常量（无行为）。 */
    public static long[] timingForProbe() {
        return new long[]{STAY_MS, DEADLINE_MS, PREFETCH_MS, ANIM_MS};
    }
}
