package com.firefly.tv.playback.vod;

import com.firefly.tv.api.config.VodConfig;
import com.firefly.tv.bean.Flag;
import com.firefly.tv.bean.Parse;
import com.firefly.tv.bean.Result;
import com.firefly.tv.bean.Site;
import com.firefly.tv.bean.Vod;

import java.util.ArrayList;
import java.util.List;

class VodFallbackPolicy {

    private final VodPlaybackController controller;
    private final VodPlaybackState state;
    private final VodPlaybackHost host;
    private boolean qualityFallbackUsed;

    VodFallbackPolicy(VodPlaybackController controller, VodPlaybackState state, VodPlaybackHost host) {
        this.controller = controller;
        this.state = state;
        this.host = host;
    }

    void reset() {
        qualityFallbackUsed = false;
    }

    void playbackError() {
        fallbackToNextLineOrSource(false);
    }

    void playbackError(boolean performanceFallback) {
        fallbackToNextLineOrSource(performanceFallback);
    }

    void emptyFlag() {
        fallbackToNextLineOrSource(false);
    }

    void emptyDetail() {
        fallbackToNextSource(false);
    }

    void manualSwitchSource() {
        fallbackToNextSource(true);
    }

    void search(String keyword, boolean autoFallback) {
        state.setSearchKeyword(keyword);
        state.setAutoFallback(autoFallback);
        state.setSelectFirstSource(autoFallback);
        host.onSearchStarted(keyword);
        host.requestSearch(getSearchableSites(), keyword);
    }

    void onSearchResult(Result result) {
        List<Vod> items = new ArrayList<>(result.getList());
        items.removeIf(this::mismatch);
        state.setSources(items);
        host.renderSources(state.getSources());
        if (state.isSelectFirstSource()) nextSource();
        if (items.isEmpty()) return;
        host.onSearchResult();
    }

    private void fallbackToNextLineOrSource(boolean performanceFallback) {
        if (!host.isSiteChangeable()) return;
        if (performanceFallback && fallbackToLowerQuality()) return;
        if (performanceFallback && fallbackToNextParse()) return;
        if (fallbackToNextLine()) return;
        fallbackToNextSource(false);
    }

    private boolean fallbackToLowerQuality() {
        if (qualityFallbackUsed) return false;
        Result quality = state.getQuality();
        if (quality == null || !quality.getUrl().isMulti()) return false;
        int current = state.getQualityPosition();
        int next = Math.min(current + 1, quality.getUrl().getValues().size() - 1);
        if (next == current) return false;
        qualityFallbackUsed = true;
        state.setQualityPosition(next);
        quality.getUrl().set(next);
        controller.selectQuality(quality);
        return true;
    }

    private boolean fallbackToNextParse() {
        List<Parse> parses = VodConfig.get().getParses();
        if (parses.size() <= 1) return false;
        Parse current = VodConfig.get().getParse();
        int position = -1;
        for (int i = 0; i < parses.size(); i++) {
            if (parses.get(i).isSelected() || parses.get(i).equals(current)) {
                position = i;
                break;
            }
        }
        int start = position < 0 ? 0 : position;
        for (int i = 1; i < parses.size(); i++) {
            Parse candidate = parses.get((start + i) % parses.size());
            if (candidate.equals(current) || candidate.isEmpty()) continue;
            host.showSwitchParse(candidate);
            controller.selectParse(candidate);
            return true;
        }
        return false;
    }

    private boolean fallbackToNextLine() {
        int position = state.getFlagPosition() + 1;
        if (position >= state.getFlags().size()) return false;
        Flag flag = state.getFlags().get(position);
        host.showSwitchLine(flag);
        controller.selectFlagForFallback(flag);   // β11 R1d：自动兜底走独立入口（允许落首集，但必须提示且不写历史）
        return true;
    }

    private void fallbackToNextSource(boolean force) {
        if (!state.hasSources()) search(host.getVodName(), true);
        else if (state.isAutoFallback() || force) nextSource();
    }

    private void nextSource() {
        if (!state.hasSources()) return;
        Vod item = state.removeFirstSource();
        host.renderSources(state.getSources());
        host.showSwitchSource(item);
        state.addFailedId(host.getVodId());
        state.setSelectFirstSource(false);
        controller.fallbackSource(item);
    }

    private List<Site> getSearchableSites() {
        List<Site> sites = new ArrayList<>();
        for (Site site : VodConfig.get().getSites()) if (isPass(site)) sites.add(site);
        return sites;
    }

    private boolean isPass(Site item) {
        if (state.isAutoFallback() && !item.isChangeable()) return false;
        return item.isSearchable();
    }

    private boolean mismatch(Vod item) {
        if (host.getVodId().equals(item.getId())) return true;
        if (state.hasFailedId(item.getId())) return true;
        if (state.isAutoFallback()) return !item.getName().equals(state.getSearchKeyword());
        return !item.getName().contains(state.getSearchKeyword());
    }
}
