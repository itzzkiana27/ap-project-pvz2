package model.inGame.plant;

import model.GameEngine;
import model.inGame.projectile.NormalEffect;
import model.inGame.projectile.ProjectileFactory;
import model.inGame.projectile.PushbackEffect;
import model.inGame.projectile.Projectile;
import model.inGame.zombie.Zombie;

public class PiercingBehavior extends AbstractTimedBehavior {
    public enum Mode {
        CACTUS,
        FUME
    }

    private final Mode mode;
    private final ProjectileFactory projectileFactory = new ProjectileFactory();

    public PiercingBehavior(Mode mode) {
        this.mode = mode;
    }

    @Override
    public void tick(Plant plant, GameEngine engine, double deltaSeconds) {
        double range = (mode == Mode.FUME ? 4.0 : 20.0) + plant.getStats().getSpecial("RANGE", 0);
        if (engine.getFirstZombieAhead(plant, range) == null
                || !ready(plant, deltaSeconds, plant.getStats().getActionInterval())) {
            return;
        }
        int hits = mode == Mode.CACTUS ? 3 + (int) plant.getStats().getSpecial("PIERCE", 0) : 99;
        plant.markAttacked();
        engine.spawnProjectile(projectileFactory.piercing(plant, plant.getPosition().getRow(), 1,
                boostedDamage(plant, engine), new NormalEffect(), hits, range));
    }

    @Override
    public void onPlantFood(Plant plant, GameEngine engine) {
        if (mode == Mode.FUME) {
            // The Plant Food effect is a visible giant cloud that sweeps down
            // the lane. Collision owns both the damage and the pushback instead
            // of changing every zombie invisibly on the activation tick.
            plant.markAttacked();
            Projectile cloud = projectileFactory.piercing(
                    plant, plant.getPosition().getRow(), 1,
                    Math.max(100, plant.getStats().getDamage() * 5),
                    new PushbackEffect(1.0), 99, 20.0);
            cloud.setVisualScale(2.5);
            cloud.setPlantFoodVisual(true);
            engine.spawnProjectile(cloud);
        } else {
            Projectile spike = projectileFactory.piercing(
                    plant, plant.getPosition().getRow(), 1,
                    Math.max(100, plant.getStats().getDamage() * 4),
                    new NormalEffect(), 99, 20.0);
            spike.setPlantFoodVisual(true);
            spike.setVisualScale(1.1);
            engine.spawnProjectile(spike);
        }
    }
}
