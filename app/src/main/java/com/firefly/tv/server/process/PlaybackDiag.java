package com.firefly.tv.server.process;

import com.firefly.tv.player.diag.PlaybackMetrics;
import com.firefly.tv.server.impl.Process;
import com.firefly.tv.setting.PlayerSetting;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Map;

import fi.iki.elonen.NanoHTTPD;
import fi.iki.elonen.NanoHTTPD.IHTTPSession;
import fi.iki.elonen.NanoHTTPD.Method;
import fi.iki.elonen.NanoHTTPD.Response;
import fi.iki.elonen.NanoHTTPD.Response.Status;

public class PlaybackDiag implements Process {

    private static final String HTML = "<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
            + "<title>FireFly Playback Diagnostics</title><style>"
            + "body{margin:0;background:#11151b;color:#e8eef7;font:14px/1.5 system-ui,sans-serif}"
            + "header{position:sticky;top:0;background:#1a212b;padding:14px 18px;display:flex;gap:14px;align-items:center;border-bottom:1px solid #344054}"
            + "h1{font-size:18px;margin:0}button{margin-left:auto;background:#b42318;color:#fff;border:0;border-radius:6px;padding:8px 14px;cursor:pointer}"
            + "main{padding:16px;display:grid;grid-template-columns:repeat(auto-fit,minmax(280px,1fr));gap:12px}"
            + "section{background:#1a212b;border:1px solid #344054;border-radius:8px;padding:12px;overflow:hidden}"
            + "h2{font-size:14px;margin:0 0 8px;color:#9ec5ff}pre{margin:0;white-space:pre-wrap;word-break:break-word;font:12px/1.45 ui-monospace,monospace}"
            + "#events{max-height:420px;overflow:auto}.muted{color:#98a2b3}</style></head><body>"
            + "<header><h1>FireFly Playback Diagnostics</h1><span id=\"status\" class=\"muted\">loading</span>"
            + "<button id=\"reset\">Reset metrics</button></header><main>"
            + section("session", "Session / Attempt") + section("video", "Video / Decoder") + section("audio", "Audio")
            + section("rebuffer", "Startup / Rebuffer / Drops") + section("system", "Memory / CPU / Threads")
            + section("network", "Network") + section("events", "Events") + "</main><script>"
            + "const el=id=>document.getElementById(id);"
            + "function show(id,value){el(id).textContent=typeof value==='string'?value:JSON.stringify(value,null,2)}"
            + "async function load(){try{const r=await fetch('/playback/diag/json',{cache:'no-store'});"
            + "if(!r.ok)throw new Error(r.status);const d=await r.json();"
            + "show('session',{sessionId:d.sessionId,attemptId:d.attemptId,engine:d.engine,attemptStartElapsedMs:d.attemptStartElapsedMs});"
            + "show('video',{decoder:d.videoDecoder,video:d.video});show('audio',d.audio);"
            + "show('rebuffer',{firstFrameMs:d.firstFrameMs,rebufferCount:d.rebufferCount,rebufferTotalMs:d.rebufferTotalMs,rebufferInProgress:d.rebufferInProgress,droppedFrames:d.droppedFrames});"
            + "show('system',{javaHeapUsedMb:d.javaHeapUsedMb,nativeHeapMb:d.nativeHeapMb,systemAvailableMb:d.systemAvailableMb,cpuPercent:d.cpuPercent,threadCount:d.threadCount,loadavg:[d.loadavg1,d.loadavg5,d.loadavg15]});"
            + "show('network',d.network);show('events',(d.events||[]).join('\\n'));el('status').textContent='live';"
            + "}catch(e){el('status').textContent='error '+e}}"
            + "el('reset').onclick=async()=>{await fetch('/playback/diag/reset',{method:'POST',cache:'no-store'});load()};"
            + "load();setInterval(load,1000);</script></body></html>";

    @Override
    public boolean isRequest(IHTTPSession session, String url) {
        return PlayerSetting.isDebug() && url.startsWith("/playback/diag");
    }

    @Override
    public Response doResponse(IHTTPSession session, String url, Map<String, String> files) {
        if (!PlayerSetting.isDebug()) return response(Status.NOT_FOUND, NanoHTTPD.MIME_PLAINTEXT, "Not found");
        if (url.equals("/playback/diag") || url.equals("/playback/diag/")) {
            if (session.getMethod() != Method.GET) return methodNotAllowed();
            return response(Status.OK, NanoHTTPD.MIME_HTML, HTML);
        }
        if (url.equals("/playback/diag/json")) {
            if (session.getMethod() != Method.GET) return methodNotAllowed();
            try {
                JSONObject snapshot = PlaybackMetrics.get().snapshot();
                return response(Status.OK, "application/json; charset=utf-8", snapshot.toString());
            } catch (JSONException e) {
                return response(Status.INTERNAL_ERROR, NanoHTTPD.MIME_PLAINTEXT, "Metrics unavailable");
            }
        }
        if (url.equals("/playback/diag/reset")) {
            if (session.getMethod() != Method.POST) return methodNotAllowed();
            PlaybackMetrics.get().reset();
            return response(Status.OK, NanoHTTPD.MIME_PLAINTEXT, "OK");
        }
        return response(Status.NOT_FOUND, NanoHTTPD.MIME_PLAINTEXT, "Not found");
    }

    private Response methodNotAllowed() {
        return response(Status.METHOD_NOT_ALLOWED, NanoHTTPD.MIME_PLAINTEXT, "Method not allowed");
    }

    private Response response(Status status, String mime, String text) {
        Response response = NanoHTTPD.newFixedLengthResponse(status, mime, text);
        response.addHeader("Cache-Control", "no-store");
        return response;
    }

    private static String section(String id, String title) {
        return "<section><h2>" + title + "</h2><pre id=\"" + id + "\"></pre></section>";
    }
}
