package ru.chumakov.nutric;

final class Nutrition {
    static final Nutrition ZERO = new Nutrition(0, 0, 0, 0);
    final double calories;
    final double protein;
    final double fat;
    final double carbs;

    Nutrition(double calories, double protein, double fat, double carbs) {
        this.calories = calories;
        this.protein = protein;
        this.fat = fat;
        this.carbs = carbs;
    }

    Nutrition add(Nutrition other) {
        return new Nutrition(calories + other.calories, protein + other.protein,
                fat + other.fat, carbs + other.carbs);
    }

    Nutrition portion(double servingGrams, double totalGrams) {
        if (!Double.isFinite(servingGrams) || !Double.isFinite(totalGrams)
                || servingGrams <= 0 || totalGrams <= 0) {
            throw new IllegalArgumentException("Укажите положительный вес");
        }
        double factor = servingGrams / totalGrams;
        return new Nutrition(calories * factor, protein * factor, fat * factor, carbs * factor);
    }
}
