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
            if (food.channel == FoodData.INGREDIENTS && COMMON.matcher(food.name).find()) score += random.nextInt(3);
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
            int mains = style == Style.ANY ? 7 : 12;
            add(choices, selected, ids, names, choice -> takeoutMain(choice.food, meal), mains);
            add(choices, selected, ids, names, choice -> takeoutSide(choice.food), 5);
        }
        if (style == Style.ANY || style == Style.HOME) {
            for (int group = 1; group <= 4; group++) {
                int category = group;
                add(choices, selected, ids, names, choice -> ingredientGroup(choice.food) == category, group == 4 ? 2 : 4);
            }
        }
        if (selected.isEmpty()) add(choices, selected, ids, names, choice -> true, 10);
        return selected;
    }

    private static boolean eligible(FoodData.Food food, Style style) {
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

    private static boolean takeoutMain(FoodData.Food food, int meal) {
        if (food.channel == FoodData.INGREDIENTS || food.channel == FoodData.CUSTOM) return false;
        if (meal == 0) return breakfast(food) && food.group != 3 && food.group != 5 && food.group != 2;
        return food.group == FoodData.FAST_FOOD_MAIN_GROUP || food.group == 1 || food.group == 6 || food.group == 8 || food.group == 9
                || food.group == 10 || food.group == 11 || food.group == 12;
    }

    private static boolean takeoutSide(FoodData.Food food) {
        return food.channel != FoodData.INGREDIENTS && food.channel != FoodData.CUSTOM
                && (food.group == 2 || food.group == 3 || food.group == FoodData.SNACK_GROUP
                        || food.group == FoodData.FRUIT_GROUP || food.group == 13 || food.group == FoodData.STIR_FRY_GROUP);
    }

    private static int ingredientGroup(FoodData.Food food) {
        if (food.channel != FoodData.INGREDIENTS) return 0;
        if (!food.id.startsWith("tfda-")) return 1;
        switch (food.id.charAt(5)) {
            case 'A': case 'B': return 1;
            case 'H': case 'I': case 'J': case 'K': return 2;
            case 'D': case 'E': case 'F': case 'G': return 3;
            case 'M': return 4;
            case 'R': return food.name.contains("豆腐") ? 2 : 0;
            default: return 0;
        }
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
