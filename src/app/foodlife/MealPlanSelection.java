package app.foodlife;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.net.ssl.HttpsURLConnection;

final class MealPlanSelection {
    private static final String PROMPT = "用台灣繁體中文替使用者從提供的 FoodLife 資料庫候選搭配三餐。"
            + "每餐只可使用該餐 foods 中的 id，每個 id 最多一次，不得增加候選以外的食物。"
            + "看每道食物的 unit 填 amount。unit=g 填克數（例如清肉填 150 就是 150 g）；unit=servings 填份數（例如 0.5 半份）。"
            + "每餐先選一項 primary，再視需要挑最多四項 extras。heat 是每 100 g 或一份的熱量，依實際克數或份數加總接近 budget。"
            + "若有 preferred_ids，primary 必須選其中一項。遵守使用者飲食偏好，避開不吃的食材。"
            + "每餐搭配主食與蛋白質，適量加入蔬果。食材 5–500 g，油最多 30 g，外食和自訂食物 0.25–4 份。自己煮搭配主食、蛋白質和蔬菜。"
            + "每個選項只回傳 id 和 amount。";

    static byte[] requestBody(String model, int goal, String preferences, MealPlanCatalog.Style[] styles,
                              List<List<MealPlanCatalog.Choice>> choices, MealPlanAi.Plan previous) throws JSONException {
        int[] budgets = MealPlanAi.mealBudgets(goal);
        JSONObject input = new JSONObject().put("daily_goal_kcal", goal).put("preferences", preferences);
        JSONObject schemaMeals = new JSONObject();
        JSONObject id = new JSONObject().put("type", "integer");
        JSONObject quantity = new JSONObject().put("type", "number");
        JSONObject item = MealPlanAi.object(new JSONObject().put("id", id).put("amount", quantity));
        JSONObject items = new JSONObject().put("type", "array").put("items", item);
        for (int meal = 0; meal < MealPlanAi.MEAL_KEYS.length; meal++) {
            Set<String> recent = previousIds(previous, meal);
            List<MealPlanCatalog.Choice> candidates = choices.get(meal);
            JSONArray foods = new JSONArray();
            JSONArray preferredIds = new JSONArray();
            for (int i = 0; i < candidates.size(); i++) {
                MealPlanCatalog.Choice choice = candidates.get(i);
                FoodData.Food food = choice.food;
                if (choice.preferred) preferredIds.put(i + 1);
                foods.put(new JSONObject().put("id", i + 1).put("name", food.name)
                        .put("source", source(food)).put("reference", food.serving)
                        .put("unit", food.channel == FoodData.INGREDIENTS ? "g" : "servings")
                        .put("heat", Math.round(food.nutrients.calories * 10) / 10.0)
                        .put("priority", choice.preferred)
                        .put("used_last_time", recent.contains(food.id)));
            }
            String key = MealPlanAi.MEAL_KEYS[meal];
            JSONObject mealInput = new JSONObject().put("style", styles[meal].label).put("budget", budgets[meal])
                    .put("foods", foods);
            JSONObject primary = item;
            if (preferredIds.length() > 0) {
                mealInput.put("preferred_ids", preferredIds);
                JSONObject requiredId = new JSONObject().put("type", "integer").put("enum", preferredIds);
                primary = MealPlanAi.object(new JSONObject().put("id", requiredId).put("amount", quantity));
            }
            input.put(key, mealInput);
            schemaMeals.put(key, MealPlanAi.object(new JSONObject().put("primary", primary).put("extras", items)));
        }
        JSONArray messages = new JSONArray()
                .put(MealChatAi.message("system", PROMPT + "重產時，在符合偏好及熱量的前提下，優先用未選過的品項。"))
                .put(MealChatAi.message("user", input.toString()));
        JSONObject format = new JSONObject().put("type", "json_schema").put("json_schema",
                new JSONObject().put("name", "foodlife_catalog_menu").put("strict", true)
                        .put("schema", MealPlanAi.object(schemaMeals)));
        return new JSONObject().put("model", model).put("messages", messages).put("temperature", 0.45)
                .put("max_tokens", 900).put("response_format", format).toString().getBytes(StandardCharsets.UTF_8);
    }

    static MealPlanAi.Plan generate(PhotoAiSettings.Config config, int goal, String preferences,
                                    MealPlanCatalog.Style[] styles, List<List<MealPlanCatalog.Choice>> choices,
                                    MealPlanAi.Plan previous) throws IOException, JSONException {
        byte[] body = requestBody(config.model, goal, preferences, styles, choices, previous);
        String response = MealPhotoAi.requestJson(body, config,
                uri -> (HttpsURLConnection) uri.toURL().openConnection());
        return resolve(MealPhotoAi.completedContent(response), goal, styles, choices);
    }

    static MealPlanAi.Plan resolve(String raw, int goal, MealPlanCatalog.Style[] styles,
                                   List<List<MealPlanCatalog.Choice>> choices) throws JSONException {
        JSONObject answer = new JSONObject(raw);
        int[] budgets = MealPlanAi.mealBudgets(goal);
        List<MealPlanAi.Meal> meals = new ArrayList<>();
        for (int meal = 0; meal < MealPlanAi.MEAL_KEYS.length; meal++) {
            List<MealPlanCatalog.Choice> candidates = choices.get(meal);
            JSONObject mealAnswer = answer.getJSONObject(MealPlanAi.MEAL_KEYS[meal]);
            JSONObject primary = mealAnswer.getJSONObject("primary");
            JSONArray extras = mealAnswer.getJSONArray("extras");
            if (extras.length() >= MealPlanAi.MAX_FOODS) throw new JSONException("Invalid meal");
            Set<Integer> used = new HashSet<>();
            List<Serving> servings = new ArrayList<>();
            boolean hasPreferred = candidates.stream().anyMatch(choice -> choice.preferred);
            for (int i = 0; i <= extras.length(); i++) {
                JSONObject row = i == 0 ? primary : extras.getJSONObject(i - 1);
                double id = row.optDouble("id");
                double amount = row.optDouble("amount");
                if (!Double.isFinite(id) || id < 1 || id > candidates.size()
                        || id != Math.floor(id) || !used.add((int) id)) {
                    throw new JSONException("Unknown or repeated food");
                }
                MealPlanCatalog.Choice choice = candidates.get((int) id - 1);
                if (i == 0 && hasPreferred && !choice.preferred) throw new JSONException("Missing preferred food");
                boolean grams = choice.food.channel == FoodData.INGREDIENTS;
                if (!Double.isFinite(amount) || amount <= 0 || amount > (grams ? 650 : 8)) {
                    throw new JSONException("Invalid quantity");
                }
                servings.add(new Serving(choice.food, grams ? amount / 100 : amount));
            }
            meals.add(new MealPlanAi.Meal(FoodData.MEALS[meal], fit(servings, budgets[meal]), styles[meal].label));
        }
        return new MealPlanAi.Plan(meals);
    }

    private static List<MealPlanAi.Food> fit(List<Serving> servings, int budget) throws JSONException {
        int total = 0;
        for (Serving serving : servings) total += serving.calories();
        if (total == 0) throw new JSONException("Meal has no calories");
        double scale = Math.abs(total - budget) <= budget * 0.05 ? 1
                : Math.max(0.65, Math.min(1.5, (double) budget / total));
        List<MealPlanAi.Food> initial = new ArrayList<>();
        List<MealPlanAi.Food> adjusted = new ArrayList<>();
        int adjustedTotal = 0;
        for (Serving serving : servings) {
            initial.add(serving.line());
            Serving resized = new Serving(serving.food, serving.amount * scale);
            adjusted.add(resized.line());
            adjustedTotal += resized.calories();
        }
        return Math.abs(budget - adjustedTotal) < Math.abs(budget - total) ? adjusted : initial;
    }

    private static final class Serving {
        final FoodData.Food food;
        final double amount;

        Serving(FoodData.Food food, double amount) {
            this.food = food;
            if (food.channel == FoodData.INGREDIENTS) {
                boolean oil = food.id.startsWith("tfda-M");
                this.amount = Math.max(0.05, Math.min(oil ? 0.3 : 5, Math.round(amount * 20) / 20.0));
            } else {
                this.amount = Math.max(0.25, Math.min(4, Math.round(amount * 4) / 4.0));
            }
        }

        int calories() { return (int) Math.round(food.nutrients.calories * amount); }

        MealPlanAi.Food line() {
            int grams = food.channel == FoodData.INGREDIENTS ? (int) Math.round(100 * amount) : 0;
            String quantity = new java.text.DecimalFormat("0.##",
                    java.text.DecimalFormatSymbols.getInstance(java.util.Locale.TAIWAN)).format(amount);
            String portion;
            if (grams != 0) portion = grams + " g";
            else if (amount == 1) portion = food.serving;
            else if ("1 份".equals(food.serving)) portion = quantity + " 份";
            else portion = quantity + " 份（每份 " + food.serving + "）";
            return new MealPlanAi.Food(food.name, portion, grams, calories(), food.id, source(food));
        }
    }

    static Set<String> previousIds(MealPlanAi.Plan previous, int meal) {
        Set<String> recent = new HashSet<>();
        if (previous != null) {
            for (MealPlanAi.Food food : previous.meals.get(meal).foods) recent.add(food.id);
        }
        return recent;
    }

    private static String source(FoodData.Food food) {
        if (food.channel == FoodData.CUSTOM) {
            return FoodData.AI_ESTIMATE_SOURCE.equals(food.sourceNote) ? "自訂 · AI 營養估算" : "自訂食物";
        }
        if (food.channel == FoodData.INGREDIENTS) return food.brand + "食材";
        return food.brand.isEmpty() ? FoodData.CHANNELS[food.channel] : food.brand;
    }

    private MealPlanSelection() {}
}
