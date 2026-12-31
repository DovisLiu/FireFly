package com.firefly.tv.ui.dialog;

import android.view.View;

import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.firefly.tv.R;
import com.firefly.tv.databinding.DialogBackdropBinding;
import com.firefly.tv.setting.Setting;
import com.firefly.tv.utils.BackdropDiscovery;
import com.firefly.tv.utils.Notify;
import com.firefly.tv.utils.TmdbBackdrop;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * 2.2.0-B1（SRS §6.6）：TV「横版背景」设置弹窗 —— 模式下拉（关/TMDB/豆瓣）＋子设置（TMDB Key、测试、重置缓存）＋文字署名。
 * <p>
 * 口径：关模式时 {@code sub} 整块 GONE（不可聚焦）；模式唯一决定降级顺序，无顺序编排、无单源开关、无地址输入。
 * 别名一键填入：输入 {@code dovisliu}／{@code tmdb}（忽略大小写）保存时从固定地址用**独立 client**（1500ms）拉取；
 * 拉取内容不写日志、不打印、不入交付件，失败仅提示并保留输入。Key 只落本机 Prefers。
 */
public class BackdropDialog extends BaseAlertDialog {

    // SRS §6.6-2：别名填入的远端 Token 地址（固定常量，不做设置项；内容本身绝不落日志/交付件）
    private static final String ALIAS = "dovisliu";
    private static final String ALIAS_ALT = "tmdb";
    private static final String TOKEN_URL = "https://download.dovisliu.cn/firefly/DovisLiuImage";

    private DialogBackdropBinding binding;
    private Listener listener;

    public interface Listener {
        void onBackdropChanged(String mode);
    }

    public static void show(FragmentActivity activity) {
        new BackdropDialog().show(activity.getSupportFragmentManager(), null);
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogBackdropBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        return builder().setTitle(R.string.setting_backdrop).setView(getBinding().getRoot());
    }

    @Override
    protected void initView() {
        listener = requireActivity() instanceof Listener ? (Listener) requireActivity() : null;
        binding.key.setText(Setting.getBackdropTmdbKey());
        refresh(Setting.getBackdropMode());
    }

    @Override
    protected void initEvent() {
        // pass2 修复8（刘先生「总开关改成下拉菜单」）：模式一行＝展开/收起；组内三项单选，选完即收起并把焦点还给行。
        binding.modeRow.setOnClickListener(v -> toggleGroup());
        binding.modeOff.setOnClickListener(v -> choose(BackdropDiscovery.MODE_OFF));
        binding.modeTmdb.setOnClickListener(v -> choose(BackdropDiscovery.MODE_TMDB));
        binding.modeDouban.setOnClickListener(v -> choose(BackdropDiscovery.MODE_DOUBAN));
        binding.keySave.setOnClickListener(v -> saveKey());
        binding.keyClear.setOnClickListener(v -> {
            binding.key.setText("");
            Setting.putBackdropTmdbKey("");
            Notify.show(R.string.backdrop_key_cleared);
        });
        binding.testTmdb.setOnClickListener(v -> testTmdb());
        binding.resetCache.setOnClickListener(v -> {
            BackdropDiscovery.clearPrefersCache();
            Notify.show(R.string.backdrop_cache_reset);
        });
    }

    private void toggleGroup() {
        if (binding.modeGroup.getVisibility() == View.VISIBLE) {
            binding.modeGroup.setVisibility(View.GONE);
            return;
        }
        binding.modeGroup.setVisibility(View.VISIBLE);
        View current = BackdropDiscovery.MODE_TMDB.equals(Setting.getBackdropMode()) ? binding.modeTmdb
                : BackdropDiscovery.MODE_DOUBAN.equals(Setting.getBackdropMode()) ? binding.modeDouban
                : binding.modeOff;
        current.requestFocus();   // 遥控器展开即落在当前项
    }

    private void choose(String mode) {
        Setting.putBackdropMode(mode);
        binding.modeGroup.setVisibility(View.GONE);   // 选完收起（下拉菜单语义）
        binding.modeRow.requestFocus();
        refresh(mode);
    }

    private void refresh(String mode) {
        boolean off = BackdropDiscovery.MODE_OFF.equals(mode);
        // 关模式：子设置整块 GONE ⇒ 不可见也不可聚焦（SRS §0.2-5）
        binding.sub.setVisibility(off ? View.GONE : View.VISIBLE);
        binding.modeValue.setText(modeLabelRes(mode));
        markMode(mode);
        if (!off) {
            binding.desc.setText(BackdropDiscovery.MODE_TMDB.equals(mode)
                    ? R.string.backdrop_desc_tmdb : R.string.backdrop_desc_douban);
        }
        if (listener != null) listener.onBackdropChanged(mode);
    }

    /** 组内选中态＝alpha 标记（当前项 1.0、其余 0.5），不引入新色值。 */
    private void markMode(String mode) {
        binding.modeOff.setAlpha(BackdropDiscovery.MODE_OFF.equals(mode) ? 1.0f : 0.5f);
        binding.modeTmdb.setAlpha(BackdropDiscovery.MODE_TMDB.equals(mode) ? 1.0f : 0.5f);
        binding.modeDouban.setAlpha(BackdropDiscovery.MODE_DOUBAN.equals(mode) ? 1.0f : 0.5f);
    }

    /** 保存 Key：别名忽略大小写 ⇒ 独立 client 拉 Token（trim 后非空才落库）；失败保留输入、不打印内容。 */
    private void saveKey() {
        String input = binding.key.getText().toString().trim();
        if (ALIAS.equalsIgnoreCase(input) || ALIAS_ALT.equalsIgnoreCase(input)) {
            Notify.show(R.string.backdrop_key_fetching);
            new Thread(() -> {
                String token = fetchToken();
                binding.key.post(() -> {
                    if (token == null || token.isEmpty()) {
                        Notify.show(R.string.backdrop_key_fetch_fail);   // 输入保留，不覆盖已存 Key
                        return;
                    }
                    Setting.putBackdropTmdbKey(token);
                    binding.key.setText(token);
                    Notify.show(R.string.backdrop_key_saved);
                });
            }).start();
            return;
        }
        Setting.putBackdropTmdbKey(input);
        Notify.show(R.string.backdrop_key_saved);
    }

    private String fetchToken() {
        OkHttpClient client = new OkHttpClient.Builder()
                .connectTimeout(1500, TimeUnit.MILLISECONDS)
                .readTimeout(1500, TimeUnit.MILLISECONDS)
                .callTimeout(1500, TimeUnit.MILLISECONDS)
                .followRedirects(true)
                .build();
        try (Response response = client.newCall(new Request.Builder().url(TOKEN_URL).build()).execute()) {
            ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null) return null;
            String text = body.string().trim();
            body.close();
            return text.isEmpty() ? null : text;
        } catch (Exception e) {
            return null;
        }
    }

    /** 测试 TMDB：两步各自回报（SRS §5.2）；结果码→文案映射在本类，TmdbBackdrop 不碰 UI。 */
    private void testTmdb() {
        String key = Setting.getBackdropTmdbKey().trim();
        if (key.isEmpty()) {
            Notify.show(R.string.backdrop_need_key);
            return;
        }
        binding.result.setText(R.string.backdrop_testing);
        new Thread(() -> {
            String code = TmdbBackdrop.test(BackdropDiscovery.http(), key);
            binding.result.post(() -> binding.result.setText(textFor(code)));
        }).start();
    }

    private int textFor(String code) {
        if (code == null) return R.string.backdrop_test_api_net;
        switch (code) {
            case "need_key": return R.string.backdrop_need_key;
            case "api_net": return R.string.backdrop_test_api_net;
            case "api_ok|img_ok": return R.string.backdrop_test_pass;
            case "api_ok|img_net": return R.string.backdrop_test_img_net;
            case "api_ok|img_bad": return R.string.backdrop_test_img_bad;
            default:
                if (code.startsWith("api_bad")) return R.string.backdrop_test_api_bad;
                return R.string.backdrop_test_api_net;
        }
    }

    public static int modeLabelRes(String mode) {
        if (BackdropDiscovery.MODE_TMDB.equals(mode)) return R.string.backdrop_mode_tmdb;
        if (BackdropDiscovery.MODE_DOUBAN.equals(mode)) return R.string.backdrop_mode_douban;
        return R.string.backdrop_mode_off;
    }
}
