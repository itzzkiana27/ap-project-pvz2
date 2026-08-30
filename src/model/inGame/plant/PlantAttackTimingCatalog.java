package model.inGame.plant;

import model.enums.PlantType;

/**
 * Authored plant attack timing shared by gameplay and network simulation.
 *
 * <p>The release points for lobbers come from their PAM {@code use_action}
 * frames at 30 FPS. Normal shooters use the midpoint of their existing
 * 0.60-second attack clip window. Keeping the values in the model layer lets
 * the server delay authoritative projectile activation until the matching PAM
 * animation reaches the muzzle-release frame.</p>
 */
public final class PlantAttackTimingCatalog {
    private PlantAttackTimingCatalog() {
    }

    public static double releaseDelaySeconds(PlantType type) {
        if (type == null) return 0.0;
        return switch (type) {
            case CABBAGE_PULT -> 18.0 / 30.0;
            case KERNEL_PULT -> 19.0 / 30.0;
            case MELON_PULT -> 21.0 / 30.0;
            case WINTER_MELON -> 25.0 / 30.0;
            case PEPPER_PULT -> 13.0 / 30.0;
            case GRAPESHOT -> 0.0;
            case PEASHOOTER, REPEATER, THREEPEATER, SNOW_PEA, ROTOBAGA,
                    PEA_POD, SPLIT_PEA, CITRON, CAULIPOWER,
                    ELECTRIC_BLUEBERRY, BOWLING_BULB, CACTUS,
                    FIRE_PEASHOOTER, STARFRUIT, GOO_PEASHOOTER,
                    MEGA_GATLING_PEA, SEA_SHROOM, PUFF_SHROOM,
                    FUME_SHROOM, CAT_TAIL -> 0.30;
            default -> 0.0;
        };
    }

    public static int releaseDelayTicks(PlantType type, int ticksPerSecond) {
        if (ticksPerSecond <= 0) return 0;
        return Math.max(0, (int) Math.round(releaseDelaySeconds(type) * ticksPerSecond));
    }

    public static double attackWindowSeconds(PlantType type) {
        if (type == null) return 0.60;
        return switch (type) {
            case CABBAGE_PULT -> 50.0 / 30.0;
            case KERNEL_PULT -> 56.0 / 30.0;
            case MELON_PULT -> 59.0 / 30.0;
            case WINTER_MELON -> 65.0 / 30.0;
            case PEPPER_PULT -> 60.0 / 30.0;
            default -> 0.60;
        };
    }
}
