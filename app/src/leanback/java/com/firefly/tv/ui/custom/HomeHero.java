package com.firefly.tv.ui.custom;

import java.util.List;

/**
 * R47（TV 3.0.0-beta5，v4 定案）＋R78（beta20 §4/§5）：首页轮播行的数据件——mode＝off|recommend|history
 *（keep 随首页收藏容器退役，仅作 Setting 旧值迁移比对；挂载时已含横版海报联动判定，轮播关/横版关/来源空＝本件根本不装配）；
 * items＝历史路前 ≤7 条（R68 上限）／**推荐路全量**（R78：按推荐列表顺序、一屏仍 7 张横向翻页）。
 * Item 只带进详情与管理页所需的最小五元组（siteKey/vodId/name/pic/remarks），不复制播放进度等重字段。
 */
public final class HomeHero {

    public static final class Item {
        public final String siteKey;
        public final String vodId;
        public final String name;
        public final String pic;
        public final String remarks;
        // R89（β24·R4/R7）：源侧携带件——year 供发现链检索排序（缓存键已年份归一＝单源 BackdropDiscovery.cacheKey）；
        // area/type 供元信息逐项回退「首选→另一项→源→隐藏」的源档；episode＝历史在播集号（仅历史路，
        // 0＝解析不到＝省略该段；推荐路恒 0）。旧五参构造沿保（装配点向后兼容）。
        public final String year;
        public final String area;
        public final String type;
        public final int episode;

        public Item(String siteKey, String vodId, String name, String pic, String remarks) {
            this(siteKey, vodId, name, pic, remarks, "", "", "", 0);
        }

        public Item(String siteKey, String vodId, String name, String pic, String remarks,
                    String year, String area, String type, int episode) {
            this.siteKey = siteKey == null ? "" : siteKey;
            this.vodId = vodId == null ? "" : vodId;
            this.name = name == null ? "" : name;
            this.pic = pic == null ? "" : pic;
            this.remarks = remarks == null ? "" : remarks;
            this.year = year == null ? "" : year;
            this.area = area == null ? "" : area;
            this.type = type == null ? "" : type;
            this.episode = episode;
        }
    }

    public final String mode;
    public final List<Item> items;

    public HomeHero(String mode, List<Item> items) {
        this.mode = mode;
        this.items = items;
    }
}
