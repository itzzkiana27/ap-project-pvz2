package server.match;

import model.enums.PlantType;
import model.enums.ZombieType;
import model.miniGame.IZombie;
import model.miniGame.IZombieLevelRules;
import model.inGame.plant.PlantAttackTimingCatalog;
import model.inGame.plant.PlantFoodTimingCatalog;
import model.inGame.plant.PlantFoodMechanics;
import network.protocol.ProtocolErrorCode;
import network.protocol.match.MatchSnapshot;
import network.protocol.matchmaking.MatchRole;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Headless, deterministic and server-authoritative I, Zombie duel.
 * Ten ticks are one second; clients only submit placement intentions.
 *
 * <p>The online duel deliberately keeps its simulation transport-friendly, but
 * the selectable plants/zombies now preserve the defining mechanics of their
 * canonical Phase 1/2 counterparts instead of reducing every unit to generic
 * damage/health/speed.</p>
 */
public final class NetworkIZombieMatch {
    public static final int ROWS = 5;
    public static final int COLUMNS = 9;
    public static final int TICKS_PER_SECOND = 10;
    public static final int TIME_LIMIT_TICKS = 120 * TICKS_PER_SECOND;

    private static final int STARTING_PLANT_SUN = 500;
    private static final int STARTING_ZOMBIE_SUN = 300;
    private static final int SUN_GRANT = 25;
    private static final int SUN_GRANT_INTERVAL = 5 * TICKS_PER_SECOND;
    private static final int NORMAL_PROJECTILE_FLIGHT_TICKS = 1;

    private final String matchId;
    private final String plantsUsername;
    private final String zombiesUsername;
    private final int levelNumber;
    private final IZombieLevelRules rules;
    private final boolean[] brains = new boolean[ROWS];
    private final List<PlantUnit> plants = new ArrayList<>();
    private final List<ZombieUnit> zombies = new ArrayList<>();
    private final List<ProjectileUnit> projectiles = new ArrayList<>();
    private final List<ImpactUnit> impacts = new ArrayList<>();
    private final Set<String> readyPlayers = new LinkedHashSet<>();
    private final Random random;

    private String status = "WAITING";
    private MatchRole winnerRole;
    private long tick;
    private long nextId = 1L;
    private int plantSun = STARTING_PLANT_SUN;
    private int zombieSun = STARTING_ZOMBIE_SUN;
    private int plantFood = 2;

    public NetworkIZombieMatch(
            String matchId,
            String plantsUsername,
            String zombiesUsername,
            int levelNumber
    ) {
        if (blank(matchId) || blank(plantsUsername) || blank(zombiesUsername)
                || plantsUsername.equals(zombiesUsername)
                || levelNumber < 1 || levelNumber > 3) {
            throw new IllegalArgumentException("A network match requires two players and a level.");
        }
        this.matchId = matchId;
        this.plantsUsername = plantsUsername;
        this.zombiesUsername = zombiesUsername;
        this.levelNumber = levelNumber;
        rules = IZombie.rulesFor(levelNumber);
        random = new Random(31L * matchId.hashCode() + levelNumber * 997L);
        addStarterDefenses();
    }

    public synchronized MatchSnapshot join(String username) {
        requirePlayer(username);
        if (!"FINISHED".equals(status)) {
            readyPlayers.add(username);
            if (readyPlayers.size() == 2) {
                status = "RUNNING";
            }
        }
        return snapshot();
    }

    public synchronized String placePlant(
            String username,
            String typeToken,
            int column,
            int row
    ) {
        requireRole(username, MatchRole.PLANTS);
        requireRunning();
        PlantType type = parsePlant(typeToken);
        if (type == null || !rules.getPlantPool().contains(type)) {
            throw invalid("That plant is not available in this level.");
        }
        if (!inside(column, row) || column >= rules.getRedLineColumn()) {
            throw invalid("Plants must be placed left of the red line.");
        }
        if (plantAt(column, row) != null) {
            throw invalid("That tile already contains a plant.");
        }
        PlantStats stats = plantStats(type);
        if (plantSun < stats.cost()) {
            throw invalid("Not enough plant sun.");
        }
        plantSun -= stats.cost();
        plants.add(new PlantUnit(nextId++, type, column, row, stats));
        return "Placed " + readable(type.name()) + ".";
    }

    public synchronized String placeZombie(
            String username,
            String typeToken,
            int column,
            int row
    ) {
        requireRole(username, MatchRole.ZOMBIES);
        requireRunning();
        ZombieType type = ZombieType.fromToken(typeToken);
        int cost = type == null ? -1 : rules.priceOf(type);
        if (cost <= 0) {
            throw invalid("That zombie is not available in this level.");
        }
        if (!inside(column, row) || column < rules.getRedLineColumn()) {
            throw invalid("Zombies must be placed on or right of the red line.");
        }
        if (zombieSun < cost) {
            throw invalid("Not enough zombie sun.");
        }
        zombieSun -= cost;
        ZombieStats stats = zombieStats(type);
        ZombieUnit zombie = new ZombieUnit(nextId++, type, column + .5, row, stats);
        if (type == ZombieType.ALL_STAR) {
            zombie.flags.add("CHARGING");
        } else if (type == ZombieType.EXPLORER) {
            zombie.flags.add("TORCH_LIT");
        } else if (type == ZombieType.PROSPECTOR) {
            zombie.flags.add("DYNAMITE_LIT");
            zombie.abilityAtTick = tick + 10L * TICKS_PER_SECOND;
        } else if (type == ZombieType.WIZARD) {
            zombie.abilityAtTick = tick + 5L * TICKS_PER_SECOND;
        }
        zombies.add(zombie);
        return "Released " + readable(type.name()) + ".";
    }

    public synchronized String shovelPlant(String username, int column, int row) {
        requireRole(username, MatchRole.PLANTS);
        requireRunning();
        PlantUnit plant = plantAt(column, row);
        if (plant == null) throw invalid("There is no plant on that tile.");
        plants.remove(plant);
        return "Removed " + readable(plant.type.name()) + ".";
    }

    public synchronized String usePlantFood(String username, int column, int row) {
        requireRole(username, MatchRole.PLANTS);
        requireRunning();
        PlantUnit plant = plantAt(column, row);
        if (plant == null) throw invalid("There is no plant on that tile.");
        if (plant.transformed) throw invalid("A transformed plant cannot use plant food.");
        if (plantFood <= 0) throw invalid("No plant food remains.");
        plantFood--;
        plant.plantFoodSequence++;
        plant.plantFoodActivatedTick = tick;
        plant.pendingMeleeHitTick = -1L;
        plant.pendingMeleeTargetId = -1L;
        applyPlantFood(plant);
        return "Plant food activated on " + readable(plant.type.name()) + ".";
    }

    public synchronized boolean advanceOneTick() {
        if (!"RUNNING".equals(status)) {
            return false;
        }
        tick++;
        if (tick % SUN_GRANT_INTERVAL == 0) {
            plantSun += SUN_GRANT;
            zombieSun += SUN_GRANT;
        }
        advancePlantFoodEffects();
        resolvePendingPlantHits();
        advancePlants();
        advanceProjectiles();
        advanceZombieAbilities();
        advanceZombies();
        cleanup();
        if (allBrainsEaten()) {
            finish(MatchRole.ZOMBIES);
        } else if (tick >= TIME_LIMIT_TICKS) {
            finish(MatchRole.PLANTS);
        }
        return true;
    }


    private double projectileVelocityX(ProjectileUnit projectile) {
        if (!projectile.lobbed) {
            return .35 * TICKS_PER_SECOND;
        }
        double durationTicks = Math.max(1.0,
                projectile.impactTick - projectile.activateTick);
        return (projectile.targetX - projectile.startX)
                * TICKS_PER_SECOND / durationTicks;
    }

    private double projectileVelocityHeight(ProjectileUnit projectile) {
        if (!projectile.lobbed) return 0.0;
        double durationTicks = Math.max(1.0,
                projectile.impactTick - projectile.activateTick);
        double progress = Math.max(0.0, Math.min(1.0,
                (tick - projectile.activateTick) / durationTicks));
        double progressPerSecond = TICKS_PER_SECOND / durationTicks;
        // h(p) = 1.35 * 4p(1-p); derivative keeps the client-side
        // extrapolation following the same authored parabola between packets.
        return 1.35 * 4.0 * (1.0 - 2.0 * progress) * progressPerSecond;
    }

    public synchronized void forfeit(String username) {
        requirePlayer(username);
        if (!"FINISHED".equals(status)) {
            finish(roleOf(username) == MatchRole.PLANTS
                    ? MatchRole.ZOMBIES : MatchRole.PLANTS);
        }
    }

    public synchronized MatchSnapshot snapshot() {
        List<MatchSnapshot.BrainState> brainStates = new ArrayList<>();
        for (int row = 0; row < brains.length; row++) {
            brainStates.add(new MatchSnapshot.BrainState(row, brains[row]));
        }
        List<MatchSnapshot.PlantState> plantStates = plants.stream()
                .filter(unit -> unit.hp > 0)
                .map(unit -> new MatchSnapshot.PlantState(
                        unit.id, unit.type.name(), unit.column, unit.row,
                        unit.hp, unit.stats.hp(), unit.armor, unit.maxArmor,
                        unit.attackSequence, unit.plantFoodSequence, unit.plantFoodActivatedTick,
                        unit.transformed, unit.transformedBy,
                        List.copyOf(unit.flags)))
                .toList();
        List<MatchSnapshot.ZombieState> zombieStates = zombies.stream()
                .filter(unit -> unit.hp > 0)
                .map(unit -> new MatchSnapshot.ZombieState(
                        unit.id, unit.type.name(), unit.x, unit.row,
                        unit.hp, unit.stats.hp(), unit.armor, unit.stats.armorHp(),
                        unit.state, unit.direction,
                        tick < unit.slowedUntilTick, tick < unit.frozenUntilTick,
                        List.copyOf(unit.flags)))
                .toList();
        List<MatchSnapshot.ProjectileState> projectileStates = projectiles.stream()
                .filter(unit -> unit.active && tick >= unit.activateTick)
                .map(unit -> new MatchSnapshot.ProjectileState(
                        unit.id, unit.type.name(), unit.x, unit.row,
                        unit.visualHeightTiles, unit.visualScale,
                        unit.lobbed, unit.plantFoodVisual,
                        projectileVelocityX(unit), projectileVelocityHeight(unit)))
                .toList();
        List<MatchSnapshot.ImpactState> impactStates = impacts.stream()
                .filter(unit -> tick <= unit.expiresAtTick)
                .map(unit -> new MatchSnapshot.ImpactState(
                        unit.id, unit.type.name(), unit.x, unit.row,
                        unit.plantFoodVisual, unit.secondary,
                        unit.targetZombieId, unit.blocked))
                .toList();
        int remaining = (int) Math.max(0L,
                Math.ceil((TIME_LIMIT_TICKS - tick) / (double) TICKS_PER_SECOND));
        return new MatchSnapshot(
                matchId, levelNumber, status, winnerRole, tick, remaining,
                plantSun, zombieSun, plantFood, rules.getRedLineColumn(),
                plantPricesFor(levelNumber), zombiePricesFor(levelNumber), brainStates,
                plantStates, zombieStates, projectileStates, impactStates);
    }

    public synchronized boolean isFinished() {
        return "FINISHED".equals(status);
    }

    public synchronized boolean isReady() {
        return "RUNNING".equals(status) || "FINISHED".equals(status);
    }

    public String getMatchId() { return matchId; }
    public String getPlantsUsername() { return plantsUsername; }
    public String getZombiesUsername() { return zombiesUsername; }

    public boolean hasPlayer(String username) {
        return plantsUsername.equals(username) || zombiesUsername.equals(username);
    }

    public MatchRole roleOf(String username) {
        if (plantsUsername.equals(username)) return MatchRole.PLANTS;
        if (zombiesUsername.equals(username)) return MatchRole.ZOMBIES;
        return null;
    }

    public String opponentOf(String username) {
        if (plantsUsername.equals(username)) return zombiesUsername;
        if (zombiesUsername.equals(username)) return plantsUsername;
        return null;
    }

    /** Use the local I, Zombie level's configured 8/12/16 defense count. */
    private void addStarterDefenses() {
        List<int[]> cells = new ArrayList<>();
        for (int column = 0; column < rules.getRedLineColumn(); column++) {
            for (int row = 0; row < ROWS; row++) {
                cells.add(new int[]{column, row});
            }
        }
        Collections.shuffle(cells, random);
        List<PlantType> pool = new ArrayList<>(rules.getPlantPool());
        for (int index = 0; index < rules.getPreplacedPlantCount(); index++) {
            int[] cell = cells.get(index);
            PlantType type = pool.get(random.nextInt(pool.size()));
            plants.add(new PlantUnit(nextId++, type, cell[0], cell[1], plantStats(type)));
        }
    }

    /** Apply melee damage on the authored punch-release frame instead of attack start. */
    private void resolvePendingPlantHits() {
        for (PlantUnit plant : plants) {
            if (plant.pendingMeleeHitTick < 0 || tick < plant.pendingMeleeHitTick) continue;
            long targetId = plant.pendingMeleeTargetId;
            plant.pendingMeleeHitTick = -1L;
            plant.pendingMeleeTargetId = -1L;
            if (plant.hp <= 0 || plant.transformed || plant.pfActive) continue;
            ZombieUnit target = zombieById(targetId);
            if (target == null || target.hp <= 0 || target.row != plant.row) continue;
            double origin = plant.column + .5;
            if (Math.abs(target.x - origin) <= 1.65) {
                damageZombie(target, plant.stats.damage(), false, PlantType.BONK_CHOY);
            }
        }
    }

    private void advancePlants() {
        for (PlantUnit plant : plants) {
            if (plant.hp <= 0 || plant.transformed || plant.stats.damage() <= 0
                    || plant.pfActive || tick < plant.nextAttackTick) {
                continue;
            }
            ZombieUnit target = plant.type == PlantType.BONK_CHOY
                    ? nearestBonkTarget(plant) : nearestZombieToRight(plant);
            if (target == null) continue;

            long releaseTick = tick + PlantAttackTimingCatalog.releaseDelayTicks(
                    plant.type, TICKS_PER_SECOND);
            switch (plant.type) {
                case BONK_CHOY -> {
                    plant.pendingMeleeTargetId = target.id;
                    plant.pendingMeleeHitTick = releaseTick;
                }
                case REPEATER -> {
                    spawnDirectProjectile(plant, target, plant.stats.damage(), false, 1.0, releaseTick);
                    // Repeater's second pea follows the first within the same attack pose.
                    spawnDirectProjectile(plant, target, plant.stats.damage(), false, 1.0, releaseTick + 2);
                }
                case CABBAGE_PULT, MELON_PULT ->
                        spawnLobbedProjectile(plant, target, plant.stats.damage(), false, 1.0, releaseTick);
                default -> spawnDirectProjectile(
                        plant, target, plant.stats.damage(), false, 1.0, releaseTick);
            }
            plant.nextAttackTick = tick + plant.stats.attackIntervalTicks();
            plant.attackSequence++;
        }
    }

    private void advancePlantFoodEffects() {
        for (PlantUnit plant : plants) {
            if (!plant.pfActive || plant.hp <= 0 || plant.transformed) continue;
            if (plant.type == PlantType.BONK_CHOY) {
                advanceBonkPlantFood(plant);
                continue;
            }
            if (plant.type == PlantType.CABBAGE_PULT
                    || plant.type == PlantType.MELON_PULT) {
                advanceLobberPlantFood(plant);
                continue;
            }
            if (plant.pfFreezeLanePending && tick >= plant.pfStartTick) {
                freezePlantFoodLane(plant);
                plant.pfFreezeLanePending = false;
            }
            if (tick < plant.pfStartTick || plant.pfShotsRemaining <= 0) {
                if (plant.pfShotsRemaining <= 0 && tick >= plant.pfEndTick) {
                    finishPlantFoodBurst(plant);
                }
                continue;
            }
            int ticksLeft = (int) Math.max(1, plant.pfEndTick - tick + 1);
            int shotsThisTick = Math.max(1,
                    (int) Math.ceil(plant.pfShotsRemaining / (double) ticksLeft));
            ZombieUnit target = nearestZombieToRight(plant);
            if (target == null) {
                if (tick >= plant.pfEndTick) finishPlantFoodBurst(plant);
                continue;
            }
            for (int shot = 0; shot < shotsThisTick && plant.pfShotsRemaining > 0; shot++) {
                spawnDirectProjectile(plant, target, plant.stats.damage(), true, 1.0, tick);
                plant.pfShotsRemaining--;
            }
            plant.attackSequence++;
            if (plant.pfShotsRemaining <= 0 && tick >= plant.pfEndTick) {
                if (plant.pfGiantDamage > 0) {
                    ZombieUnit giantTarget = nearestZombieToRight(plant);
                    if (giantTarget != null) {
                        spawnDirectProjectile(plant, giantTarget,
                                plant.pfGiantDamage, true, 2.0, tick);
                    }
                }
                finishPlantFoodBurst(plant);
            }
        }
    }

    private void advanceBonkPlantFood(PlantUnit plant) {
        double elapsedSeconds = Math.max(0L, tick - plant.pfStartTick)
                / (double) TICKS_PER_SECOND;
        int wanted = PlantFoodMechanics.bonkDesiredHits(elapsedSeconds);
        while (plant.pfBonkHitsEmitted < wanted) {
            int hit = PlantFoodMechanics.bonkDamageForHit(
                    plant.stats.damage(), plant.pfBonkHitsEmitted);
            for (ZombieUnit zombie : zombies) {
                if (zombie.hp <= 0) continue;
                if (PlantFoodMechanics.bonkPlantFoodAffects(
                        plant.row, plant.column, zombie.row, zombie.x)) {
                    damageZombie(zombie, hit, false, PlantType.BONK_CHOY);
                }
            }
            plant.pfBonkHitsEmitted++;
        }
        plant.attackSequence++;
        if (elapsedSeconds + 1e-9 >= PlantFoodMechanics.BONK_CHOY_ACTIVE_SECONDS) {
            finishPlantFoodBurst(plant);
        }
    }

    private void applyPlantFood(PlantUnit plant) {
        switch (plant.type) {
            case WALL_NUT -> applyNutFood(plant, 4_000);
            case TALL_NUT -> applyNutFood(plant, 8_000);
            case CABBAGE_PULT, MELON_PULT -> startLobberFood(plant);
            case BONK_CHOY -> {
                plant.pfActive = true;
                plant.pfStartTick = tick;
                plant.pfEndTick = tick + PlantFoodTimingCatalog.ticks(
                        PlantFoodMechanics.BONK_CHOY_ACTIVE_SECONDS, TICKS_PER_SECOND);
                plant.pfBonkHitsEmitted = 0;
            }
            case SNOW_PEA -> {
                // Local ShooterBehavior freezes the lane immediately, then starts
                // the delayed pea barrage. Keep online gameplay identical.
                freezePlantFoodLane(plant);
                startShooterFood(plant, 60, 0);
                plant.pfFreezeLanePending = false;
            }
            case REPEATER -> startShooterFood(plant, 90, plant.stats.damage() * 20);
            case PEASHOOTER -> startShooterFood(plant, 60, 0);
            default -> {
                // All plants in the three network pools are handled above.
                plant.hp = Math.min(plant.stats.hp(), plant.hp + plant.stats.hp() / 3);
            }
        }
    }

    private void applyNutFood(PlantUnit plant, int armor) {
        plant.hp = plant.stats.hp();
        plant.maxArmor = armor;
        plant.armor = armor;
        plant.flags.add("PLANT_FOOD_ARMOR_ACTIVE");
    }

    private void startShooterFood(PlantUnit plant, int shots, int giantDamage) {
        int delayTicks = PlantFoodTimingCatalog.ticks(
                PlantFoodTimingCatalog.barrageDelaySeconds(plant.type), TICKS_PER_SECOND);
        int durationTicks = PlantFoodTimingCatalog.ticks(
                PlantFoodTimingCatalog.barrageDurationSeconds(plant.type), TICKS_PER_SECOND);
        plant.pfActive = true;
        plant.pfStartTick = tick + delayTicks;
        plant.pfEndTick = plant.pfStartTick + Math.max(1, durationTicks) - 1L;
        plant.pfShotsRemaining = shots;
        plant.pfGiantDamage = giantDamage;
    }

    private void startLobberFood(PlantUnit plant) {
        long releaseDelayTicks = PlantFoodTimingCatalog.ticks(
                PlantFoodTimingCatalog.lobVolleyReleaseSeconds(plant.type), TICKS_PER_SECOND);
        long presentationTicks = PlantFoodTimingCatalog.ticks(
                PlantFoodTimingCatalog.presentationDurationSeconds(plant.type), TICKS_PER_SECOND);
        plant.pfActive = true;
        plant.pfStartTick = tick;
        plant.pfEndTick = tick + Math.max(1L, presentationTicks) - 1L;
        plant.pfLobReleaseTick = tick + releaseDelayTicks;
        plant.pfLobReleased = false;
    }

    private void advanceLobberPlantFood(PlantUnit plant) {
        if (!plant.pfLobReleased && tick >= plant.pfLobReleaseTick) {
            executePlantFoodLobs(
                    plant,
                    PlantFoodMechanics.lobberTargetCount(plant.type),
                    PlantFoodMechanics.lobberFoodVisualScale(plant.type));
            plant.pfLobReleased = true;
        }
        if (tick >= plant.pfEndTick) {
            // Large server steps must never skip the authored release entirely.
            if (!plant.pfLobReleased) {
                executePlantFoodLobs(
                        plant,
                        PlantFoodMechanics.lobberTargetCount(plant.type),
                        PlantFoodMechanics.lobberFoodVisualScale(plant.type));
                plant.pfLobReleased = true;
            }
            finishPlantFoodBurst(plant);
        }
    }

    private void freezePlantFoodLane(PlantUnit plant) {
        for (ZombieUnit zombie : zombies) {
            if (zombie.hp > 0 && zombie.row == plant.row) {
                zombie.frozenUntilTick = Math.max(
                        zombie.frozenUntilTick, tick + 2L * TICKS_PER_SECOND);
            }
        }
    }

    private void finishPlantFoodBurst(PlantUnit plant) {
        plant.pfActive = false;
        plant.pfShotsRemaining = 0;
        plant.pfGiantDamage = 0;
        plant.pfBonkHitsEmitted = 0;
        plant.pfFreezeLanePending = false;
        plant.pfLobReleaseTick = -1L;
        plant.pfLobReleased = false;
        plant.nextAttackTick = Math.max(plant.nextAttackTick,
                tick + Math.max(1, plant.stats.attackIntervalTicks()));
    }

    private void executePlantFoodLobs(
            PlantUnit plant, int count, double scale
    ) {
        List<ZombieUnit> candidates = zombies.stream()
                .filter(zombie -> zombie.hp > 0)
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        Collections.shuffle(candidates, random);
        int limit = Math.min(count, candidates.size());
        for (int index = 0; index < limit; index++) {
            spawnLobbedProjectile(plant, candidates.get(index),
                    PlantFoodMechanics.lobberFoodDamage(plant.stats.damage()),
                    true, scale);
        }
        if (limit > 0) plant.attackSequence++;
    }

    private void spawnDirectProjectile(
            PlantUnit plant,
            ZombieUnit target,
            int damage,
            boolean plantFoodVisual,
            double scale,
            long activateTick
    ) {
        ProjectileUnit shot = new ProjectileUnit(
                nextId++, plant.type, plant.column + .68, plant.row, damage,
                false, plantFoodVisual, scale, activateTick,
                Math.max(activateTick + NORMAL_PROJECTILE_FLIGHT_TICKS, tick + 1));
        shot.targetId = target.id;
        shot.targetX = target.x;
        projectiles.add(shot);
    }

    private void spawnLobbedProjectile(
            PlantUnit plant,
            ZombieUnit target,
            int damage,
            boolean plantFoodVisual,
            double scale
    ) {
        spawnLobbedProjectile(plant, target, damage, plantFoodVisual, scale, tick);
    }

    private void spawnLobbedProjectile(
            PlantUnit plant,
            ZombieUnit target,
            int damage,
            boolean plantFoodVisual,
            double scale,
            long activateTick
    ) {
        double flightSeconds = PlantFoodMechanics.lobFlightSeconds(
                plant.column, target.x);
        long flightTicks = Math.max(1L,
                (long) Math.ceil(flightSeconds * TICKS_PER_SECOND - 1e-9));
        ProjectileUnit shot = new ProjectileUnit(
                nextId++, plant.type, plant.column + .58, plant.row, damage,
                true, plantFoodVisual, scale, activateTick,
                activateTick + flightTicks);
        shot.startX = shot.x;
        shot.targetId = target.id;
        shot.targetX = target.x;
        shot.targetRow = target.row;
        projectiles.add(shot);
    }

    private void advanceProjectiles() {
        for (ProjectileUnit projectile : projectiles) {
            // On the activation tick expose the projectile at the plant muzzle.
            // Movement starts on the following simulation tick; the client then
            // extrapolates smoothly every render frame from the supplied velocity.
            if (!projectile.active || tick <= projectile.activateTick) continue;
            if (projectile.lobbed) {
                advanceLobbedProjectile(projectile);
            } else {
                advanceDirectProjectile(projectile);
            }
        }
    }

    private void advanceDirectProjectile(ProjectileUnit projectile) {
        double oldX = projectile.x;
        projectile.x += .35;
        ZombieUnit hit = null;
        for (ZombieUnit zombie : zombies) {
            if (zombie.hp <= 0 || zombie.row != projectile.row) continue;
            if (zombie.x >= oldX - .10 && zombie.x <= projectile.x + .45
                    && (hit == null || zombie.x < hit.x)) {
                hit = zombie;
            }
        }
        if (hit != null) {
            damageZombie(hit, projectile.damage, false, projectile.type);
            applyProjectileStatus(projectile, hit);
            recordProjectileImpact(projectile, hit, false, false);
            projectile.active = false;
        } else if (projectile.x > COLUMNS + .5) {
            projectile.active = false;
        }
    }

    private void advanceLobbedProjectile(ProjectileUnit projectile) {
        double duration = Math.max(1.0, projectile.impactTick - projectile.activateTick);
        double progress = Math.max(0.0,
                Math.min(1.0, (tick - projectile.activateTick) / duration));
        projectile.x = projectile.startX + (projectile.targetX - projectile.startX) * progress;
        projectile.visualHeightTiles = 1.35 * 4.0 * progress * (1.0 - progress);
        if (tick < projectile.impactTick) return;

        ZombieUnit target = zombieById(projectile.targetId);
        if (target == null || target.hp <= 0) {
            target = nearestZombieAt(projectile.targetRow, projectile.targetX, .80);
        }
        if (target != null) {
            boolean blockedByParasol = target.type == ZombieType.PARASOL_ZOMBIE;
            recordProjectileImpact(projectile, target, false, blockedByParasol);
            if (!blockedByParasol) {
                damageZombie(target, projectile.damage, false, projectile.type);
                if (projectile.type == PlantType.MELON_PULT) {
                    // Local AreaEffect builds splash from the plant's normal
                    // damage before the 2x Plant Food multiplier, and selects
                    // victims by tile-column radius rather than raw X distance.
                    int splash = Math.max(1, plantStats(PlantType.MELON_PULT).damage() / 2);
                    int targetColumn = (int) Math.floor(target.x);
                    for (ZombieUnit nearby : zombies) {
                        if (nearby == target || nearby.hp <= 0) continue;
                        int nearbyColumn = (int) Math.floor(nearby.x);
                        if (Math.abs(nearby.row - target.row) <= 1
                                && Math.abs(nearbyColumn - targetColumn) <= 1) {
                            damageZombie(nearby, splash, false, projectile.type);
                            recordProjectileImpact(projectile, nearby, true, false);
                        }
                    }
                }
            }
        }
        projectile.active = false;
    }

    private void recordProjectileImpact(
            ProjectileUnit projectile, ZombieUnit target, boolean secondary, boolean blocked
    ) {
        if (projectile == null || target == null) return;
        impacts.add(new ImpactUnit(
                nextId++, projectile.type, target.x, target.row,
                projectile.plantFoodVisual, secondary,
                target.id, blocked, tick + 8));
    }

    private void applyProjectileStatus(ProjectileUnit projectile, ZombieUnit zombie) {
        if (projectile.type != PlantType.SNOW_PEA || zombie.hp <= 0) return;
        zombie.slowedUntilTick = Math.max(
                zombie.slowedUntilTick, tick + 5L * TICKS_PER_SECOND);
        if (zombie.type == ZombieType.PROSPECTOR && !zombie.flags.contains("REVERSED")) {
            zombie.flags.remove("DYNAMITE_LIT");
            zombie.flags.add("DYNAMITE_EXTINGUISHED");
        }
        if (zombie.type == ZombieType.EXPLORER) {
            zombie.flags.remove("TORCH_LIT");
            zombie.flags.add("TORCH_EXTINGUISHED");
        }
    }

    private void advanceZombieAbilities() {
        for (ZombieUnit zombie : zombies) {
            if (zombie.hp <= 0) continue;
            if (zombie.type == ZombieType.PROSPECTOR) {
                advanceProspector(zombie);
            } else if (zombie.type == ZombieType.WIZARD) {
                advanceWizard(zombie);
            }
            clearExpiredVisualFlags(zombie);
        }
    }

    private void advanceProspector(ZombieUnit zombie) {
        if (zombie.flags.contains("REVERSED")
                || !zombie.flags.contains("DYNAMITE_LIT")
                || tick < zombie.abilityAtTick) {
            return;
        }
        zombie.x = .10;
        zombie.direction = 1;
        zombie.flags.add("REVERSED");
        zombie.flags.add("EXPLODING");
        zombie.flags.add("FLIPPING");
        zombie.flags.add("LAUNCHED");
        zombie.flags.add("PROSPECTOR_BLASTOFF");
        zombie.specialVisualStartTick = tick;
        // blastoff (0.2667 s) + fly (0.7 s) + land (0.3333 s)
        zombie.specialVisualUntilTick = tick + 13;
    }

    private void advanceWizard(ZombieUnit wizard) {
        if (tick < wizard.abilityAtTick) return;
        wizard.abilityAtTick = tick + 5L * TICKS_PER_SECOND;
        List<PlantUnit> candidates = plants.stream()
                .filter(plant -> plant.hp > 0 && !plant.transformed)
                .toList();
        if (candidates.isEmpty()) return;
        PlantUnit target = candidates.get(random.nextInt(candidates.size()));
        target.transformed = true;
        target.transformedBy = wizard.id;
        target.flags.add("TRANSFORMED");
        wizard.flags.add("CASTING");
        wizard.flags.add("TRANSFORMING");
        wizard.specialVisualStartTick = tick;
        // The authored Wizard "sheep" cast lasts 2.3 seconds.
        wizard.specialVisualUntilTick = tick + 23;
    }

    private void clearExpiredVisualFlags(ZombieUnit zombie) {
        if (zombie.type == ZombieType.PROSPECTOR
                && zombie.specialVisualStartTick > 0
                && tick < zombie.specialVisualUntilTick) {
            long elapsed = tick - zombie.specialVisualStartTick;
            zombie.flags.remove("PROSPECTOR_BLASTOFF");
            zombie.flags.remove("PROSPECTOR_FLYING");
            zombie.flags.remove("PROSPECTOR_LANDING");
            if (elapsed < 3) {
                zombie.flags.add("PROSPECTOR_BLASTOFF");
            } else if (elapsed < 10) {
                zombie.flags.add("PROSPECTOR_FLYING");
            } else {
                zombie.flags.add("PROSPECTOR_LANDING");
            }
            return;
        }
        if (tick < zombie.specialVisualUntilTick) return;
        zombie.flags.remove("EXPLODING");
        zombie.flags.remove("FLIPPING");
        zombie.flags.remove("LAUNCHED");
        zombie.flags.remove("PROSPECTOR_BLASTOFF");
        zombie.flags.remove("PROSPECTOR_FLYING");
        zombie.flags.remove("PROSPECTOR_LANDING");
        zombie.flags.remove("NEWSPAPER_DEFEAT");
        zombie.flags.remove("TORCH_ATTACK");
        zombie.flags.remove("TACKLING");
        zombie.flags.remove("CASTING");
        zombie.flags.remove("TRANSFORMING");
        zombie.specialVisualStartTick = 0L;
    }

    private void advanceZombies() {
        for (ZombieUnit zombie : zombies) {
            if (zombie.hp <= 0) continue;
            if (tick < zombie.frozenUntilTick) {
                zombie.state = "FROZEN";
                continue;
            }

            PlantUnit blocking = blockingPlant(zombie);
            if (blocking != null) {
                if (zombie.type == ZombieType.WIZARD && !blocking.transformed) {
                    blocking.transformed = true;
                    blocking.transformedBy = zombie.id;
                    blocking.flags.add("TRANSFORMED");
                    zombie.flags.add("CASTING");
                    zombie.flags.add("TRANSFORMING");
                    zombie.specialVisualStartTick = tick;
                    zombie.specialVisualUntilTick = tick + 23;
                    zombie.state = "CASTING";
                    continue;
                }
                if (zombie.type == ZombieType.ALL_STAR
                        && zombie.flags.contains("CHARGING")) {
                    damagePlant(blocking, Integer.MAX_VALUE);
                    zombie.flags.remove("CHARGING");
                    zombie.flags.add("POST_CHARGE");
                    zombie.flags.add("TACKLING");
                    zombie.specialVisualStartTick = tick;
                    // Let the 1.3 s authored tackle clip finish before walking.
                    zombie.specialVisualUntilTick = tick + 13;
                    zombie.state = "TACKLE";
                    continue;
                }
                if (zombie.type == ZombieType.EXPLORER
                        && zombie.flags.contains("TORCH_LIT")) {
                    damagePlant(blocking, Integer.MAX_VALUE);
                    zombie.flags.add("TORCH_ATTACK");
                    zombie.specialVisualUntilTick = tick + 5;
                    zombie.state = "EATING";
                    continue;
                }
                zombie.state = "EATING";
                int perTick = Math.max(1,
                        (int) Math.round(effectiveEatDps(zombie) / (double) TICKS_PER_SECOND));
                damagePlant(blocking, perTick);
                continue;
            }

            zombie.state = "MOVING";
            double speed = effectiveSpeedPerSecond(zombie) / TICKS_PER_SECOND;
            zombie.x += zombie.direction * speed;
            if (zombie.direction < 0 && zombie.x <= .08) {
                brains[zombie.row] = true;
                zombie.hp = 0;
                zombie.state = "BRAIN_EATEN";
            } else if (zombie.direction > 0 && zombie.x >= COLUMNS + .05) {
                // A reversed Prospector that escapes the right edge is spent.
                zombie.hp = 0;
                zombie.state = "ESCAPED";
            }
        }
    }

    private double effectiveSpeedPerSecond(ZombieUnit zombie) {
        double speed = zombie.stats.speedTilesPerSecond();
        if (zombie.type == ZombieType.IMP) speed *= 1.5;
        if (zombie.flags.contains("ENRAGED")) speed *= 2.5;
        if (zombie.flags.contains("CHARGING")) speed *= 5.0;
        else if (zombie.flags.contains("POST_CHARGE")) speed *= .35;
        if (tick < zombie.slowedUntilTick) speed *= .5;
        return speed;
    }

    private double effectiveEatDps(ZombieUnit zombie) {
        double damage = zombie.stats.eatDamagePerSecond();
        if (zombie.type == ZombieType.IMP) damage *= 1.5;
        if (zombie.flags.contains("ENRAGED")) damage *= 2.5;
        return damage;
    }

    private void damagePlant(PlantUnit plant, int amount) {
        if (amount <= 0 || plant.hp <= 0) return;
        long damage = amount;
        if (plant.armor > 0) {
            int absorbed = (int) Math.min((long) plant.armor, damage);
            plant.armor -= absorbed;
            damage -= absorbed;
            if (plant.armor <= 0) {
                plant.flags.remove("PLANT_FOOD_ARMOR_ACTIVE");
            }
        }
        if (damage > 0) {
            plant.hp = (int) Math.max(0L, plant.hp - damage);
        }
    }

    private void damageZombie(
            ZombieUnit zombie, int amount, boolean ignoreArmor, PlantType sourceType
    ) {
        if (amount <= 0 || zombie.hp <= 0) return;
        int remaining = amount;
        if (!ignoreArmor && zombie.armor > 0) {
            int absorbed = Math.min(zombie.armor, remaining);
            zombie.armor -= absorbed;
            remaining -= absorbed;
            if (zombie.armor <= 0
                    && (zombie.type == ZombieType.NEWSPAPER_ZOMBIE
                    || zombie.type == ZombieType.NEWSPAPER)) {
                zombie.flags.add("ENRAGED");
                zombie.flags.add("NEWSPAPER_BROKEN");
                zombie.flags.add("NEWSPAPER_DEFEAT");
                zombie.specialVisualStartTick = tick;
                zombie.specialVisualUntilTick = Math.max(
                        zombie.specialVisualUntilTick, tick + 14);
            }
        }
        if (remaining > 0) zombie.hp = Math.max(0, zombie.hp - remaining);
        if (sourceType == PlantType.SNOW_PEA && zombie.hp > 0) {
            zombie.slowedUntilTick = Math.max(
                    zombie.slowedUntilTick, tick + 5L * TICKS_PER_SECOND);
            if (zombie.type == ZombieType.PROSPECTOR && !zombie.flags.contains("REVERSED")) {
                zombie.flags.remove("DYNAMITE_LIT");
                zombie.flags.add("DYNAMITE_EXTINGUISHED");
            }
            if (zombie.type == ZombieType.EXPLORER) {
                zombie.flags.remove("TORCH_LIT");
                zombie.flags.add("TORCH_EXTINGUISHED");
            }
        }
    }

    private void cleanup() {
        List<ZombieUnit> dead = zombies.stream().filter(unit -> unit.hp <= 0).toList();
        for (ZombieUnit zombie : dead) {
            if (zombie.type == ZombieType.WIZARD) {
                for (PlantUnit plant : plants) {
                    if (plant.transformed && plant.transformedBy == zombie.id) {
                        plant.transformed = false;
                        plant.transformedBy = -1L;
                        plant.flags.remove("TRANSFORMED");
                    }
                }
            }
        }
        plants.removeIf(unit -> unit.hp <= 0);
        zombies.removeIf(unit -> unit.hp <= 0);
        projectiles.removeIf(unit -> !unit.active);
        impacts.removeIf(unit -> tick > unit.expiresAtTick);
    }

    private ZombieUnit nearestZombieToRight(PlantUnit plant) {
        ZombieUnit result = null;
        double origin = plant.column + .5;
        for (ZombieUnit zombie : zombies) {
            if (zombie.hp <= 0 || zombie.row != plant.row || zombie.x < origin) continue;
            if (result == null || zombie.x < result.x) result = zombie;
        }
        return result;
    }

    private ZombieUnit nearestBonkTarget(PlantUnit plant) {
        ZombieUnit result = null;
        double best = Double.MAX_VALUE;
        double origin = plant.column + .5;
        for (ZombieUnit zombie : zombies) {
            if (zombie.hp <= 0 || zombie.row != plant.row) continue;
            double distance = Math.abs(zombie.x - origin);
            if (distance <= 1.5 && distance < best) {
                best = distance;
                result = zombie;
            }
        }
        return result;
    }

    private PlantUnit blockingPlant(ZombieUnit zombie) {
        PlantUnit result = null;
        double best = Double.MAX_VALUE;
        for (PlantUnit plant : plants) {
            if (plant.hp <= 0 || plant.transformed || plant.row != zombie.row) continue;
            double center = plant.column + .5;
            double signed = zombie.direction < 0 ? zombie.x - center : center - zombie.x;
            if (signed >= -.20 && signed <= .52 && Math.abs(signed) < best) {
                best = Math.abs(signed);
                result = plant;
            }
        }
        return result;
    }

    private PlantUnit plantAt(int column, int row) {
        for (PlantUnit plant : plants) {
            if (plant.hp > 0 && plant.column == column && plant.row == row) return plant;
        }
        return null;
    }

    private ZombieUnit zombieById(long id) {
        for (ZombieUnit zombie : zombies) if (zombie.id == id) return zombie;
        return null;
    }

    private ZombieUnit nearestZombieAt(int row, double x, double tolerance) {
        ZombieUnit result = null;
        double best = tolerance;
        for (ZombieUnit zombie : zombies) {
            if (zombie.hp <= 0 || zombie.row != row) continue;
            double distance = Math.abs(zombie.x - x);
            if (distance <= best) {
                best = distance;
                result = zombie;
            }
        }
        return result;
    }

    private void finish(MatchRole winner) {
        winnerRole = winner;
        status = "FINISHED";
    }

    private boolean allBrainsEaten() {
        for (boolean eaten : brains) if (!eaten) return false;
        return true;
    }

    private void requirePlayer(String username) {
        if (!hasPlayer(username)) {
            throw new MatchRuleException(
                    ProtocolErrorCode.NOT_MATCH_PLAYER,
                    "You are not a player in this match.");
        }
    }

    private void requireRole(String username, MatchRole requiredRole) {
        requirePlayer(username);
        if (roleOf(username) != requiredRole) {
            throw new MatchRuleException(
                    ProtocolErrorCode.WRONG_MATCH_ROLE,
                    "Only the " + requiredRole.name().toLowerCase(Locale.ROOT)
                            + " player can perform that action.");
        }
    }

    private void requireRunning() {
        if ("WAITING".equals(status)) {
            throw new MatchRuleException(
                    ProtocolErrorCode.MATCH_NOT_READY,
                    "Both players must join before the match starts.");
        }
        if ("FINISHED".equals(status)) {
            throw new MatchRuleException(
                    ProtocolErrorCode.MATCH_FINISHED,
                    "This match has already finished.");
        }
    }

    private static MatchRuleException invalid(String message) {
        return new MatchRuleException(ProtocolErrorCode.VALIDATION_ERROR, message);
    }

    private static boolean inside(int column, int row) {
        return column >= 0 && column < COLUMNS && row >= 0 && row < ROWS;
    }

    private static PlantType parsePlant(String token) {
        try {
            return PlantType.fromCanonicalName(token);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /** Canonical base data for the eight plants actually selectable online. */
    private static PlantStats plantStats(PlantType type) {
        return switch (type) {
            case PEASHOOTER -> new PlantStats(100, 300, 20, 15);
            case REPEATER -> new PlantStats(200, 300, 20, 15);
            case SNOW_PEA -> new PlantStats(150, 300, 20, 15);
            case CABBAGE_PULT -> new PlantStats(100, 300, 40, 29);
            case MELON_PULT -> new PlantStats(325, 300, 80, 29);
            case BONK_CHOY -> new PlantStats(150, 300, 15, 3);
            case WALL_NUT -> new PlantStats(50, 4_000, 0, 20);
            case TALL_NUT -> new PlantStats(125, 8_000, 0, 20);
            default -> throw new IllegalArgumentException(
                    "Unsupported network I, Zombie plant: " + type);
        };
    }

    /** Canonical Phase 1 zombie data, with armor kept separate from base HP. */
    private static ZombieStats zombieStats(ZombieType type) {
        return switch (type) {
            case NORMAL -> new ZombieStats(190, 0, .185, 100);
            case CONEHEAD -> new ZombieStats(190, 370, .185, 100);
            case IMP -> new ZombieStats(190, 0, .220, 100);
            case BUCKETHEAD -> new ZombieStats(190, 1_100, .185, 100);
            case PROSPECTOR -> new ZombieStats(190, 0, .160, 100);
            case NEWSPAPER_ZOMBIE, NEWSPAPER -> new ZombieStats(460, 190, .220, 200);
            case EXPLORER -> new ZombieStats(250, 0, .250, 100);
            case KNIGHT -> new ZombieStats(190, 1_600, .185, 100);
            case ALL_STAR -> new ZombieStats(1_100, 0, .160, 100);
            case PARASOL_ZOMBIE -> new ZombieStats(350, 0, .250, 100);
            case WIZARD -> new ZombieStats(490, 0, .120, 100);
            default -> throw new IllegalArgumentException(
                    "Unsupported network I, Zombie zombie: " + type);
        };
    }

    public static Map<String, Integer> plantPricesFor(int levelNumber) {
        IZombieLevelRules levelRules = IZombie.rulesFor(levelNumber);
        Map<String, Integer> result = new LinkedHashMap<>();
        for (PlantType type : levelRules.getPlantPool()) {
            result.put(type.name(), plantStats(type).cost());
        }
        return Map.copyOf(result);
    }

    public static Map<String, Integer> zombiePricesFor(int levelNumber) {
        Map<String, Integer> result = new LinkedHashMap<>();
        for (Map.Entry<ZombieType, Integer> entry
                : IZombie.rulesFor(levelNumber).getZombiePrices().entrySet()) {
            result.put(entry.getKey().name(), entry.getValue());
        }
        return Map.copyOf(result);
    }

    private static String readable(String token) {
        return token.toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private record PlantStats(int cost, int hp, int damage, int attackIntervalTicks) { }

    private record ZombieStats(
            int hp, int armorHp, double speedTilesPerSecond, int eatDamagePerSecond
    ) { }

    private static final class PlantUnit {
        private final long id;
        private final PlantType type;
        private final int column;
        private final int row;
        private final PlantStats stats;
        private final Set<String> flags = new LinkedHashSet<>();
        private int hp;
        private int armor;
        private int maxArmor;
        private long nextAttackTick;
        private long attackSequence;
        private long plantFoodSequence;
        private long plantFoodActivatedTick = -1L;
        private boolean transformed;
        private long transformedBy = -1L;
        private boolean pfActive;
        private long pfStartTick;
        private long pfEndTick;
        private int pfShotsRemaining;
        private int pfGiantDamage;
        private int pfBonkHitsEmitted;
        private boolean pfFreezeLanePending;
        private long pfLobReleaseTick = -1L;
        private boolean pfLobReleased;
        private long pendingMeleeTargetId = -1L;
        private long pendingMeleeHitTick = -1L;

        private PlantUnit(
                long id, PlantType type, int column, int row, PlantStats stats
        ) {
            this.id = id;
            this.type = type;
            this.column = column;
            this.row = row;
            this.stats = stats;
            hp = stats.hp();
        }
    }

    private static final class ZombieUnit {
        private final long id;
        private final ZombieType type;
        private final int row;
        private final ZombieStats stats;
        private final Set<String> flags = new LinkedHashSet<>();
        private double x;
        private int hp;
        private int armor;
        private int direction = -1;
        private String state = "MOVING";
        private long slowedUntilTick;
        private long frozenUntilTick;
        private long abilityAtTick;
        private long specialVisualStartTick;
        private long specialVisualUntilTick;

        private ZombieUnit(
                long id, ZombieType type, double x, int row, ZombieStats stats
        ) {
            this.id = id;
            this.type = type;
            this.x = x;
            this.row = row;
            this.stats = stats;
            hp = stats.hp();
            armor = stats.armorHp();
        }
    }

    private static final class ImpactUnit {
        private final long id;
        private final PlantType type;
        private final double x;
        private final int row;
        private final boolean plantFoodVisual;
        private final boolean secondary;
        private final long targetZombieId;
        private final boolean blocked;
        private final long expiresAtTick;

        private ImpactUnit(
                long id, PlantType type, double x, int row,
                boolean plantFoodVisual, boolean secondary,
                long targetZombieId, boolean blocked, long expiresAtTick
        ) {
            this.id = id;
            this.type = type;
            this.x = x;
            this.row = row;
            this.plantFoodVisual = plantFoodVisual;
            this.secondary = secondary;
            this.targetZombieId = targetZombieId;
            this.blocked = blocked;
            this.expiresAtTick = expiresAtTick;
        }
    }

    private static final class ProjectileUnit {
        private final long id;
        private final PlantType type;
        private final int row;
        private final int damage;
        private final boolean lobbed;
        private final boolean plantFoodVisual;
        private final double visualScale;
        private final long activateTick;
        private final long impactTick;
        private double x;
        private double startX;
        private double targetX;
        private int targetRow;
        private long targetId = -1L;
        private double visualHeightTiles;
        private boolean active = true;

        private ProjectileUnit(
                long id,
                PlantType type,
                double x,
                int row,
                int damage,
                boolean lobbed,
                boolean plantFoodVisual,
                double visualScale,
                long activateTick,
                long impactTick
        ) {
            this.id = id;
            this.type = type;
            this.x = x;
            this.startX = x;
            this.row = row;
            this.targetRow = row;
            this.damage = damage;
            this.lobbed = lobbed;
            this.plantFoodVisual = plantFoodVisual;
            this.visualScale = visualScale;
            this.activateTick = activateTick;
            this.impactTick = impactTick;
        }
    }
}
