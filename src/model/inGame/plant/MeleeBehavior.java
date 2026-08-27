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
        if (mode == Mode.BONK_CHOY && tickBonkPlantFood(plant, engine)) {
            return;
        }
        if (!hasTarget(plant, engine) || !ready(plant, deltaSeconds, plant.getStats().getActionInterval())) {
            return;
        }
        attack(plant, engine, 1.0);
    }

    private static final double BONK_CHOY_RANGE = 1.5;

    /*
     * PvZ2 Bonk Choy Plant Food is a real multi-second flurry.  The supplied
     * PAM has exactly 1.0 s plantfood_on + 1.0 s plantfood + 0.333 s
     * plantfood_off, so gameplay damage must be spread across the first two
     * seconds instead of being dumped into one simulation tick.
     *
     * The retail animation represents 25 rapid hits.  Keep that visual cadence
     * while preserving the course project's existing balance: the old model
     * dealt 9x Bonk Choy's upgraded punch damage to every zombie in the 3x3.
     */
    private static final String BONK_PF_ACTIVE = "BONK_CHOY_PF_ACTIVE";
    private static final String BONK_PF_STARTED_AT = "BONK_CHOY_PF_STARTED_AT";
    private static final String BONK_PF_EMITTED = "BONK_CHOY_PF_EMITTED";
    private static final int BONK_PF_HIT_COUNT = 25;
    private static final double BONK_PF_DAMAGE_MULTIPLIER = 9.0;
    private static final double BONK_PF_ACTIVE_SECONDS = 2.0;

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
            // Do not apply all Plant Food damage immediately.  Arm the flurry
            // and let tickBonkPlantFood() deliver the punches in sync with the
            // authored plantfood_on/plantfood animation.
            plant.putState(BONK_PF_ACTIVE, true);
            plant.putState(BONK_PF_STARTED_AT, plant.getAgeSeconds());
            plant.putState(BONK_PF_EMITTED, 0);
            return;
        }
        attack(plant, engine, 9.0);
    }

    /** Returns true while Bonk Choy's Plant Food sequence owns its attacks. */
    private boolean tickBonkPlantFood(Plant plant, GameEngine engine) {
        if (!plant.getBooleanState(BONK_PF_ACTIVE)) {
            return false;
        }

        double startedAt = plant.getState(
                BONK_PF_STARTED_AT, Double.class, plant.getAgeSeconds());
        double elapsed = Math.max(0.0, plant.getAgeSeconds() - startedAt);
        double progress = Math.min(1.0, elapsed / BONK_PF_ACTIVE_SECONDS);
        int wanted = Math.min(BONK_PF_HIT_COUNT,
                (int) Math.floor(BONK_PF_HIT_COUNT * progress + 1e-9));
        emitBonkPlantFoodHits(plant, engine, wanted);

        if (elapsed + 1e-9 < BONK_PF_ACTIVE_SECONDS) {
            return true;
        }

        // A large fixed delta (game speed 3 / a stalled render frame) must not
        // drop the tail of the barrage.
        emitBonkPlantFoodHits(plant, engine, BONK_PF_HIT_COUNT);
        plant.putState(BONK_PF_ACTIVE, false);
        plant.putState(BONK_PF_STARTED_AT, null);
        plant.putState(BONK_PF_EMITTED, null);
        plant.resetTimer(getClass().getName() + ".action");
        return true;
    }

    private void emitBonkPlantFoodHits(
            Plant plant, GameEngine engine, int wantedCount
    ) {
        int emitted = plant.getState(BONK_PF_EMITTED, Integer.class, 0);
        int totalDamage = Math.max(0, (int) Math.round(
                boostedDamage(plant, engine) * BONK_PF_DAMAGE_MULTIPLIER));
        int damagePerHit = totalDamage / BONK_PF_HIT_COUNT;
        int remainder = totalDamage % BONK_PF_HIT_COUNT;

        while (emitted < wantedCount) {
            // Distribute the old 9x damage budget over 25 visual punches so the
            // animation becomes authentic without silently rebalance the level.
            int damage = damagePerHit + (emitted < remainder ? 1 : 0);
            if (damage > 0) {
                engine.damageArea(plant.getPosition(), 1, 1, damage, DamageType.NORMAL);
            }
            emitted++;
        }
        plant.putState(BONK_PF_EMITTED, emitted);
    }
}
