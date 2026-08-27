package model.inGame.boss;

import model.GameEngine;
import model.enums.DamageType;
import model.enums.ZombieType;
import model.inGame.zombie.Zombie;

/**
 * Invisible combat proxy for one of Zomboss' two occupied lanes.
 * Both proxies delegate to the same {@link ZombossState} health pool.
 */
public final class ZombossHitboxZombie extends Zombie {
    private final ZombossState boss;

    public ZombossHitboxZombie(ZombossState boss, int row, double x) {
        super("Dr. Zomboss", row, x, ZombossState.MAX_HEALTH);
        if (boss == null) throw new IllegalArgumentException("Boss state is required.");
        this.boss = boss;
    }

    public ZombossState getBoss() {
        return boss;
    }

    // Treat Zomboss as a heavy target for plant logic such as Citron's PF orb.
    @Override public ZombieType getType() { return ZombieType.GARGANTUAR; }
    @Override public int getHealth() { return boss.getHealth(); }
    @Override public int getMaxHealth() { return boss.getMaxHealth(); }
    @Override public boolean isDead() { return boss.isDefeated(); }
    @Override public boolean isStunned() { return boss.isStunned(); }
    @Override public boolean isFrozen() { return false; }
    @Override public boolean isSlowed() { return false; }
    @Override public boolean isPoisoned() { return false; }
    @Override public boolean isHypnotized() { return false; }
    @Override public double getSpeedTilesPerSecond() { return 0.0; }

    @Override
    public int receiveDamage(int amount, DamageType type, GameEngine engine) {
        return boss.damage(amount);
    }

    @Override
    public int takeDamage(int amount, DamageType type) {
        return boss.damage(amount);
    }

    // Bosses ignore ordinary crowd-control; only phase breaks trigger stun.
    @Override public void applyFreeze(double seconds) { }
    @Override public void applySlow(double seconds) { }
    @Override public void applyStun(double seconds) { }
    @Override public void applyPoison(int damagePerSecond, double seconds) { }
    @Override public void thaw() { }
    @Override public void hypnotize() { }
    @Override public boolean removeMetalArmor() { return false; }
    @Override public void onIceHit(GameEngine engine) { }
    @Override public void onFireHit(GameEngine engine) { }
}
