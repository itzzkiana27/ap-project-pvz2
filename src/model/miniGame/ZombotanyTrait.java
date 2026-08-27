package model.miniGame;

import model.enums.PlantType;

/** One authoritative mapping from head artwork to gameplay ability and speed. */
public enum ZombotanyTrait {
    PEASHOOTER(PlantType.PEASHOOTER, 1.0),
    WALL_NUT(PlantType.WALL_NUT, 1.0),
    JALAPENO(PlantType.JALAPENO, 1.0),
    SQUASH(PlantType.SQUASH, 3.5);

    private final PlantType headPlantType;
    private final double speedMultiplier;

    ZombotanyTrait(PlantType headPlantType, double speedMultiplier) {
        this.headPlantType = headPlantType;
        this.speedMultiplier = speedMultiplier;
    }

    public PlantType getHeadPlantType() {
        return headPlantType;
    }

    public double getSpeedMultiplier() {
        return speedMultiplier;
    }
}
