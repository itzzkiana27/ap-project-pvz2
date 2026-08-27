package model.inGame.projectile;

import model.GameEngine;
import model.enums.DamageType;
import model.inGame.zombie.Zombie;

/** Damage plus a backwards shove, used by Fume-shroom's Plant Food cloud. */
public final class PushbackEffect implements ProjectileEffect {
    private final double tiles;

    public PushbackEffect(double tiles) {
        this.tiles = Math.max(0.0, tiles);
    }

    @Override
    public void apply(Projectile projectile, Zombie zombie, GameEngine engine) {
        zombie.receiveDamage(projectile.getDamage(), DamageType.NORMAL, engine);
        if (!zombie.isDead() && tiles > 0.0) {
            // Hostile zombies normally advance left, so +x is backwards toward
            // their spawn side of the lawn.
            zombie.moveBy(tiles);
        }
    }

    @Override
    public DamageType damageType() {
        return DamageType.NORMAL;
    }

    @Override
    public String statusEffectSuffix() {
        return tiles <= 0.0 ? "" : " and pushed it back";
    }
}
