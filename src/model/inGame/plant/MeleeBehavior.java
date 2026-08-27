package model.inGame.plant;

import model.GameEngine;
import model.Position;
import model.enums.DamageType;
import model.inGame.zombie.Zombie;

public class MeleeBehavior extends AbstractTimedBehavior {
    public enum Mode {
        BONK_CHOY,
        PHAT_BEET
    }

    private final Mode mode;

    public MeleeBehavior(Mode mode) {
        this.mode = mode;
    }

    @Override
    public void tick(Plant plant, GameEngine engine, double deltaSeconds) {
        if (!hasTarget(plant, engine) || !ready(plant, deltaSeconds, plant.getStats().getActionInterval())) {
            return;
        }
        attack(plant, engine, 1.0);
    }

    private static final double BONK_CHOY_RANGE = 1.5;

    private boolean hasTarget(Plant plant, GameEngine engine) {
        if (mode == Mode.PHAT_BEET) {
            return !engine.getZombiesInArea(plant.getPosition(), 1, 1).isEmpty();
        }
        return nearestBonkTarget(plant, engine) != null;
    }

    private void attack(Plant plant, GameEngine engine, double multiplier) {
        int damage = (int) Math.round(boostedDamage(plant, engine) * multiplier);
        if (mode == Mode.PHAT_BEET) {
            plant.markAttacked();
            engine.damageArea(plant.getPosition(), 1, 1, damage, DamageType.NORMAL);
            return;
        }

        Zombie target = nearestBonkTarget(plant, engine);
        if (target == null) {
            return;
        }

        // Bonk Choy is a close-range single-target fighter. Use continuous
        // zombie X rather than floor(column): floor-based area checks can miss
        // a zombie that is visibly within punching distance at a tile edge.
        plant.markAttacked();
        double plantX = plant.getPosition().getColumn() + 0.5;
        plant.putState("BONK_CHOY_ATTACK_SIDE", target.getX() < plantX ? "LEFT" : "RIGHT");
        int variant = plant.getState("BONK_CHOY_ATTACK_VARIANT", Integer.class, 0) % 5 + 1;
        plant.putState("BONK_CHOY_ATTACK_VARIANT", variant);

        // receiveDamage() is important here: takeDamage() bypasses the normal
        // hit-reaction / armor-broken / special-zombie hooks, which made Bonk
        // Choy punches look as if they were not connecting even when HP moved.
        target.receiveDamage(damage, DamageType.NORMAL, engine);
    }

    private Zombie nearestBonkTarget(Plant plant, GameEngine engine) {
        if (plant == null || plant.getPosition() == null || engine == null) {
            return null;
        }
        double plantX = plant.getPosition().getColumn() + 0.5;
        Zombie best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Zombie zombie : engine.getZombiesInLane(plant.getPosition().getRow())) {
            double distance = Math.abs(zombie.getX() - plantX);
            if (distance <= BONK_CHOY_RANGE && distance < bestDistance) {
                best = zombie;
                bestDistance = distance;
            }
        }
        return best;
    }

    @Override
    public void onPlantFood(Plant plant, GameEngine engine) {
        if (mode == Mode.BONK_CHOY) {
            for (int i = 0; i < 9; i++) {
                engine.damageArea(plant.getPosition(), 1, 1,
                        boostedDamage(plant, engine), DamageType.NORMAL);
            }
        } else {
            attack(plant, engine, 9.0);
        }
    }
}
