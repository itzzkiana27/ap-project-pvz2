package model.inGame.plant;

import model.GameEngine;
import model.Position;
import model.enums.DamageType;
import model.enums.PlantType;
import model.inGame.projectile.HypnosisEffect;
import model.inGame.projectile.NormalEffect;
import model.inGame.projectile.PoisonEffect;
import model.inGame.projectile.ProjectileFactory;
import model.inGame.zombie.Zombie;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Canonical blue-row plant mechanics kept separate from mandatory behaviors. */
public final class BonusPlantBehavior extends AbstractTimedBehavior {
    public enum Mode {
        PEA_POD,
        CAULIPOWER,
        ELECTRIC_BLUEBERRY,
        STARFRUIT,
        GOO_PEASHOOTER,
        GRAPESHOT,
        CHOMPER,
        WASABI_WHIP,
        KIWIBEAST,
        SWEET_POTATO,
        HYPNO_SHROOM,
        CAT_TAIL
    }

    private static final int MAX_PEA_POD_HEADS = 5;
    private static final int GRAPESHOT_GRAPES = 8;
    private static final double CHOMPER_DIGEST_SECONDS = 40.0;
    private final Mode mode;
    private final ProjectileFactory projectiles = new ProjectileFactory();
    private static final double GRAPESHOT_IDLE_SECONDS = 0.8;
    private static final double GRAPESHOT_ATTACK_SECONDS = 0.6;

    // Plant Food barrages for bonus shooters are scheduled over the visible
    // animation instead of dumping every projectile into one simulation tick.
    private static final String PF_BURST_ACTIVE = "BONUS_PF_ACTIVE";
    private static final String PF_BURST_STARTED_AT = "BONUS_PF_STARTED_AT";
    private static final String PF_BURST_EMITTED = "BONUS_PF_EMITTED";

    public BonusPlantBehavior(Mode mode) {
        this.mode = mode;
    }

    @Override
    public void onPlant(Plant plant, GameEngine engine) {
        switch (mode) {
            case PEA_POD -> plant.putState("PEA_POD_HEADS", 1);
            case KIWIBEAST -> plant.putState("KIWIBEAST_STAGE", 1);
            case GRAPESHOT -> plant.putState("ACTIVE_ZERO_HP", true);
            default -> {
                // Remaining bonus plants initialize lazily on their first tick.
            }
        }
    }

    @Override
    public void tick(Plant plant, GameEngine engine, double deltaSeconds) {
        if (tickPlantFoodBurst(plant, engine)) {
            return;
        }
        switch (mode) {
            case PEA_POD -> tickPeaPod(plant, engine, deltaSeconds);
            case CAULIPOWER -> tickCaulipower(plant, engine, deltaSeconds);
            case ELECTRIC_BLUEBERRY -> tickElectricBlueberry(plant, engine, deltaSeconds);
            case STARFRUIT -> tickStarfruit(plant, engine, deltaSeconds);
            case GOO_PEASHOOTER -> tickGooPeashooter(plant, engine, deltaSeconds);
            case CHOMPER -> tickChomper(plant, engine, deltaSeconds);
            case WASABI_WHIP -> tickWasabiWhip(plant, engine, deltaSeconds);
            case KIWIBEAST -> tickKiwibeast(plant, engine, deltaSeconds);
            case SWEET_POTATO -> tickSweetPotato(plant, engine);
            case HYPNO_SHROOM, CAT_TAIL -> tickModifier(plant, engine, deltaSeconds);
            case GRAPESHOT -> tickGrapeshot(plant, engine);
        }
    }

    private void tickGrapeshot(Plant plant, GameEngine engine) {
        double age = plant.getAgeSeconds();
        boolean justStartedAttack = false;

        if (age >= GRAPESHOT_IDLE_SECONDS && !plant.getBooleanState("GRAPESHOT_ATTACK_STARTED")) {
            plant.markAttacked();
            plant.putState("GRAPESHOT_ATTACK_STARTED", true);
            justStartedAttack = true;
        }

        if (!justStartedAttack && age >= GRAPESHOT_IDLE_SECONDS + GRAPESHOT_ATTACK_SECONDS) {
            detonateGrapeshot(plant, engine);
        }
    }
    private void tickPeaPod(Plant plant, GameEngine engine, double deltaSeconds) {
        if (engine.getFirstZombieAhead(plant, 20.0) == null
                || !ready(plant, deltaSeconds, plant.getStats().getActionInterval())) {
            return;
        }
        plant.markAttacked();
        firePeas(plant, engine, peaPodHeads(plant), boostedDamage(plant, engine));
    }

    private void tickCaulipower(Plant plant, GameEngine engine, double deltaSeconds) {
        if (engine.getZombies().isEmpty()
                || !ready(plant, deltaSeconds, plant.getStats().getActionInterval())) {
            return;
        }
        Zombie target = randomHostile(engine);
        if (target != null) {
            plant.markAttacked();
            engine.spawnProjectile(projectiles.homing(plant, target, 0, new HypnosisEffect()));
        }
    }

    private void tickElectricBlueberry(Plant plant, GameEngine engine, double deltaSeconds) {
        if (engine.getZombies().isEmpty()
                || !ready(plant, deltaSeconds, plant.getStats().getActionInterval())) {
            return;
        }
        Zombie target = randomHostile(engine);
        if (target != null) {
            plant.markAttacked();
            engine.spawnProjectile(projectiles.homing(
                    plant, target, boostedDamage(plant, engine), new NormalEffect()));
        }
    }

    private void tickStarfruit(Plant plant, GameEngine engine, double deltaSeconds) {
        if (engine.getZombies().isEmpty()
                || !ready(plant, deltaSeconds, plant.getStats().getActionInterval())) {
            return;
        }
        plant.markAttacked();
        fireStar(plant, engine, boostedDamage(plant, engine));
    }

    private void tickGooPeashooter(Plant plant, GameEngine engine, double deltaSeconds) {
        if (engine.getFirstZombieAhead(plant, 20.0) == null
                || !ready(plant, deltaSeconds, plant.getStats().getActionInterval())) {
            return;
        }
        int poisonTick = 5 + (int) plant.getStats().getSpecial("DAMAGE_PER_TICK", 0);
        plant.markAttacked();
        engine.spawnProjectile(projectiles.direct(
                plant,
                plant.getPosition().getRow(),
                1,
                boostedDamage(plant, engine),
                new PoisonEffect(poisonTick, 5.0),
                20.0));
    }

    private void detonateGrapeshot(Plant plant, GameEngine engine) {
        int damage = boostedDamage(plant, engine);
        engine.damageArea(plant.getPosition(), 1, 1, damage, DamageType.NORMAL);
        int bounces = 1 + (int) plant.getStats().getSpecial("BOUNCES", 0);
        for (int i = 0; i < GRAPESHOT_GRAPES; i++) {
            int rowOffset = i % 3 - 1;
            int row = Math.max(0, Math.min(
                    engine.getGameMap().getRows() - 1,
                    plant.getPosition().getRow() + rowOffset));
            engine.spawnProjectile(projectiles.bouncing(
                    plant, row, Math.max(1, damage / 6), new NormalEffect(), 1 + bounces, 30.0));
        }
        plant.expire(engine);
    }

    private void tickChomper(Plant plant, GameEngine engine, double deltaSeconds) {
        double digest = Math.max(1.0, CHOMPER_DIGEST_SECONDS
                + plant.getStats().getSpecial("DIGEST_DURATION", 0));
        double digestUntil = plant.getState("DIGEST_UNTIL", Double.class, 0.0);
        if (plant.getAgeSeconds() < digestUntil) {
            return;
        }
        Zombie target = firstContact(plant, engine, 1);
        if (target == null || !ready(plant, deltaSeconds, 0.25)) {
            return;
        }
        plant.markAttacked();
        target.receiveDamage(Integer.MAX_VALUE, DamageType.TRUE, engine);
        plant.putState("DIGEST_UNTIL", plant.getAgeSeconds() + digest);
        engine.recordEvent("Chomper swallowed " + target.getName() + ".");
    }
    private void tickWasabiWhip(Plant plant, GameEngine engine, double deltaSeconds) {
        // Wasabi Whip is a heat source even while it is not actively punching.
        // Match Pepper-pult's environmental warming behavior so adjacent ice
        // tiles do not remain frozen beside a fire-family melee plant.
        engine.clearIce(plant.getPosition(), 1);
        if (!hasLaneContact(plant, engine, 1)
                || !ready(plant, deltaSeconds, plant.getStats().getActionInterval())) {
            return;
        }
        plant.markAttacked();
        int attackId = engine.newAttackId(); // see helper below
        for (Zombie zombie : engine.getZombiesInArea(plant.getPosition(), 0, 1)) {
            if (zombie.getRow() == plant.getPosition().getRow()) {
                zombie.receiveDamage(boostedDamage(plant, engine), DamageType.FIRE, engine);
                zombie.markKillerAttackId(attackId);
                zombie.onFireHit(engine);
            }
        }
    }

    private void tickKiwibeast(Plant plant, GameEngine engine, double deltaSeconds) {
        int previousStage = plant.getState("KIWIBEAST_STAGE", Integer.class, 1);
        int stage = plant.getAgeSeconds() >= 72.0 ? 3 : plant.getAgeSeconds() >= 24.0 ? 2 : 1;
        if (stage != previousStage) {
            plant.putState("KIWIBEAST_GROWTH_FROM", previousStage);
            plant.putState("KIWIBEAST_GROWTH_AT", plant.getAgeSeconds());
        }
        plant.putState("KIWIBEAST_STAGE", stage);
        if (engine.getZombiesInArea(plant.getPosition(), 1, 1).isEmpty()
                || !ready(plant, deltaSeconds, plant.getStats().getActionInterval())) {
            return;
        }
        int base = switch (stage) {
            case 3 -> 45;
            case 2 -> 30;
            default -> 15;
        };
        int upgraded = base + (plant.getStats().getDamage() - 15);
        plant.markAttacked();
        engine.damageArea(plant.getPosition(), 1, 1, upgraded, DamageType.NORMAL);
    }

    private void tickSweetPotato(Plant plant, GameEngine engine) {
        for (Zombie zombie : engine.getZombies()) {
            if (zombie.isDead() || zombie.isHypnotized()) {
                continue;
            }
            if (Math.abs(zombie.getRow() - plant.getPosition().getRow()) == 1
                    && Math.abs(zombie.getX() - (plant.getPosition().getColumn() + 0.5)) <= 3.0) {
                zombie.moveToRow(plant.getPosition().getRow());
            }
        }
    }

    private void tickModifier(Plant plant, GameEngine engine, double deltaSeconds) {
        if (mode == Mode.HYPNO_SHROOM) {
            return;
        }
        if (engine.getZombies().isEmpty()
                || !ready(plant, deltaSeconds, plant.getStats().getActionInterval())) {
            return;
        }
        Zombie target = engine.findNearestZombie(
                plant.getPosition().getRow(), plant.getPosition().getColumn(), true);
        if (target != null) {
            plant.markAttacked();
            engine.spawnProjectile(projectiles.homing(
                    plant, target, boostedDamage(plant, engine), new NormalEffect()));
        }
    }

    @Override
    public void onDamaged(Plant plant, GameEngine engine, Zombie attacker, int damageTaken) {
        if (mode == Mode.HYPNO_SHROOM && attacker != null && !attacker.isDead()) {
            if (plant.getBooleanState("HYPNO_PLANT_FOOD_ARMED")) {
                transformToGargantuar(plant, engine, attacker);
            } else {
                attacker.hypnotize();
                engine.recordEvent(attacker.getName() + " ate Hypno-shroom and was hypnotized.");
                plant.expire(engine);
            }
        }
    }

    @Override
    public void onPlantFood(Plant plant, GameEngine engine) {
        switch (mode) {
            case PEA_POD -> fireGiantPeas(plant, engine, peaPodHeads(plant),
                    boostedDamage(plant, engine) * 20);
            case CAULIPOWER -> hypnotizeRandom(engine, 3);
            case ELECTRIC_BLUEBERRY -> strikeRandom(plant, engine, 3);
            case STARFRUIT, GOO_PEASHOOTER, CAT_TAIL -> startPlantFoodBurst(plant);
            case CHOMPER -> {
                for (Zombie zombie : engine.getRandomZombies(3)) {
                    zombie.receiveDamage(Integer.MAX_VALUE, DamageType.TRUE, engine);
                }
                plant.putState("DIGEST_UNTIL", plant.getAgeSeconds());
            }
            case WASABI_WHIP -> {
                engine.clearIce(plant.getPosition(), 1);
                engine.damageArea(
                        plant.getPosition(), 1, 1,
                        boostedDamage(plant, engine) * 4, DamageType.FIRE);
            }
            case KIWIBEAST -> engine.damageArea(
                    plant.getPosition(), 2, 2, boostedDamage(plant, engine) * 6, DamageType.NORMAL);
            case SWEET_POTATO -> {
                for (Zombie zombie : engine.getZombies()) {
                    if (!zombie.isDead() && !zombie.isHypnotized()
                            && Math.abs(zombie.getRow() - plant.getPosition().getRow()) <= 2
                            && Math.abs(zombie.getX() - plant.getPosition().getColumn()) <= 4.0) {
                        zombie.moveToRow(plant.getPosition().getRow());
                    }
                }
                plant.healToFull();
            }
            // Plant Food changes what the *eating* zombie becomes. It must not
            // transform an unrelated nearby zombie at activation time.
            case HYPNO_SHROOM -> plant.putState("HYPNO_PLANT_FOOD_ARMED", true);
            case GRAPESHOT -> {
                // Instant-use plant is already gone.
            }
        }
    }

    private void firePeas(Plant plant, GameEngine engine, int count, int damage) {
        for (int i = 0; i < count; i++) {
            engine.spawnProjectile(projectiles.direct(
                    plant, plant.getPosition().getRow(), 1, damage, new NormalEffect(), 20.0));
        }
    }

    private void fireGiantPeas(Plant plant, GameEngine engine, int count, int damage) {
        for (int i = 0; i < count; i++) {
            model.inGame.projectile.Projectile projectile = projectiles.direct(
                    plant, plant.getPosition().getRow(), 1, damage, new NormalEffect(), 20.0);
            projectile.setVisualScale(2.15);
            projectile.setPlantFoodVisual(true);
            engine.spawnProjectile(projectile);
        }
    }

    private void fireStar(Plant plant, GameEngine engine, int damage) {
        fireStar(plant, engine, damage, false);
    }

    private void fireStar(Plant plant, GameEngine engine, int damage, boolean plantFood) {
        int row = plant.getPosition().getRow();
        spawnStarProjectile(plant, engine, row, 1, damage, plantFood);
        for (int adjacent : new int[]{row - 1, row + 1}) {
            if (adjacent >= 0 && adjacent < engine.getGameMap().getRows()) {
                spawnStarProjectile(plant, engine, adjacent, 1, damage, plantFood);
                spawnStarProjectile(plant, engine, adjacent, -1, damage, plantFood);
            }
        }
    }

    private void spawnStarProjectile(
            Plant plant, GameEngine engine, int row, int direction, int damage, boolean plantFood
    ) {
        model.inGame.projectile.Projectile projectile = projectiles.direct(
                plant, row, direction, damage, new NormalEffect(), 20.0);
        projectile.setPlantFoodVisual(plantFood);
        engine.spawnProjectile(projectile);
    }

    private int peaPodHeads(Plant plant) {
        return Math.max(1, Math.min(MAX_PEA_POD_HEADS,
                plant.getState("PEA_POD_HEADS", Integer.class, 1)));
    }

    private Zombie randomHostile(GameEngine engine) {
        List<Zombie> hostiles = new ArrayList<>();
        for (Zombie zombie : engine.getZombies()) {
            if (!zombie.isDead() && !zombie.isHypnotized()) {
                hostiles.add(zombie);
            }
        }
        return hostiles.isEmpty() ? null : hostiles.get(engine.getRandom().nextInt(hostiles.size()));
    }

    private void hypnotizeRandom(GameEngine engine, int count) {
        for (Zombie zombie : engine.getRandomZombies(count)) {
            zombie.hypnotize();
        }
    }

    private void strikeRandom(Plant plant, GameEngine engine, int count) {
        for (Zombie zombie : engine.getRandomZombies(count)) {
            // Electric Blueberry's Plant Food is specified as complete
            // destruction of three random zombies, not one ordinary lightning
            // damage roll.
            zombie.receiveDamage(Integer.MAX_VALUE, DamageType.TRUE, engine);
        }
    }

    private Zombie firstContact(Plant plant, GameEngine engine, int radius) {
        List<Zombie> candidates = new ArrayList<>(
                engine.getZombiesInArea(plant.getPosition(), 0, radius));
        candidates.sort(Comparator.comparingDouble(Zombie::getX));
        for (Zombie zombie : candidates) {
            if (zombie.getRow() == plant.getPosition().getRow()) {
                return zombie;
            }
        }
        return null;
    }

    private boolean hasLaneContact(Plant plant, GameEngine engine, int radius) {
        return firstContact(plant, engine, radius) != null;
    }

    private void startPlantFoodBurst(Plant plant) {
        plant.putState(PF_BURST_ACTIVE, true);
        plant.putState(PF_BURST_STARTED_AT, plant.getAgeSeconds());
        plant.putState(PF_BURST_EMITTED, 0);
        plant.markAttacked();
    }

    /**
     * Spreads Starfruit/Goo Peashooter/Cat-tail Plant Food across its visual
     * animation. Returns true while that Plant Food sequence owns the plant.
     */
    private boolean tickPlantFoodBurst(Plant plant, GameEngine engine) {
        if (!plant.getBooleanState(PF_BURST_ACTIVE)) {
            return false;
        }
        int totalShots;
        double duration;
        switch (mode) {
            case STARFRUIT -> {
                // Each emission is a five-direction volley, so five scheduled
                // emissions reproduce the canonical 25-projectile burst without
                // dumping all 25 volleys (125 stars) in one Plant Food use.
                totalShots = 5;
                duration = 1.03;
            }
            case GOO_PEASHOOTER -> {
                totalShots = 30;
                duration = 2.30;
            }
            case CAT_TAIL -> {
                totalShots = 20;
                duration = 2.00;
            }
            default -> {
                plant.putState(PF_BURST_ACTIVE, false);
                return false;
            }
        }

        double started = plant.getState(
                PF_BURST_STARTED_AT, Double.class, plant.getAgeSeconds());
        double elapsed = Math.max(0.0, plant.getAgeSeconds() - started);
        double progress = Math.min(1.0, elapsed / Math.max(0.01, duration));
        int shouldHaveEmitted = Math.min(totalShots,
                (int) Math.floor(progress * totalShots + 1e-9));
        int emitted = plant.getState(PF_BURST_EMITTED, Integer.class, 0);
        while (emitted < shouldHaveEmitted) {
            emitPlantFoodBurstShot(plant, engine);
            emitted++;
        }
        plant.putState(PF_BURST_EMITTED, emitted);

        if (elapsed >= duration) {
            while (emitted < totalShots) {
                emitPlantFoodBurstShot(plant, engine);
                emitted++;
            }
            plant.putState(PF_BURST_EMITTED, emitted);
            plant.putState(PF_BURST_ACTIVE, false);
        }
        return true;
    }

    private void emitPlantFoodBurstShot(Plant plant, GameEngine engine) {
        int damage = boostedDamage(plant, engine);
        switch (mode) {
            case STARFRUIT -> fireStar(plant, engine, damage, true);
            case GOO_PEASHOOTER -> {
                int poisonTick = 5 + (int) plant.getStats().getSpecial("DAMAGE_PER_TICK", 0);
                model.inGame.projectile.Projectile projectile = projectiles.direct(
                        plant, plant.getPosition().getRow(), 1, damage,
                        new PoisonEffect(poisonTick, 5.0), 20.0);
                projectile.setPlantFoodVisual(true);
                engine.spawnProjectile(projectile);
            }
            case CAT_TAIL -> {
                Zombie target = engine.findNearestZombie(
                        plant.getPosition().getRow(), plant.getPosition().getColumn(), true);
                if (target != null) {
                    model.inGame.projectile.Projectile projectile = projectiles.homing(
                            plant, target, damage, new NormalEffect());
                    projectile.setPlantFoodVisual(true);
                    engine.spawnProjectile(projectile);
                }
            }
            default -> {
            }
        }
        plant.markAttacked();
    }

    private void transformToGargantuar(Plant plant, GameEngine engine, Zombie target) {
        if (target == null || target.isDead()) {
            return;
        }
        int row = target.getRow();
        double x = target.getX();
        String oldName = target.getName();
        target.receiveDamage(Integer.MAX_VALUE, DamageType.TRUE, engine);
        Zombie ally = engine.getZombieFactory().create(
                model.enums.ZombieType.GARGANTUAR, row, x);
        ally.hypnotize();
        engine.addZombie(ally);
        engine.recordEvent(oldName + " ate powered Hypno-shroom and became an allied Gargantuar.");
        plant.putState("HYPNO_PLANT_FOOD_ARMED", false);
        plant.expire(engine);
    }
}
