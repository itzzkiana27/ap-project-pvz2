package model.inGame.plant;

import model.GameEngine;
import model.enums.PlantTag;
import model.enums.PlantType;
import model.inGame.projectile.AreaEffect;
import model.inGame.projectile.CitronPlantFoodEffect;
import model.inGame.projectile.FireEffect;
import model.inGame.projectile.IceEffect;
import model.inGame.projectile.NormalEffect;
import model.inGame.projectile.Projectile;
import model.inGame.projectile.ProjectileEffect;
import model.inGame.projectile.ProjectileFactory;
import model.inGame.zombie.Zombie;

/** Shooter-family combat, including the multi-second PvZ2-style Plant Food barrages. */
public class ShooterBehavior extends AbstractTimedBehavior {
    public enum Mode {
        FORWARD,
        REPEATER,
        THREE_LANES,
        DIAGONAL,
        SPLIT,
        CHARGED,
        BOWLING,
        GATLING,
        SHORT_RANGE
    }

    private enum FoodPattern {
        FORWARD,
        ALL_ROWS,
        DIAGONAL
    }

    /**
     * The real Plant Food attacks are barrages, not three projectiles spawned on
     * one simulation tick.  The plan keeps gameplay spread across the same time
     * window in which the supplied PAM Plant Food animation is visible.
     */
    private record FoodPlan(
            int forwardShots,
            int backwardShots,
            double delaySeconds,
            double durationSeconds,
            FoodPattern pattern,
            int giantForwardShots,
            int giantBackwardShots
    ) {
    }

    private static final String PF_ACTIVE = "SHOOTER_PF_ACTIVE";
    private static final String PF_STARTED_AT = "SHOOTER_PF_STARTED_AT";
    private static final String PF_FORWARD_EMITTED = "SHOOTER_PF_FORWARD_EMITTED";
    private static final String PF_BACKWARD_EMITTED = "SHOOTER_PF_BACKWARD_EMITTED";
    private static final String REPEATER_SECOND_SHOT_AT = "REPEATER_SECOND_SHOT_AT";
    private static final double REPEATER_SECOND_SHOT_DELAY_SECONDS = 0.20;

    private final Mode mode;
    private final ProjectileFactory projectileFactory = new ProjectileFactory();

    public ShooterBehavior(Mode mode) {
        this.mode = mode;
    }

    @Override
    public void tick(Plant plant, GameEngine engine, double deltaSeconds) {
        if (mode == Mode.SHORT_RANGE) {
            double lifespan = 60 + plant.getStats().getSpecial("LIFESPAN", 0);
            double resetAt = plant.getState("LIFESPAN_RESET_AT", Double.class, 0.0);
            if (plant.getAgeSeconds() - resetAt >= lifespan) {
                plant.expire(engine);
                return;
            }
        }

        // A fed shooter owns the barrel until its Plant Food sequence ends.
        // Suppress ordinary attacks so the visual reads as one deliberate burst.
        if (tickPlantFoodBurst(plant, engine)) {
            return;
        }
        firePendingRepeaterShot(plant, engine);

        if (!hasTarget(plant, engine) || !ready(plant, deltaSeconds, effectiveInterval(plant))) {
            return;
        }
        fireVolley(plant, engine);
        if (plant.getStats().getSpecial("PLANT_FOOD_CHANCE", 0) > 0
                && engine.getRandom().nextDouble() < plant.getStats().getSpecial("PLANT_FOOD_CHANCE", 0)) {
            onPlantFood(plant, engine);
        }
    }

    private double effectiveInterval(Plant plant) {
        if (mode != Mode.BOWLING) {
            return plant.getStats().getActionInterval();
        }
        return Math.max(0.25, plant.getStats().getActionInterval()
                + plant.getStats().getSpecial("REGEN_INTERVAL", 0));
    }

    private boolean hasTarget(Plant plant, GameEngine engine) {
        double range = range(plant);
        if (mode == Mode.THREE_LANES || mode == Mode.DIAGONAL) {
            for (int row = Math.max(0, plant.getPosition().getRow() - 1);
                 row <= Math.min(engine.getGameMap().getRows() - 1, plant.getPosition().getRow() + 1); row++) {
                if (!engine.getZombiesInLane(row).isEmpty() || hasBlockingObstacleAhead(plant, engine, range, row)) {
                    return true;
                }
            }
            return false;
        }
        return engine.getFirstZombieAhead(plant, range) != null
                || mode == Mode.SPLIT && engine.getFirstZombieBehind(plant, range) != null
                || hasBlockingObstacleAhead(plant, engine, range, plant.getPosition().getRow());
    }

    /** True if a destructible obstacle sits within range ahead of the plant. */
    private boolean hasBlockingObstacleAhead(Plant plant, GameEngine engine, double range, int row) {
        int startColumn = plant.getPosition().getColumn() + 1;
        int maxColumn = Math.min(engine.getGameMap().getColumns() - 1,
                (int) Math.floor(plant.getPosition().getColumn() + range));
        for (int column = startColumn; column <= maxColumn; column++) {
            if (engine.getGameMap().getTile(row, column).blocksDirectProjectiles()) {
                return true;
            }
        }
        return false;
    }

    private void fireVolley(Plant plant, GameEngine engine) {
        plant.markAttacked();
        int damage = boostedDamage(plant, engine);
        int row = plant.getPosition().getRow();
        ProjectileEffect effect = projectileEffect(plant);
        double range = range(plant);
        switch (mode) {
            case FORWARD, CHARGED, SHORT_RANGE -> fireDirect(plant, engine, row, 1, damage, effect, range);
            case REPEATER -> {
                fireDirect(plant, engine, row, 1, damage, effect, range);
                plant.putState(REPEATER_SECOND_SHOT_AT,
                        plant.getAgeSeconds() + REPEATER_SECOND_SHOT_DELAY_SECONDS);
            }
            case THREE_LANES -> {
                for (int targetRow = row - 1; targetRow <= row + 1; targetRow++) {
                    if (targetRow >= 0 && targetRow < engine.getGameMap().getRows()) {
                        fireDirect(plant, engine, targetRow, 1, damage, effect, range);
                    }
                }
            }
            case DIAGONAL -> fireRotobagaPattern(plant, engine, damage, effect, range);
            case SPLIT -> {
                fireDirect(plant, engine, row, 1, damage, effect, range);
                fireDirect(plant, engine, row, -1, damage, effect, range);
                fireDirect(plant, engine, row, -1, damage, effect, range);
            }
            case GATLING -> {
                for (int i = 0; i < 4; i++) {
                    fireDirect(plant, engine, row, 1, damage, effect, range);
                }
            }
            case BOWLING -> fireBowlingBulb(plant, engine, damage, effect, range);
        }
    }

    private void firePendingRepeaterShot(Plant plant, GameEngine engine) {
        if (mode != Mode.REPEATER) return;
        double due = plant.getState(
                REPEATER_SECOND_SHOT_AT, Double.class, Double.POSITIVE_INFINITY);
        if (plant.getAgeSeconds() + 1e-9 < due) return;
        plant.putState(REPEATER_SECOND_SHOT_AT, null);
        fireDirect(plant, engine, plant.getPosition().getRow(), 1,
                boostedDamage(plant, engine), projectileEffect(plant), range(plant));
        plant.markAttacked();
    }

    private void fireRotobagaPattern(
            Plant plant, GameEngine engine, int damage, ProjectileEffect effect, double range
    ) {
        int row = plant.getPosition().getRow();
        for (int targetRow : new int[]{row - 1, row + 1}) {
            if (targetRow >= 0 && targetRow < engine.getGameMap().getRows()) {
                fireDirect(plant, engine, targetRow, 1, damage, effect, range);
                fireDirect(plant, engine, targetRow, -1, damage, effect, range);
            }
        }
    }

    private void fireBowlingBulb(
            Plant plant, GameEngine engine, int damage, ProjectileEffect effect, double range
    ) {
        BowlingBulbShot shot = nextBowlingBulbShot(plant, damage);
        if (shot.damage() <= 0) {
            return;
        }
        plant.putState("LAST_BOWLING_VARIANT", shot.variant());
        Projectile projectile = projectileFactory.bouncing(
                plant, plant.getPosition().getRow(), shot.damage(), effect, 3, range);
        projectile.setVisualVariant(shot.variant());
        engine.spawnProjectile(projectile);
    }

    private BowlingBulbShot nextBowlingBulbShot(Plant plant, int upgradedCyanDamage) {
        double regenerationDelta = plant.getStats().getSpecial("REGEN_INTERVAL", 0);
        double now = plant.getAgeSeconds();
        double orangeCooldown = Math.max(1.0, 10.0 + regenerationDelta);
        double blueCooldown = Math.max(1.0, 5.0 + regenerationDelta);
        double cyanCooldown = Math.max(0.25, 2.0 + regenerationDelta);
        double lastOrange = plant.getState("BOWLING_LAST_ORANGE", Double.class, -10_000.0);
        double lastBlue = plant.getState("BOWLING_LAST_BLUE", Double.class, -10_000.0);
        double lastCyan = plant.getState("BOWLING_LAST_CYAN", Double.class, -10_000.0);
        int damageUpgrade = upgradedCyanDamage - 40;
        if (now - lastOrange >= orangeCooldown) {
            plant.putState("BOWLING_LAST_ORANGE", now);
            return new BowlingBulbShot(180 + damageUpgrade, 3);
        }
        if (now - lastBlue >= blueCooldown) {
            plant.putState("BOWLING_LAST_BLUE", now);
            return new BowlingBulbShot(120 + damageUpgrade, 2);
        }
        if (now - lastCyan >= cyanCooldown) {
            plant.putState("BOWLING_LAST_CYAN", now);
            return new BowlingBulbShot(40 + damageUpgrade, 1);
        }
        return BowlingBulbShot.NONE;
    }

    private record BowlingBulbShot(int damage, int variant) {
        private static final BowlingBulbShot NONE = new BowlingBulbShot(0, 0);
    }

    private Projectile fireDirect(Plant plant, GameEngine engine, int row, int direction,
                                  int damage, ProjectileEffect effect, double range) {
        Projectile projectile = projectileFactory.direct(
                plant, row, direction, damage, effect, range);
        engine.spawnProjectile(projectile);
        return projectile;
    }

    private ProjectileEffect projectileEffect(Plant plant) {
        if (plant.getEffectiveDefinition().hasTag(PlantTag.FIRE)) {
            return new FireEffect();
        }
        if (plant.getEffectiveDefinition().hasTag(PlantTag.ICE)) {
            return new IceEffect(5 + plant.getStats().getSpecial("CHILL_DURATION", 0));
        }
        return new NormalEffect();
    }

    private double range(Plant plant) {
        double base = mode == Mode.SHORT_RANGE ? 3.0 : 20.0;
        return base + plant.getStats().getSpecial("RANGE", 0);
    }

    @Override
    public void onPlantFood(Plant plant, GameEngine engine) {
        if (mode == Mode.CHARGED) {
            fireCitronPlantFood(plant, engine);
            return;
        }
        if (mode == Mode.BOWLING) {
            fireBowlingPlantFood(plant, engine);
            return;
        }

        FoodPlan plan = plantFoodPlan(plant.getEffectiveType());
        if (plan == null) {
            return;
        }
        if (mode == Mode.REPEATER) plant.putState(REPEATER_SECOND_SHOT_AT, null);

        if (mode == Mode.SHORT_RANGE) {
            for (Plant other : engine.getGameMap().getPlants()) {
                if (other.getEffectiveType() == plant.getEffectiveType()) {
                    other.putState("LIFESPAN_RESET_AT", other.getAgeSeconds());
                }
            }
        }
        if (plant.getEffectiveType() == PlantType.SNOW_PEA) {
            for (Zombie zombie : engine.getZombiesInLane(plant.getPosition().getRow())) {
                if (!zombie.isDead() && !zombie.isHypnotized()) {
                    zombie.applyFreeze(2.0);
                }
            }
        }

        plant.putState(PF_ACTIVE, true);
        plant.putState(PF_STARTED_AT, plant.getAgeSeconds());
        plant.putState(PF_FORWARD_EMITTED, 0);
        plant.putState(PF_BACKWARD_EMITTED, 0);
    }

    private FoodPlan plantFoodPlan(PlantType type) {
        return switch (type) {
            // PvZ2 reference: Peashooter fires 20 peas/s for three seconds.
            case PEASHOOTER -> new FoodPlan(60, 0, 0.0, 3.0,
                    FoodPattern.FORWARD, 0, 0);
            // Heavy barrage followed by the giant pea specified by the course data.
            case REPEATER -> new FoodPlan(90, 0, 0.40, 2.60,
                    FoodPattern.FORWARD, 1, 0);
            // 90 peas distributed over the five visible lanes as one huge wave.
            case THREEPEATER -> new FoodPlan(90, 0, 0.20, 2.50,
                    FoodPattern.ALL_ROWS, 0, 0);
            case SNOW_PEA -> new FoodPlan(60, 0, 0.65, 3.0,
                    FoodPattern.FORWARD, 0, 0);
            case ROTOBAGA -> new FoodPlan(40, 0, 0.0, 3.20,
                    FoodPattern.DIAGONAL, 0, 0);
            // PvZ2 reference: 60 front + 90 rear, with a rear giant pea finisher.
            case SPLIT_PEA -> new FoodPlan(60, 90, 0.0, 3.0,
                    FoodPattern.FORWARD, 0, 1);
            case FIRE_PEASHOOTER -> new FoodPlan(60, 0, 0.55, 1.70,
                    FoodPattern.FORWARD, 0, 0);
            case MEGA_GATLING_PEA -> new FoodPlan(100, 0, 0.0, 3.0,
                    FoodPattern.FORWARD, 4, 0);
            case SEA_SHROOM, PUFF_SHROOM -> new FoodPlan(60, 0, 0.30, 1.90,
                    FoodPattern.FORWARD, 0, 0);
            default -> null;
        };
    }

    /** Returns true while a scheduled Plant Food attack owns this shooter. */
    private boolean tickPlantFoodBurst(Plant plant, GameEngine engine) {
        if (!plant.getBooleanState(PF_ACTIVE)) {
            return false;
        }
        FoodPlan plan = plantFoodPlan(plant.getEffectiveType());
        if (plan == null) {
            clearPlantFoodBurst(plant);
            return false;
        }

        double startedAt = plant.getState(PF_STARTED_AT, Double.class, plant.getAgeSeconds());
        double elapsed = Math.max(0.0, plant.getAgeSeconds() - startedAt);
        double firingElapsed = elapsed - plan.delaySeconds();
        if (firingElapsed >= 0.0) {
            emitScheduledShots(plant, engine, plan, firingElapsed);
        }

        if (firingElapsed + 1e-9 < plan.durationSeconds()) {
            return true;
        }

        // Guarantee every scheduled projectile exists even if the game advances
        // with a large delta (speed 3 / a temporarily stalled render thread).
        emitForwardShots(plant, engine, plan, plan.forwardShots());
        emitBackwardShots(plant, engine, plan, plan.backwardShots());
        fireGiantFinishers(plant, engine, plan);
        clearPlantFoodBurst(plant);
        plant.resetTimer(getClass().getName() + ".action");
        return true;
    }

    private void emitScheduledShots(
            Plant plant, GameEngine engine, FoodPlan plan, double firingElapsed
    ) {
        double progress = Math.min(1.0,
                firingElapsed / Math.max(0.05, plan.durationSeconds()));
        int wantedForward = Math.min(plan.forwardShots(),
                (int) Math.floor(plan.forwardShots() * progress + 1e-9));
        int wantedBackward = Math.min(plan.backwardShots(),
                (int) Math.floor(plan.backwardShots() * progress + 1e-9));
        emitForwardShots(plant, engine, plan, wantedForward);
        emitBackwardShots(plant, engine, plan, wantedBackward);
    }

    private void emitForwardShots(
            Plant plant, GameEngine engine, FoodPlan plan, int wantedCount
    ) {
        int emitted = plant.getState(PF_FORWARD_EMITTED, Integer.class, 0);
        int damage = boostedDamage(plant, engine);
        ProjectileEffect effect = projectileEffect(plant);
        while (emitted < wantedCount) {
            firePlantFoodShot(plant, engine, plan.pattern(), emitted, 1, damage, effect);
            emitted++;
        }
        plant.putState(PF_FORWARD_EMITTED, emitted);
    }

    private void emitBackwardShots(
            Plant plant, GameEngine engine, FoodPlan plan, int wantedCount
    ) {
        int emitted = plant.getState(PF_BACKWARD_EMITTED, Integer.class, 0);
        int damage = boostedDamage(plant, engine);
        ProjectileEffect effect = projectileEffect(plant);
        while (emitted < wantedCount) {
            Projectile projectile = fireDirect(
                    plant, engine, plant.getPosition().getRow(), -1, damage, effect, 20.0);
            projectile.setPlantFoodVisual(true);
            emitted++;
        }
        plant.putState(PF_BACKWARD_EMITTED, emitted);
    }

    private void firePlantFoodShot(
            Plant plant,
            GameEngine engine,
            FoodPattern pattern,
            int shotIndex,
            int direction,
            int damage,
            ProjectileEffect effect
    ) {
        int sourceRow = plant.getPosition().getRow();
        switch (pattern) {
            case FORWARD -> {
                Projectile projectile = fireDirect(
                        plant, engine, sourceRow, direction, damage, effect, range(plant));
                projectile.setPlantFoodVisual(true);
            }
            case ALL_ROWS -> {
                int targetRow = shotIndex % engine.getGameMap().getRows();
                Projectile projectile = fireDirect(
                        plant, engine, targetRow, 1, damage, effect, 20.0);
                projectile.setPlantFoodVisual(true);
            }
            case DIAGONAL -> {
                int[] rowOffsets = {-1, -1, 1, 1};
                int[] directions = {1, -1, 1, -1};
                int patternIndex = shotIndex % 4;
                int targetRow = sourceRow + rowOffsets[patternIndex];
                if (targetRow >= 0 && targetRow < engine.getGameMap().getRows()) {
                    Projectile projectile = fireDirect(
                            plant, engine, targetRow, directions[patternIndex],
                            damage, effect, 20.0);
                    projectile.setPlantFoodVisual(true);
                }
            }
        }
    }

    private void fireGiantFinishers(Plant plant, GameEngine engine, FoodPlan plan) {
        int giantDamage = Math.max(1, plant.getStats().getDamage()) * 20;
        for (int i = 0; i < plan.giantForwardShots(); i++) {
            spawnGiantPea(plant, engine, 1, giantDamage);
        }
        for (int i = 0; i < plan.giantBackwardShots(); i++) {
            spawnGiantPea(plant, engine, -1, giantDamage);
        }
    }

    private void spawnGiantPea(Plant plant, GameEngine engine, int direction, int damage) {
        Projectile giant = projectileFactory.direct(
                plant, plant.getPosition().getRow(), direction, damage,
                projectileEffect(plant), 20.0);
        giant.setPlantFoodVisual(true);
        engine.spawnProjectile(giant);
    }

    private void clearPlantFoodBurst(Plant plant) {
        plant.putState(PF_ACTIVE, false);
        plant.putState(PF_STARTED_AT, null);
        plant.putState(PF_FORWARD_EMITTED, null);
        plant.putState(PF_BACKWARD_EMITTED, null);
    }

    private void fireCitronPlantFood(Plant plant, GameEngine engine) {
        // Keep the effect as a travelling plasma orb instead of instantly
        // damaging the lane: the supplied Citron projectile/impact PAMs now read
        // exactly like a Plant Food shot crossing the lawn.
        Projectile plasma = projectileFactory.piercing(
                plant,
                plant.getPosition().getRow(),
                1,
                0,
                new CitronPlantFoodEffect(),
                99,
                20.0
        );
        // Dedicated PvZ2 Plant Food orb, not a scaled-up normal Citron shot.
        plasma.setVisualVariant(1);
        plasma.setPlantFoodVisual(true);
        engine.spawnProjectile(plasma);
    }

    private void fireBowlingPlantFood(Plant plant, GameEngine engine) {
        int damage = 300 + (plant.getStats().getDamage() - 40);
        ProjectileEffect explosive = new AreaEffect(
                new NormalEffect(), damage / 2, 1, 1, model.enums.DamageType.NORMAL);
        for (int i = 0; i < 3; i++) {
            Projectile projectile = projectileFactory.bouncing(
                    plant, plant.getPosition().getRow(), damage, explosive, 5, 20.0);
            projectile.setVisualVariant(i + 1);
            projectile.setVisualScale(1.30);
            projectile.setPlantFoodVisual(true);
            engine.spawnProjectile(projectile);
        }
        plant.putState("LAST_BOWLING_VARIANT", 3);
    }
}
