package model.inGame.plant;

import model.enums.PlantType;

/**
 * Shared authored timing for the Plant Food animations used by network I, Zombie.
 *
 * <p>The server stays authoritative for damage/projectiles, but schedules those
 * effects against the same PAM timing the clients present. Values here come from
 * the supplied plant PAM clips (30 FPS durations) and the already-authored normal
 * attack release point in {@link PlantAttackTimingCatalog}.</p>
 */
public final class PlantFoodTimingCatalog {
    private PlantFoodTimingCatalog() {
    }

    /** Delay before a rapid-fire Plant Food barrage begins. */
    public static double barrageDelaySeconds(PlantType type) {
        if (type == null) return 0.0;
        return switch (type) {
            case REPEATER -> 0.40;
            case SNOW_PEA -> 1.10;
            default -> 0.0;
        };
    }

    /** Duration of the rapid-fire portion (not intro/outro). */
    public static double barrageDurationSeconds(PlantType type) {
        if (type == null) return 0.0;
        return switch (type) {
            case PEASHOOTER -> 3.00;
            case REPEATER -> 2.4333;
            case SNOW_PEA -> 3.00;
            default -> 0.0;
        };
    }

    /** Full visible Plant Food sequence duration for network plants. */
    public static double presentationDurationSeconds(PlantType type) {
        if (type == null) return 0.0;
        return switch (type) {
            case PEASHOOTER -> 3.00;
            case REPEATER -> 0.40 + 2.4333;
            case SNOW_PEA -> 1.10 + 3.00 + 0.30;
            case CABBAGE_PULT -> 2.00;
            case MELON_PULT -> 2.90;
            case BONK_CHOY -> 1.00 + 1.00 + 0.3333;
            case WALL_NUT -> 0.6667;
            default -> 0.0;
        };
    }

    /**
     * Release time for the lobber Plant Food volley. The PAM uses the same
     * use_action concept as the normal attack, so preserve the normal attack's
     * normalized release point inside the longer Plant Food clip.
     */
    public static double lobVolleyReleaseSeconds(PlantType type) {
        double foodWindow = presentationDurationSeconds(type);
        double attackWindow = PlantAttackTimingCatalog.attackWindowSeconds(type);
        if (foodWindow <= 0.0 || attackWindow <= 0.0) return 0.0;
        double fraction = PlantAttackTimingCatalog.releaseDelaySeconds(type) / attackWindow;
        return Math.max(0.0, Math.min(foodWindow, foodWindow * fraction));
    }

    public static int ticks(double seconds, int ticksPerSecond) {
        if (ticksPerSecond <= 0 || seconds <= 0.0) return 0;
        return Math.max(1, (int) Math.round(seconds * ticksPerSecond));
    }
}
