package model.inGame.plant;

import model.GameEngine;
import model.enums.DamageType;
import model.enums.PlantTag;
import model.inGame.projectile.AreaEffect;
import model.inGame.projectile.ButterEffect;
import model.inGame.projectile.FireEffect;
import model.inGame.projectile.IceEffect;
import model.inGame.projectile.NormalEffect;
import model.inGame.projectile.ProjectileEffect;
import model.inGame.projectile.ProjectileFactory;
import model.inGame.zombie.Zombie;

public class LobberBehavior extends AbstractTimedBehavior {
    private static final String PF_ACTIVE = "LOBBER_PF_ACTIVE";
    private static final String PF_STARTED_AT = "LOBBER_PF_STARTED_AT";
    private static final String PF_RELEASED = "LOBBER_PF_RELEASED";
    public enum Mode {
        NORMAL,
        KERNEL,
        SPLASH,
        ICE_SPLASH,
        FIRE_SPLASH
    }

    private final Mode mode;
    private final ProjectileFactory projectileFactory = new ProjectileFactory();

    public LobberBehavior(Mode mode) {
        this.mode = mode;
    }

    @Override
    public void tick(Plant plant, GameEngine engine, double deltaSeconds) {
        // Cabbage-pult and Melon-pult Plant Food owns the throw animation until
        // its authored release frame. This keeps projectile creation aligned
        // with the visible PAM instead of spawning the volley on the input tick.
        if (tickPlantFoodVolley(plant, engine)) {
            return;
        }
        if (mode == Mode.FIRE_SPLASH) {
            int warmthRadius = 1 + (int) plant.getStats().getSpecial("WARMTH_RADIUS", 0);
            engine.clearIce(plant.getPosition(), warmthRadius);
        }
        Zombie target = engine.getFirstZombieAhead(plant, 20.0);
        Integer obstacleColumn = target == null ? firstBlockingColumnAhead(plant, engine, 20.0) : null;
        if (target == null && obstacleColumn == null) {
            return;
        }
        if (!ready(plant, deltaSeconds, plant.getStats().getActionInterval())) {
            return;
        }
        if (target != null) {
            launch(plant, engine, target, false);
        } else {
            launchAtObstacle(plant, engine, obstacleColumn);
        }
    }

    /**
     * True if a destructible obstacle (grave, ice, barrel, etc.) sits within
     * range ahead of the plant — lobbers should proactively clear these
     * rather than only ever requiring a live zombie target.
     */
    private Integer firstBlockingColumnAhead(Plant plant, GameEngine engine, double range) {
        int row = plant.getPosition().getRow();
        int startColumn = plant.getPosition().getColumn() + 1;
        int maxColumn = Math.min(engine.getGameMap().getColumns() - 1,
                (int) Math.floor(plant.getPosition().getColumn() + range));
        for (int column = startColumn; column <= maxColumn; column++) {
            if (engine.getGameMap().getTile(row, column).blocksDirectProjectiles()) {
                return column;
            }
        }
        return null;
    }

    private model.inGame.projectile.Projectile launch(
            Plant plant, GameEngine engine, Zombie target, boolean food
    ) {
        plant.markAttacked();
        int[] damageHolder = {boostedDamage(plant, engine)};
        ProjectileEffect effect = resolveEffect(plant, engine, damageHolder);
        int damage = food ? PlantFoodMechanics.lobberFoodDamage(damageHolder[0]) : damageHolder[0];
        model.inGame.projectile.Projectile projectile =
                projectileFactory.lobbed(plant, target, damage, effect);
        if (food) {
            projectile.setPlantFoodVisual(true);
            // Cabbage has dedicated Plant Food projectile art; melons/peppers
            // are intentionally oversized to match their giant-food shots.
            projectile.setVisualScale(
                    PlantFoodMechanics.lobberFoodVisualScale(plant.getEffectiveType()));
        }
        engine.spawnProjectile(projectile);
        return projectile;
    }

    private void launchAtObstacle(Plant plant, GameEngine engine, int column) {
        plant.markAttacked();
        int[] damageHolder = {boostedDamage(plant, engine)};
        ProjectileEffect effect = resolveEffect(plant, engine, damageHolder);
        engine.spawnProjectile(projectileFactory.lobbedAt(
                plant, plant.getPosition().getRow(), column + 0.5, damageHolder[0], effect));
    }

    /** Shared damage/effect selection for both a live-zombie lob and an obstacle lob. */
    private ProjectileEffect resolveEffect(Plant plant, GameEngine engine, int[] damageHolder) {
        int damage = damageHolder[0];
        ProjectileEffect effect;
        if (mode == Mode.KERNEL) {
            double butterChance = 0.25 + plant.getStats().getSpecial("BUTTER_CHANCE", 0);
            boolean butter = engine.getRandom().nextDouble() < butterChance;
            plant.putState("LAST_KERNEL_BUTTER", butter);
            if (butter) {
                damage = Math.max(damage, 40 + (plant.getStats().getDamage() - 20));
                effect = new ButterEffect(4.0);
            } else {
                effect = new NormalEffect();
            }
        } else if (mode == Mode.SPLASH || mode == Mode.ICE_SPLASH || mode == Mode.FIRE_SPLASH) {
            DamageType type = mode == Mode.ICE_SPLASH ? DamageType.ICE
                    : mode == Mode.FIRE_SPLASH ? DamageType.FIRE : DamageType.NORMAL;
            ProjectileEffect primary = mode == Mode.ICE_SPLASH ? new IceEffect()
                    : mode == Mode.FIRE_SPLASH ? new FireEffect() : new NormalEffect();
            int splash = Math.max(1, damage / 2 + (int) plant.getStats().getSpecial("SPLASH_DAMAGE", 0));
            effect = new AreaEffect(primary, splash, 1, 1, type);
        } else {
            effect = new NormalEffect();
        }
        damageHolder[0] = damage;
        return effect;
    }

    @Override
    public void onPlantFood(Plant plant, GameEngine engine) {
        if (mode == Mode.KERNEL) {
            // PvZ2's Plant Food is a butter storm: every zombie and obstacle
            // gets a butter pat, and the storm lands together instead of far
            // targets taking much longer merely because they are farther away.
            int butterDamage = Math.max(40, boostedDamage(plant, engine));
            final double stormFlightSeconds = 0.72;
            for (Zombie zombie : engine.getZombies()) {
                if (!zombie.isDead() && !zombie.isHypnotized()) {
                    model.inGame.projectile.Projectile butter = projectileFactory.lobbedTimed(
                            plant, zombie, butterDamage, new ButterEffect(8.0),
                            stormFlightSeconds);
                    butter.setPlantFoodVisual(true);
                    butter.setVisualScale(1.12);
                    engine.spawnProjectile(butter);
                }
            }
            for (int row = 0; row < engine.getGameMap().getRows(); row++) {
                for (int column = 0; column < engine.getGameMap().getColumns(); column++) {
                    if (engine.getGameMap().getTile(row, column).getObstacle()
                            != model.enums.ObstacleType.NONE) {
                        model.inGame.projectile.Projectile butter =
                                projectileFactory.lobbedAtTimed(
                                        plant, row, column + 0.5, butterDamage,
                                        new ButterEffect(8.0), stormFlightSeconds);
                        butter.setPlantFoodVisual(true);
                        butter.setVisualScale(1.12);
                        engine.spawnProjectile(butter);
                    }
                }
            }
            plant.putState("LAST_KERNEL_BUTTER", true);
            return;
        }
        if (plant.getEffectiveType() == model.enums.PlantType.CABBAGE_PULT
                || plant.getEffectiveType() == model.enums.PlantType.MELON_PULT) {
            plant.putState(PF_ACTIVE, true);
            plant.putState(PF_STARTED_AT, plant.getAgeSeconds());
            plant.putState(PF_RELEASED, false);
            return;
        }

        int count = PlantFoodMechanics.lobberTargetCount(plant.getEffectiveType());
        for (Zombie target : engine.getRandomZombies(count)) {
            launch(plant, engine, target, true);
        }
    }

    /** Returns true while the authored Cabbage/Melon Plant Food throw is active. */
    private boolean tickPlantFoodVolley(Plant plant, GameEngine engine) {
        if (!plant.getBooleanState(PF_ACTIVE)) {
            return false;
        }

        model.enums.PlantType type = plant.getEffectiveType();
        double startedAt = plant.getState(
                PF_STARTED_AT, Double.class, plant.getAgeSeconds());
        double elapsed = Math.max(0.0, plant.getAgeSeconds() - startedAt);
        double releaseAt = PlantFoodTimingCatalog.lobVolleyReleaseSeconds(type);
        boolean released = plant.getBooleanState(PF_RELEASED);

        if (!released && elapsed + 1e-9 >= releaseAt) {
            int count = PlantFoodMechanics.lobberTargetCount(type);
            for (Zombie target : engine.getRandomZombies(count)) {
                launch(plant, engine, target, true);
            }
            plant.putState(PF_RELEASED, true);
        }

        double presentation = PlantFoodTimingCatalog.presentationDurationSeconds(type);
        if (elapsed + 1e-9 < presentation) {
            return true;
        }

        // If a large simulation delta skipped directly over the release frame,
        // guarantee that the volley is still emitted exactly once before cleanup.
        if (!plant.getBooleanState(PF_RELEASED)) {
            int count = PlantFoodMechanics.lobberTargetCount(type);
            for (Zombie target : engine.getRandomZombies(count)) {
                launch(plant, engine, target, true);
            }
        }
        plant.putState(PF_ACTIVE, false);
        plant.putState(PF_STARTED_AT, null);
        plant.putState(PF_RELEASED, null);
        plant.resetTimer(getClass().getName() + ".action");
        return true;
    }
}
