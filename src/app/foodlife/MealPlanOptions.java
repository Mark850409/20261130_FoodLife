package app.foodlife;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static app.foodlife.MealPlanRules.Role;

final class MealPlanOptions {
    private static final int OPTION_LIMIT = 18;
    private static final String PROMPT = "依使用者的飲食偏好與避吃食材，從每餐已配好份量的餐點中選擇可接受的方案。"
            + "早餐、午餐、晚餐各回傳可接受的方案 id 陣列，最建議的排在前面。可接受的都列出，以便系統搭配出接近全日熱量目標的三餐。"
            + "優先考慮台灣日常搭配、不同餐的變化與正餐完整性。若該餐沒有符合明確限制的方案，回傳空陣列。";

    private final int goal;
    private final int[] budgets;
    private final List<List<Option>> meals = new ArrayList<>();

    MealPlanOptions(int goal, MealPlanCatalog.Style[] styles, List<List<MealPlanCatalog.Choice>> choices,
                    MealPlanAi.Plan previous) {
        this.goal = goal;
        this.budgets = MealPlanAi.mealBudgets(goal);
        for (int meal = 0; meal < budgets.length; meal++) {
            meals.add(buildMeal(meal, budgets[meal], styles[meal], choices.get(meal),
                    MealPlanSelection.previousIds(previous, meal)));
        }
    }

    void requireComplete() throws MealPlanSelection.MenuCombinationException {
        for (int meal = 0; meal < meals.size(); meal++) {
            if (meals.get(meal).isEmpty()) {
                throw new MealPlanSelection.MenuCombinationException(FoodData.MEALS[meal], "找不到適合的正餐搭配");
            }
        }
    }

    static int tolerance(int goal) {
        return (int) Math.round(goal * 0.05);
    }

    byte[] requestBody(String model, String preferences) throws JSONException {
        JSONObject input = new JSONObject().put("daily_goal_kcal", goal).put("preferences", preferences);
        JSONObject schema = new JSONObject();
        for (int meal = 0; meal < meals.size(); meal++) {
            JSONArray options = new JSONArray();
            JSONArray ids = new JSONArray();
            List<Option> candidates = meals.get(meal);
            for (int i = 0; i < candidates.size(); i++) {
                Option option = candidates.get(i);
                JSONArray foods = new JSONArray();
                for (MealPlanAi.Food food : option.meal.foods) {
                    foods.put(food.name + "／" + food.source + "／" + food.portion);
                }
                ids.put(i + 1);
                options.put(new JSONObject().put("id", i + 1).put("kcal", option.meal.calories)
                        .put("foods", foods).put("repeated", option.repeated));
            }
            String key = MealPlanAi.MEAL_KEYS[meal];
            input.put(key, new JSONObject().put("budget", budgets[meal]).put("options", options));
            schema.put(key, new JSONObject().put("type", "array").put("items",
                    new JSONObject().put("type", "integer").put("enum", ids)));
        }
        JSONArray messages = new JSONArray().put(MealChatAi.message("system", PROMPT))
                .put(MealChatAi.message("user", input.toString()));
        JSONObject format = new JSONObject().put("type", "json_schema").put("json_schema",
                new JSONObject().put("name", "foodlife_meal_options").put("strict", true)
                        .put("schema", MealPlanAi.object(schema)));
        return new JSONObject().put("model", model).put("messages", messages).put("temperature", 0.2)
                .put("max_tokens", 500).put("response_format", format).toString().getBytes(StandardCharsets.UTF_8);
    }

    MealPlanAi.Plan select(String content, String preferences) throws JSONException {
        JSONObject result = new JSONObject(content);
        boolean restricted = !preferences.trim().isEmpty();
        List<List<Option>> allowed = new ArrayList<>();
        for (int meal = 0; meal < meals.size(); meal++) {
            List<Option> options = meals.get(meal);
            JSONArray ids = result.getJSONArray(MealPlanAi.MEAL_KEYS[meal]);
            List<Option> ranked = new ArrayList<>();
            Set<Integer> used = new HashSet<>();
            for (int index = 0; index < ids.length(); index++) {
                double id = ids.optDouble(index);
                if (!Double.isFinite(id) || id != Math.floor(id) || id < 1 || id > options.size()) {
                    throw new JSONException("Unknown meal option");
                }
                if (used.add((int) id)) ranked.add(options.get((int) id - 1));
            }
            if (restricted && ranked.isEmpty()) {
                throw new MealPlanSelection.MenuCombinationException(FoodData.MEALS[meal], "找不到符合飲食偏好的搭配");
            }
            if (!restricted) {
                for (int i = 0; i < options.size(); i++) {
                    if (!used.contains(i + 1)) ranked.add(options.get(i));
                }
            }
            allowed.add(ranked);
        }
        return closest(allowed);
    }

    private MealPlanAi.Plan closest(List<List<Option>> allowed) {
        List<Option> best = null;
        int bestDistance = Integer.MAX_VALUE;
        int bestScore = Integer.MAX_VALUE;
        for (Option breakfast : allowed.get(0)) {
            for (Option lunch : allowed.get(1)) {
                for (Option dinner : allowed.get(2)) {
                    List<Option> day = java.util.Arrays.asList(breakfast, lunch, dinner);
                    int total = breakfast.meal.calories + lunch.meal.calories + dinner.meal.calories;
                    int delta = Math.abs(goal - total);
                    int distance = Math.max(0, delta - tolerance(goal));
                    int score = delta;
                    Set<String> foods = new HashSet<>();
                    Set<String> sources = new HashSet<>();
                    for (int meal = 0; meal < day.size(); meal++) {
                        Option option = day.get(meal);
                        score += Math.abs(budgets[meal] - option.meal.calories)
                                + allowed.get(meal).indexOf(option) * 3 + option.penalty;
                        if (!sources.add(option.source)) score += 35;
                        for (MealPlanAi.Food item : option.meal.foods) {
                            if (!foods.add(item.id) && !item.source.endsWith("食材")) score += 80;
                        }
                    }
                    if (distance < bestDistance || (distance == bestDistance && score < bestScore)) {
                        best = day;
                        bestDistance = distance;
                        bestScore = score;
                    }
                }
            }
        }
        List<MealPlanAi.Meal> plan = new ArrayList<>();
        for (Option option : best) plan.add(option.meal);
        return new MealPlanAi.Plan(plan);
    }

    private static List<Option> buildMeal(int meal, int budget, MealPlanCatalog.Style style,
                                          List<MealPlanCatalog.Choice> choices, Set<String> recent) {
        boolean needsPreferred = choices.stream().anyMatch(choice -> choice.preferred);
        List<Option> candidates = new ArrayList<>();
        for (MealPlanCatalog.Choice anchor : choices) {
            FoodData.Food food = anchor.food;
            Role role = MealPlanRules.role(food);
            boolean home = MealPlanRules.ingredient(food);
            boolean custom = food.channel == FoodData.CUSTOM;
            if (role != Role.MAIN && !(role == Role.PROTEIN && (home || custom))) continue;
            if (!home && !custom && !anchor.preferred && !MealPlanCatalog.takeoutMain(food, meal)) continue;

            Map<Role, List<MealPlanSelection.Serving>> sides = new EnumMap<>(Role.class);
            Set<String> preferredIds = new HashSet<>();
            if (anchor.preferred) preferredIds.add(food.id);
            for (MealPlanCatalog.Choice side : choices) {
                if (food.id.equals(side.food.id) || !compatible(food, side, style)) continue;
                Role sideRole = MealPlanRules.role(side.food);
                if (sideRole == role || sideRole == Role.MAIN || (meal == 0 && sideRole == Role.OIL)) continue;
                if (!side.preferred && !MealPlanRules.ingredient(side.food)
                        && ((sideRole == Role.SIDE && side.food.nutrients.calories > 300)
                            || (sideRole == Role.DRINK && side.food.nutrients.calories > 250))) continue;
                List<MealPlanSelection.Serving> slot = sides.computeIfAbsent(sideRole, key -> new ArrayList<>());
                // Keep the amount variants for only the first few database items in each slot.
                if (slot.size() >= 8 && !side.preferred) continue;
                slot.addAll(portions(side.food, meal));
                if (side.preferred) preferredIds.add(side.food.id);
            }

            List<List<MealPlanSelection.Serving>> slots = new ArrayList<>(sides.values());
            Option[] best = new Option[3];
            List<MealPlanSelection.Serving> selected = new ArrayList<>();
            for (MealPlanSelection.Serving serving : portions(food, meal)) {
                selected.add(serving);
                search(meal, budget, style, slots, 0, selected, preferredIds, needsPreferred, recent, best);
                selected.clear();
            }
            for (Option option : best) {
                if (option != null && !candidates.contains(option)) candidates.add(option);
            }
        }

        candidates.sort(Comparator.comparingInt(option -> option.score(budget)));
        List<Option> result = new ArrayList<>();
        Map<String, Integer> perSource = new HashMap<>();
        Set<String> anchors = new HashSet<>();
        for (Option option : candidates) {
            if (perSource.getOrDefault(option.source, 0) >= 4 || !anchors.add(option.anchor)) continue;
            result.add(option);
            perSource.merge(option.source, 1, Integer::sum);
            if (result.size() == OPTION_LIMIT - 4) break;
        }
        // Reserve the closest candidates on either side of the budget before filling remaining slots.
        for (boolean over : new boolean[]{false, true}) {
            candidates.stream().filter(option -> (option.meal.calories >= budget) == over)
                    .findFirst().ifPresent(option -> { if (!result.contains(option)) result.add(option); });
        }
        int higherBudget = higherBudget(budget);
        candidates.stream().filter(option -> option.meal.calories >= budget)
                .min(Comparator.comparingInt(option -> option.score(higherBudget)))
                .ifPresent(option -> { if (!result.contains(option)) result.add(option); });
        for (Option option : candidates) {
            if (result.size() == OPTION_LIMIT) break;
            if (!result.contains(option)) result.add(option);
        }
        result.sort(Comparator.comparingInt(option -> option.score(budget)));
        return result;
    }

    private static boolean compatible(FoodData.Food anchor, MealPlanCatalog.Choice choice,
                                      MealPlanCatalog.Style style) {
        FoodData.Food side = choice.food;
        boolean home = MealPlanRules.ingredient(anchor);
        Role role = MealPlanRules.role(side);
        if (home) return MealPlanRules.ingredient(side) || side.channel == FoodData.FRUIT;
        if (MealPlanRules.ingredient(side)) return false;
        if (style == MealPlanCatalog.Style.CUSTOM) return side.channel == FoodData.CUSTOM;
        if (style == MealPlanCatalog.Style.HOME) return side.channel == FoodData.CUSTOM || side.channel == FoodData.FRUIT;
        if (side.channel == FoodData.FRUIT || side.channel == FoodData.CUSTOM) return true;
        if (anchor.channel == FoodData.CUSTOM) return choice.preferred && role == Role.DRINK;
        if (choice.preferred && side.channel == FoodData.DRINK_SHOPS && role == Role.DRINK) return true;
        if (role == Role.PROTEIN && staple(anchor) && side.channel == FoodData.STIR_FRY) return true;
        if (!anchor.brand.isEmpty()) return anchor.brand.equals(side.brand);
        return side.brand.isEmpty() && (side.channel == anchor.channel
                || (anchor.channel == FoodData.BENTO && side.channel == FoodData.TAIWAN));
    }

    private static boolean staple(FoodData.Food food) {
        return food.name.matches("(白飯|糙米飯|紫米飯|五穀飯|白粥|地瓜粥)");
    }

    private static List<MealPlanSelection.Serving> portions(FoodData.Food food, int meal) {
        Role role = MealPlanRules.role(food);
        double[] amounts = {1};
        if (MealPlanRules.ingredient(food)) {
            switch (role) {
                case MAIN:
                    boolean dryStarch = food.id.startsWith("tfda-A") && !food.name.matches(".*(飯|熟|粥).*");
                    amounts = dryStarch ? new double[]{0.6, 0.8, 1.0, 1.15}
                            : new double[]{1.5, 2.0, 2.5};
                    break;
                case PROTEIN: amounts = new double[]{1.0, 1.5, 2.0}; break;
                case VEGETABLE: amounts = new double[]{1.0, 1.5}; break;
                case OIL: amounts = new double[]{0.05, 0.1, 0.15}; break;
                default: break;
            }
        } else if (MealPlanRules.slices(food)) {
            amounts = meal == 0 ? new double[]{1, 2} : new double[]{2, 3};
        } else if (food.channel == FoodData.CUSTOM) {
            amounts = new double[]{0.5, 1};
        }
        List<MealPlanSelection.Serving> portions = new ArrayList<>();
        for (double amount : amounts) portions.add(new MealPlanSelection.Serving(food, meal, amount));
        return portions;
    }

    private static void search(int meal, int budget, MealPlanCatalog.Style style,
                               List<List<MealPlanSelection.Serving>> slots, int next,
                               List<MealPlanSelection.Serving> selected, Set<String> preferredIds,
                               boolean needsPreferred, Set<String> recent, Option[] best) {
        MealPlanSelection.Serving primary = selected.get(0);
        boolean home = MealPlanRules.ingredient(primary.food);
        int limit = meal == 0 ? 3 : home ? 5 : 4;
        if (next == slots.size() || selected.size() == limit) {
            boolean protein = false;
            boolean substantialSide = false;
            boolean vegetables = false;
            boolean preferred = false;
            int kcal = 0;
            int penalty = 0;
            int repeated = 0;
            for (MealPlanSelection.Serving serving : selected) {
                protein |= serving.role == Role.PROTEIN;
                vegetables |= serving.role == Role.VEGETABLE;
                preferred |= preferredIds.contains(serving.food.id);
                if (recent.contains(serving.food.id)) repeated++;
                int energy = (int) Math.round(serving.food.nutrients.calories * serving.amount);
                kcal += energy;
                if (serving != primary && (serving.role == Role.PROTEIN || serving.role == Role.VEGETABLE
                        || (serving.role == Role.SIDE && serving.food.group != FoodData.SNACK_GROUP))) {
                    substantialSide = true;
                }
                if (serving.role == Role.DRINK && !preferredIds.contains(serving.food.id)) penalty += 12;
                if (serving.role == Role.SIDE && serving.food.group == FoodData.SNACK_GROUP) penalty += 30;
            }
            if (kcal == 0 || (needsPreferred && !preferred) || (staple(primary.food) && !protein)) return;
            if (home && meal > 0 && (!protein || !vegetables)) return;
            if (!home && meal > 0 && (primary.food.group == 6 || primary.food.group == 7)
                    && primary.food.nutrients.calories < 375 && !substantialSide) return;
            penalty += repeated * 14;
            if (home && MarketFoods.group(primary.food) < 0) penalty += 15;
            int index = kcal >= budget ? 1 : 0;
            int high = higherBudget(budget);
            boolean improvesNearest = best[index] == null
                    || best[index].score(budget) > Math.abs(kcal - budget) * 2 + penalty;
            boolean improvesHigher = kcal >= budget && (best[2] == null
                    || best[2].score(high) > Math.abs(kcal - high) * 2 + penalty);
            if (!improvesNearest && !improvesHigher) return;
            List<MealPlanAi.Food> items = new ArrayList<>();
            for (MealPlanSelection.Serving serving : selected) items.add(serving.line());
            Option option = new Option(new MealPlanAi.Meal(FoodData.MEALS[meal], items, style.label),
                    primary.food.id, items.get(0).source, penalty, repeated);
            if (improvesNearest) best[index] = option;
            if (improvesHigher) best[2] = option;
            return;
        }
        search(meal, budget, style, slots, next + 1, selected, preferredIds, needsPreferred, recent, best);
        for (MealPlanSelection.Serving serving : slots.get(next)) {
            selected.add(serving);
            search(meal, budget, style, slots, next + 1, selected, preferredIds, needsPreferred, recent, best);
            selected.remove(selected.size() - 1);
        }
    }

    private static int higherBudget(int budget) {
        return (int) Math.round(budget * 1.15);
    }

    private static final class Option {
        final MealPlanAi.Meal meal;
        final String anchor;
        final String source;
        final int penalty;
        final int repeated;

        Option(MealPlanAi.Meal meal, String anchor, String source, int penalty, int repeated) {
            this.meal = meal;
            this.anchor = anchor;
            this.source = source;
            this.penalty = penalty;
            this.repeated = repeated;
        }

        int score(int budget) {
            return Math.abs(meal.calories - budget) * 2 + penalty;
        }
    }
}
