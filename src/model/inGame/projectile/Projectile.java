package model.inGame.projectile;

import model.GameEngine;
import model.enums.PlantTag;
import model.enums.PlantType;
import model.inGame.zombie.Zombie;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class Projectile {
    private static final java.util.concurrent.atomic.AtomicInteger ID_COUNTER =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final double MAX_RENDER_AHEAD_SECONDS =
            1.0 / GameEngine.TICKS_PER_SECOND;

    private final int id = ID_COUNTER.getAndIncrement();
    private final List<int[]> path = new java.util.ArrayList<>();
    private final PlantType sourceType;
    private int row;
    private double x;
    private int direction;
    private int damage;
    private final double speed;
    private final ProjectileType type;
    private ProjectileEffect effect;
    private final CollisionLogic collisionLogic;
    private final Set<Long> hitZombieIds = new HashSet<>();
    private final Set<Integer> transformedColumns = new HashSet<>();
    private int maxHits;
    private double remainingRange;
    private Zombie target;
    private final double spawnX;
    private final int spawnRow;
    private final double landingX;
    private final double flightDuration;
    private double flightRemaining;
    private boolean active = true;
    private boolean peaProjectile;
    private int visualVariant;
    private double visualScale = 1.0;
    private boolean plantFoodVisual;

    Projectile(PlantType sourceType, int row, double x, int direction, int damage,
               double speed, ProjectileType type, ProjectileEffect effect,
               int maxHits, double range, Zombie target, double flightTime,
               boolean peaProjectile) {
        this.sourceType = sourceType;
        this.row = row;
        this.x = x;
        this.direction = direction >= 0 ? 1 : -1;
        this.damage = Math.max(0, damage);
        this.speed = Math.max(0.1, speed);
        this.type = type;
        this.effect = effect == null ? new NormalEffect() : effect;
        this.maxHits = Math.max(1, maxHits);
        this.remainingRange = Math.max(0.1, range);
        this.target = target;
        this.spawnX = x;
        this.spawnRow = row;
        this.landingX = target == null ? x + this.direction * range : target.getX();
        this.flightDuration = Math.max(0.05, flightTime);
        this.flightRemaining = this.flightDuration;
        this.peaProjectile = peaProjectile;
        this.collisionLogic = switch (type) {
            case DIRECT -> new NormalCollision();
            case PIERCING -> new PiercingCollision();
            case LOBBED -> new LobberCollision();
            case HOMING -> new HomingCollision();
            case BOUNCING -> new BouncingCollision();
        };
        recordPath(row, x);
    }

    private void recordPath(int r, double xPos) {
        int col = (int) Math.floor(xPos);
        if (!path.isEmpty()) {
            int[] last = path.get(path.size() - 1);
            if (last[0] == r && last[1] == col) {
                return;
            }
        }
        path.add(new int[]{r, col});
    }

    /** Every distinct (row, column) cell this projectile has occupied so far, in order. */
    public List<int[]> getPath() {
        return java.util.Collections.unmodifiableList(path);
    }

    /** Stable identity used to give this projectile a consistent display color/label across ticks. */
    public int getId() {
        return id;
    }

    public void tick(GameEngine engine, double deltaSeconds) {
        if (!active || deltaSeconds <= 0) {
            return;
        }
        collisionLogic.advance(this, engine, deltaSeconds);
    }

    void advanceLinear(GameEngine engine, double deltaSeconds, boolean piercing, boolean bouncing) {
        int startRow = row;
        double oldX = x;
        double distance = speed * deltaSeconds;
        double newX = x + direction * distance;
        remainingRange -= distance;

        Integer blocker = engine.getGameMap().firstBlockingColumn(row, oldX, newX);

        // Find whichever the projectile actually reaches first: the blocking
        // obstacle or the nearest not-yet-hit zombie in its path. The search range
        // covers the obstacle's whole tile (not just its floored column boundary) so a
        // zombie standing on the same tile as the obstacle — e.g. spawned there by
        // Necromancy on top of a grave — can still be hit instead of the shot being
        // permanently stuck on the obstacle.
        //
        // Important: a PIERCING shot must not clamp its movement to the first zombie.
        // Doing that made Cactus/Fume-shroom style projectiles advance one zombie per
        // simulation tick and miss later zombies that were crossed in the same frame.
        // Non-piercing projectiles still stop at the first zombie exactly as before.
        double obstacleFarEdge = blocker == null ? newX
                : (direction >= 0 ? blocker + 1.0 - 1e-6 : (double) blocker);
        List<Zombie> aheadOfObstacle = engine.getZombiesCrossed(
                row, oldX, obstacleFarEdge, direction, hitZombieIds);
        boolean zombieBlocksFirst = !aheadOfObstacle.isEmpty();

        boolean sweepThrough = piercing && !bouncing;
        double effectiveNewX;
        double collisionNewX;
        if (sweepThrough) {
            effectiveNewX = blocker == null ? newX : blocker;
            collisionNewX = blocker == null ? newX : obstacleFarEdge;
        } else {
            effectiveNewX = zombieBlocksFirst
                    ? aheadOfObstacle.get(0).getX()
                    : (blocker == null ? newX : blocker);
            collisionNewX = effectiveNewX;
        }
        engine.transformProjectileAlongPath(this, oldX, effectiveNewX);

        List<Zombie> crossed = engine.getZombiesCrossed(
                row, oldX, collisionNewX, direction, hitZombieIds);
        for (Zombie zombie : crossed) {
            hit(zombie, engine);
            if (!active || !piercing || hitZombieIds.size() >= maxHits) {
                active = false;
                break;
            }
            if (bouncing) {
                Zombie next = engine.findBounceTarget(zombie, direction, hitZombieIds);
                if (next != null) {
                    row = next.getRow();
                    target = next;
                }
            }
        }

        // A piercing projectile that crossed one or more zombies in this frame
        // still reaches the obstacle behind them. Non-piercing shots only damage
        // the obstacle when no zombie intercepted the shot first.
        if (blocker != null && active && (sweepThrough || !zombieBlocksFirst)) {
            model.enums.ObstacleType obstacleType =
                    engine.getGameMap().getTile(row, blocker).getObstacle();
            int dealt = engine.damageObstacleAt(row, blocker, damage, effect.damageType());
            boolean destroyed =
                    engine.getGameMap().getTile(row, blocker).getObstacle() == model.enums.ObstacleType.NONE;
            if (dealt > 0) {
                engine.recordProjectileImpact(this, row, blocker + 0.5);
                engine.recordEvent(sourceType + " projectile hit " + obstacleType.name()
                        + " for " + dealt + (destroyed ? "; it was destroyed." : "."));
            }
        }
        x = effectiveNewX;

        int fromCol = (int) Math.floor(oldX);
        int toCol = (int) Math.floor(effectiveNewX);
        int step = direction >= 0 ? 1 : -1;
        for (int c = fromCol; step > 0 ? c <= toCol : c >= toCol; c += step) {
            recordPath(startRow, c);
        }
        if (row != startRow) {
            recordPath(row, effectiveNewX);
        }

        if (blocker != null || remainingRange <= 0 || x < 0 || x > engine.getGameMap().getColumns()) {
            active = false;
        }
    }

    void advanceLobbed(GameEngine engine, double deltaSeconds) {
        flightRemaining -= deltaSeconds;
        if (flightRemaining > 0) {
            return;
        }
        Zombie landingTarget = null;
        if (target != null && !target.isDead() && target.getRow() == row
                && Math.abs(target.getX() - landingX) <= 0.75) {
            landingTarget = target;
        }
        if (landingTarget == null) {
            landingTarget = engine.findZombieAtLanding(row, landingX);
        }
        if (landingTarget != null) {
            hit(landingTarget, engine);
        } else {
            int landingColumn = Math.max(0, Math.min(
                    engine.getGameMap().getColumns() - 1, (int) Math.floor(landingX)));
            model.enums.ObstacleType obstacleType =
                    engine.getGameMap().getTile(row, landingColumn).getObstacle();
            int dealt = engine.damageObstacleAt(row, landingColumn, damage, effect.damageType());
            boolean destroyed = engine.getGameMap().getTile(row, landingColumn).getObstacle()
                    == model.enums.ObstacleType.NONE;
            if (dealt > 0) {
                engine.recordProjectileImpact(this, row, landingColumn + 0.5);
                engine.recordEvent(sourceType + " projectile hit " + obstacleType.name()
                        + " for " + dealt + (destroyed ? "; it was destroyed." : "."));
            }
        }
        active = false;
        recordPath(row, landingX);
    }

    void advanceHoming(GameEngine engine, double deltaSeconds) {
        if (target == null || target.isDead()) {
            target = engine.findNearestZombie(row, x, true);
            if (target == null) {
                active = false;
                return;
            }
        }
        flightRemaining -= deltaSeconds;
        if (flightRemaining <= 0) {
            row = target.getRow();
            hit(target, engine);
            active = false;
            recordPath(row, target.getX());
        }
    }

    private void hit(Zombie zombie, GameEngine engine) {
        if (zombie == null || zombie.isDead() || hitZombieIds.contains(zombie.getId())) {
            return;
        }
        hitZombieIds.add(zombie.getId());
        engine.recordProjectileImpact(this, zombie.getRow(), zombie.getX());
        if (zombie.projectileDisposition(this, engine)
                == model.inGame.zombie.ZombieProjectileDisposition.BLOCK) {
            engine.recordEvent(zombie.getName() + " blocked a " + type + " projectile.");
            return;
        }
        markKillerSource(zombie, engine);
        zombie.markKillerAttackId(this.id);   // was markKillerProjectile(this.id)
        effect.apply(this, zombie, engine);
        engine.recordEvent(sourceType + " projectile hit " + zombie.getName() + " for " + damage
                + effect.statusEffectSuffix() + ".");
    }

    private void markKillerSource(Zombie zombie, GameEngine engine) {
        if (sourceType == null) {
            return;
        }
        model.inGame.plant.PlantDefinition definition = engine.getPlantRegistry().findByType(sourceType);
        String family = definition == null || definition.getBehaviorCategory() == null
                ? null : definition.getBehaviorCategory().name();
        zombie.markDamageSource(sourceType.name(), family);
    }

    public PlantType getSourceType() {
        return sourceType;
    }

    public int getRow() {
        return row;
    }

    public double getX() {
        return x;
    }

    /** Smooth visual progress for lobbed/homing projectiles. */
    public double getFlightProgress() {
        if (type != ProjectileType.LOBBED && type != ProjectileType.HOMING) {
            return 1.0;
        }
        return Math.max(0.0, Math.min(1.0,
                1.0 - flightRemaining / Math.max(0.05, flightDuration)));
    }

    /** Model-derived x coordinate at the last completed simulation tick. */
    public double getVisualX() {
        return getVisualX(0.0);
    }

    /**
     * Presentation-only sampling a fraction of a simulation tick ahead.
     * No gameplay state is mutated: collisions and damage still happen solely in tick().
     */
    public double getVisualX(double renderAheadSeconds) {
        double ahead = Math.max(0.0, Math.min(MAX_RENDER_AHEAD_SECONDS, renderAheadSeconds));
        if (type != ProjectileType.LOBBED && type != ProjectileType.HOMING) {
            double distance = Math.min(remainingRange, speed * ahead);
            return x + direction * distance;
        }
        double destination = target != null && !target.isDead() ? target.getX() : landingX;
        double progress = getFlightProgress(ahead);
        return spawnX + (destination - spawnX) * progress;
    }

    /** Fractional row coordinate for homing shots that can cross lanes. */
    public double getVisualRow() {
        return getVisualRow(0.0);
    }

    public double getVisualRow(double renderAheadSeconds) {
        if (type != ProjectileType.HOMING || target == null || target.isDead()) {
            return row;
        }
        double progress = getFlightProgress(renderAheadSeconds);
        return spawnRow + (target.getRow() - spawnRow) * progress;
    }

    /** 0..1 arc height used by lobbed projectiles. */
    public double getVisualArc() {
        return getVisualArc(0.0);
    }

    public double getVisualArc(double renderAheadSeconds) {
        if (type != ProjectileType.LOBBED) {
            return 0.0;
        }
        return Math.sin(Math.PI * getFlightProgress(renderAheadSeconds));
    }

    private double getFlightProgress(double renderAheadSeconds) {
        if (type != ProjectileType.LOBBED && type != ProjectileType.HOMING) {
            return 1.0;
        }
        double ahead = Math.max(0.0, Math.min(MAX_RENDER_AHEAD_SECONDS, renderAheadSeconds));
        return Math.max(0.0, Math.min(1.0,
                1.0 - (flightRemaining - ahead) / Math.max(0.05, flightDuration)));
    }

    public int getDirection() {
        return direction;
    }

    public int getDamage() {
        return damage;
    }

    public void multiplyDamage(double multiplier) {
        damage = Math.max(0, (int) Math.round(damage * multiplier));
    }

    public ProjectileType getType() {
        return type;
    }

    public ProjectileEffect getEffect() {
        return effect;
    }

    /**
     * Optional presentation variant selected by the source plant. Gameplay
     * collision/damage never depends on this value; it only lets the renderer
     * choose the matching supplied projectile artwork (for example Bowling
     * Bulb's cyan/blue/orange bulbs).
     */
    public int getVisualVariant() {
        return visualVariant;
    }

    public void setVisualVariant(int visualVariant) {
        this.visualVariant = Math.max(0, visualVariant);
    }

    /** Presentation-only size multiplier used by oversized Plant Food shots. */
    public double getVisualScale() {
        return visualScale;
    }

    public void setVisualScale(double visualScale) {
        this.visualScale = Math.max(0.25, visualScale);
    }

    /**
     * Presentation-only marker for projectiles created by a Plant Food effect.
     * Collision and damage never depend on this flag; the renderer uses it to
     * select the supplied dedicated PvZ2 Plant Food projectile artwork.
     */
    public boolean isPlantFoodVisual() {
        return plantFoodVisual;
    }

    public void setPlantFoodVisual(boolean plantFoodVisual) {
        this.plantFoodVisual = plantFoodVisual;
    }

    public void setEffect(ProjectileEffect effect) {
        this.effect = effect;
    }

    /** Package-level hook for effects with conditional piercing rules. */
    void deactivate() {
        active = false;
    }

    public boolean isActive() {
        return active;
    }

    public boolean isPeaProjectile() {
        return peaProjectile;
    }

    public void setPeaProjectile(boolean peaProjectile) {
        this.peaProjectile = peaProjectile;
    }

    public boolean markTransformedAt(int column) {
        return transformedColumns.add(column);
    }
}
