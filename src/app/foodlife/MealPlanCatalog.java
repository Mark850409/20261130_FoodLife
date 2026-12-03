package app.foodlife;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

final class MealPlanCatalog {
    enum Style {
        ANY("都可以"), TAKEOUT("外食"), HOME("自己煮"), CUSTOM("只用自訂食物");

        final String label;

        Style(String label) { this.label = label; }
    }

    static final class Choice {
        final FoodData.Food food;
        final boolean preferred;
        final int priority;

        Choice(FoodData.Food food, boolean preferred, int priority) {
            this.food = food;
            this.preferred = preferred;
            this.priority = priority;
        }
    }

    private static final String COMMON_INGREDIENTS =
            "白飯|糙米|地瓜|燕麥|玉米|馬鈴薯|南瓜|小麥麵|清肉|雞腿|里肌|豬絞肉|鮭魚|鯛|豆腐|雞蛋|毛豆|"
                    + "菠菜|高麗菜|青花菜|花椰菜|小白菜|大白菜|木耳|甜椒|胡蘿蔔|番茄|橄欖油|芥花油";
    private static final java.util.regex.Pattern COMMON = java.util.regex.Pattern.compile(COMMON_INGREDIENTS);

    static List<Choice> shortlist(FoodData data, int meal, Style style, String keywords,
                                  Set<String> previous, Random random) {
        List<Choice> choices = new ArrayList<>();
        for (FoodData.Food food : data.foods()) {
            if (!eligible(food, style)) continue;
            boolean preferred = matches(food, keywords);
            int score = preferred ? 12 : 0;
            if (data.favorite(food)) score += 2;
            if (previous.contains(food.id)) score -= 3;
            if (food.channel == FoodData.INGREDIENTS) {
                if (COMMON.matcher(food.name).find()) score += random.nextInt(3);
                if (MarketFoods.group(food) >= 0) score += 2;
            }
            if (meal == 0 && breakfast(food)) score++;
            choices.add(new Choice(food, preferred, score));
        }
        Collections.shuffle(choices, random);
        Collections.sort(choices, Comparator.comparingInt((Choice choice) -> choice.priority).reversed());
        if (!keywords.isEmpty() && (choices.isEmpty() || !choices.get(0).preferred)) return Collections.emptyList();

        List<Choice> selected = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        Set<String> names = new HashSet<>();
        add(choices, selected, ids, names, choice -> choice.preferred, 10);
        add(choices, selected, ids, names, choice -> choice.food.channel == FoodData.CUSTOM, 8);
        if (style == Style.ANY || style == Style.TAKEOUT) {
            add(choices, selected, ids, names, choice -> takeoutMain(choice.food, meal), 24);
            if (meal != 0) {
                add(choices, selected, ids, names, choice -> takeoutMain(choice.food, meal)
                        && choice.food.nutrients.calories >= 550, 14);
            }
            Set<String> stores = new java.util.LinkedHashSet<>();
            for (Choice choice : selected) {
                if (takeoutMain(choice.food, meal) || (choice.preferred && !MealPlanRules.ingredient(choice.food))) {
                    stores.add(choice.food.brand);
                }
            }
            for (String store : stores) {
                for (MealPlanRules.Role role : MealPlanRules.Role.values()) {
                    if (role == MealPlanRules.Role.MAIN || role == MealPlanRules.Role.OIL) continue;
                    add(choices, selected, ids, names, choice -> choice.food.brand.equals(store)
                            && takeoutSide(choice.food) && MealPlanRules.role(choice.food) == role, 3);
                }
            }
            add(choices, selected, ids, names, choice -> choice.food.channel == FoodData.FRUIT, 5);
        }
        if (style == Style.ANY || style == Style.HOME) {
            for (MealPlanRules.Role role : MealPlanRules.Role.values()) {
                if (role == MealPlanRules.Role.SIDE || role == MealPlanRules.Role.DRINK) continue;
                add(choices, selected, ids, names, choice -> MealPlanRules.ingredient(choice.food)
                        && MealPlanRules.role(choice.food) == role, role == MealPlanRules.Role.OIL ? 2 : 6);
            }
        }
        if (selected.isEmpty()) add(choices, selected, ids, names, choice -> true, 10);
        return selected;
    }

    private static boolean eligible(FoodData.Food food, Style style) {
        if (MealPlanRules.ingredient(food) && MealPlanRules.role(food) == MealPlanRules.Role.MAIN
                && MarketFoods.group(food) < 0 && food.name.matches(".*(粉末|粉$|澱粉|麵粉|玉米粉|粉漿|爆米花|洋芋片|薯條|甘藷球|蒟蒻粉).*")) return false;
        if (food.id.isEmpty() || food.serving.isEmpty() || !Double.isFinite(food.nutrients.calories)
                || food.nutrients.calories < 0 || food.nutrients.calories > MealPlanAi.MAX_GOAL) return false;
        switch (style) {
            case TAKEOUT: return food.channel != FoodData.INGREDIENTS;
            case HOME: return food.channel == FoodData.CUSTOM || food.channel == FoodData.INGREDIENTS;
            case CUSTOM: return food.channel == FoodData.CUSTOM;
            default: return true;
        }
    }

    private static boolean matches(FoodData.Food food, String keywords) {
        if (keywords.isEmpty()) return false;
        String query = keywords;
        if (food.matches(FoodData.Food.searchTerms(query))) return true;
        for (String token : query.split("[\\s,，、]+")) {
            if (!token.isEmpty() && food.matches(FoodData.Food.searchTerms(token))) return true;
        }
        return false;
    }

    private static boolean breakfast(FoodData.Food food) {
        return food.channel == FoodData.BREAKFAST || food.group == 0 || food.group == 6 || food.group == 7;
    }

    static boolean takeoutMain(FoodData.Food food, int meal) {
        if (food.channel == FoodData.INGREDIENTS || food.channel == FoodData.CUSTOM) return false;
        if (MealPlanRules.role(food) != MealPlanRules.Role.MAIN) return false;
        if (meal == 0) return breakfast(food) || food.group == FoodData.SNACK_GROUP;
        if (food.channel == FoodData.BREAKFAST && food.name.contains("+")) return false;
        if (food.group == 2 && food.nutrients.calories >= 300) return true;
        return food.group == FoodData.FAST_FOOD_MAIN_GROUP || food.group == FoodData.PIZZA_GROUP || food.group == 1 || food.group == 6 || food.group == 8 || food.group == 9
                || food.group == 10 || food.group == 11 || food.group == 12;
    }

    private static boolean takeoutSide(FoodData.Food food) {
        return food.channel != FoodData.INGREDIENTS && food.channel != FoodData.CUSTOM
                && (MealPlanRules.role(food) == MealPlanRules.Role.DRINK || food.group == 2 || food.group == FoodData.SNACK_GROUP
                        || food.group == FoodData.FRUIT_GROUP || food.group == 13 || food.group == FoodData.STIR_FRY_GROUP);
    }

    private static void add(List<Choice> choices, List<Choice> result, Set<String> ids, Set<String> names,
                            java.util.function.Predicate<Choice> predicate, int limit) {
        for (Choice choice : choices) {
            if (!predicate.test(choice) || ids.contains(choice.food.id)) continue;
            String name = Ingredients.normalizeName(choice.food.name) + "\n" + choice.food.brand;
            if (!names.add(name)) continue;
            ids.add(choice.food.id);
            result.add(choice);
            if (--limit == 0) return;
        }
    }

    private MealPlanCatalog() {}
}
