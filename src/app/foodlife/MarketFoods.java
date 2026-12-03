package app.foodlife;

import java.util.HashMap;
import java.util.Map;

final class MarketFoods {
    static final int FRUIT = 5;
    static final String[] GROUPS = {"蔬菜與菇類", "肉類", "魚類與海鮮", "豆製品與蛋", "米糧與根莖", "水果"};

    private static final Map<String, Item> ITEMS = new HashMap<>();

    static {
        add(0, "E30001 高麗菜", "E5600102 空心菜", "E3201205 青江菜", "E3900101 芥藍",
                "E3100101 地瓜葉", "E5000101 菠菜", "E6800101 絲瓜", "E6200101 冬瓜",
                "E6400201 小黃瓜", "E04001 白蘿蔔", "E0200101 胡蘿蔔", "E2400101 洋蔥",
                "E74001 紅番茄", "E7300101 長茄子", "E6500101 白苦瓜",
                "G1600101 金針菇", "G13002 杏鮑菇", "G1900101 鴻喜菇", "G0100101 木耳");
        add(1, "I0402402 去皮雞胸肉", "I0404501 去皮去骨雞腿", "I04043 雞棒腿",
                "I0304101 豬大里肌", "I0306101 豬小里肌", "I0308101 去皮豬五花",
                "I03104 豬絞肉", "I0108301 牛腱", "I0108101 牛後腿肉");
        add(2, "J0414701 鯖魚（生）", "J0402301 紅肉鮭魚", "J0401201 虱目魚肚",
                "J0412001 紅色吳郭魚", "J21009 白蝦", "J2200501 草蝦仁",
                "J3101001 文蛤", "J3500501 小卷");
        add(3, "R4700901 板豆腐", "R4701201 嫩豆腐", "R4700203 小方豆干",
                "H1100101 毛豆仁", "K01001 雞蛋");
        add(4, "A05002 白米", "A05013 糙米", "B0400401 紅肉地瓜", "B0500101 芋頭",
                "B0700201 馬鈴薯", "E1300201 玉米筍");
        add(FRUIT, "D08001 香蕉", "D15002 白肉芭樂", "D1400101 草莓", "D3500101 文旦",
                "D3400101 椪柑", "D3200401 加拉蘋果", "D1900201 皇宮西瓜", "D22001 荔枝");
    }

    private static final class Item {
        final int group;
        final String title;

        Item(int group, String title) {
            this.group = group;
            this.title = title;
        }
    }

    private static void add(int group, String... rows) {
        for (String row : rows) {
            int space = row.indexOf(' ');
            ITEMS.put("tfda-" + row.substring(0, space), new Item(group, row.substring(space + 1)));
        }
    }

    static int group(FoodData.Food food) {
        Item item = ITEMS.get(food.id);
        return item == null ? -1 : item.group;
    }

    static String title(FoodData.Food food) {
        Item item = ITEMS.get(food.id);
        return item == null ? food.name : item.title;
    }

    private MarketFoods() {}
}
