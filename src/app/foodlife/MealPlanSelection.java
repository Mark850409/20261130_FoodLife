package app.foodlife;

import org.json.JSONException;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.net.ssl.HttpsURLConnection;

final class MealPlanSelection {
    static MealPlanAi.Plan generate(PhotoAiSettings.Config config, int goal, String preferences,
                                    MealPlanCatalog.Style[] styles, List<List<MealPlanCatalog.Choice>> choices,
                                    MealPlanAi.Plan previous) throws IOException, JSONException {
        MealPlanOptions options = new MealPlanOptions(goal, styles, choices, previous);
        options.requireComplete();
        return options.select(request(config, options.requestBody(config.model, preferences)), preferences);
    }

    private static String request(PhotoAiSettings.Config config, byte[] body) throws IOException, JSONException {
        String response = MealPhotoAi.requestJson(body, config,
                uri -> (HttpsURLConnection) uri.toURL().openConnection());
        return MealPhotoAi.completedContent(response);
    }

    static final class MenuCombinationException extends JSONException {
        private static final long serialVersionUID = 1L;

        MenuCombinationException(String meal, String reason) {
            super(meal + "：" + reason);
        }
    }

    static final class Serving {
        final FoodData.Food food;
        final double amount;
        final MealPlanRules.Role role;

        Serving(FoodData.Food food, int meal, double amount) {
            this.food = food;
            this.role = MealPlanRules.role(food);
            this.amount = MealPlanRules.amount(food, role, meal, amount);
        }

        MealPlanAi.Food line() {
            int grams = MealPlanRules.ingredient(food) ? (int) Math.round(100 * amount) : 0;
            String portion;
            if (grams != 0) portion = grams + " g";
            else if (amount == 1) portion = food.serving;
            else if (MealPlanRules.slices(food)) portion = (int) amount + " 片";
            else portion = "半份（每份 " + food.serving + "）";
            int calories = (int) Math.round(food.nutrients.calories * amount);
            return new MealPlanAi.Food(MarketFoods.title(food), portion, grams, calories, food.id, source(food));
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
