package app.foodlife;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;

final class MealChatAi {
    private static final int LIMIT = 16;
    private static final Pattern PORTION = Pattern.compile(
            "^(?:約\\s*)?([0-9]+(?:[.,][0-9]+)?|半|一|二|兩|三|四|五|六|七|八|九|十)\\s*"
                    + "(公克|克|g|份|碗|杯|片|個|顆|包|罐|瓶|塊)(?:\\s*\\([^()]+\\))?$",
            Pattern.CASE_INSENSITIVE);
    private static final String PROMPT = "你是 FoodLife 的台灣飲食日記助理，用繁體中文簡短回答。"
            + "把使用者確實吃過或明確要求記錄的食物整理成待確認項目，包含早餐、午餐、晚餐、點心或水果。"
            + "餐別用 breakfast、lunch、dinner、snack、fruit。水果若明確說在早餐、午餐或晚餐吃，保留使用者所說的餐別。用 YYYY-MM-DD；沒有日期時沿用目前日記日期。"
            + "日期措辭如今天、昨天以提供的裝置日期換算。缺少餐別、份量或品名時，問一句確認。"
            + "聊天、建議、假設和未吃過的食物不建立項目。尚未儲存的項目可依後續訊息更正或補上。"
            + "每則回答的 entries 要包含全部尚待確認的有效項目，使用者取消的項目移除。"
            + "unit 只用 servings（份、碗、杯、片等）或 grams（克）。amount 是使用者描述的數量，必須大於零。"
            + "例如早餐無糖豆漿1杯，caption 寫 1 杯、unit 寫 servings、amount 寫 1；營養未知也不能把 amount 填 0。"
            + "回覆只說已整理或請確認，使用者尚未按確認，所以不要說已記錄或已加入日記。"
            + "營養欄為所填份量的總量，用常見份量粗估，不可假稱有官方資料。無合理估算填 0。"
            + "品名用簡短常見名稱，如雞肉飯、無糖豆漿，份量文字寫 caption。沒有可記錄項目時 entries 為空陣列。";

    static final class Item {
        final LocalDate date;
        final int meal;
        final String name;
        final String caption;
        final boolean grams;
        final double amount;
        final FoodData.Nutrients facts;

        Item(LocalDate date, int meal, String name, String caption, boolean grams, double amount,
             FoodData.Nutrients facts) {
            this.date = date;
            this.meal = meal;
            this.name = name;
            this.caption = caption;
            this.grams = grams;
            this.amount = amount;
            this.facts = facts;
        }

        FoodData.DiaryDraft resolve(List<FoodData.Food> foods, Map<String, Ingredients.Item> ingredients) {
            if (grams) {
                String code = Ingredients.matchServedFood(ingredients, name, name);
                Ingredients.Item item = ingredients.get(code);
                if (item != null) return new FoodData.DiaryDraft(date, meal, item.food, amount / 100);
            } else {
                String normalized = Ingredients.normalizeName(name);
                for (FoodData.Food food : foods) {
                    if (food.channel != FoodData.INGREDIENTS && Ingredients.normalizeName(food.name).equals(normalized)) {
                        return new FoodData.DiaryDraft(date, meal, food, amount);
                    }
                }
            }
            if (facts.calories == 0 && facts.protein + facts.carbs + facts.fat == 0) return null;
            FoodData.Food estimate = new FoodData.Food("", name, caption, 4, facts,
                    FoodData.CUSTOM, "", FoodData.AI_ESTIMATE_SOURCE, "");
            return new FoodData.DiaryDraft(date, meal, estimate, 1);
        }
    }

    static final class Answer {
        final String reply;
        final List<Item> items;
        final int skipped;

        Answer(String reply, List<Item> items, int skipped) {
            this.reply = reply;
            this.items = items;
            this.skipped = skipped;
        }
    }

    static byte[] requestBody(String model, LocalDate today, LocalDate journalDate, JSONArray turns, String pending)
            throws JSONException {
        String context = PROMPT + "\n裝置今天：" + today + "。目前日記日期：" + journalDate + "。";
        if (!pending.isEmpty()) context += "\n前次待確認資料：" + new JSONObject(pending).optJSONArray("entries");
        JSONArray messages = new JSONArray().put(message("system", context));
        for (int i = Math.max(0, turns.length() - 8); i < turns.length(); i++) messages.put(turns.getJSONObject(i));
        JSONObject fields = new JSONObject();
        JSONArray required = new JSONArray();
        for (String key : new String[] {"date", "meal", "name", "caption", "unit", "amount", "kcal", "protein", "carbs", "fat"}) {
            boolean number = "amount kcal protein carbs fat".contains(key);
            JSONObject field = new JSONObject().put("type", number ? "number" : "string");
            if ("amount".equals(key)) field.put("minimum", 0.01);
            fields.put(key, field);
            required.put(key);
        }
        JSONObject row = new JSONObject().put("type", "object").put("properties", fields)
                .put("required", required).put("additionalProperties", false);
        JSONObject schema = new JSONObject().put("type", "object").put("additionalProperties", false)
                .put("required", new JSONArray().put("reply").put("entries"))
                .put("properties", new JSONObject().put("reply", new JSONObject().put("type", "string"))
                        .put("entries", new JSONObject().put("type", "array").put("items", row).put("maxItems", LIMIT)));
        JSONObject format = new JSONObject().put("type", "json_schema")
                .put("json_schema", new JSONObject().put("name", "foodlife_chat").put("strict", true).put("schema", schema));
        return new JSONObject().put("model", model).put("messages", messages).put("temperature", 0)
                .put("max_tokens", 1400).put("response_format", format).toString().getBytes(StandardCharsets.UTF_8);
    }

    static JSONObject message(String role, String text) throws JSONException {
        return new JSONObject().put("role", role).put("content", text);
    }

    static String respond(PhotoAiSettings.Config config, LocalDate today, LocalDate journalDate, JSONArray turns,
                          String pending) throws IOException, JSONException {
        String response = MealPhotoAi.requestJson(requestBody(config.model, today, journalDate, turns, pending),
                config, uri -> (HttpsURLConnection) uri.toURL().openConnection());
        return MealPhotoAi.completedContent(response);
    }

    static Answer parse(String content) throws JSONException {
        JSONObject reply = new JSONObject(content);
        JSONArray rows = reply.getJSONArray("entries");
        if (rows.length() > LIMIT) throw new JSONException("Too many diary entries");
        List<Item> items = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            Item item = parseItem(rows.optJSONObject(i));
            if (item != null) items.add(item);
        }
        String text = reply.optString("reply").trim()
                .replaceAll("已(?:經)?(?:成功)?(?:幫你|為你)?(?:記錄|儲存|加入日記)", "已整理");
        if (text.length() > 800) text = text.substring(0, 800);
        return new Answer(text, items, rows.length() - items.size());
    }

    private static Item parseItem(JSONObject row) {
        if (row == null) return null;
        LocalDate date;
        try {
            date = LocalDate.parse(row.optString("date"));
        } catch (java.time.DateTimeException invalid) {
            return null;
        }
        int meal;
        switch (row.optString("meal")) {
            case "breakfast": meal = 0; break;
            case "lunch": meal = 1; break;
            case "dinner": meal = 2; break;
            case "snack": meal = FoodData.SNACK_MEAL; break;
            case "fruit": meal = FoodData.FRUIT_MEAL; break;
            default: return null;
        }
        String unit = row.optString("unit");
        boolean grams = "grams".equals(unit);
        if (!grams && !"servings".equals(unit)) return null;
        String name = row.optString("name").trim();
        String caption = row.optString("caption").trim();
        double amount = row.optDouble("amount");
        if (name.isEmpty() || name.length() > 70 || caption.isEmpty() || caption.length() > 70) return null;
        double captionAmount = portionFromCaption(caption, grams);
        if (validPortion(captionAmount, grams)) amount = captionAmount;
        if (!validPortion(amount, grams)) return null;
        double kcal = nutrient(row, "kcal", 100000);
        double protein = nutrient(row, "protein", 10000);
        double carbs = nutrient(row, "carbs", 10000);
        double fat = nutrient(row, "fat", 10000);
        FoodData.Nutrients facts = Double.isNaN(kcal + protein + carbs + fat)
                ? new FoodData.Nutrients(0, 0, 0, 0) : new FoodData.Nutrients(kcal, protein, carbs, fat);
        return new Item(date, meal, name, caption, grams, amount, facts);
    }

    private static boolean validPortion(double amount, boolean grams) {
        return Double.isFinite(amount) && amount >= 0.01 && amount <= (grams ? 10000 : 100);
    }

    private static double portionFromCaption(String caption, boolean grams) {
        Matcher match = PORTION.matcher(Ingredients.normalizeName(caption));
        if (!match.matches()) return Double.NaN;
        String unit = match.group(2);
        boolean gramUnit = "公克".equals(unit) || "克".equals(unit) || "g".equalsIgnoreCase(unit);
        if (gramUnit != grams) return Double.NaN;
        String amount = match.group(1);
        if ("半".equals(amount)) return 0.5;
        if ("兩".equals(amount)) return 2;
        int chinese = "一二三四五六七八九十".indexOf(amount);
        if (chinese >= 0) return chinese + 1;
        try {
            return Double.parseDouble(amount.replace(',', '.'));
        } catch (NumberFormatException invalid) {
            return Double.NaN;
        }
    }

    private static double nutrient(JSONObject row, String key, double max) {
        double value = row.optDouble(key);
        return Double.isFinite(value) && value >= 0 && value <= max ? value : Double.NaN;
    }

    private MealChatAi() {}
}
