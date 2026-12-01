package app.foodlife;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

final class MealPlanAi {
    static final int MAX_GOAL = 100000;
    static final int MAX_FOODS = 5;
    static final String[] MEAL_KEYS = {"breakfast", "lunch", "dinner"};

    static final class Food {
        final String name;
        final String portion;
        final int grams;
        final int kcal;
        final String id;
        final String source;

        Food(String name, String portion, int grams, int kcal) {
            this(name, portion, grams, kcal, "", "");
        }

        Food(String name, String portion, int grams, int kcal, String id, String source) {
            this.id = id;
            this.source = source;
            this.name = name;
            this.portion = portion;
            this.grams = grams;
            this.kcal = kcal;
        }
    }

    static final class Meal {
        final String name;
        final List<Food> foods;
        final int calories;
        final String style;

        Meal(String name, List<Food> foods) {
            this(name, foods, "");
        }

        Meal(String name, List<Food> foods, String style) {
            this.name = name;
            this.style = style;
            this.foods = foods;
            int sum = 0;
            for (Food food : foods) sum += food.kcal;
            calories = sum;
        }
    }

    static final class Plan {
        final List<Meal> meals;
        final int calories;

        Plan(List<Meal> meals) {
            this.meals = meals;
            int sum = 0;
            for (Meal meal : meals) sum += meal.calories;
            calories = sum;
        }
    }

    static JSONObject object(JSONObject fields) throws JSONException {
        return new JSONObject().put("type", "object").put("properties", fields)
                .put("required", fields.names()).put("additionalProperties", false);
    }

    static JSONObject snapshot(Plan plan) throws JSONException {
        JSONObject result = new JSONObject();
        for (int i = 0; i < MEAL_KEYS.length; i++) {
            Meal meal = plan.meals.get(i);
            JSONArray rows = new JSONArray();
            for (Food food : meal.foods) {
                rows.put(new JSONObject().put("name", food.name).put("portion", food.portion)
                        .put("grams", food.grams).put("kcal", food.kcal)
                        .put("id", food.id).put("source", food.source));
            }
            result.put(MEAL_KEYS[i], rows).put(MEAL_KEYS[i] + "_style", meal.style);
        }
        return result;
    }

    static Plan parse(JSONObject content) throws JSONException {
        List<Meal> meals = new ArrayList<>(MEAL_KEYS.length);
        for (int meal = 0; meal < MEAL_KEYS.length; meal++) {
            JSONArray rows = content.getJSONArray(MEAL_KEYS[meal]);
            if (rows.length() == 0 || rows.length() > MAX_FOODS) throw new JSONException("Invalid food count");
            List<Food> foods = new ArrayList<>(rows.length());
            for (int i = 0; i < rows.length(); i++) {
                JSONObject item = rows.getJSONObject(i);
                int kcal = wholeNumber(item, "kcal", 0, MAX_GOAL * 4);
                int grams = wholeNumber(item, "grams", 0, 10000);
                foods.add(new Food(text(item, "name"), text(item, "portion"), grams, kcal,
                        item.optString("id"), item.optString("source")));
            }
            Meal result = new Meal(FoodData.MEALS[meal], foods, content.optString(MEAL_KEYS[meal] + "_style"));
            if (result.calories == 0) throw new JSONException("Meal has no calories");
            meals.add(result);
        }
        return new Plan(meals);
    }

    static Plan restoreLegacyPortions(Plan plan, int goal) {
        if (Math.abs(plan.calories - goal) <= goal * 0.05) return plan;
        int[] budgets = mealBudgets(goal);
        List<Meal> meals = new ArrayList<>(plan.meals.size());
        for (int i = 0; i < plan.meals.size(); i++) {
            Meal meal = plan.meals.get(i);
            double scale = Math.max(0.65, Math.min(1.5, (double) budgets[i] / meal.calories));
            List<Food> foods = new ArrayList<>(meal.foods.size());
            for (Food food : meal.foods) {
                int grams = Math.max(1, (int) Math.round(food.grams * scale));
                if (food.grams == 0 || grams == food.grams) {
                    foods.add(food);
                } else {
                    int kcal = (int) Math.round((double) food.kcal * grams / food.grams);
                    foods.add(new Food(food.name, grams + " g", grams, kcal));
                }
            }
            meals.add(new Meal(meal.name, foods));
        }
        return new Plan(meals);
    }

    static int[] mealBudgets(int goal) {
        int breakfast = (int) Math.round(goal * 0.25);
        int lunch = (int) Math.round(goal * 0.35);
        return new int[] {breakfast, lunch, goal - breakfast - lunch};
    }

    private static int wholeNumber(JSONObject item, String key, int min, int max) throws JSONException {
        Object raw = item.get(key);
        double value = raw instanceof Number ? ((Number) raw).doubleValue() : Double.NaN;
        if (!Double.isFinite(value) || value < min || value > max || value != Math.floor(value)) {
            throw new JSONException("Invalid " + key);
        }
        return (int) value;
    }

    private static String text(JSONObject row, String key) throws JSONException {
        Object value = row.get(key);
        String text = value instanceof String ? ((String) value).replaceAll("\\s+", " ").trim() : "";
        if (text.isEmpty()) throw new JSONException("Invalid food description");
        return text;
    }

    private MealPlanAi() {}
}
