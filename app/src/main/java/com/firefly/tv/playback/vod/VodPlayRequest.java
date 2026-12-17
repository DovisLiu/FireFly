package com.firefly.tv.playback.vod;

import com.firefly.tv.bean.Episode;
import com.firefly.tv.bean.EpisodeOrder;
import com.firefly.tv.bean.Flag;
import com.firefly.tv.bean.Result;

import java.util.Objects;

public final class VodPlayRequest {

    private final String flag;
    private final String key;
    private final String id;
    private final String episodeName;
    private final int episodeNumber;
    private final boolean explicit;

    private VodPlayRequest(String key, Flag flag, Episode episode, boolean explicit) {
        this.flag = flag == null ? "" : flag.getFlag();
        this.key = key == null ? "" : key;
        this.id = episode == null ? "" : episode.getUrl();
        this.episodeName = episode == null ? "" : episode.getName();
        this.episodeNumber = episode == null ? -1 : episode.getNumber();
        this.explicit = explicit;
    }

    public static VodPlayRequest create(String key, Flag flag, Episode episode) {
        return new VodPlayRequest(key, flag, episode, false);
    }

    public static VodPlayRequest explicit(String key, String flag, String url, String name) {
        Flag target = Flag.create(flag);
        Episode episode = Episode.create(name, url);
        return new VodPlayRequest(key, target, episode, true);
    }

    public String getFlag() {
        return flag;
    }

    public String getKey() {
        return key;
    }

    public String getId() {
        return id;
    }

    public String getEpisodeName() {
        return episodeName;
    }

    public int getEpisodeNumber() {
        return episodeNumber;
    }

    public boolean isExplicit() {
        return explicit;
    }

    public boolean matches(String key, Flag flag, Episode episode) {
        return !id.isEmpty() && Objects.equals(this.key, key) && flag != null && episode != null
                && Objects.equals(this.flag, flag.getFlag()) && Objects.equals(this.id, episode.getUrl());
    }

    public boolean matches(VodPlayRequest request) {
        return request != null && Objects.equals(key, request.key) && Objects.equals(flag, request.flag) && Objects.equals(id, request.id);
    }

    public EpisodeOrder.MatchResult resolve(Flag target) {
        if (target == null) return EpisodeOrder.MatchResult.miss("flag_not_found");
        return EpisodeOrder.resolve(target.getEpisodes(), id, episodeName, episodeNumber, explicit);
    }

    public boolean accepts(Result result) {
        return result != null && (result.getFlag().isEmpty() || Objects.equals(flag, result.getFlag()));
    }
}
