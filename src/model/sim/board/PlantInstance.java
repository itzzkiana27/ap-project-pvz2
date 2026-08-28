package model.sim.board;

import model.enums.PlantType;
import model.sim.Damageable;
import screen.gameplay.PlantRenderable;

import java.util.HashMap;
import java.util.Map;

/**
 * A planted plant on the board. Carries its spec, position, current health, and
 * whether it is currently a support base or the plant stacked on one.
 */
public class PlantInstance implements PlantRenderable {

    public static final int ICE_HEALTH = 600;

    private final PlantSpec spec;
    private int tileX;
    private int tileY;
    private int hp;
    private boolean stackedOnSupport;
    private int freezeLevel;
    private int iceHealth;
    private boolean frozen;
    private boolean octopused;
    private boolean transformed;
    private long transformedBy = -1L;

    // NEW — mirrors Plant's age/attack/damage tracking so screen code can
    // reuse GameplayScreen's exact animation-timing logic.
    private double ageSeconds;
    private double lastAttackAt = Double.NEGATIVE_INFINITY;
    private double lastDamagedAt = Double.NEGATIVE_INFINITY;
    private final Map<String, Object> state = new HashMap<>();
    // in PlantInstance
    private double expireAtAge = Double.NaN;

    /** Schedules this plant to be forced dead once ageSeconds reaches this value. */
    public void scheduleExpireAt(double ageSeconds) {
        this.expireAtAge = ageSeconds;
    }

    public boolean hasScheduledExpiry() {
        return !Double.isNaN(expireAtAge);
    }

    public double getExpireAtAge() {
        return expireAtAge;
    }

    /** Forces this plant to be treated as dead, e.g. after a one-shot effect completes. */
    public void forceExpire() {
        hp = 0;
    }

    // ... existing constructor/getters unchanged ...

    /** Advanced once per tick by ScoredGameSession while this plant is alive and active. */
    public void advanceAge(double deltaSeconds) {
        if (deltaSeconds > 0 && isActive()) {
            ageSeconds += deltaSeconds;
        }
    }

    public double getAgeSeconds() {
        return ageSeconds;
    }

    public void markAttacked() {
        lastAttackAt = ageSeconds;
        state.put("LAST_ATTACK_AT", lastAttackAt);
    }

    public boolean isAttackingWithin(double windowSeconds) {
        return ageSeconds - lastAttackAt <= windowSeconds;
    }

    /** Records one Plant Food activation for animation/render synchronization. */
    public void markPlantFoodUsed() {
        state.put("LAST_PLANT_FOOD_AT", ageSeconds);
        state.put(
                "PLANT_FOOD_SEQUENCE",
                getState("PLANT_FOOD_SEQUENCE", Integer.class, 0) + 1
        );
    }

    public void markDamaged() {
        lastDamagedAt = ageSeconds;
        state.put("LAST_DAMAGED_AT", lastDamagedAt);
    }

    public boolean isDamagedWithin(double windowSeconds) {
        return ageSeconds - lastDamagedAt <= windowSeconds;
    }

    public void putState(String key, Object value) {
        if (value == null) {
            state.remove(key);
        } else {
            state.put(key, value);
        }
    }

    @SuppressWarnings("unchecked")
    public <T> T getState(String key, Class<T> type, T defaultValue) {
        Object value = state.get(key);
        return type.isInstance(value) ? (T) value : defaultValue;
    }

    public boolean getBooleanState(String key) {
        return Boolean.TRUE.equals(state.get(key));
    }

    public int getMaxHp() {
        return spec.getHp();
    }

    /**
     * Scored Game has no Imitater override system (MiniGameBoardController
     * plants a plain type). Aliased so screen code that calls
     * getEffectiveType() (mirroring Plant/GameplayScreen) works unmodified;
     * revisit if Imitater is ever added to the scored-game loadout.
     */
    public PlantType getEffectiveType() {
        return getType();
    }

    @Override
    public void takeDamage(int amount) {
        if (amount <= 0 || isDead()) {
            return;
        }
        hp = Math.max(0, hp - amount);
        markDamaged(); // NEW
    }

    public PlantInstance(PlantSpec spec, int tileX, int tileY) {
        this.spec = spec;
        this.tileX = tileX;
        this.tileY = tileY;
        this.hp = spec.getHp();
    }

    public PlantSpec getSpec() {
        return spec;
    }

    public PlantType getType() {
        return spec.getType();
    }

    @Override
    public int getTileX() {
        return tileX;
    }

    @Override
    public int getTileY() {
        return tileY;
    }

    public int getHp() {
        return hp;
    }

    public void restoreToFullHealth() {
        hp = spec.getHp();
        lastDamagedAt = Double.NEGATIVE_INFINITY;
        state.remove("LAST_DAMAGED_AT");
    }

    public void setStackedOnSupport(boolean stackedOnSupport) {
        this.stackedOnSupport = stackedOnSupport;
    }

    public boolean isStackedOnSupport() {
        return stackedOnSupport;
    }

    public int getFreezeLevel() {
        return freezeLevel;
    }

    public int getIceHealth() {
        return iceHealth;
    }

    /** Icy wind and Hunter attacks share the same three-level freeze system. */
    public boolean addFreezeLevel() {
        if (freezeLevel < 3) {
            freezeLevel++;
        }
        if (freezeLevel >= 3) {
            frozen = true;
            if (iceHealth <= 0) {
                iceHealth = ICE_HEALTH;
            }
        }
        return frozen;
    }

    public boolean isFrozen() {
        return frozen;
    }

    public boolean isOctopused() {
        return octopused;
    }

    public void setOctopused(boolean octopused) {
        this.octopused = octopused;
    }

    public boolean isTransformed() {
        return transformed;
    }

    public long getTransformedBy() {
        return transformedBy;
    }

    public void transform(long wizardId) {
        transformed = true;
        transformedBy = wizardId;
    }

    public void restoreFromTransformation() {
        transformed = false;
        transformedBy = -1L;
    }

    public void moveTo(int x, int y) {
        tileX = x;
        tileY = y;
    }

    public boolean isActive() {
        return !frozen && !octopused && !transformed && !isDead();
    }

    @Override
    public boolean isDead() {
        return hp <= 0;
    }
}
