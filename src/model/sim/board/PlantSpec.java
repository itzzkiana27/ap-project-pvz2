package model.sim.board;

import model.enums.PlantType;

/**
 * The gameplay-facing facts about a plant that planting and the board need: its
 * sun cost, recharge, health, and capabilities.
 *
 * <p>These come from the plant data layer once it loads. Until then a
 * {@link PlantSpecSource} supplies them, so the board mechanics are exercised
 * against explicit, injectable values rather than hardcoded per-plant numbers.</p>
 */
public final class PlantSpec {

    private final PlantType type;
    private final int sunCost;
    private final int rechargeTicks;
    private final int hp;
    private final boolean waterCapable;
    private final boolean providesSupport;
    private final boolean stacksOnSupport;
    private final boolean fire;
    private final boolean hasPlantFoodEffect;
    private final int sunProductionAmount;      // 0 means "not a sun producer"
    private final int productionIntervalTicks;
    private final boolean instantProduction;

    private PlantSpec(Builder builder) {
        this.type = builder.type;
        this.sunCost = builder.sunCost;
        this.rechargeTicks = builder.rechargeTicks;
        this.hp = builder.hp;
        this.waterCapable = builder.waterCapable;
        this.providesSupport = builder.providesSupport;
        this.stacksOnSupport = builder.stacksOnSupport;
        this.fire = builder.fire;
        this.hasPlantFoodEffect = builder.hasPlantFoodEffect;
        this.sunProductionAmount = builder.sunProductionAmount;
        this.productionIntervalTicks = builder.productionIntervalTicks;
        this.instantProduction = builder.instantProduction;
    }

    public boolean isInstantProduction() {
        return instantProduction;
    }

    public PlantType getType() { return type; }
    public int getSunCost() { return sunCost; }
    public int getRechargeTicks() { return rechargeTicks; }
    public int getHp() { return hp; }
    public boolean isWaterCapable() { return waterCapable; }
    public boolean providesSupport() { return providesSupport; }
    public boolean stacksOnSupport() { return stacksOnSupport; }
    public boolean isFire() { return fire; }
    public boolean hasPlantFoodEffect() { return hasPlantFoodEffect; }
    public int getSunProductionAmount() { return sunProductionAmount; }
    public int getProductionIntervalTicks() { return productionIntervalTicks; }

    public static Builder builder(PlantType type) {
        return new Builder(type);
    }

    public static final class Builder {
        private final PlantType type;
        private int sunCost;
        private int rechargeTicks;
        private int hp;
        private boolean waterCapable;
        private boolean providesSupport;
        private boolean stacksOnSupport;
        private boolean fire;
        private boolean hasPlantFoodEffect;
        private int sunProductionAmount;
        private int productionIntervalTicks;
        private boolean instantProduction;

        private Builder(PlantType type) {
            this.type = type;
        }

        public Builder sunCost(int sunCost) { this.sunCost = sunCost; return this; }
        public Builder rechargeTicks(int rechargeTicks) { this.rechargeTicks = rechargeTicks; return this; }
        public Builder hp(int hp) { this.hp = hp; return this; }
        public Builder waterCapable(boolean value) { this.waterCapable = value; return this; }
        public Builder providesSupport(boolean value) { this.providesSupport = value; return this; }
        public Builder stacksOnSupport(boolean value) { this.stacksOnSupport = value; return this; }
        public Builder fire(boolean value) { this.fire = value; return this; }
        public Builder hasPlantFoodEffect(boolean value) { this.hasPlantFoodEffect = value; return this; }

        public Builder sunProductionAmount(int value) {
            this.sunProductionAmount = Math.max(0, value);
            return this;
        }

        public Builder productionIntervalTicks(int value) {
            this.productionIntervalTicks = Math.max(0, value);
            return this;
        }

        public Builder instantProduction(boolean value) {
            this.instantProduction = value;
            return this;
        }

        public PlantSpec build() {
            return new PlantSpec(this);
        }
    }
}