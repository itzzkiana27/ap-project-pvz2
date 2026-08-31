package model.inGame.plant;

import model.enums.PlantType;
import model.inGame.projectile.ProjectileFactory;

/**
 * Canonical Plant Food mechanics shared by normal gameplay and the
 * server-authoritative network I, Zombie simulation.
 *
 * <p>The networking implementation intentionally cannot reuse {@link model.GameEngine}
 * entities directly, but it should never invent different numbers/cadence for the same
 * plant.  Keep the small pieces of deterministic Plant Food math here so both paths use
 * one source of truth.</p>
 */
public final class PlantFoodMechanics {
    public static final int LOBBER_TARGET_COUNT = 5;
    public static final double LOBBER_DAMAGE_MULTIPLIER = 2.0;

    public static final int BONK_CHOY_HIT_COUNT = 25;
    public static final double BONK_CHOY_DAMAGE_MULTIPLIER = 9.0;
    public static final double BONK_CHOY_ACTIVE_SECONDS = 2.0;

    private PlantFoodMechanics() {
    }

    public static int lobberTargetCount(PlantType type) {
        return type == PlantType.PEPPER_PULT ? 3 : LOBBER_TARGET_COUNT;
    }

    public static int lobberFoodDamage(int normalDamage) {
        return Math.max(0, (int) Math.round(normalDamage * LOBBER_DAMAGE_MULTIPLIER));
    }

    /** Match the authored visual sizing already used by normal LobberBehavior. */
    public static double lobberFoodVisualScale(PlantType type) {
        if (type == null) return 1.0;
        return switch (type) {
            case CABBAGE_PULT -> 1.18;
            case MELON_PULT, WINTER_MELON, PEPPER_PULT -> 1.48;
            default -> 1.0;
        };
    }

    /**
     * Match ProjectileFactory.lobbed(): distance is measured from the plant's
     * tile column (not its muzzle offset), with a 0.3 s minimum flight.
     */
    public static double lobFlightSeconds(int plantColumn, double targetX) {
        double distance = Math.max(1.0, Math.abs(targetX - plantColumn));
        return Math.max(0.3, distance / ProjectileFactory.DEFAULT_SPEED);
    }

    /** Number of Bonk Choy PF punches that should have happened by this time. */
    public static int bonkDesiredHits(double elapsedSeconds) {
        double elapsed = Math.max(0.0, elapsedSeconds);
        double progress = Math.min(1.0, elapsed / BONK_CHOY_ACTIVE_SECONDS);
        return Math.min(BONK_CHOY_HIT_COUNT,
                (int) Math.floor(BONK_CHOY_HIT_COUNT * progress + 1e-9));
    }

    /**
     * The corrected normal game preserves the old 9x damage budget but spreads it
     * over the 25 authored punches.  Return the damage for one zero-based punch.
     */
    public static int bonkDamageForHit(int boostedDamage, int hitIndex) {
        int totalDamage = Math.max(0,
                (int) Math.round(boostedDamage * BONK_CHOY_DAMAGE_MULTIPLIER));
        int base = totalDamage / BONK_CHOY_HIT_COUNT;
        int remainder = totalDamage % BONK_CHOY_HIT_COUNT;
        return base + (hitIndex >= 0 && hitIndex < remainder ? 1 : 0);
    }

    /** Exact tile-area rule used by GameEngine.damageArea(center, 1, 1, ...). */
    public static boolean bonkPlantFoodAffects(
            int plantRow, int plantColumn, int zombieRow, double zombieX
    ) {
        int zombieColumn = (int) Math.floor(zombieX);
        return Math.abs(zombieRow - plantRow) <= 1
                && Math.abs(zombieColumn - plantColumn) <= 1;
    }
}
