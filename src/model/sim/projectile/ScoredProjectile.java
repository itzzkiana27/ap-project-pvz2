package model.sim.projectile;

import model.enums.PlantType;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * A simple, non-homing projectile for the Scored Game simulation. It travels
 * down a single row at a constant speed and is resolved against whichever
 * zombie it reaches first — it does not track a specific target, matching
 * how Adventure's "direct" projectiles behave.
 */
public final class ScoredProjectile {
    private static final AtomicInteger IDS = new AtomicInteger();

    private final int id = IDS.incrementAndGet();
    private final PlantType sourceType;
    private final int row;
    private final double speedTilesPerSecond;
    private final int damage;
    private double x;
    private boolean active = true;

    public ScoredProjectile(
            PlantType sourceType,
            int row,
            double startX,
            double speedTilesPerSecond,
            int damage
    ) {
        this.sourceType = sourceType;
        this.row = row;
        this.x = startX;
        this.speedTilesPerSecond = speedTilesPerSecond;
        this.damage = damage;
    }

    public int getId() {
        return id;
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

    public int getDamage() {
        return damage;
    }

    public boolean isActive() {
        return active;
    }

    public void advance(double deltaSeconds) {
        x += speedTilesPerSecond * deltaSeconds;
    }

    public void deactivate() {
        active = false;
    }
}