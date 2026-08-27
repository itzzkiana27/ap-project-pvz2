package model.sim.plant;

import model.enums.DamageType;
import model.enums.PlantType;
import model.inGame.plant.PlantDefinition;
import model.inGame.plant.PlantRegistry;
import model.inGame.projectile.ProjectileFactory;
import model.inGame.zombie.ZombieEffectType;
import model.sim.SimulationWorld;
import model.sim.TickContext;
import model.sim.board.PlantInstance;
import model.sim.zombie.ZombieInstance;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Adventure-calibrated plant attacks for SimulationWorld-backed modes.
 *
 * <p>The old mini-game implementations subtracted zombie health at the moment
 * an attack animation began and treated every damaging plant as a Peashooter.
 * This system keeps the attack categories distinct and schedules damage for
 * the authored release frame plus projectile flight time.</p>
 */
public final class SimulationPlantCombatSystem {
    public static final String ATTACK_STYLE = "LAST_ATTACK_STYLE";
    public static final String STYLE_PROJECTILE = "PROJECTILE";
    public static final String STYLE_MELEE = "MELEE";
    public static final String STYLE_INSTANT = "INSTANT";

    private final PlantRegistry plants;
    private final Map<PlantInstance, Long> nextAttackTick = new IdentityHashMap<>();
    private final List<PendingImpact> pendingImpacts = new ArrayList<>();

    public SimulationPlantCombatSystem() {
        this(PlantRegistry.getDefault());
    }

    public SimulationPlantCombatSystem(PlantRegistry plants) {
        if (plants == null) {
            throw new IllegalArgumentException("Plant registry is required.");
        }
        this.plants = plants;
    }

    public void tick(TickContext context) {
        tick(context, livePlants(context.getWorld()), zombie -> true);
    }

    public void tick(
            TickContext context,
            Collection<PlantInstance> candidates,
            Predicate<ZombieInstance> targetFilter
    ) {
        if (context == null || !context.getWorld().isRunning()) {
            return;
        }
        long completedTick = context.getCurrentTick() + 1;
        resolveImpacts(context, completedTick);
        if (candidates == null) {
            return;
        }
        Predicate<ZombieInstance> filter = targetFilter == null ? zombie -> true : targetFilter;
        for (PlantInstance plant : new ArrayList<>(candidates)) {
            if (plant == null || !plant.isActive()
                    || !context.getWorld().getPlants().contains(plant)) {
                continue;
            }
            attackIfReady(context, plant, filter, completedTick);
        }
        nextAttackTick.keySet().removeIf(plant -> plant == null || plant.isDead()
                || !context.getWorld().getPlants().contains(plant));
        pendingImpacts.removeIf(impact -> impact.source == null
                || impact.source.isDead() && impact.style == AttackStyle.INSTANT);
    }

    public int getPendingImpactCount() {
        return pendingImpacts.size();
    }

    /** True only for plants that launch a travelling graphical projectile. */
    public static boolean usesProjectile(PlantType type) {
        if (type == null) {
            return false;
        }
        return switch (type) {
            case PEASHOOTER, REPEATER, THREEPEATER, SNOW_PEA, ROTOBAGA,
                    PEA_POD, SPLIT_PEA, CITRON, CAULIPOWER,
                    ELECTRIC_BLUEBERRY, BOWLING_BULB, CACTUS,
                    FIRE_PEASHOOTER, STARFRUIT, GOO_PEASHOOTER,
                    MEGA_GATLING_PEA, SEA_SHROOM, PUFF_SHROOM,
                    FUME_SHROOM, CABBAGE_PULT, KERNEL_PULT, MELON_PULT,
                    WINTER_MELON, PEPPER_PULT, CAT_TAIL -> true;
            default -> false;
        };
    }

    private void attackIfReady(
            TickContext context,
            PlantInstance plant,
            Predicate<ZombieInstance> filter,
            long completedTick
    ) {
        PlantDefinition definition = plants.findByType(plant.getType());
        if (definition == null || definition.getDamage() <= 0) {
            return;
        }
        AttackStyle style = styleOf(plant.getType());
        if (style == AttackStyle.NONE) {
            return;
        }
        List<ZombieInstance> targets = targetsFor(context.getWorld(), plant, filter, style);
        if (targets.isEmpty()) {
            return;
        }

        int normalInterval = Math.max(1, (int) Math.round(
                definition.getActionInterval() * TickContext.TICKS_PER_SECOND));
        int plantFoodShots = plant.getState(
                "PLANT_FOOD_SHOTS_REMAINING", Integer.class, 0);
        long due = nextAttackTick.computeIfAbsent(plant,
                ignored -> completedTick + normalInterval - 1L);
        if (plantFoodShots <= 0 && completedTick < due) {
            return;
        }

        int count = projectileCount(plant.getType(), definition);
        int damage = Math.max(1, definition.getDamage());
        ZombieInstance primary = targets.get(0);
        markAttack(plant, primary, style, count);

        if (style == AttackStyle.INSTANT) {
            scheduleInstant(context, plant, targets, damage, completedTick);
        } else if (style == AttackStyle.MELEE) {
            scheduleMelee(context, plant, targets, damage, completedTick,
                    plantFoodShots > 0);
        } else {
            scheduleProjectiles(context, plant, primary, damage, count,
                    completedTick);
        }

        if (plantFoodShots > 0) {
            boolean consumeBurst = style == AttackStyle.MELEE
                    && plant.getType() == PlantType.BONK_CHOY;
            int remainingFoodShots = consumeBurst ? 0 : plantFoodShots - 1;
            plant.putState("PLANT_FOOD_SHOTS_REMAINING", remainingFoodShots);
            if (remainingFoodShots == 0) {
                plant.putState("PLANT_FOOD_TRIGGERED", false);
                nextAttackTick.put(plant, completedTick + normalInterval);
            } else {
                nextAttackTick.put(plant, completedTick + 1);
            }
        } else {
            nextAttackTick.put(plant, completedTick + normalInterval);
        }
    }

    private void scheduleProjectiles(
            TickContext context,
            PlantInstance plant,
            ZombieInstance primary,
            int damage,
            int count,
            long completedTick
    ) {
        double distance = Math.max(.25, primary.getX() - (plant.getTileX() + .55));
        double release = releaseDelaySeconds(plant.getType());
        int baseFlightTicks = Math.max(1, (int) Math.ceil(
                (release + distance / ProjectileFactory.DEFAULT_SPEED)
                        * TickContext.TICKS_PER_SECOND));
        for (int index = 0; index < count; index++) {
            long impactTick = completedTick + baseFlightTicks
                    + Math.round(index * .08 * TickContext.TICKS_PER_SECOND);
            pendingImpacts.add(new PendingImpact(
                    plant, primary, damage, damageType(plant.getType()),
                    impactTick, AttackStyle.PROJECTILE,
                    isSplash(plant.getType()), false));
        }
        context.emit(plant.getType() + " launched " + count + " projectile(s).");
    }

    private void scheduleMelee(
            TickContext context,
            PlantInstance plant,
            List<ZombieInstance> targets,
            int damage,
            long completedTick,
            boolean plantFood
    ) {
        int multiplier = plantFood && plant.getType() == PlantType.BONK_CHOY ? 9 : 1;
        long impactTick = completedTick + 3;
        for (ZombieInstance target : targets) {
            pendingImpacts.add(new PendingImpact(
                    plant, target, damage * multiplier, damageType(plant.getType()),
                    impactTick, AttackStyle.MELEE, false,
                    plant.getType() == PlantType.CHOMPER));
        }
        context.emit(plant.getType() + " began a close-range attack.");
    }

    private void scheduleInstant(
            TickContext context,
            PlantInstance plant,
            List<ZombieInstance> targets,
            int damage,
            long completedTick
    ) {
        long impactTick = completedTick + 5;
        for (ZombieInstance target : targets) {
            pendingImpacts.add(new PendingImpact(
                    plant, target, damage, damageType(plant.getType()),
                    impactTick, AttackStyle.INSTANT, true, true));
        }
        context.emit(plant.getType() + " was triggered.");
    }

    private void resolveImpacts(TickContext context, long completedTick) {
        for (PendingImpact impact : new ArrayList<>(pendingImpacts)) {
            if (impact.dueTick > completedTick) {
                continue;
            }
            pendingImpacts.remove(impact);
            ZombieInstance target = impact.target;
            if (target == null || target.isDead()
                    || !context.getWorld().getZombies().contains(target)) {
                continue;
            }
            if (impact.style == AttackStyle.MELEE
                    && !withinMeleeRange(impact.source, target)) {
                continue;
            }
            int appliedDamage = impact.instantKill ? Integer.MAX_VALUE : impact.damage;
            target.takeDamage(appliedDamage, impact.damageType);
            if (impact.source.getType() == PlantType.SNOW_PEA && !target.isDead()) {
                target.applyEffect(ZombieEffectType.CHILLED, 5.0, 0);
                target.onIceHit();
            }
            if (impact.splash) {
                applySplash(context.getWorld(), target, Math.max(1, impact.damage / 2),
                        impact.damageType);
            }
            context.emit(impact.source.getType() + " hit "
                    + target.getSpec().getName() + " for "
                    + (impact.instantKill ? "lethal damage" : impact.damage) + ".");
            if (impact.style == AttackStyle.INSTANT) {
                removePlant(context.getWorld(), impact.source);
            }
        }
    }

    private void applySplash(
            SimulationWorld world,
            ZombieInstance primary,
            int damage,
            DamageType type
    ) {
        for (ZombieInstance zombie : world.getZombieInstances()) {
            if (zombie == primary || zombie.isDead()) {
                continue;
            }
            if (Math.abs(zombie.getRow() - primary.getRow()) <= 1
                    && Math.abs(zombie.getX() - primary.getX()) <= 1.0) {
                zombie.takeDamage(damage, type);
            }
        }
    }

    private void markAttack(
            PlantInstance plant,
            ZombieInstance target,
            AttackStyle style,
            int projectileCount
    ) {
        plant.markAttacked();
        plant.putState(ATTACK_STYLE, style.name());
        plant.putState("LAST_TARGET_X", target.getX());
        plant.putState("LAST_TARGET_ROW", target.getRow());
        plant.putState("LAST_PROJECTILE_COUNT",
                style == AttackStyle.PROJECTILE ? projectileCount : 0);
    }

    private List<ZombieInstance> targetsFor(
            SimulationWorld world,
            PlantInstance plant,
            Predicate<ZombieInstance> filter,
            AttackStyle style
    ) {
        List<ZombieInstance> candidates = new ArrayList<>();
        for (ZombieInstance zombie : world.getZombieInstances()) {
            if (zombie.isDead() || !filter.test(zombie)) {
                continue;
            }
            double dx = zombie.getX() - (plant.getTileX() + .5);
            int rowDistance = Math.abs(zombie.getRow() - plant.getTileY());
            boolean eligible = switch (style) {
                case PROJECTILE -> projectileCanTarget(plant.getType(), dx, rowDistance);
                case MELEE -> meleeCanTarget(plant.getType(), dx, rowDistance);
                case INSTANT -> instantCanTarget(plant.getType(), dx, rowDistance);
                case NONE -> false;
            };
            if (eligible) {
                candidates.add(zombie);
            }
        }
        candidates.sort(Comparator.comparingDouble(zombie ->
                Math.abs(zombie.getX() - (plant.getTileX() + .5))));
        if (style == AttackStyle.PROJECTILE && !candidates.isEmpty()) {
            return List.of(candidates.get(0));
        }
        return candidates;
    }

    private boolean projectileCanTarget(PlantType type, double dx, int rowDistance) {
        if (type == PlantType.STARFRUIT || type == PlantType.ROTOBAGA) {
            return rowDistance <= 1;
        }
        if (type == PlantType.CAULIPOWER || type == PlantType.ELECTRIC_BLUEBERRY
                || type == PlantType.CAT_TAIL) {
            return true;
        }
        if (type == PlantType.SPLIT_PEA) {
            return rowDistance == 0;
        }
        double range = type == PlantType.PUFF_SHROOM || type == PlantType.SEA_SHROOM
                ? 3.0 : 20.0;
        return rowDistance == 0 && dx >= 0 && dx <= range;
    }

    private boolean meleeCanTarget(PlantType type, double dx, int rowDistance) {
        if (type == PlantType.PHAT_BEET || type == PlantType.KIWIBEAST) {
            return rowDistance <= 1 && Math.abs(dx) <= 1.5;
        }
        return rowDistance == 0 && Math.abs(dx) <= 1.25;
    }

    private boolean instantCanTarget(PlantType type, double dx, int rowDistance) {
        return switch (type) {
            case JALAPENO -> rowDistance == 0;
            case CHERRY_BOMB, DOOM_SHROOM -> rowDistance <= 1 && Math.abs(dx) <= 1.5;
            case SQUASH, POTATO_MINE, PRIMAL_POTATO_MINE,
                    TANGLE_KELP, ICEBERG_LETTUCE -> rowDistance == 0 && Math.abs(dx) <= 1.25;
            default -> false;
        };
    }

    private boolean withinMeleeRange(PlantInstance plant, ZombieInstance zombie) {
        return plant != null && zombie != null
                && Math.abs(zombie.getRow() - plant.getTileY()) <= 1
                && Math.abs(zombie.getX() - (plant.getTileX() + .5)) <= 1.6;
    }

    private int projectileCount(
            PlantType type,
            PlantDefinition definition
    ) {
        int normal = switch (type) {
            case REPEATER -> 2;
            case MEGA_GATLING_PEA -> 4;
            case THREEPEATER -> 3;
            default -> Math.max(1, definition.getDamageProfile().getProjectileCount());
        };
        return normal;
    }

    private AttackStyle styleOf(PlantType type) {
        if (usesProjectile(type)) {
            return AttackStyle.PROJECTILE;
        }
        return switch (type) {
            case BONK_CHOY, PHAT_BEET, CHOMPER, WASABI_WHIP, KIWIBEAST -> AttackStyle.MELEE;
            case POTATO_MINE, PRIMAL_POTATO_MINE, CHERRY_BOMB, SQUASH,
                    JALAPENO, DOOM_SHROOM, TANGLE_KELP, ICEBERG_LETTUCE -> AttackStyle.INSTANT;
            default -> AttackStyle.NONE;
        };
    }

    private DamageType damageType(PlantType type) {
        return switch (type) {
            case SNOW_PEA, WINTER_MELON -> DamageType.ICE;
            case FIRE_PEASHOOTER, PEPPER_PULT, WASABI_WHIP, JALAPENO -> DamageType.FIRE;
            default -> DamageType.NORMAL;
        };
    }

    private boolean isSplash(PlantType type) {
        return type == PlantType.MELON_PULT
                || type == PlantType.WINTER_MELON
                || type == PlantType.PEPPER_PULT;
    }

    /** Mirrors the authored Adventure PAM release frames without importing UI code. */
    private double releaseDelaySeconds(PlantType type) {
        return switch (type) {
            case CABBAGE_PULT -> 18.0 / 30.0;
            case KERNEL_PULT -> 19.0 / 30.0;
            case MELON_PULT -> 21.0 / 30.0;
            case WINTER_MELON -> 25.0 / 30.0;
            case PEPPER_PULT -> 13.0 / 30.0;
            default -> .30;
        };
    }

    private Collection<PlantInstance> livePlants(SimulationWorld world) {
        List<PlantInstance> result = new ArrayList<>();
        for (Object value : world.getPlants()) {
            if (value instanceof PlantInstance plant) {
                result.add(plant);
            }
        }
        return result;
    }

    private void removePlant(SimulationWorld world, PlantInstance plant) {
        if (plant == null || !world.getPlants().contains(plant)) {
            return;
        }
        var tile = world.getBoard().tileAt(plant.getTileX(), plant.getTileY());
        if (tile != null) {
            if (tile.getStackedPlant() == plant) {
                tile.setStackedPlant(null);
            } else if (tile.getSupportPlant() == plant) {
                tile.setSupportPlant(null);
            }
        }
        world.getPlants().remove(plant);
        world.removeProducerAt(plant.getTileX(), plant.getTileY());
        world.recordPlantLost();
    }

    private enum AttackStyle {
        NONE,
        PROJECTILE,
        MELEE,
        INSTANT
    }

    private static final class PendingImpact {
        private final PlantInstance source;
        private final ZombieInstance target;
        private final int damage;
        private final DamageType damageType;
        private final long dueTick;
        private final AttackStyle style;
        private final boolean splash;
        private final boolean instantKill;

        private PendingImpact(
                PlantInstance source,
                ZombieInstance target,
                int damage,
                DamageType damageType,
                long dueTick,
                AttackStyle style,
                boolean splash,
                boolean instantKill
        ) {
            this.source = source;
            this.target = target;
            this.damage = damage;
            this.damageType = damageType;
            this.dueTick = dueTick;
            this.style = style;
            this.splash = splash;
            this.instantKill = instantKill;
        }
    }
}
