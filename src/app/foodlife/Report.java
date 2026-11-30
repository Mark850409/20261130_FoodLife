package app.foodlife;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

final class Report {
    static final int MAX_DAYS = 90;
    static final int CUSTOM = -1;
    static final int WEEK = 0;
    static final int MONTH = 1;
    static final int SEVEN = 2;
    static final int THIRTY = 3;

    static final class Range {
        final LocalDate start;
        final LocalDate end;

        Range(LocalDate start, LocalDate end) {
            long length = ChronoUnit.DAYS.between(start, end) + 1;
            if (length < 1 || length > MAX_DAYS) {
                throw new IllegalArgumentException("Invalid report range");
            }
            this.start = start;
            this.end = end;
        }

        int length() {
            return (int) ChronoUnit.DAYS.between(start, end) + 1;
        }

        static Range current(int preset, LocalDate today) {
            if (preset == WEEK) {
                LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                return new Range(monday, monday.plusDays(6));
            }
            if (preset == MONTH) {
                LocalDate first = today.withDayOfMonth(1);
                return new Range(first, first.with(TemporalAdjusters.lastDayOfMonth()));
            }
            int length = preset == THIRTY ? 30 : 7;
            return new Range(today.minusDays(length - 1), today);
        }

        Range shift(int preset, int direction) {
            if (preset == MONTH) {
                return current(MONTH, start.plusMonths(direction));
            }
            long days = (long) length() * direction;
            return new Range(start.plusDays(days), end.plusDays(days));
        }
    }

    static final class Day {
        final LocalDate date;
        final double[] meals = new double[FoodData.MEALS.length];
        final List<JSONObject> entries = new ArrayList<>();
        boolean recorded;
        double total;

        Day(LocalDate date) {
            this.date = date;
        }
    }

    final Day[] days;
    final double[] mealTotals = new double[FoodData.MEALS.length];
    final int goal;
    int recordedDays;
    int goalDays;
    double total;
    double max;

    Report(Range range, JSONArray entries, int goal) {
        this.goal = goal;
        days = new Day[range.length()];
        for (int i = 0; i < days.length; i++) {
            days[i] = new Day(range.start.plusDays(i));
        }
        String first = range.start.toString();
        String last = range.end.toString();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.optJSONObject(i);
            if (entry == null) {
                continue;
            }
            String date = entry.optString("date");
            int meal = entry.optInt("meal", -1);
            if (date.compareTo(first) < 0 || date.compareTo(last) > 0
                    || meal < 0 || meal >= FoodData.MEALS.length) {
                continue;
            }
            int index = (int) ChronoUnit.DAYS.between(range.start, LocalDate.parse(date));
            Day day = days[index];
            double calories = entry.optDouble("kcal", 0);
            day.entries.add(entry);
            day.recorded = true;
            day.meals[meal] += calories;
            day.total += calories;
            mealTotals[meal] += calories;
            total += calories;
        }
        for (Day day : days) {
            if (day.recorded) {
                recordedDays++;
                if (goal > 0 && day.total <= goal + 1e-8) {
                    goalDays++;
                }
                max = Math.max(max, day.total);
            }
        }
    }

    double dailyAverage(double calories) {
        return recordedDays == 0 ? 0 : calories / recordedDays;
    }

    double share(double calories) {
        return total == 0 ? 0 : 100 * calories / total;
    }
}
