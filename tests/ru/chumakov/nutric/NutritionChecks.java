package ru.chumakov.nutric;

final class NutritionChecks {
    public static void main(String[] args) {
        Nutrition recipe = new Nutrition(350, 10, 5, 65).portion(120, 100)
                .add(new Nutrition(160, 30, 4, 0).portion(300, 100));
        check(recipe.calories, 900);
        Nutrition first = recipe.portion(200, 600);
        check(first.calories, 300);
        check(first.protein, 34);
        check(first.fat, 6);
        check(first.carbs, 26);
        Nutrition updated = recipe.portion(150, 600);
        check(updated.calories, 225);
        check(updated.protein, 25.5);
        check(Nutrition.ZERO.add(updated).calories, 225);
        for (double invalid : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            try {
                recipe.portion(invalid, 600);
                throw new AssertionError("Invalid weight was accepted");
            } catch (IllegalArgumentException expected) {}
        }
        try {
            recipe.portion(200, 0);
            throw new AssertionError("Zero cooked weight was accepted");
        } catch (IllegalArgumentException expected) {}
        System.out.println("КБЖУ, изменение порции и проверка веса — пройдено");
    }

    private static void check(double actual, double expected) {
        if (Math.abs(actual-expected)>1e-8) throw new AssertionError(actual+" != "+expected);
    }
}
