package screen.gameplay;

import model.enums.PlantType;
import model.sim.Damageable;

/**
 * The subset of plant state animation code needs. Implemented by both
 * Adventure's Plant and Scored Game's PlantInstance so PlantAnimationCatalog-
 * driven sync logic (mint/mine/cactus/citron/etc.) works against either.
 */
public interface PlantRenderable extends Damageable {
    PlantType getType();
    PlantType getEffectiveType();
    int getHp();
    int getMaxHp();
    double getAgeSeconds();
    boolean isAttackingWithin(double windowSeconds);
    boolean isDamagedWithin(double windowSeconds);
    <T> T getState(String key, Class<T> type, T defaultValue);
    boolean getBooleanState(String key);
}