package com.firefly.tv.ui.base;

import com.firefly.tv.bean.History;
import com.firefly.tv.bean.Keep;
import com.firefly.tv.bean.Vod;

/**
 * R114（round114-项④）：海报卡身份 keyed tag 轻量对象。
 * 绑定点＝卡 Presenter onBindViewHolder（每次覆盖防复用脏 tag），解绑＝onUnbindViewHolder 清空；
 * 采集＝HomeActivity.captureLeave 从 getCurrentFocus 沿父链（到 mBinding.recycler 为界）取第一个
 * 带 R.id.tag_vod 的祖先/自身；恢复＝按身份在行 itemView 子树递归找可聚焦匹配卡根。
 * 不依赖 RecyclerView/GridView 容器类型（C round113 uiautomator 直证全树仅 2 个 GridView、
 * 零 RecyclerView 节点＝v11 findCardRow instanceof RecyclerView 恒不命中根因）。
 */
public final class VodTag {

    public final String name;
    public final String site;
    public final String id;

    private VodTag(String name, String site, String id) {
        this.name = name;
        this.site = site;
        this.id = id;
    }

    /** 三容器同尺：Vod（推荐/点播行）＝name/site.getKey/id；History/Keep＝vodName/siteKey/vodId。 */
    public static VodTag of(Object item) {
        if (item instanceof Vod) {
            Vod v = (Vod) item;
            return new VodTag(v.getName(), v.getSite() == null ? null : v.getSite().getKey(), v.getId());
        }
        if (item instanceof History) {
            History h = (History) item;
            return new VodTag(h.getVodName(), h.getSiteKey(), h.getVodId());
        }
        if (item instanceof Keep) {
            Keep k = (Keep) item;
            return new VodTag(k.getVodName(), k.getSiteKey(), k.getVodId());
        }
        return null;
    }

    /** 恢复链身份闸＝离开时捕获的三元组（可直接作 findLeaveCell/capture 的存储载体）。 */
    public static VodTag identity(String name, String site, String id) {
        return name == null ? null : new VodTag(name, site, id);
    }

    /** 全等＝片名+site+id 三者一致（R122（round122-项①）：旧口径只比 site+id——推荐 index 源
     *  （TV-home）条目无 vod_id＝全卡 id 空串＋同 site ⇒ 互相恒 full＝恢复恒落第一张（刘先生手测）。
     *  name 入闸后空 id 卡按 (name,site,id) 唯一定位；恢复三处 findLeaveCell／findTaggedCard／
     *  taggedCardIndex 共用本口径＝改一处全链一致。真实 id 的历史/竖卡同名即同片，判定零变化；
     *  同名重复条目且无 id＝取首个命中（离页身份无更稳妥可记录字段，name 优先 fallback 沿 same 档）。 */
    public boolean full(VodTag o) {
        return o != null && same(o) && site != null && site.equals(o.site) && id != null && id.equals(o.id);
    }

    /** 同名＝片名一致（换源 id 变仍尽量回原条目＝兜底档，沿 r109 语义）。 */
    public boolean same(VodTag o) {
        return o != null && name != null && name.equals(o.name);
    }
}
