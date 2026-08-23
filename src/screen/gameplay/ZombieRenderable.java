package screen.gameplay;

import model.enums.ZombieType;
import model.inGame.zombie.ZombieArmorPart;

import java.util.List;

/**
 * The subset of zombie state that presentation code (PamZombieActor,
 * ZombieGraphicsRegistry, ZombieVisualStateResolver, ZombieAnimationCatalog)
 * needs. Implemented by both Adventure's Zombie and Scored Game's
 * ZombieInstance so the same rendering pipeline works against either engine.
 */
public interface ZombieRenderable {
    long getId();
    ZombieType getType();
    int getRow();
    double getX();
    int getDirection();
    boolean isDead();
    int getHealth();
    int getMaxHealth();
    List<ZombieArmorPart> getArmorParts();
    ZombieArmorPart findArmorPart(String name);
    boolean getBooleanState(String key);
    int getIntState(String key, int defaultValue);
    boolean hasState(String key);
    boolean isFrozen();
    boolean isSlowed();
    boolean isStunned();
    boolean isPoisoned();
    boolean isHypnotized();
    double getSpeedTilesPerSecond();
}