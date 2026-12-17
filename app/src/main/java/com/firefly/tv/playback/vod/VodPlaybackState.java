package com.firefly.tv.playback.vod;

import androidx.annotation.Nullable;
import androidx.media3.common.MediaMetadata;

import com.firefly.tv.bean.Episode;
import com.firefly.tv.bean.Flag;
import com.firefly.tv.bean.History;
import com.firefly.tv.bean.Result;
import com.firefly.tv.bean.Vod;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class VodPlaybackState {

    private final Set<String> failedIds;
    private final List<Vod> sources;
    private final List<Flag> flags;
    private VodPlayRequest pendingRequest;
    private VodPlayRequest playingRequest;
    private VodPlayRequest explicitRequest;
    private boolean explicitRequestCaptured;
    // β11 R1c ＋ β13 L-β11-1：语义＝「本次详情恢复在途」（不是「从未成功恢复过」）。
    // 进详情／换源置 false，detailLoaded 跑完或 detailEmpty 结局（结果为空／失败）置 true；
    // 这样恢复在途期间线路行回调不动状态，而结果为空的会话不会永久把后续手动换线路挡成静默无反应。
    private boolean detailRestored;
    // β11 R2：上一次已弹起播提示的集身份（线路名＋URL），用于「同一集只提示一次」。
    private String readyAnnouncedKey = "";
    private MediaMetadata playbackMetadata;
    private VodPlayRequest preloadRequest;
    private Result preloadResult;
    private Result quality;
    private History history;
    private String detailKey;
    private String detailId;
    private String searchKeyword;
    private int qualityPosition;
    private int sourceFallbackCount;
    private boolean selectFirstSource;
    private boolean autoFallback;
    private boolean useParse;

    public VodPlaybackState() {
        this.failedIds = new HashSet<>();
        this.sources = new ArrayList<>();
        this.flags = new ArrayList<>();
        this.quality = Result.empty();
        this.detailKey = "";
        this.detailId = "";
        this.searchKeyword = "";
    }

    public void reset() {
        failedIds.clear();
        sources.clear();
        flags.clear();
        clearPlayRequest();
        explicitRequest = null;
        explicitRequestCaptured = false;
        detailRestored = false;
        readyAnnouncedKey = "";
        playbackMetadata = null;
        clearPreload();
        quality = Result.empty();
        history = null;
        detailKey = "";
        detailId = "";
        searchKeyword = "";
        qualityPosition = 0;
        sourceFallbackCount = 0;
        selectFirstSource = false;
        autoFallback = false;
        useParse = false;
    }

    void addFailedId(String id) {
        if (id != null && !id.isEmpty()) failedIds.add(id);
    }

    boolean hasFailedId(String id) {
        return id != null && failedIds.contains(id);
    }

    List<Vod> getSources() {
        return sources;
    }

    void setSources(List<Vod> items) {
        sources.clear();
        sources.addAll(items);
    }

    Vod removeFirstSource() {
        return sources.remove(0);
    }

    boolean hasSources() {
        return !sources.isEmpty();
    }

    List<Flag> getFlags() {
        return flags;
    }

    void setFlags(List<Flag> items) {
        flags.clear();
        flags.addAll(items);
    }

    boolean hasFlags() {
        return !flags.isEmpty();
    }

    /**
     * β13 C-1：换源时丢弃<b>旧源</b>线路列表（只清 {@code flags}，history／quality／preload 等一律不动）。
     * <p>新站点详情为空时，旧源的线路行会一直挂在页面上；配合 β13 已释放的 R1c 闸，TV 播放页「焦点即触发」
     * 会真切到旧线路，用<b>新站点 key ＋ 旧源 URL</b> 发请求并写历史。清空后 {@code selectFlag}／{@code selectEpisode}
     * 等入口全部落在 {@code hasFlags()} 早退，窗口内无从构造这种错配请求。
     */
    void clearFlags() {
        flags.clear();
    }

    int getFlagPosition() {
        for (int i = 0; i < flags.size(); i++) if (flags.get(i).isSelected()) return i;
        return 0;
    }

    Flag getFlag() {
        return flags.get(getFlagPosition());
    }

    Episode getEpisode() {
        Flag flag = getFlag();
        int position = flag.getPosition();
        if (position < 0 || position >= flag.getEpisodes().size()) return null;
        Episode episode = flag.getEpisodes().get(position);
        return episode.isSelected() ? episode : null;
    }

    boolean hasEpisode() {
        return hasFlags() && !getFlag().getEpisodes().isEmpty() && getEpisode() != null;
    }

    Result getQuality() {
        return quality;
    }

    void setQuality(Result quality) {
        this.quality = quality;
    }

    int getQualityPosition() {
        return qualityPosition;
    }

    void setQualityPosition(int qualityPosition) {
        this.qualityPosition = qualityPosition;
    }

    boolean consumeSourceFallbackCandidate() {
        if (sourceFallbackCount >= 3) return false;
        sourceFallbackCount++;
        return true;
    }

    History getHistory() {
        return history;
    }

    void setHistory(History history) {
        this.history = history;
    }

    boolean isDetailRequested(String key, String id) {
        return detailKey.equals(key) && detailId.equals(id);
    }

    void setDetailRequest(String key, String id) {
        detailKey = key == null ? "" : key;
        detailId = id == null ? "" : id;
    }

    VodPlayRequest getPendingRequest() {
        return pendingRequest;
    }

    void setPendingRequest(VodPlayRequest pendingRequest) {
        this.pendingRequest = pendingRequest;
        this.playingRequest = null;
    }

    VodPlayRequest getPlayingRequest() {
        return playingRequest;
    }

    void setPlayingRequest(VodPlayRequest playingRequest) {
        this.playingRequest = playingRequest;
        this.pendingRequest = null;
    }

    boolean isExplicitRequestCaptured() {
        return explicitRequestCaptured;
    }

    /** β11 R1c：详情首次恢复是否已完成。 */
    boolean isDetailRestored() {
        return detailRestored;
    }

    void setDetailRestored(boolean detailRestored) {
        this.detailRestored = detailRestored;
    }

    /** β11 R2：上一次已弹起播提示的集身份（线路名＋URL）；空串＝本会话还没弹过。 */
    String getReadyAnnouncedKey() {
        return readyAnnouncedKey;
    }

    void setReadyAnnouncedKey(String readyAnnouncedKey) {
        this.readyAnnouncedKey = readyAnnouncedKey == null ? "" : readyAnnouncedKey;
    }

    void captureExplicitRequestOnce(VodPlayRequest request) {
        if (explicitRequestCaptured) return;
        explicitRequestCaptured = true;
        explicitRequest = request;
    }

    VodPlayRequest consumeExplicitRequest() {
        VodPlayRequest request = explicitRequest;
        explicitRequest = null;
        return request;
    }

    @Nullable
    VodPlayRequest getActiveRequest() {
        return pendingRequest != null ? pendingRequest : playingRequest;
    }

    void clearPlayRequest() {
        pendingRequest = null;
        playingRequest = null;
    }

    @Nullable
    VodPlayRequest getPreloadRequest() {
        return preloadRequest;
    }

    @Nullable
    Result getPreloadResult() {
        return preloadResult;
    }

    void beginPreload(VodPlayRequest request) {
        preloadRequest = request;
        preloadResult = null;
    }

    void completePreload(Result result) {
        preloadResult = result;
    }

    @Nullable
    Result consumePreload(String key, Flag flag, Episode episode) {
        if (preloadRequest == null || preloadResult == null || !preloadRequest.matches(key, flag, episode)) return null;
        Result result = preloadResult;
        clearPreload();
        return result;
    }

    void clearPreload() {
        preloadRequest = null;
        preloadResult = null;
    }

    @Nullable
    MediaMetadata getPlaybackMetadata() {
        return playbackMetadata;
    }

    void setPlaybackMetadata(MediaMetadata playbackMetadata) {
        this.playbackMetadata = playbackMetadata;
    }

    boolean isSelectFirstSource() {
        return selectFirstSource;
    }

    void setSelectFirstSource(boolean selectFirstSource) {
        this.selectFirstSource = selectFirstSource;
    }

    boolean isAutoFallback() {
        return autoFallback;
    }

    void setAutoFallback(boolean autoFallback) {
        this.autoFallback = autoFallback;
    }

    boolean isUseParse() {
        return useParse;
    }

    void setUseParse(boolean useParse) {
        this.useParse = useParse;
    }

    String getSearchKeyword() {
        return searchKeyword == null ? "" : searchKeyword;
    }

    void setSearchKeyword(String searchKeyword) {
        this.searchKeyword = searchKeyword == null ? "" : searchKeyword;
    }
}
