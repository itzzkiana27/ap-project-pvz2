package model.inGame.projectile;

import model.GameEngine;
import model.enums.DamageType;
import model.enums.ZombieType;
import model.inGame.zombie.Zombie;

/** PvZ2 Citron Plant Food: fling ordinary zombies and stop on heavy targets. */
public final class CitronPlantFoodEffect implements ProjectileEffect {
    private static final int HEAVY_DAMAGE = 4_000;

    @Override
    public void apply(Projectile projectile, Zombie zombie, GameEngine engine) {
        if (projectile == null || zombie == null || zombie.isDead()) {
            return;
        }
        if (zombie.getType() == ZombieType.GARGANTUAR) {
            zombie.receiveDamage(HEAVY_DAMAGE, DamageType.TRUE, engine);
            projectile.deactivate();
            return;
        }
        zombie.putState("CITRON_PLANT_FOOD_FLUNG", true);
        zombie.receiveDamage(Integer.MAX_VALUE, DamageType.TRUE, engine);
    }

    @Override
    public DamageType damageType() {
        return DamageType.TRUE;
    }
}
