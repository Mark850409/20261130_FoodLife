package app.foodlife;

import android.content.Context;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

final class Ingredients {
    static final String SOURCE = "https://data.gov.tw/dataset/8543";
    private static final String COOKED_OIL_NOODLES = "R2001101";
    private static final String COOKED_WHEAT_NOODLES = "usda-169737";
    private static Map<String, Item> cached;

    static final class Item {
        final FoodData.Food food;
        final double grams;
        private final String[] aliases;
        private final String search;

        Item(String[] row) {
            food = new FoodData.Food("tfda-" + row[0], row[1], "100 g 可食部", 14,
                    new FoodData.Nutrients(Double.parseDouble(row[5]), Double.parseDouble(row[6]),
                            Double.parseDouble(row[7]), Double.parseDouble(row[8])),
                    FoodData.INGREDIENTS, "食藥署", "食藥署每 100 g 資料", SOURCE,
                    row[2] + " " + row[3] + " " + row[4]);
            grams = Double.parseDouble(row[9]);
            aliases = row[2].split("[,，、]");
            search = (row[1] + " " + row[2] + " " + row[3] + " " + row[4]).toLowerCase(Locale.ROOT);
        }

        Item(FoodData.Food food, double grams, String names) {
            this.food = food;
            this.grams = grams;
            aliases = names.split(",");
            search = (food.name + " " + names).toLowerCase(Locale.ROOT);
        }

        int searchRank(String query) {
            if (food.name.equalsIgnoreCase(query)) return 0;
            if (food.name.toLowerCase(Locale.ROOT).startsWith(query)) return 1;
            if (food.name.toLowerCase(Locale.ROOT).contains(query)) return 2;
            return search.contains(query) ? 3 : 4;
        }

        boolean hasAlias(String name) {
            for (String alias : aliases) {
                if (normalizeName(alias).equals(name)) return true;
            }
            return false;
        }
    }

    static String normalizeName(String name) {
        return java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFKC)
                .trim().toLowerCase(Locale.ROOT).replace("吐司", "土司");
    }

    static String matchName(Map<String, Item> items, String name) {
        String query = normalizeName(name);
        if (query.isEmpty()) return null;
        String commonCode;
        switch (query) {
            case "白土司": commonCode = "Q1000101"; break;
            case "美乃滋": case "美奶滋": case "蛋黃醬": commonCode = "P1100101"; break;
            case "小黃瓜": case "小胡瓜": commonCode = "E6400201"; break;
            case "生菜": commonCode = "E53001"; break;
            case "榨菜絲": case "醃榨菜": commonCode = "R4401301"; break;
            default: commonCode = null;
        }
        if (commonCode != null && items.containsKey(commonCode)) return commonCode;
        String alias = null;
        boolean ambiguous = false;
        for (Map.Entry<String, Item> entry : items.entrySet()) {
            Item item = entry.getValue();
            if (normalizeName(item.food.name).equals(query)) return entry.getKey();
            if (item.hasAlias(query)) {
                if (alias != null) ambiguous = true;
                alias = entry.getKey();
            }
        }
        return ambiguous ? null : alias;
    }

    static String matchServedFood(Map<String, Item> items, String name, String databaseName) {
        String visibleName = normalizeName(name);
        switch (visibleName) {
            case "榨菜": case "榨菜絲": case "醃榨菜":
                return matchName(items, visibleName);
            case "油麵": case "油麵條": case "熟油麵": case "熟油麵條": case "油麵(熟)":
                return items.containsKey(COOKED_OIL_NOODLES) ? COOKED_OIL_NOODLES : null;
            case "白麵條": case "細白麵條": case "熟白麵": case "陽春麵條": case "熟麵條":
                return items.containsKey(COOKED_WHEAT_NOODLES) ? COOKED_WHEAT_NOODLES : null;
        }
        String code = matchName(items, databaseName);
        if (code == null) code = matchName(items, name);
        if (code != null) {
            switch (code) {
                case "R2000201": code = COOKED_OIL_NOODLES; break;
                case "R2000101": case "R2000901": case "R2000401":
                    code = COOKED_WHEAT_NOODLES; break;
                case "R2000801": case "R2001001": case "R2000301": case "R2000501":
                case "R2001501": case "R2000601": case "R1900101": case "R1900201":
                case "R1900301": case "R1900401": case "R2000701": case "R2100201": case "R2100301":
                    // Require manual selection when there is no corresponding cooked reference.
                    return null;
            }
            return items.containsKey(code) ? code : null;
        }
        return "麵條".equals(visibleName) && items.containsKey(COOKED_WHEAT_NOODLES) ? COOKED_WHEAT_NOODLES : null;
    }

    static synchronized Map<String, Item> load(Context context) {
        if (cached != null) return cached;
        Map<String, Item> items = new LinkedHashMap<>();
        int id = context.getResources().getIdentifier("food_ingredients", "raw", context.getPackageName());
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getResources().openRawResource(id), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || line.charAt(0) == '#') continue;
                String[] fields = line.split("\\t", -1);
                items.put(fields[0], new Item(fields));
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to open bundled TFDA ingredients", ex);
        }
        String cookedAliases = "白麵條,細白麵條,熟麵條,熟白麵,陽春麵條,熟小麥麵條";
        items.put(COOKED_WHEAT_NOODLES, new Item(new FoodData.Food(COOKED_WHEAT_NOODLES,
                "熟小麥麵（近似值）", "100 g 熟重", 14, new FoodData.Nutrients(158, 5.8, 30.86, 0.93),
                FoodData.INGREDIENTS, "USDA", "FoodData Central 熟義大利麵樣品（近似值）",
                "https://fdc.nal.usda.gov/food-details/169737/nutrients", cookedAliases), 150, cookedAliases));
        cached = Collections.unmodifiableMap(items);
        return cached;
    }
}
