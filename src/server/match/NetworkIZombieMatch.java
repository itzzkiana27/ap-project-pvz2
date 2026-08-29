package server.match;

import model.enums.PlantType;
import model.enums.ZombieType;
import model.miniGame.IZombie;
import model.miniGame.IZombieLevelRules;
import network.protocol.ProtocolErrorCode;
import network.protocol.match.MatchSnapshot;
import network.protocol.matchmaking.MatchRole;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Headless, deterministic and server-authoritative I, Zombie duel.
 * Ten ticks are one second; clients only submit placement intentions.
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

    private final String matchId;
    private final String plantsUsername;
    private final String zombiesUsername;
    private final int levelNumber;
    private final IZombieLevelRules rules;
    private final boolean[] brains = new boolean[ROWS];
    private final List<PlantUnit> plants = new ArrayList<>();
    private final List<ZombieUnit> zombies = new ArrayList<>();
    private final List<ProjectileUnit> projectiles = new ArrayList<>();
    private final Set<String> readyPlayers = new java.util.LinkedHashSet<>();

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
        zombies.add(new ZombieUnit(nextId++, type, column + .5, row, stats));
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
        if (plantFood <= 0) throw invalid("No plant food remains.");
        plantFood--;
        plant.plantFoodSequence++;
        plant.hp = Math.min(plant.stats.hp(), plant.hp + plant.stats.hp() / 3);
        if (plant.stats.damage() > 0) {
            for (ZombieUnit zombie : zombies) {
                if (zombie.hp > 0 && zombie.row == plant.row
                        && zombie.x >= plant.column) {
                    zombie.hp = Math.max(0, zombie.hp - plant.stats.damage() * 3);
                }
            }
            plant.attackSequence++;
        }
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
        advancePlants();
        advanceProjectiles();
        advanceZombies();
        cleanup();
        if (allBrainsEaten()) {
            finish(MatchRole.ZOMBIES);
        } else if (tick >= TIME_LIMIT_TICKS) {
            finish(MatchRole.PLANTS);
        }
        return true;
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
                        unit.hp, unit.stats.hp(), unit.attackSequence,
                        unit.plantFoodSequence))
                .toList();
        List<MatchSnapshot.ZombieState> zombieStates = zombies.stream()
                .filter(unit -> unit.hp > 0)
                .map(unit -> new MatchSnapshot.ZombieState(
                        unit.id, unit.type.name(), unit.x, unit.row,
                        unit.hp, unit.stats.hp(), unit.state))
                .toList();
        List<MatchSnapshot.ProjectileState> projectileStates = projectiles.stream()
                .filter(unit -> unit.active)
                .map(unit -> new MatchSnapshot.ProjectileState(
                        unit.id, unit.type.name(), unit.x, unit.row))
                .toList();
        int remaining = (int) Math.max(0L,
                Math.ceil((TIME_LIMIT_TICKS - tick) / (double) TICKS_PER_SECOND));
        return new MatchSnapshot(
                matchId, levelNumber, status, winnerRole, tick, remaining,
                plantSun, zombieSun, plantFood, rules.getRedLineColumn(),
                plantPricesFor(levelNumber), zombiePricesFor(levelNumber), brainStates,
                plantStates, zombieStates, projectileStates);
    }

    public synchronized boolean isFinished() {
        return "FINISHED".equals(status);
    }

    public synchronized boolean isReady() {
        return "RUNNING".equals(status) || "FINISHED".equals(status);
    }

    public String getMatchId() {
        return matchId;
    }

    public String getPlantsUsername() {
        return plantsUsername;
    }

    public String getZombiesUsername() {
        return zombiesUsername;
    }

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

    private void addStarterDefenses() {
        PlantType type = rules.getPlantPool().contains(PlantType.PEASHOOTER)
                ? PlantType.PEASHOOTER : rules.getPlantPool().get(0);
        PlantStats stats = plantStats(type);
        for (int row = 0; row < ROWS; row++) {
            plants.add(new PlantUnit(nextId++, type, 2, row, stats));
        }
    }

    private void advancePlants() {
        for (PlantUnit plant : plants) {
            if (plant.hp <= 0 || plant.stats.damage() <= 0
                    || tick < plant.nextAttackTick) continue;
            ZombieUnit target = nearestZombieToRight(plant);
            if (target == null) continue;
            if (plant.type == PlantType.BONK_CHOY) {
                if (target.x > plant.column + 1.45) continue;
                target.hp = Math.max(0, target.hp - plant.stats.damage());
            } else {
                projectiles.add(new ProjectileUnit(
                        nextId++, plant.type, plant.column + .65, plant.row,
                        plant.stats.damage()));
            }
            plant.nextAttackTick = tick + plant.stats.attackIntervalTicks();
            plant.attackSequence++;
        }
    }

    private void advanceProjectiles() {
        for (ProjectileUnit projectile : projectiles) {
            if (!projectile.active) continue;
            projectile.x += .35;
            ZombieUnit hit = null;
            for (ZombieUnit zombie : zombies) {
                if (zombie.hp > 0 && zombie.row == projectile.row
                        && zombie.x >= projectile.x - .18
                        && zombie.x <= projectile.x + .45
                        && (hit == null || zombie.x < hit.x)) {
                    hit = zombie;
                }
            }
            if (hit != null) {
                hit.hp = Math.max(0, hit.hp - projectile.damage);
                if (projectile.type == PlantType.SNOW_PEA) {
                    hit.slowedUntilTick = Math.max(
                            hit.slowedUntilTick, tick + 4L * TICKS_PER_SECOND);
                }
                projectile.active = false;
            } else if (projectile.x > COLUMNS + .5) {
                projectile.active = false;
            }
        }
    }

    private void advanceZombies() {
        for (ZombieUnit zombie : zombies) {
            if (zombie.hp <= 0) continue;
            PlantUnit blocking = blockingPlant(zombie);
            if (blocking != null) {
                zombie.state = "EATING";
                blocking.hp = Math.max(0,
                        blocking.hp - zombie.stats.damagePerTick());
                continue;
            }
            zombie.state = "MOVING";
            double speed = tick < zombie.slowedUntilTick
                    ? zombie.stats.speedPerTick() * .5
                    : zombie.stats.speedPerTick();
            zombie.x -= speed;
            if (zombie.x <= .08) {
                brains[zombie.row] = true;
                zombie.hp = 0;
                zombie.state = "BRAIN_EATEN";
            }
        }
    }

    private void cleanup() {
        plants.removeIf(unit -> unit.hp <= 0);
        zombies.removeIf(unit -> unit.hp <= 0);
        projectiles.removeIf(unit -> !unit.active);
    }

    private ZombieUnit nearestZombieToRight(PlantUnit plant) {
        ZombieUnit result = null;
        for (ZombieUnit zombie : zombies) {
            if (zombie.hp <= 0 || zombie.row != plant.row
                    || zombie.x < plant.column + .25) continue;
            if (result == null || zombie.x < result.x) result = zombie;
        }
        return result;
    }

    private PlantUnit blockingPlant(ZombieUnit zombie) {
        for (PlantUnit plant : plants) {
            if (plant.hp > 0 && plant.row == zombie.row
                    && Math.abs(zombie.x - (plant.column + .5)) <= .42) {
                return plant;
            }
        }
        return null;
    }

    private PlantUnit plantAt(int column, int row) {
        for (PlantUnit plant : plants) {
            if (plant.hp > 0 && plant.column == column && plant.row == row) {
                return plant;
            }
        }
        return null;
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

    private static PlantStats plantStats(PlantType type) {
        return switch (type) {
            case WALL_NUT -> new PlantStats(50, 1400, 0, 20);
            case TALL_NUT -> new PlantStats(125, 2200, 0, 20);
            case REPEATER -> new PlantStats(200, 300, 40, 15);
            case SNOW_PEA -> new PlantStats(175, 300, 25, 16);
            case CABBAGE_PULT -> new PlantStats(100, 300, 35, 18);
            case MELON_PULT -> new PlantStats(300, 300, 70, 24);
            case BONK_CHOY -> new PlantStats(150, 500, 45, 8);
            default -> new PlantStats(100, 300, 25, 15);
        };
    }

    private static ZombieStats zombieStats(ZombieType type) {
        return switch (type) {
            case IMP -> new ZombieStats(150, .034, 8);
            case CONEHEAD -> new ZombieStats(450, .023, 9);
            case BUCKETHEAD -> new ZombieStats(850, .018, 10);
            case KNIGHT -> new ZombieStats(1000, .018, 12);
            case ALL_STAR -> new ZombieStats(750, .040, 14);
            case NEWSPAPER_ZOMBIE, NEWSPAPER -> new ZombieStats(550, .026, 12);
            case EXPLORER -> new ZombieStats(500, .025, 11);
            case PROSPECTOR -> new ZombieStats(475, .030, 10);
            case PARASOL_ZOMBIE -> new ZombieStats(500, .024, 10);
            case WIZARD -> new ZombieStats(650, .020, 12);
            default -> new ZombieStats(300, .025, 9);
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

    private record PlantStats(int cost, int hp, int damage, int attackIntervalTicks) {
    }

    private record ZombieStats(int hp, double speedPerTick, int damagePerTick) {
    }

    private static final class PlantUnit {
        private final long id;
        private final PlantType type;
        private final int column;
        private final int row;
        private final PlantStats stats;
        private int hp;
        private long nextAttackTick;
        private long attackSequence;
        private long plantFoodSequence;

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
        private double x;
        private int hp;
        private String state = "MOVING";
        private long slowedUntilTick;

        private ZombieUnit(
                long id, ZombieType type, double x, int row, ZombieStats stats
        ) {
            this.id = id;
            this.type = type;
            this.x = x;
            this.row = row;
            this.stats = stats;
            hp = stats.hp();
        }
    }

    private static final class ProjectileUnit {
        private final long id;
        private final PlantType type;
        private final int row;
        private final int damage;
        private double x;
        private boolean active = true;

        private ProjectileUnit(
                long id, PlantType type, double x, int row, int damage
        ) {
            this.id = id;
            this.type = type;
            this.x = x;
            this.row = row;
            this.damage = damage;
        }
    }
}
