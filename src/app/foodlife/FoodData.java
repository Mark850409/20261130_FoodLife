package app.foodlife;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class FoodData {
    static final String CUSTOM_SOURCE = "自訂營養資料";
    static final String AI_ESTIMATE_SOURCE = "AI 營養估算";
    static final String[] MEALS = {"早餐", "午餐", "晚餐", "點心", "水果"};
    static final String[] GROUPS = {"早餐主食", "飯麵便當", "小吃配菜", "飲品", "自訂食物", "點心", "飯糰壽司", "三明治", "鮮食便當", "麵食", "沙拉輕食", "水餃", "港點", "湯品", "食材", "水果", "熱炒", "漢堡與主餐", "比薩"};
    static final String[] CHANNELS = {"全部", "台灣外食", "連鎖早餐", "超商", "浩克健康餐盒", "已收藏", "自訂", "淡水五花馬", "食材資料", "連鎖飲料店", "夜市小吃", "速食店", "快炒店", "便當店", "點心", "水果", "傳統市場"};
    static final int ALL = 0;
    static final int TAIWAN = 1;
    static final int BREAKFAST = 2;
    static final int CONVENIENCE = 3;
    static final int HULK = 4;
    static final int FAVORITES = 5;
    static final int CUSTOM = 6;
    static final int DUMPLINGS = 7;
    static final int INGREDIENTS = 8;
    static final int DRINK_SHOPS = 9;
    static final int NIGHT_MARKET = 10;
    static final int FAST_FOOD = 11;
    static final int STIR_FRY = 12;
    static final int BENTO = 13;
    static final int SNACKS = 14;
    static final int FRUIT = 15;
    static final int MARKET = 16;

    static final int SNACK_MEAL = 3;
    static final int FRUIT_MEAL = 4;
    static final int SEARCH_RANKS = 7;
    static final int SNACK_GROUP = 5;
    static final int FRUIT_GROUP = 15;
    static final int STIR_FRY_GROUP = 16;
    static final int FAST_FOOD_MAIN_GROUP = 17;
    static final int PIZZA_GROUP = 18;

    private static final String[] STARTER_FOODS = {
        "egg-pancake|原味蛋餅|0|1 份（約 105 g）|280|9|30|14",
        "cheese-pancake|起司蛋餅|0|1 份（約 125 g）|340|13|32|18",
        "tuna-pancake|鮪魚蛋餅|0|1 份（約 140 g）|360|16|33|18",
        "radish-cake|蘿蔔糕|0|2 片（約 120 g）|210|4|35|6",
        "radish-egg|蘿蔔糕加蛋|0|2 片加 1 顆蛋|300|10|35|13",
        "toast-egg|火腿蛋吐司|0|1 份（約 130 g）|330|16|31|16",
        "tuna-toast|鮪魚蛋吐司|0|1 份（約 150 g）|375|20|32|19",
        "peanut-toast|花生厚片吐司|0|1 片（約 85 g）|330|9|37|16",
        "cheese-toast|起司蛋吐司|0|1 份（約 130 g）|350|15|32|18",
        "pork-burger|里肌豬排蛋漢堡|0|1 個（約 180 g）|480|24|45|23",
        "rice-roll|傳統飯糰|0|1 個（約 220 g）|540|14|78|19",
        "sesame-dough|燒餅油條|0|1 套（約 150 g）|545|11|65|27",
        "scallion-pancake|蔥抓餅加蛋|0|1 份（約 150 g）|460|12|42|27",
        "bun|白饅頭|0|1 個（約 100 g）|240|7|49|2",
        "steamed-pork|鮮肉包|0|1 個（約 110 g）|285|11|35|11",
        "noodle-egg|鐵板麵加蛋|1|1 份（約 290 g）|520|16|70|19",
        "braised-rice|滷肉飯|1|1 小碗（約 200 g）|420|10|57|16",
        "chicken-rice|雞肉飯|1|1 小碗（約 200 g）|395|15|59|11",
        "pork-bento|排骨便當|1|1 盒（約 530 g）|860|32|104|35",
        "chicken-bento|雞腿便當|1|1 盒（約 550 g）|900|38|98|40",
        "dry-noodles|乾麵|1|1 碗（約 270 g）|440|13|63|15",
        "beef-noodles|紅燒牛肉麵|1|1 碗（約 650 g）|680|32|80|25",
        "cold-noodles|芝麻涼麵|1|1 盒（約 300 g）|530|16|68|22",
        "dumplings|豬肉水餃|1|10 顆（約 220 g）|450|19|53|18",
        "boiled-egg|水煮蛋|2|1 顆（可食部約 50 g）|75|6.5|0.5|5.2",
        "tea-egg|茶葉蛋|2|1 顆（可食部約 50 g）|75|6.5|0.7|5",
        "hash-brown|炸薯餅|2|1 片（約 60 g）|155|2|17|9",
        "greens|燙青菜|2|1 盤（約 150 g）|95|3|8|5.7",
        "corn-soup|玉米濃湯|2|1 碗（約 250 mL）|185|5|25|7",
        "banana|香蕉|15|1 根（可食部約 110 g）|100|1.2|24|0.3",
        "soy-unsweetened|無糖豆漿|3|1 杯（350 mL）|115|10.5|6|5.4",
        "soy-sweetened|有糖豆漿|3|1 杯（350 mL）|190|10|24|6",
        "milk-tea|早餐店奶茶|3|1 杯（350 mL）|210|2|35|7",
        "black-tea|有糖紅茶|3|1 杯（350 mL）|115|0|29|0",
        "black-coffee|無糖美式咖啡|3|1 杯（350 mL）|8|0.5|1|0.2",
        "latte|無糖拿鐵|3|1 杯（350 mL）|155|8|12|8",
        "fresh-milk|全脂鮮奶|3|1 杯（240 mL）|150|8|12|8"
    };

    static final class Nutrients {
        final double calories;
        final double protein;
        final double carbs;
        final double fat;

        Nutrients(double calories, double protein, double carbs, double fat) {
            this.calories = calories;
            this.protein = protein;
            this.carbs = carbs;
            this.fat = fat;
        }

        Nutrients times(double multiplier) {
            return new Nutrients(calories * multiplier, protein * multiplier, carbs * multiplier, fat * multiplier);
        }

        Nutrients plus(Nutrients other) {
            return new Nutrients(calories + other.calories, protein + other.protein,
                    carbs + other.carbs, fat + other.fat);
        }

        static Nutrients from(JSONObject row) {
            return new Nutrients(row.optDouble("kcal", 0), row.optDouble("protein", 0),
                    row.optDouble("carbs", 0), row.optDouble("fat", 0));
        }
    }

    static final class Food {
        final String id;
        final String name;
        final String serving;
        final int group;
        final Nutrients nutrients;
        final int channel;
        final String brand;
        final String sourceNote;
        final String sourceUrl;
        final boolean familyHealthBox;
        private final String searchable;

        Food(String id, String name, String serving, int group, Nutrients nutrients) {
            this(id, name, serving, group, nutrients, group == 4 ? CUSTOM : TAIWAN, "",
                    group == 4 ? CUSTOM_SOURCE : "一般份量估算", "");
        }

        Food(String id, String name, String serving, int group, Nutrients nutrients,
             int channel, String brand, String sourceNote, String sourceUrl) {
            this(id, name, serving, group, nutrients, channel, brand, sourceNote, sourceUrl, "");
        }

        Food(String id, String name, String serving, int group, Nutrients nutrients,
             int channel, String brand, String sourceNote, String sourceUrl, String synonyms) {
            this.id = id;
            this.name = name;
            this.serving = serving;
            this.group = group;
            this.nutrients = nutrients;
            this.channel = channel;
            this.brand = brand;
            this.sourceNote = sourceNote;
            this.sourceUrl = sourceUrl;
            this.familyHealthBox = brand.equals("全家") && synonyms.contains("健康志向餐盒");
            this.searchable = searchable(name + " " + serving + " " + GROUPS[group] + " "
                    + CHANNELS[channel] + " " + brand + " " + synonyms
                    + (brand.equals("7-ELEVEN") ? " 711 7-11 統一超商" : ""));
        }

        static String[] searchTerms(String query) {
            return searchable(query.trim()).split("\\s+");
        }

        boolean matches(String[] query) {
            for (String token : query) {
                if (!searchable.contains(token)) {
                    return false;
                }
            }
            return true;
        }

        int searchRank(String query, boolean favorite) {
            String key = searchable(query);
            String title = searchable(name);
            if (title.equals(key)) return 0;
            if (title.startsWith(key)) return 1;
            if (title.contains(key)) return 2;
            String nameAndBrand = title + " " + searchable(brand);
            boolean matchedNameOrBrand = true;
            for (String term : searchTerms(query)) {
                if (!nameAndBrand.contains(term)) matchedNameOrBrand = false;
            }
            if (matchedNameOrBrand) return 3;
            return favorite ? 4 : channel == INGREDIENTS ? 6 : 5;
        }

        private static String searchable(String value) {
            return java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                    .replace("臺", "台").replace("飯團", "飯糰").replace("鷄", "雞")
                    .replaceAll("85\\s*[°度]?\\s*c", "85度c").replace("披薩", "比薩")
                    .replace("五十嵐", "50嵐").replace("鹹酥雞", "鹽酥雞").replace("熱炒", "快炒")
                    .replace("晧", "浩").replace("皓克", "浩克");
        }

        static Food custom(JSONObject row) {
            return new Food(row.optString("id"), row.optString("name"), row.optString("serving"),
                    4, Nutrients.from(row), CUSTOM, "", row.optString("sourceNote", CUSTOM_SOURCE), "");
        }
    }

    private final SharedPreferences preferences;
    private JSONObject state;
    private final List<Food> catalog;

    FoodData(Context context) throws JSONException {
        preferences = context.getSharedPreferences("foodlife", Context.MODE_PRIVATE);
        state = new JSONObject(preferences.getString("state", "{}"));
        catalog = readCatalog(context);
        for (Ingredients.Item item : Ingredients.load(context).values()) {
            catalog.add(item.food);
        }
    }

    void refresh() throws JSONException {
        state = new JSONObject(preferences.getString("state", "{}"));
    }

    List<Food> foods() {
        List<Food> foods = new ArrayList<>();
        for (int i = custom().length() - 1; i >= 0; i--) {
            foods.add(Food.custom(custom().optJSONObject(i)));
        }
        foods.addAll(catalog);
        return foods;
    }

    private static List<Food> readCatalog(Context context) {
        List<Food> foods = new ArrayList<>();
        for (String definition : STARTER_FOODS) {
            String[] columns = definition.split("\\|");
            String name = columns[1];
            int group = Integer.parseInt(columns[2]);
            int channel = group == FRUIT_GROUP ? FRUIT : name.endsWith("便當") ? BENTO : TAIWAN;
            foods.add(new Food(columns[0], name, columns[3], group, nutrients(columns),
                    channel, "", "一般份量估算", ""));
        }
        int id = context.getResources().getIdentifier("food_catalog", "raw", context.getPackageName());
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getResources().openRawResource(id), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || line.charAt(0) == '#') {
                    continue;
                }
                String[] fields = line.split("\\t", -1);
                foods.add(new Food(fields[0], fields[1], fields[3], Integer.parseInt(fields[2]), nutrients(fields),
                        Integer.parseInt(fields[8]), fields[9], fields[10], fields[11],
                        fields.length > 12 ? fields[12] : ""));
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to open the bundled food catalog", ex);
        }
        return foods;
    }

    private static Nutrients nutrients(String[] fields) {
        return new Nutrients(Double.parseDouble(fields[4]), Double.parseDouble(fields[5]),
                Double.parseDouble(fields[6]), Double.parseDouble(fields[7]));
    }

    int caloriesGoal() {
        return state.optInt("goal", 0);
    }

    double weightGoal() {
        return state.optDouble("weightGoal", 0);
    }

    void saveGoals(int calories, double weight) {
        write(state, "goal", calories);
        write(state, "weightGoal", weight);
        persist();
    }

    JSONObject weights() {
        JSONObject values = state.optJSONObject("weights");
        return values == null ? new JSONObject() : values;
    }

    void saveWeight(String date, double weight) {
        JSONObject values = weights();
        write(values, date, weight);
        write(state, "weights", values);
        persist();
    }

    void removeWeight(String date) {
        weights().remove(date);
        persist();
    }

    boolean favorite(Food food) {
        return favorites().optBoolean(food.id);
    }

    void toggleFavorite(Food food) {
        JSONObject favorites = favorites();
        if (favorites.optBoolean(food.id)) {
            favorites.remove(food.id);
        } else {
            write(favorites, food.id, true);
        }
        write(state, "favorites", favorites);
        persist();
    }

    void saveCustomFood(Food food) {
        JSONObject record = nutritionRow(food.nutrients);
        write(record, "id", food.id);
        write(record, "name", food.name);
        write(record, "serving", food.serving);
        write(record, "sourceNote", food.sourceNote);
        JSONArray foods = custom();
        foods.put(record);
        write(state, "custom", foods);
        persist();
    }

    JSONArray entries() {
        return array("entries");
    }

    static final class DiaryDraft {
        final java.time.LocalDate date;
        final int meal;
        final Food food;
        final double portions;

        DiaryDraft(java.time.LocalDate date, int meal, Food food, double portions) {
            this.date = date;
            this.meal = meal;
            this.food = food;
            this.portions = portions;
        }
    }

    void addDiaryEntries(List<DiaryDraft> drafts) {
        if (drafts.isEmpty()) return;
        JSONArray entries = entries();
        for (DiaryDraft draft : drafts) entries.put(entry(draft.date.toString(), draft.meal, draft.food, draft.portions));
        write(state, "entries", entries);
        persist();
    }

    void addEntry(String date, int meal, Food food, double portions) {
        JSONArray entries = entries();
        entries.put(entry(date, meal, food, portions));
        write(state, "entries", entries);
        persist();
    }

    void addPhotoEntries(String date, int meal, List<Food> foods, double[] grams) {
        JSONArray entries = entries();
        for (int i = 0; i < foods.size(); i++) {
            entries.put(entry(date, meal, foods.get(i), grams[i] / 100));
        }
        write(state, "entries", entries);
        persist();
    }

    private JSONObject entry(String date, int meal, Food food, double portions) {
        JSONObject row = nutritionRow(food.nutrients.times(portions));
        write(row, "date", date);
        write(row, "meal", meal);
        write(row, "name", food.name);
        write(row, "brand", food.brand);
        write(row, "serving", food.serving);
        write(row, "portions", portions);
        if (food.channel == INGREDIENTS) {
            write(row, "grams", portions * 100);
        }
        return row;
    }

    void removeEntry(int index) {
        entries().remove(index);
        persist();
    }

    private JSONArray custom() {
        return array("custom");
    }

    private JSONObject favorites() {
        JSONObject values = state.optJSONObject("favorites");
        return values == null ? new JSONObject() : values;
    }

    private JSONArray array(String key) {
        JSONArray array = state.optJSONArray(key);
        return array == null ? new JSONArray() : array;
    }

    private JSONObject nutritionRow(Nutrients amount) {
        JSONObject row = new JSONObject();
        write(row, "kcal", amount.calories);
        write(row, "protein", amount.protein);
        write(row, "carbs", amount.carbs);
        write(row, "fat", amount.fat);
        return row;
    }

    private void persist() {
        preferences.edit().putString("state", state.toString()).apply();
    }

    private static void write(JSONObject object, String key, Object value) {
        try {
            object.put(key, value);
        } catch (JSONException ex) {
            throw new IllegalArgumentException("Invalid food journal value", ex);
        }
    }
}
