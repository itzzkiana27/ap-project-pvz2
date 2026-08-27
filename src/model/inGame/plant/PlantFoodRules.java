package model.inGame.plant;

import java.util.Locale;

/** Shared eligibility rules for the Phase-1/Phase-2 Plant Food system. */
public final class PlantFoodRules {
    private PlantFoodRules() {
    }

    public static boolean hasEffect(PlantDefinition definition) {
        return definition != null && hasEffect(definition.getPlantFoodEffect());
    }

    public static boolean hasEffect(String effect) {
        if (effect == null || effect.isBlank()) {
            return false;
        }
        String normalized = effect.trim().toLowerCase(Locale.ROOT);
        return !normalized.equals("none")
                && !normalized.startsWith("no effect")
                && !normalized.startsWith("ندارد");
    }
}
