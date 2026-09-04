package model.inGame.plant;

import model.GameEngine;
import model.enums.DamageType;
import model.enums.PlantType;
import model.inGame.zombie.Zombie;

public class DefenderBehavior implements PlantBehavior {
    public enum Mode {
        WALL_NUT,
        TALL_NUT,
        ENDURIAN,
        GARLIC,
        EXPLODE_O_NUT,
        PUMPKIN,
        SUN_BEAN
    }

    private final Mode mode;

    public DefenderBehavior(Mode mode) {
        this.mode = mode;
    }

    @Override
    public void onDamaged(Plant plant, GameEngine engine, Zombie attacker, int damageTaken) {
        switch (mode) {
            case ENDURIAN -> {
                if (attacker != null && !attacker.isDead()) {
                    int reflect = plant.getStats().getDamage()
                            + (int) plant.getStats().getSpecial("REFLECT_DAMAGE", 0);
                    if (plant.getBooleanState("PLANT_FOOD_REFLECT")) {
                        reflect *= 2;
                    }
                    attacker.receiveDamage(reflect, DamageType.NORMAL, engine);
                }
            }
            case GARLIC -> engine.moveZombieToAdjacentLane(attacker);
            case SUN_BEAN -> engine.addSun(5 + (int) plant.getStats().getSpecial("SUN_DROP", 0));
            default -> {
            }
        }
    }

    @Override
    public void onArmorBroken(Plant plant, GameEngine engine) {
        // Every defender Plant-Food shell is persistent model armor. Record the
        // exact break once so the renderer can remove the shell (or play its
        // authored plantfood_off clip) only after that armor pool reaches zero.
        if (plant.getState("PLANT_FOOD_ARMOR_MAX", Integer.class, 0) > 0) {
            plant.putState("PLANT_FOOD_ARMOR_BROKE_AT", plant.getAgeSeconds());
            plant.putState("PLANT_FOOD_ARMOR_ACTIVE", false);
        }
        if (mode == Mode.ENDURIAN) {
            plant.putState("PLANT_FOOD_REFLECT", false);
        }
        if (mode == Mode.EXPLODE_O_NUT) {
            detonateExplodeONutOnce(plant, engine);
        }
    }

    @Override
    public void onDeath(Plant plant, GameEngine engine) {
        if (mode == Mode.EXPLODE_O_NUT) {
            detonateExplodeONutOnce(plant, engine);
        }
    }

    /**
     * Explode-o-nut can lose its Plant-Food shell and its final HP in the same
     * damage call. In that case Plant.receiveDamage() legitimately invokes both
     * onArmorBroken() and onDeath(); guard the actual blast so one bite cannot
     * create two overlapping explosions.
     */
    private void detonateExplodeONutOnce(Plant plant, GameEngine engine) {
        if (plant.getBooleanState("EXPLODE_O_NUT_DETONATED")) {
            return;
        }
        plant.putState("EXPLODE_O_NUT_DETONATED", true);
        plant.markAttacked();
        engine.damageArea(plant.getPosition(), 1, 1,
                plant.getStats().getDamage(), DamageType.NORMAL, true);
    }

    @Override
    public void onPlantFood(Plant plant, GameEngine engine) {
        if (mode == Mode.GARLIC) {
            for (Zombie zombie : engine.getZombiesInLane(plant.getPosition().getRow())) {
                engine.moveZombieToAdjacentLane(zombie);
            }
            return;
        }

        // These values come from the canonical Phase 1 plant data.  The old
        // implementation granted only 25/50 armor, which made the Plant Food
        // shell visually trigger but disappear after roughly one bite.
        int targetArmor = switch (mode) {
            case WALL_NUT, EXPLODE_O_NUT, PUMPKIN -> 4_000;
            case TALL_NUT -> 8_000;
            case ENDURIAN -> 3_000;
            case SUN_BEAN -> 1_000;
            case GARLIC -> 0;
        };
        if (targetArmor > plant.getArmor()) {
            plant.addArmor(targetArmor - plant.getArmor());
        }
        if (targetArmor > 0) {
            plant.putState("PLANT_FOOD_ARMOR_MAX", targetArmor);
            plant.putState("PLANT_FOOD_ARMOR_BROKE_AT", null);
            plant.putState("PLANT_FOOD_ARMOR_ACTIVE", true);
        }

        // PvZ2's nut Plant Food also repairs the nut before the hard shell is
        // applied.  This is compatible with the assignment's permanent-armor
        // requirement and makes the effect match the reference video.
        if (mode == Mode.WALL_NUT || mode == Mode.TALL_NUT) {
            plant.healToFull();
        }
        if (mode == Mode.ENDURIAN) {
            plant.putState("PLANT_FOOD_REFLECT", true);
        }
        if (mode == Mode.SUN_BEAN) {
            plant.markAttacked();
        }
    }
}
