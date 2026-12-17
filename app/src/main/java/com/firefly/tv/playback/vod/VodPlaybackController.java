package com.firefly.tv.playback.vod;

import androidx.media3.common.C;
import androidx.media3.common.MediaMetadata;

import com.firefly.tv.R;
import com.firefly.tv.api.config.VodConfig;
import com.firefly.tv.bean.DetailLog;
import com.firefly.tv.bean.Episode;
import com.firefly.tv.bean.EpisodeOrder;
import com.firefly.tv.bean.Flag;
import com.firefly.tv.bean.History;
import com.firefly.tv.bean.Keep;
import com.firefly.tv.bean.Parse;
import com.firefly.tv.bean.Result;
import com.firefly.tv.bean.Vod;
import com.firefly.tv.playback.PlaybackResult;
import com.firefly.tv.utils.ResUtil;

import java.util.List;

public class VodPlaybackController {

    private static final String PUSH_PREFIX = "push://";
    private static final String SEARCH_PREFIX = "msearch:";

    private final VodPlaybackHost host;
    private final VodPlaybackState state;
    private final VodHistoryPolicy historyPolicy;
    private final VodFallbackPolicy fallbackPolicy;
    private History lastHistory;

    public VodPlaybackController(VodPlaybackHost host, VodPlaybackState state) {
        this.host = host;
        this.state = state;
        this.historyPolicy = new VodHistoryPolicy();
        this.fallbackPolicy = new VodFallbackPolicy(this, state, host);
    }

    public void reset() {
        clearPreload();
        state.reset();
        fallbackPolicy.reset();
    }

    public void checkId() {
        String id = resolveVodId();
        if (id.isEmpty() || id.startsWith(SEARCH_PREFIX)) detailEmpty(false);
        else if (!state.isDetailRequested(host.getVodKey(), id)) requestDetail();
    }

    private String resolveVodId() {
        String id = host.getVodId();
        if (!id.startsWith(PUSH_PREFIX)) return id;
        host.usePushId(id.substring(PUSH_PREFIX.length()));
        return host.getVodId();
    }

    public void requestDetail() {
        String key = host.getVodKey();
        String id = host.getVodId();
        state.setDetailRequest(key, id);
        state.setDetailRestored(false);   // β11 R1c ＋ β13 L-β11-1：新一次详情解析开始 ⇒ 进入「在途」，detailLoaded／detailEmpty 任一结局即出在途
        host.requestDetail(key, id);
    }

    public void onDetailResult(VodDetailResult detail) {
        if (detail == null || !detail.matches(host.getVodKey(), host.getVodId())) return;
        Result result = detail.result();
        if (result.getList().isEmpty()) detailEmpty(result.hasMsg());
        else detailLoaded(result.getVod());
        host.showDetailMessage(result.getMsg());
    }

    public void updateVod(Vod item) {
        History history = state.getHistory();
        replaceVodId(history, item.getId());
        mergeFlags(item.getFlags());
        updateHistory(history, item);
        host.renderVodUpdate(item);
        publishActivePlaybackMetadata();
    }

    private void updateHistory(History history, Vod item) {
        String pic = item.getPic();
        String name = item.getName();
        boolean hasPic = !pic.isEmpty();
        boolean hasName = !name.isEmpty();
        // T-150（拍板 48）：图片与播放地址**解耦**——原实现只要新详情带图就无条件覆盖 History.vodPic，
        // 而 History.vodPic 是首页"继续观看"/历史/收藏/DLNA 元数据共用的持久字段，网盘类源详情返回
        // "网盘 LOGO"时就把正常海报冲掉了。改为**仅补空**（与 Vod.checkPic 同语义）：已有图=锁定图优先。
        if (hasPic && history.getVodPic().isEmpty()) {
            history.setVodPic(pic);
            DetailLog.picSet(pic);
        } else if (hasPic) {
            DetailLog.picSkip("same", pic);
        } else {
            DetailLog.picSkip("empty", pic);
        }
        if (hasName) history.setVodName(name);
        if (hasName || hasPic) historyPolicy.saveCurrent(history);
    }

    private void publishActivePlaybackMetadata() {
        Episode episode = findEpisode(state.getActiveRequest());
        if (episode != null) publishPlaybackMetadata(episode);
    }

    private void replaceVodId(History history, String id) {
        if (id.isEmpty() || id.equals(host.getVodId())) return;
        String oldKey = host.getHistoryKey();
        host.setVodId(id);
        String newKey = host.getHistoryKey();
        history.replace(newKey);
        Keep.replace(oldKey, newKey);
    }

    public void onPlaybackResult(PlaybackResult<VodPlayRequest> playback) {
        if (playback == null || cannotApply(playback)) return;
        applyPlaybackResult(playback.result(), playback.request());
    }

    private void applyPlaybackResult(Result result, VodPlayRequest request) {
        Episode episode = findEpisode(request);
        if (episode == null) return;
        applyPlaybackState(result, request);
        renderPlaybackResult(result);
        updatePlaybackPosition(result);
        host.loadDanmaku(result, state.getHistory(), episode);
        startPlayback(result, startPositionMs(), episode);
        updatePreload(result);
    }

    private void applyPlaybackState(Result result, VodPlayRequest request) {
        state.setQuality(result);
        state.setPlayingRequest(request);
        state.setUseParse(result.isUseParse());
        result.getUrl().set(state.getQualityPosition());
    }

    private void renderPlaybackResult(Result result) {
        host.renderUseParse(state.isUseParse());
        host.renderQuality(result, result.getUrl().isMulti());
        if (result.hasDesc()) host.renderDescription(result.getDesc());
        if (result.hasArtwork()) host.renderArtwork(result.getArtwork());
    }

    private void updatePlaybackPosition(Result result) {
        if (result.hasPosition()) state.getHistory().setPosition(result.getPosition());
    }

    private void updatePreload(Result result) {
        if (result.needParse() || state.isUseParse()) clearPreload();
        else preloadNextEpisode();
    }

    private void startPlayback(Result result, long startPositionMs, Episode episode) {
        MediaMetadata metadata = publishPlaybackMetadata(episode);
        host.startPlayback(result, state.isUseParse(), startPositionMs, metadata);
    }

    public void onSearchResult(Result result) {
        fallbackPolicy.onSearchResult(result);
    }

    public void selectFlag(Flag item) {
        selectFlag(item, false);
    }

    /** β11 R1d：自动兜底换线路（{@code VodFallbackPolicy}）。允许落首集，但必须提示，且不得把首集写成用户选中的历史。 */
    public void selectFlagForFallback(Flag item) {
        selectFlag(item, true);
    }

    private void selectFlag(Flag item, boolean auto) {
        if (!state.hasFlags()) return;
        Flag selected = resolveFlag(item);
        if (selected == null || selected.isSelected()) return;
        if (selected.getEpisodes().isEmpty()) {
            host.showEpisodeResolutionError();
            return;
        }
        // β11 R1c：详情恢复**在途**时，线路行回调不得改写历史／切集／起播；该阶段也不得以 from == null 调 inherit。
        // β13 L-β11-1：在途区间＝requestDetail 起，到 detailLoaded（恢复跑完）或 detailEmpty（结果为空／失败已终结）为止，
        // 因此换源后详情为空不再永久卡在这道闸上。本闸命中仍**只打日志不弹提示**是有意的：
        // 线路行首次渲染的回调会落在这里，弹提示会变成进场误报。
        if (!auto && !state.isDetailRestored()) {
            DetailLog.episodeResolution("line_switch_blocked", state.getEpisode(), null,
                    EpisodeOrder.MatchResult.miss("detail_not_restored"), "", "", -1, -1);
            return;
        }
        Episode from = state.getEpisode();
        // β11 R1c：任何路径都不得以 from == null 调 inherit（inherit 内部本就返回 from_episode_missing，这里直接不调）。
        EpisodeOrder.MatchResult match = from == null ? EpisodeOrder.MatchResult.miss("from_episode_missing")
                : EpisodeOrder.inherit(from, selected.getEpisodes());
        boolean inherited = match.found();
        // β12 P1：只有手动路径「切线不选集」；自动兜底（auto）保持 β11 口径——落首集、写历史、起播。
        if (!inherited && !auto) {
            DetailLog.episodeResolution("line_switch_rejected", from, null, match, from == null ? "" : from.getUrl(), "",
                    from == null ? -1 : from.getNumber(), -1);
            switchLineWithoutEpisode(selected);
            host.showDetailMessage(missingInLineMessage(from));
            return;
        }
        if (!inherited) {
            match = EpisodeOrder.selectedOrFirst(selected.getEpisodes());
            if (!match.found()) {
                host.showEpisodeResolutionError();
                return;
            }
            host.showDetailMessage(ResUtil.getString(R.string.error_episode_line_fallback));
        }
        Episode target = match.episode();
        saveCurrentHistory();
        clearPreload();
        for (Flag flag : state.getFlags()) flag.setSelected(selected);
        for (Flag flag : state.getFlags()) flag.toggle(flag == selected, target);
        // β11 R1d：自动兜底落首集时不得把首集写成「用户选中」的历史；继承成功才照旧写。
        if (inherited) historyPolicy.updateEpisode(state.getHistory(), selected, target);
        host.renderFlagSelection(selected);
        host.renderEpisodes(selected.getEpisodes());
        host.renderEpisodeSelection(target);
        host.renderQualityVisible(false);
        DetailLog.episodeResolution("line_switch", from, target, match, from == null ? "" : from.getUrl(),
                target.getUrl(), from == null ? -1 : from.getNumber(), target.getNumber());
        announceEpisodeReady(selected, target);
        playEpisode(target);
    }

    /**
     * β12 P1：继承失败时只把「当前线路」切到用户点的那条 —— 新线路全部集不置选中、历史位归 -1，
     * 因此 {@link VodPlaybackState#getEpisode()} 为 null（不写历史、不起播），但选集列表已可点。
     * 其余线路的选中集保持原样，回切时仍能看到正在播的那一集。
     */
    private void switchLineWithoutEpisode(Flag selected) {
        for (Flag flag : state.getFlags()) flag.setSelected(selected);
        selected.setPosition(-1);
        for (Episode episode : selected.getEpisodes()) episode.setSelected(false);
        host.renderFlagSelection(selected);
        host.renderEpisodes(selected.getEpisodes());
    }

    /** β11 R1a/R1b＋β12 P3：换线路继承失败提示。无当前集／有当前集但集号解析不出／有集号但新线路无此集，三种文案。 */
    private String missingInLineMessage(Episode from) {
        if (from == null) return ResUtil.getString(R.string.detail_select_episode_first);
        int number = from.getNumber();
        return number > 0 ? ResUtil.getString(R.string.error_episode_missing_in_line, number)
                : ResUtil.getString(R.string.error_episode_unmatched_in_line);
    }

    /** β11 R2：起播提示统一出口——全屏才弹，同一集（线路名＋URL）只弹一次。 */
    private void announceEpisodeReady(Flag flag, Episode episode) {
        if (flag == null || episode == null || !host.isFullscreenForPlayback()) return;
        String key = flag.getFlag() + "|" + episode.getUrl();
        if (key.equals(state.getReadyAnnouncedKey())) return;
        state.setReadyAnnouncedKey(key);
        host.showEpisodeReady(episode);
    }

    public void selectEpisode(Episode item) {
        if (!state.hasFlags() || item == null) return;
        Flag selected = state.getFlag();
        Episode target = findEpisode(selected, VodPlayRequest.create(host.getVodKey(), selected, item));
        if (target == null) {
            DetailLog.episodeResolution("click_rejected", item, null, EpisodeOrder.MatchResult.miss("not_in_selected_flag"),
                    item.getUrl(), "", -1, item.getNumber());
            host.showEpisodeResolutionError();
            return;
        }
        saveCurrentHistory();
        for (Flag flag : state.getFlags()) flag.toggle(flag == selected, target);
        historyPolicy.updateEpisode(state.getHistory(), selected, target);
        host.renderEpisodeSelection(target);
        announceEpisodeReady(selected, target);
        DetailLog.episodeResolution("click", item, target, EpisodeOrder.MatchResult.hit(target, "url", false, ""),
                item.getUrl(), target.getUrl(), -1, target.getNumber());
        playEpisode(target);
    }

    private void playEpisode(Episode item) {
        Result result = state.consumePreload(host.getVodKey(), state.getFlag(), item);
        if (result == null) {
            clearPreload();
            host.stopPlaybackForRefresh();
            requestSelectedEpisode();
        } else {
            host.stopPlaybackForRefresh();
            applyPlaybackResult(result, VodPlayRequest.create(host.getVodKey(), state.getFlag(), item));
        }
    }

    public void selectQuality(Result result) {
        if (!state.hasEpisode()) return;
        state.setQuality(result);
        state.setQualityPosition(result.getUrl().getPosition());
        clearPreload();
        startPlayback(result, host.getPlayerPosition(), state.getEpisode());
        preloadNextEpisode();
    }

    public void selectParse(Parse item) {
        VodConfig.get().setParse(item);
        refresh();
    }

    private void mergeFlags(List<Flag> items) {
        if (items.isEmpty()) return;
        if (state.hasFlags()) {
            Flag activated = state.getFlag();
            for (Flag item : items) mergeFlag(activated, item);
            host.renderFlags(state.getFlags());
        } else {
            state.setFlags(items);
            host.renderFlags(state.getFlags());
        }
    }

    public void selectSource(Vod item) {
        switchSource(item, false);
    }

    void fallbackSource(Vod item) {
        switchSource(item, true);
    }

    private void switchSource(Vod item, boolean autoFallback) {
        state.setAutoFallback(autoFallback);
        // β13 C-1：saveCurrentHistory 必须在清 flags 之前——旧源进度要按旧源线路／选集身份落库，反过来就存成空。
        saveCurrentHistory();
        clearPreload();
        state.clearPlayRequest();
        // β13 C-1：旧源线路列表到此为止。不清的话新源详情为空／三次自动兜底耗尽后页面仍留着旧源线路行，
        // 而 β13 已在 detailEmpty 释放 R1c 闸，TV 线路行「焦点即触发」会切到旧线路并用「新 key＋旧 URL」请求、写历史。
        // renderFlags 两端都是重置语义（FlagAdapter.addAll 先 clear 再 addAll＋notify；TV 空列表 GONE 整行，
        // 手机 <2 GONE 整组），清空后线路行无可点项；新源详情正常时 applyDetail 会重新 setFlags＋renderFlags。
        state.clearFlags();
        host.renderFlags(state.getFlags());
        host.prepareSource(item);
        requestDetail();
    }

    public void search(String keyword) {
        fallbackPolicy.search(keyword, false);
    }

    public void manualSwitchSource() {
        fallbackPolicy.manualSwitchSource();
    }

    public void playbackError(String msg) {
        clearPreload();
        host.resetPlaybackForError(msg);
        if (!host.isPerformanceFallbackEnabled()) fallbackPolicy.playbackError();
        else if (host.isSiteChangeable() && consumeAutoFallbackCandidate()) fallbackPolicy.playbackError(true);
    }

    private boolean consumeAutoFallbackCandidate() {
        return !host.isPerformanceFallbackEnabled() || state.consumeSourceFallbackCandidate();
    }

    private void showAutoFallbackExhausted() {
        host.showDetailMessage(ResUtil.getString(R.string.play_auto_fallback_exhausted));
    }

    public void playbackEnded() {
        nextEpisode(true);
    }

    public void replay() {
        History history = state.getHistory();
        if (history != null) {
            DetailLog.progressReset(history, state.hasFlags() ? state.getFlag() : null,
                    state.hasFlags() ? state.getEpisode() : null, "replay", "user_replay");
            history.setPosition(C.TIME_UNSET);
            history.setDuration(C.TIME_UNSET);
        }
        if (host.isPlayerEmpty()) refresh();
        else host.replay(startPositionMs());
    }

    public void refresh() {
        saveCurrentHistory();
        clearPreload();
        host.stopPlaybackForRefresh();
        restorePlaybackSelection(state.getPlayingRequest());
        requestSelectedEpisode();
    }

    public void onPlaybackServiceReady() {
        syncPlaybackMetadata();
        VodPlayRequest request = state.getPlayingRequest();
        if (request == null || host.hasPlaybackSession()) return;
        restorePlaybackSelection(request);
        requestSelectedEpisode();
    }

    private void syncPlaybackMetadata() {
        MediaMetadata metadata = state.getPlaybackMetadata();
        if (metadata != null) host.renderPlaybackMetadata(metadata);
    }

    private void requestSelectedEpisode() {
        if (state.hasEpisode()) requestPlayer(state.getFlag(), state.getEpisode());
    }

    public void nextEpisode(boolean notify) {
        if (state.getHistory() != null && state.getHistory().isRevPlay()) prevEpisode(notify, true);
        else nextEpisode(notify, false);
    }

    public void prevEpisode(boolean notify) {
        if (state.getHistory() != null && state.getHistory().isRevPlay()) nextEpisode(notify, true);
        else prevEpisode(notify, false);
    }

    private void nextEpisode(boolean notify, boolean reversed) {
        if (!state.hasEpisode()) return;
        Episode item = getRelativeEpisode(1);
        if (!item.isSelected()) selectEpisode(item);
        else if (notify) host.showNoNext(reversed);
    }

    private void prevEpisode(boolean notify, boolean reversed) {
        if (!state.hasEpisode()) return;
        Episode item = getRelativeEpisode(-1);
        if (!item.isSelected()) selectEpisode(item);
        else if (notify) host.showNoPrev(reversed);
    }

    public void reverseEpisode(boolean scroll) {
        reverseEpisode(scroll, false);
    }

    public void reverseEpisode(boolean scroll, boolean refreshPreload) {
        if (!state.hasFlags()) return;
        if (refreshPreload) clearPreload();
        boolean reversed = state.getHistory() != null && state.getHistory().isRevSort();
        Episode current = state.getEpisode();
        for (Flag flag : state.getFlags()) {
            flag.sortEpisodes(reversed);
            EpisodeOrder.OrderResult order = EpisodeOrder.sort(flag.getEpisodes(), false);
            DetailLog.episodeOrder(order.orderMode(), reversed, order.positions());
        }
        if (current != null) {
            Episode resolved = findEpisode(state.getFlag(), VodPlayRequest.create(host.getVodKey(), state.getFlag(), current));
            state.getFlag().setPosition(resolved == null ? -1 : state.getFlag().getEpisodes().indexOf(resolved));
            for (Episode episode : state.getFlag().getEpisodes()) episode.setSelected(episode == resolved);
        }
        host.renderReverseEpisodes(state.getFlag().getEpisodes(), scroll);
        if (refreshPreload) preloadNextEpisode();
    }

    private void saveCurrentHistory() {
        if (state.getPlayingRequest() == null || !host.canTrackPlaybackProgress()) historyPolicy.save(currentHistory());
        else saveHistory(false, System.currentTimeMillis(), host.getPlayerPosition(), host.getPlayerDuration());
    }

    public void saveHistory(boolean exit, long time, long position, long duration) {
        History history = exit ? historyForExit() : currentHistory();
        if (host.isLivePlayback()) historyPolicy.saveVisit(history, exit, time);
        else historyPolicy.saveProgress(history, exit, time, position, duration);
    }

    public void onTimeChanged(long time, long position, long duration) {
        History history = currentHistory();
        historyPolicy.updateProgress(history, time, position, duration);
        if (history != null && history.getEnding() > 0 && history.getEnding() + position >= duration) nextEpisode(false);
    }

    public long startPositionMs() {
        return historyPolicy.startPositionMs(state.getHistory());
    }

    private History currentHistory() {
        History history = state.getHistory();
        if (history != null) lastHistory = history;
        return history;
    }

    private History historyForExit() {
        History history = currentHistory();
        return history == null ? lastHistory : history;
    }

    public void onPreloadResult(PlaybackResult<VodPlayRequest> preload) {
        if (!isPendingPreload(preload)) return;
        applyPreload(preload.request(), preload.result());
    }

    private boolean isPendingPreload(PlaybackResult<VodPlayRequest> preload) {
        return preload != null && isPreloading(preload.request()) && state.getPreloadResult() == null;
    }

    private void applyPreload(VodPlayRequest request, Result result) {
        Episode episode = findEpisode(request);
        if (isPreloadable(request, result, episode)) startPreload(result, episode);
        else clearPreload();
    }

    private void startPreload(Result result, Episode episode) {
        result.getUrl().set(state.getQualityPosition());
        long startPositionMs = getPreloadStartPositionMs(result);
        MediaMetadata metadata = VodPlaybackMedia.metadata(state.getHistory(), episode);
        if (host.preloadPlayback(result, startPositionMs, metadata)) state.completePreload(result);
        else clearPreload();
    }

    public void setOpening(long opening) {
        if (state.getHistory() != null) state.getHistory().setOpening(opening);
    }

    public void setEnding(long ending) {
        if (state.getHistory() != null) state.getHistory().setEnding(ending);
    }

    public void setScale(int scale) {
        if (state.getHistory() != null) state.getHistory().setScale(scale);
    }

    public void setRevSort(boolean revSort) {
        if (state.getHistory() != null) state.getHistory().setRevSort(revSort);
    }

    public void setRevPlay(boolean revPlay) {
        if (state.getHistory() != null) state.getHistory().setRevPlay(revPlay);
    }

    private void detailEmpty(boolean shouldFinish) {
        // β13 L-β11-1：详情结果为空／失败＝本次恢复已经**结束**，「在途」语义到此为止。
        // 不置回 true 的话，换源后详情为空时 detailRestored 永久 false，手动换线路一直被 R1c 闸静默丢弃
        // （只打 line_switch_blocked，界面无任何反馈）。置位后按正常链走：继承成功照旧切集起播；
        // 继承失败按 β12 P1 切线路＋渲染新线路选集＋提示手动选择；auto 兜底不受该闸影响，行为不变。
        state.setDetailRestored(true);
        if (host.isFromCollect() || shouldFinish) host.finishVod();
        else showDetailFallback();
    }

    private void showDetailFallback() {
        String name = host.getVodName();
        if (name.isEmpty()) host.renderEmptyDetail();
        else fallbackDetail(name);
    }

    private void fallbackDetail(String name) {
        host.renderFallbackName(name);
        host.onDetailFallbackScheduled();
        if (consumeAutoFallbackCandidate()) fallbackPolicy.emptyDetail();
        else showAutoFallbackExhausted();
    }

    private void detailLoaded(Vod item) {
        state.setDetailRestored(false);   // β11 R1c：本次恢复完成前，线路行回调不得改状态
        VodPlayRequest selectionRequest = state.getActiveRequest();
        if (selectionRequest == null && state.hasEpisode() && state.getHistory() != null
                && state.getHistory().getSiteKey().equals(host.getVodKey())) {
            selectionRequest = VodPlayRequest.create(host.getVodKey(), state.getFlag(), state.getEpisode());
        }
        History history = applyDetail(item);
        VodPlayRequest explicitRequest = state.consumeExplicitRequest();
        if (state.hasFlags()) restoreDetail(selectionRequest, history, explicitRequest);
        else if (consumeAutoFallbackCandidate()) fallbackPolicy.emptyFlag();
        else showAutoFallbackExhausted();
        state.setDetailRestored(true);
    }

    private History applyDetail(Vod item) {
        item.checkPic(host.getVodPic());
        item.checkName(host.getVodName());
        List<Flag> flags = item.getFlags();
        state.setFlags(flags);
        if (!state.isExplicitRequestCaptured()) state.captureExplicitRequestOnce(host.getExplicitEpisodeRequest());
        for (Flag flag : flags) {
            EpisodeOrder.OrderResult order = EpisodeOrder.sort(flag.getEpisodes(), false);
            DetailLog.episodeOrder(order.orderMode(), false, order.positions());
        }
        History history = historyPolicy.findOrCreate(host.getHistoryKey(), host.getVodMark(), item);
        state.setHistory(history);
        lastHistory = history;
        host.renderDetail(item, history);
        host.renderFlags(flags);
        host.renderHistory(history);
        host.onDetailFallbackCancelled();
        return history;
    }

    private void restoreDetail(VodPlayRequest activeRequest, History history, VodPlayRequest explicitRequest) {
        restoreDetailSelection(activeRequest, history, explicitRequest);
        restoreEpisodeOrder(history);
        resumePlaybackIfNeeded();
    }

    private void restoreDetailSelection(VodPlayRequest activeRequest, History history, VodPlayRequest explicitRequest) {
        if (explicitRequest != null) {
            restoreExplicitSelection(explicitRequest);
        } else if (restorePlaybackSelection(activeRequest)) {
            publishPlaybackMetadata(state.getEpisode());
        } else {
            restoreHistorySelection(history);
        }
    }

    private void restoreExplicitSelection(VodPlayRequest request) {
        Flag flag = findFlag(request.getFlag());
        EpisodeOrder.MatchResult match = request.resolve(flag);
        if (flag == null || !match.found()) {
            DetailLog.episodeResolution("explicit_restore", Episode.create(request.getEpisodeName(), request.getId()), null,
                    match, request.getId(), "", -1, request.getEpisodeNumber());
            host.showEpisodeResolutionError();
            return;
        }
        selectRestoredEpisode(flag, match.episode());
        DetailLog.episodeResolution("explicit_restore", Episode.create(request.getEpisodeName(), request.getId()), match.episode(),
                match, request.getId(), match.episode().getUrl(), -1, match.episode().getNumber());
        requestSelectedEpisode();
    }

    private void restoreHistorySelection(History history) {
        EpisodeOrder.FlagMatch resolved = EpisodeOrder.resolveHistory(state.getFlags(), history.getVodFlag(),
                history.getEpisodeUrl(), history.getVodRemarks(), history.getEpisode().getNumber());
        Flag flag = resolved.found() ? state.getFlags().get(resolved.flagIndex()) : null;
        EpisodeOrder.MatchResult match = resolved.match();
        if (!resolved.found()) {
            flag = state.getFlags().get(0);
            match = EpisodeOrder.defaultForNewHistory(flag.getEpisodes(), history.getVodFlag(),
                    history.getEpisodeUrl(), history.getVodRemarks());
        }
        if (flag == null || !match.found()) {
            EpisodeOrder.MatchResult failure = match.found() ? match : EpisodeOrder.MatchResult.miss("history_unresolved");
            DetailLog.episodeResolution("history_restore", history.getEpisode(), null, failure, history.getEpisodeUrl(), "",
                    history.getEpisode().getNumber(), -1);
            host.showEpisodeResolutionError();
            return;
        }
        selectRestoredEpisode(flag, match.episode());
        DetailLog.episodeResolution("history_restore", history.getEpisode(), match.episode(), match, history.getEpisodeUrl(),
                match.episode().getUrl(), history.getEpisode().getNumber(), match.episode().getNumber());
        requestSelectedEpisode();
    }

    private void selectRestoredEpisode(Flag flag, Episode episode) {
        for (Flag item : state.getFlags()) item.setSelected(flag);
        for (Flag item : state.getFlags()) item.toggle(item == flag, episode);
        historyPolicy.updateEpisode(state.getHistory(), flag, episode);
        host.renderFlagSelection(flag);
        host.renderEpisodes(flag.getEpisodes());
        host.renderEpisodeSelection(episode);
        host.renderQualityVisible(state.getQuality().getUrl().isMulti());
        announceEpisodeReady(flag, episode);
    }

    private void restoreEpisodeOrder(History history) {
        if (history.isRevSort()) reverseEpisode(true);
    }

    private void resumePlaybackIfNeeded() {
        if (state.getPlayingRequest() != null && !host.hasPlaybackSession()) requestSelectedEpisode();
    }

    private boolean restorePlaybackSelection(VodPlayRequest request) {
        Flag flag = findFlag(request);
        Episode episode = findEpisode(flag, request);
        if (flag == null || episode == null) return false;
        for (Flag item : state.getFlags()) item.setSelected(flag);
        for (Flag item : state.getFlags()) item.toggle(item == flag, episode);
        historyPolicy.updateEpisode(state.getHistory(), flag, episode);
        host.renderFlagSelection(flag);
        host.renderEpisodes(flag.getEpisodes());
        host.renderEpisodeSelection(episode);
        host.renderQualityVisible(state.getQuality().getUrl().isMulti());
        announceEpisodeReady(flag, episode);   // β11 R2：重放当前请求恢复成功也要弹提示
        return true;
    }

    private void requestPlayer(Flag flag, Episode episode) {
        historyPolicy.updateEpisode(state.getHistory(), flag, episode);
        VodPlayRequest request = VodPlayRequest.create(host.getVodKey(), flag, episode);
        state.setPendingRequest(request);
        publishPlaybackMetadata(episode);
        host.requestPlayer(request);
    }

    private void preloadNextEpisode() {
        Episode episode = findNextEpisodeToPreload();
        if (episode == null) clearPreload();
        else requestPreload(episode);
    }

    private void requestPreload(Episode episode) {
        VodPlayRequest request = VodPlayRequest.create(host.getVodKey(), state.getFlag(), episode);
        state.beginPreload(request);
        host.requestPreload(request);
    }

    private Episode findNextEpisodeToPreload() {
        if (!state.hasEpisode() || !host.canPreloadNext()) return null;
        History history = state.getHistory();
        int offset = history != null && history.isRevPlay() ? -1 : 1;
        Episode episode = getRelativeEpisode(offset);
        return episode.isSelected() ? null : episode;
    }

    private boolean isPreloading(VodPlayRequest request) {
        VodPlayRequest pending = state.getPreloadRequest();
        return pending != null && pending.matches(request);
    }

    private boolean isPreloadable(VodPlayRequest request, Result result, Episode episode) {
        return episode != null && host.canPreloadNext() && request.accepts(result) && !result.hasMsg() && !result.needParse() && !result.isUseParse() && result.getDrm() == null && !result.getRealUrl().isEmpty();
    }

    private long getPreloadStartPositionMs(Result result) {
        History history = state.getHistory();
        long opening = history == null ? C.TIME_UNSET : history.getOpening();
        long position = result.hasPosition() ? result.getPosition() : C.TIME_UNSET;
        return Math.max(0, Math.max(opening, position));
    }

    private Episode findEpisode(VodPlayRequest request) {
        if (request == null) return null;
        for (Flag flag : state.getFlags()) {
            Episode episode = findEpisode(flag, request);
            if (episode != null) return episode;
        }
        return null;
    }

    private Episode findEpisode(Flag flag, VodPlayRequest request) {
        if (flag == null || request == null) return null;
        for (Episode episode : flag.getEpisodes()) if (request.matches(host.getVodKey(), flag, episode)) return episode;
        return null;
    }

    private Flag findFlag(VodPlayRequest request) {
        if (request == null) return null;
        for (Flag flag : state.getFlags()) if (findEpisode(flag, request) != null) return flag;
        return null;
    }

    private void clearPreload() {
        state.clearPreload();
        host.clearPreload();
    }

    private MediaMetadata publishPlaybackMetadata(Episode episode) {
        MediaMetadata metadata = VodPlaybackMedia.metadata(state.getHistory(), episode);
        state.setPlaybackMetadata(metadata);
        host.renderPlaybackMetadata(metadata);
        return metadata;
    }

    private void mergeFlag(Flag activated, Flag item) {
        Flag target = findFlag(item);
        if (target == null) {
            state.getFlags().add(item);
        } else {
            target.mergeEpisodes(item.getEpisodes(), state.getHistory() != null && state.getHistory().isRevSort());
            if (target.equals(activated)) host.renderEpisodes(target.getEpisodes());
        }
    }

    private Flag resolveFlag(Flag item) {
        return findFlag(item);
    }

    private Flag findFlag(Flag item) {
        if (item != null) for (Flag flag : state.getFlags()) if (flag.equals(item)) return flag;
        return null;
    }

    private Flag findFlag(String flagId) {
        if (flagId != null) for (Flag flag : state.getFlags()) if (flag.getFlag().equals(flagId)) return flag;
        return null;
    }

    private boolean cannotApply(PlaybackResult<VodPlayRequest> playback) {
        VodPlayRequest pending = state.getPendingRequest();
        VodPlayRequest request = playback.request();
        if (host.isHostFinishing() || pending == null || request == null) return true;
        return !pending.matches(request) || findEpisode(request) == null || !request.accepts(playback.result());
    }

    private Episode getRelativeEpisode(int offset) {
        List<Episode> episodes = state.getFlag().getEpisodes();
        int current = state.getFlag().getPosition();
        int position = Math.clamp(current + offset, 0, episodes.size() - 1);
        return episodes.get(position);
    }
}
