package com.firefly.tv.playback.vod;

import android.text.TextUtils;

import androidx.media3.common.C;

import com.firefly.tv.api.config.VodConfig;
import com.firefly.tv.bean.DetailLog;
import com.firefly.tv.bean.Episode;
import com.firefly.tv.bean.Flag;
import com.firefly.tv.bean.History;
import com.firefly.tv.bean.Vod;
import com.firefly.tv.event.RefreshEvent;
import com.firefly.tv.setting.Setting;
import com.firefly.tv.utils.Task;

public class VodHistoryPolicy {

    public History findOrCreate(String key, String mark, Vod item) {
        Task.awaitSerial();
        History history = History.find(key);
        boolean created = history == null;
        history = created ? create(key, item) : history;
        if (created && !TextUtils.isEmpty(mark)) history.setVodRemarks(mark);
        if (Setting.isIncognito()) history.delete();
        history.setVodName(item.getName());
        return history;
    }

    private History create(String key, Vod item) {
        History history = new History();
        history.setKey(key);
        history.setCid(VodConfig.getCid());
        history.setVodName(item.getName());
        history.findEpisode(item.getFlags());
        return history;
    }

    public void save(History history) {
        save(history, false);
    }

    public void save(History history, boolean exit) {
        if (history == null || !history.canSave() || Setting.isIncognito()) return;
        History copy = copyForSave(history);
        Task.executeSerial(() -> {
            copy.merge().save();
            if (exit) RefreshEvent.history();
        });
    }

    public void saveProgress(History history, boolean exit, long time, long position, long duration) {
        applyProgress(history, time, position, duration);
        DetailLog.progressSave(history, exit, position, duration, exit ? "exit" : "manual");
        save(history, exit);
    }

    public void saveVisit(History history, boolean exit, long time) {
        if (history == null || Setting.isIncognito()) return;
        history.setCreateTime(time);
        history.setPosition(C.TIME_UNSET);
        history.setDuration(C.TIME_UNSET);
        History copy = copyForSave(history);
        Task.executeSerial(() -> {
            copy.save();
            if (exit) RefreshEvent.history();
        });
    }

    public void saveCurrent(History history) {
        saveCurrent(history, "current");
    }

    private void saveCurrent(History history, String reason) {
        if (history == null || Setting.isIncognito()) return;
        if (history.canSave()) DetailLog.progressSave(history, false, history.getPosition(), history.getDuration(), reason);
        History copy = copyForSave(history);
        Task.executeSerial(copy::save);
    }

    public void updateEpisode(History history, Flag flag, Episode episode) {
        if (history == null || flag == null || episode == null) return;
        Episode previous = history.getEpisode();
        String previousFlag = history.getVodFlag();
        if (previousFlag == null) previousFlag = "";
        boolean lineUnknown = previousFlag.isEmpty();
        boolean sameLine = !lineUnknown && previousFlag.equals(flag.getFlag());
        String matchMode = "none";
        boolean match = false;
        if (sameLine) {
            if (!episode.getUrl().isEmpty() && episode.getUrl().equals(previous.getUrl())) {
                match = true;
                matchMode = "url";
            } else if (!previous.getName().isEmpty() && previous.getName().equals(episode.getName())
                    && countName(flag, previous.getName()) == 1) {
                match = true;
                matchMode = "name_unique";
            } else if (previous.getNumber() > 0 && previous.getNumber() == episode.getNumber()
                    && countNumber(flag, previous.getNumber()) == 1) {
                match = true;
                matchMode = "number_unique";
            }
        }
        if (!match) {
            String reason = lineUnknown ? "legacy_line_unknown"
                    : (!sameLine ? "line_changed" : "identity_unconfirmed");
            resetProgress(history, flag, episode, matchMode, reason);
        }
        history.setVodFlag(flag.getFlag());
        history.setVodRemarks(episode.getName());
        history.setEpisodeUrl(episode.getUrl());
    }

    private static int countName(Flag flag, String name) {
        int count = 0;
        for (Episode item : flag.getEpisodes()) if (name.equals(item.getName())) count++;
        return count;
    }

    private static int countNumber(Flag flag, int number) {
        int count = 0;
        for (Episode item : flag.getEpisodes()) if (item.getNumber() == number) count++;
        return count;
    }

    private void resetProgress(History history, Flag flag, Episode episode, String matchMode, String reason) {
        DetailLog.progressReset(history, flag, episode, matchMode, reason);
        history.setPosition(C.TIME_UNSET);
        history.setDuration(C.TIME_UNSET);
    }

    public void updateProgress(History history, long time, long position, long duration) {
        applyProgress(history, time, position, duration);
        if (history != null && history.canSave() && history.canScheduleSave()) saveCurrent(history, "throttled");
    }

    private void applyProgress(History history, long time, long position, long duration) {
        if (history == null || position < 0 || duration <= 0) return;
        history.setCreateTime(time);
        history.setPosition(position);
        history.setDuration(duration);
    }

    private History copyForSave(History history) {
        history.markSaveScheduled();
        return history.copy();
    }

    public long startPositionMs(History history) {
        if (history == null) return C.TIME_UNSET;
        long opening = history.getOpening();
        if (!history.canSave()) {
            resetProgress(history, null, null, "none", "invalid_history");
            // β4 的 canSave 早退本意是「进度不可信就别续播」，但片头时间是用户设置、与进度有效性无关：
            // 选新集／换线路／首次进入都会经 updateEpisode→resetProgress 把 position／duration 打成 TIME_UNSET，
            // 若在此一并丢弃 opening，播放器就从 0 起播 ⇒ 片头永不跳过（片尾走 onTimeChanged，不受本方法影响，故表现正常）。
            // opening 未设置时是 C.TIME_UNSET（负数）而非 0，所以判据是 > 0，与"设了片头"等价。
            boolean useOpening = opening > 0;
            DetailLog.progressRestore(history, useOpening ? opening : C.TIME_UNSET,
                    useOpening ? "opening_only" : "invalid_history");
            return useOpening ? opening : C.TIME_UNSET;
        }
        long startPosition = Math.max(opening, history.getPosition());
        DetailLog.progressRestore(history, startPosition, "history_position");
        return startPosition;
    }
}
