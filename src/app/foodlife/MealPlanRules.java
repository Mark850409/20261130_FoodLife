package app.foodlife;

import java.util.regex.Pattern;

final class MealPlanRules {
    enum Role {
        MAIN("主食或整份主餐"), PROTEIN("蛋白質配菜"), VEGETABLE("蔬菜或菇類"), FRUIT("水果"),
        DRINK("飲料"), SIDE("配菜或小點"), OIL("烹調用油");

        final String label;

        Role(String label) { this.label = label; }
    }

    private static final Pattern BREAD = Pattern.compile("土司|三明治|貝果|堡|麵包|吐司|餐包|新感覺|手卷|飯糰|壽司");
    private static final Pattern READY_MAIN = Pattern.compile("炒飯|燴飯|蓋飯|義大利麵|寬粉|水餃|鍋貼|水煎包|蔥抓餅|麻辣燙|便當|餐盒");
    private static final Pattern PROTEIN_SIDE = Pattern.compile("水煮蛋|茶葉蛋|荷包蛋|雞胸|雞翅|雞球|雞塊|雞腿|雞排|雞柳|雞丁|雞肉丸|炸雞|豆干|豆腐|滷蛋");
    private static final Pattern VEGETABLE_SIDE = Pattern.compile("青菜|沙拉|高麗菜|花椰菜|空心菜|炒蔬菜");
    private static final Pattern DRINK = Pattern.compile("豆漿|鮮奶|拿鐵|咖啡|紅茶|綠茶|奶茶|果汁|飲料|氣泡水");
    private static final Pattern DRINK_NAME = Pattern.compile("(紅茶|綠茶|青茶|烏龍茶|奶茶|拿鐵|咖啡|豆漿|鮮奶|果汁|檸檬水|蜂蜜檸檬|氣泡水)([\\s（(].*)?$");
    private static final Pattern DRINK_UNIT = Pattern.compile("(杯|瓶|mL|ml)");

    static Role role(FoodData.Food food) {
        if (ingredient(food)) return ingredientRole(food);
        if (food.group == 3) return Role.DRINK;
        if (food.group == FoodData.FRUIT_GROUP) return Role.FRUIT;
        if (!food.name.contains("+") && DRINK_NAME.matcher(food.name).find()
                && !BREAD.matcher(food.name).find()) return Role.DRINK;
        if (food.group == 0 && food.name.endsWith("濃湯")) return Role.SIDE;
        if (food.group == 0 && food.name.endsWith("鹹酥雞")) return Role.PROTEIN;
        if (food.channel == FoodData.CUSTOM && DRINK.matcher(food.name).find()
                && DRINK_UNIT.matcher(food.serving).find()) return Role.DRINK;
        if (food.group != FoodData.STIR_FRY_GROUP && READY_MAIN.matcher(food.name).find()) return Role.MAIN;
        if (food.group == 0 || food.group == 1 || food.group == 4 || (food.group >= 6 && food.group <= 12)
                || food.group == FoodData.FAST_FOOD_MAIN_GROUP || food.group == FoodData.PIZZA_GROUP
                || BREAD.matcher(food.name).find()) return Role.MAIN;
        if (VEGETABLE_SIDE.matcher(food.name).find()) return Role.VEGETABLE;
        if (PROTEIN_SIDE.matcher(food.name).find() || food.group == FoodData.STIR_FRY_GROUP) return Role.PROTEIN;
        return Role.SIDE;
    }

    static boolean ingredient(FoodData.Food food) {
        return food.channel == FoodData.INGREDIENTS;
    }

    private static Role ingredientRole(FoodData.Food food) {
        if (!food.id.startsWith("tfda-") || food.id.length() < 6) return Role.MAIN;
        switch (food.id.charAt(5)) {
            case 'A': case 'B': return Role.MAIN;
            case 'H': case 'I': case 'J': case 'K': return Role.PROTEIN;
            case 'E': case 'F': case 'G': return Role.VEGETABLE;
            case 'D': return Role.FRUIT;
            case 'M': return Role.OIL;
            case 'O': return Role.DRINK;
            case 'R': return food.name.contains("豆腐") || food.name.contains("豆干") ? Role.PROTEIN : Role.SIDE;
            default: return Role.SIDE;
        }
    }

    static boolean slices(FoodData.Food food) {
        return food.group == FoodData.PIZZA_GROUP && food.serving.startsWith("1 片");
    }

    static int maxSlices(int meal) { return meal == 0 ? 2 : 3; }

    static double amount(FoodData.Food food, Role role, int meal, double amount) {
        if (!ingredient(food)) {
            if (slices(food)) return Math.max(1, Math.min(maxSlices(meal), Math.round(amount)));
            return food.channel == FoodData.CUSTOM && amount < 0.75 ? 0.5 : 1;
        }
        int min = 40;
        int max;
        switch (role) {
            case OIL: min = 5; max = 15; break;
            case PROTEIN: max = 200; break;
            case DRINK: max = 300; break;
            case MAIN:
                max = food.id.startsWith("tfda-A") && !food.name.matches(".*(飯|熟|粥).*") ? 120 : 250;
                break;
            default: max = 200;
        }
        return Math.max(min, Math.min(max, Math.round(amount * 20) * 5)) / 100.0;
    }

    private MealPlanRules() {}
}
