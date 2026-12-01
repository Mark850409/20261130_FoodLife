package app.foodlife;

final class EnergyEstimate {
    private static final double[] ACTIVITY_FACTORS = {1.2, 1.375, 1.55, 1.725, 1.9};

    final int bmr;
    final int tdee;
    final int target;

    private EnergyEstimate(double bmr, double tdee, int deficit) {
        this.bmr = (int) Math.round(bmr);
        this.tdee = (int) Math.round(tdee);
        this.target = this.tdee - deficit;
    }

    static double bmr(double kg, double cm, int years, boolean male) {
        return 10 * kg + 6.25 * cm - 5 * years + (male ? 5 : -161);
    }

    static EnergyEstimate byActivity(double bmr, int activity, int deficit) {
        return new EnergyEstimate(bmr, bmr * ACTIVITY_FACTORS[activity], deficit);
    }

    static EnergyEstimate byComponents(double bmr, double neat, double eat, double tef, int deficit) {
        return new EnergyEstimate(bmr, bmr + neat + eat + tef, deficit);
    }
}
