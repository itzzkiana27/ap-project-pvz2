package model.scored;

import controller.MiniGameBoardController;
import model.Result;
import model.enums.PlantType;
import model.inGame.PlantSelection;
import model.inGame.plant.PlantDefinition;
import model.inGame.plant.PlantRegistry;
import model.inGame.zombie.ZombieRegistry;
import model.sim.GameOutcome;
import model.sim.MiniGameSimulation;
import model.sim.SimulationWorld;
import model.sim.TickContext;
import model.sim.board.DefaultPlantSpecSource;
import model.sim.board.PlantInstance;
import model.sim.projectile.ScoredProjectile;
import model.sim.zombie.ZombieCombatSystem;
import model.sim.zombie.ZombieInstance;
import model.sim.zombie.ZombieSpec;
import model.sim.zombie.ZombieSpecialSystem;
import model.user.User;
import util.RandomSource;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One daily scored-game attempt using the shared board, clock, sun, and combat systems. */
public final class ScoredGameSession {
    public enum State { READY, RUNNING, WON, LOST, FORFEITED }

    private final String ownerUsername;
    private final LocalDate date;
    private final DailyZombieSequence sequence;
    private final MiniGameSimulation simulation;
    private final PlantSelection selection;
    private final MiniGameBoardController board;
    private final ScoredGameScore score = new ScoredGameScore();
    private final PlantRegistry plants = PlantRegistry.getDefault();
    private final ZombieRegistry zombies = ZombieRegistry.getDefault();
    private final Map<PlantInstance, Long> nextAttack = new IdentityHashMap<>();
    private final Map<ZombieInstance, Long> spawnTicks = new IdentityHashMap<>();
    private final Map<ZombieInstance, Boolean> scoredDeaths = new IdentityHashMap<>();
    private int nextSpawn;
    private int deathsThisTick;
    private State state = State.READY;
    private boolean settled;
    private static final double PROJECTILE_SPEED_TILES_PER_SECOND = 20.0;


    public ScoredGameSession(User user, LocalDate date, RandomSource random, PlantSelection chosenSelection) {
        if (user == null || user.getUsername() == null || date == null || random == null) {
            throw new IllegalArgumentException("A scored-game session requires a user, date, and RNG.");
        }
        this.ownerUsername = user.getUsername();
        this.date = date;
        this.sequence = new DailyZombieSequenceGenerator().generate(date);
        SimulationWorld world = new SimulationWorld();
        world.addSun(50);
        this.simulation = new MiniGameSimulation(random, world, true);
        this.selection = chosenSelection != null && !chosenSelection.isEmpty()
                ? chosenSelection : selectionFor(user);
        this.board = new MiniGameBoardController(world, selection, new DefaultPlantSpecSource(plants));
    }

    // keep old constructor for any existing callers (auto-select path):
    public ScoredGameSession(User user, LocalDate date, RandomSource random) {
        this(user, date, random, null);
    }

    /** Cheat: adds sun directly to the running session. */
    public Result<String> cheatAddSun(int amount) {
        Result<String> result = new Result<>();
        if (state != State.RUNNING) {
            result.appendToMessage("no scored game is running");
            return result;
        }
        if (amount <= 0) {
            result.appendToMessage("count must be a positive integer");
            return result;
        }
        simulation.getWorld().addSun(amount);
        result.setStatus(true);
        result.setData(String.valueOf(simulation.getSunAmount()));
        result.appendToMessage("sun: " + simulation.getSunAmount());
        return result;
    }

    /** Cheat: kills every zombie currently on the board. */
    public Result<List<String>> cheatReleaseNuke() {
        Result<List<String>> result = new Result<>();
        if (state != State.RUNNING) {
            result.appendToMessage("no scored game is running");
            return result;
        }
        List<String> messages = new ArrayList<>();
        for (ZombieInstance zombie : simulation.getWorld().getZombieInstances()) {
            if (zombie.isDead()) {
                continue;
            }
            zombie.takeDamage(Integer.MAX_VALUE);
            messages.add("Zombie of type " + zombie.getType()
                    + " is dead at (" + zombie.getTileX() + ", " + zombie.getRow() + ")");
        }
        result.setStatus(true);
        result.setData(messages);
        result.appendToMessage(messages.isEmpty() ? "no zombies to nuke" : String.join("\n", messages));
        return result;
    }

    public String getOwnerUsername() { return ownerUsername; }
    public MiniGameSimulation getSimulation() { return simulation; }
    public PlantSelection getSelection() { return selection; }
    public ScoredGameScore getScore() { return score; }
    public State getState() { return state; }
    public boolean isSettled() { return settled; }
    public boolean markSettled() { if (settled || !isTerminal()) return false; settled = true; return true; }
    public boolean isTerminal() { return state == State.WON || state == State.LOST || state == State.FORFEITED; }

    public Result<String> start() {
        Result<String> result = new Result<>();
        if (state != State.READY) {
            result.appendToMessage("the scored game has already started or finished");
            return result;
        }
        simulation.register(this::advancePlantAges);
        simulation.register(this::spawnAndAttack);
        simulation.register(new ZombieSpecialSystem());
        simulation.register(new ZombieCombatSystem());
        simulation.register(this::advanceProjectiles);
        simulation.register(this::expireInstantProducers);
        simulation.register(this::scoreAndEvaluate);
        state = State.RUNNING;
        result.setStatus(true);
        result.setData(date.toString());
        result.appendToMessage("started daily scored game for " + date
                + "; selected plants: " + selection.getChosen());
        return result;
    }

    private void advancePlantAges(TickContext context) {
        double deltaSeconds = 1.0 / TickContext.TICKS_PER_SECOND;
        for (var damageable : context.getWorld().getPlants()) {
            if (damageable instanceof PlantInstance plant) {
                plant.advanceAge(deltaSeconds);
            }
        }
    }


    /**
     * Forces expiry on one-shot producers (e.g. Gold Bloom) once their scheduled
     * lifespan elapses, then removes them from the board the same way
     * ZombieCombatSystem.destroyPlant does. Idempotent: only touches a tile slot
     * if it still holds the exact (now-dead) instance, so it never disturbs a
     * slot ZombieCombatSystem or the player has already cleared or replanted —
     * e.g. if a zombie kills this same plant first, it's already gone from
     * world.getPlants() by the time this runs and is silently skipped.
     */
    private void expireInstantProducers(TickContext context) {
        for (var damageable : new ArrayList<>(context.getWorld().getPlants())) {
            if (!(damageable instanceof PlantInstance plant)) continue;
            if (plant.isDead() || !plant.hasScheduledExpiry()) continue;
            if (plant.getAgeSeconds() < plant.getExpireAtAge()) continue;

            plant.forceExpire();

            var tile = context.getWorld().getBoard().tileAt(plant.getTileX(), plant.getTileY());
            if (tile != null) {
                if (tile.getStackedPlant() == plant) {
                    tile.setStackedPlant(null);
                } else if (tile.getSupportPlant() == plant) {
                    tile.setSupportPlant(null);
                }
            }
            context.getWorld().getPlants().remove(plant);
            context.getWorld().removeProducerAt(plant.getTileX(), plant.getTileY());
            // Deliberately no recordPlantLost() — that metric tracks plants lost
            // to zombies, not a one-shot producer completing its job.
        }
    }

    public Result<List<String>> advance(int ticks) {
        Result<List<String>> result = new Result<>();
        if (state != State.RUNNING) {
            result.appendToMessage("no scored game is running");
            return result;
        }
        if (ticks <= 0) {
            result.appendToMessage("tick count must be positive");
            return result;
        }
        List<String> messages = simulation.advance(ticks);
        updateStateFromWorld();
        result.setStatus(true);
        result.setData(List.copyOf(messages));
        result.appendToMessage(messages.isEmpty() ? "advanced " + ticks + " tick(s)"
                : String.join("\n", messages));
        return result;
    }

    public Result<String> plant(String token, int x, int y) {
        if (state != State.RUNNING) return failure("no scored game is running");
        PlantType type;
        try {
            type = PlantType.fromCanonicalName(token);
        } catch (RuntimeException exception) {
            return failure("unknown plant");
        }
        return board.plantPlant(type, x, y);
    }

    public Result<String> collectSun(int x, int y) {
        Result<String> result = new Result<>();
        if (state != State.RUNNING) return failure("no scored game is running");
        var outcome = simulation.collectSun(x, y);
        if (!outcome.isCollected()) {
            result.appendToMessage("no sun at that tile");
            return result;
        }
        result.setStatus(true);
        result.setData(String.valueOf(simulation.getSunAmount()));
        String action = outcome.isExploded()
                ? "radioactive sun exploded"
                : "collected " + outcome.getGained() + " sun";
        result.appendToMessage(action + "; sun: " + simulation.getSunAmount());
        return result;
    }

    public Result<String> forfeit() {
        Result<String> result = new Result<>();
        if (state != State.RUNNING) {
            result.appendToMessage("no scored game is running");
            return result;
        }
        simulation.getWorld().setOutcome(GameOutcome.LOST);
        state = State.FORFEITED;
        finalizeScore(GameOutcome.LOST);
        result.setStatus(true);
        result.appendToMessage("scored game forfeited; final Mew Point: " + score.total());
        return result;
    }

    public String status() {
        StringBuilder output = new StringBuilder();
        output.append("daily scored game ").append(date).append('\n')
                .append("state: ").append(state).append('\n')
                .append("spawned: ").append(nextSpawn).append('/').append(sequence.spawns().size()).append('\n')
                .append("sun: ").append(simulation.getSunAmount()).append('\n')
                .append("Mew Point: ").append(score.total());
        for (ScorePattern pattern : ScorePattern.values()) {
            output.append('\n').append(pattern.getLabel()).append(": ")
                    .append(score.getPoints(pattern));
        }
        return output.toString();
    }

    private void spawnAndAttack(TickContext context) {
        if (!context.getWorld().isRunning()) return;
        long tick = context.getCurrentTick() + 1;
        deathsThisTick = 0;
        while (nextSpawn < sequence.spawns().size()
                && sequence.spawns().get(nextSpawn).spawnTick() <= tick) {
            DailyZombieSpawn spawn = sequence.spawns().get(nextSpawn++);
            ZombieSpec spec = ZombieSpec.fromDefinition(zombies.requireMandatory(spawn.type()));
            ZombieInstance zombie = new ZombieInstance(spec,
                    context.getWorld().getColumns() - 0.01, spawn.row());
            context.getWorld().addZombie(zombie);
            spawnTicks.put(zombie, tick);
            context.emit("Scored-game zombie entered: " + spawn.type() + " row " + spawn.row() + ".");
        }
        attackWithPlants(context, tick);
    }

    private void attackWithPlants(TickContext context, long tick) {
        List<PlantInstance> livePlants = new ArrayList<>();
        for (var damageable : context.getWorld().getPlants()) {
            if (damageable instanceof PlantInstance plant && !plant.isDead() && plant.isActive()) {
                livePlants.add(plant);
            }
        }
        List<ZombieInstance> zombieInstances = context.getWorld().getZombieInstances();
        for (PlantInstance plant : livePlants) {
            long ready = nextAttack.getOrDefault(plant, 0L);
            if (tick < ready) continue;
            PlantDefinition definition = plants.require(plant.getType());
            int interval = Math.max(1, (int) Math.round(definition.getActionInterval() * TickContext.TICKS_PER_SECOND));
            nextAttack.put(plant, tick + interval);
            int damage = Math.max(0, definition.getDamage());
            if (damage <= 0) continue;

            // Fire a real projectile per row instead of applying damage instantly;
            // advanceProjectiles() resolves the hit once it actually arrives.
            boolean firedAny = false;
            for (int row : rowsFor(plant)) {
                if (nearestZombieAhead(plant, row, zombieInstances) == null) continue;
                firedAny = true;
                double muzzleX = plant.getTileX() + 1.0;
                context.getWorld().addProjectile(new ScoredProjectile(
                        plant.getType(), row, muzzleX, PROJECTILE_SPEED_TILES_PER_SECOND, damage));
            }
            if (firedAny) {
                plant.markAttacked(); // NEW — only fires when there's actually a target, matching real behavior
            }
        }
    }

    private List<Integer> rowsFor(PlantInstance plant) {
        List<Integer> rows = new ArrayList<>();
        rows.add(plant.getTileY());
        if (plant.getType() == PlantType.THREEPEATER) {
            if (plant.getTileY() > 0) rows.add(plant.getTileY() - 1);
            if (plant.getTileY() < 4) rows.add(plant.getTileY() + 1);
        }
        return rows;
    }

    private ZombieInstance nearestZombieAhead(PlantInstance plant, int row, List<ZombieInstance> candidates) {
        ZombieInstance nearest = null;
        for (ZombieInstance zombie : candidates) {
            if (zombie.isDead() || zombie.getRow() != row || zombie.getX() < plant.getTileX()) continue;
            if (nearest == null || zombie.getX() < nearest.getX()) nearest = zombie;
        }
        return nearest;
    }

    /**
     * Advances every in-flight projectile and resolves it against the first
     * zombie it reaches in its row — not a locked target, so a projectile whose
     * original target died to something else will simply hit whatever's next
     * in the lane, or fly off-board and disappear if the lane is now empty.
     */
    private void advanceProjectiles(TickContext context) {
        double deltaSeconds = 1.0 / TickContext.TICKS_PER_SECOND;
        List<ScoredProjectile> projectiles = context.getWorld().getProjectiles();
        List<ZombieInstance> zombieInstances = context.getWorld().getZombieInstances();
        long tick = context.getCurrentTick() + 1;

        for (ScoredProjectile projectile : projectiles) {
            if (!projectile.isActive()) continue;
            projectile.advance(deltaSeconds);

            ZombieInstance hit = firstZombieReached(projectile, zombieInstances);
            if (hit != null) {
                hit.takeDamage(projectile.getDamage());
                projectile.deactivate();
                if (hit.isDead()) {
                    scoreDeath(hit, tick);
                    score.recordProjectileKillCount(1);
                }
                continue;
            }
            if (projectile.getX() > context.getWorld().getColumns()) {
                projectile.deactivate();
            }
        }
        projectiles.removeIf(p -> !p.isActive());
    }

    private ZombieInstance firstZombieReached(ScoredProjectile projectile, List<ZombieInstance> candidates) {
        ZombieInstance nearest = null;
        for (ZombieInstance zombie : candidates) {
            if (zombie.isDead() || zombie.getRow() != projectile.getRow()) continue;
            if (zombie.getX() > projectile.getX()) continue; // not reached yet
            if (nearest == null || zombie.getX() < nearest.getX()) nearest = zombie;
        }
        return nearest;
    }

    private List<ZombieInstance> targetsFor(PlantInstance plant, List<ZombieInstance> candidates) {
        List<Integer> rows = new ArrayList<>();
        rows.add(plant.getTileY());
        if (plant.getType() == PlantType.THREEPEATER) {
            if (plant.getTileY() > 0) rows.add(plant.getTileY() - 1);
            if (plant.getTileY() < 4) rows.add(plant.getTileY() + 1);
        }
        List<ZombieInstance> result = new ArrayList<>();
        for (int row : rows) {
            ZombieInstance nearest = null;
            for (ZombieInstance zombie : candidates) {
                if (zombie.isDead() || zombie.getRow() != row || zombie.getX() < plant.getTileX()) continue;
                if (nearest == null || zombie.getX() < nearest.getX()) nearest = zombie;
            }
            if (nearest != null) result.add(nearest);
        }
        return result;
    }

    private void scoreAndEvaluate(TickContext context) {
        long tick = context.getCurrentTick() + 1;
        for (ZombieInstance zombie : new ArrayList<>(spawnTicks.keySet())) {
            if (zombie.isDead() && !scoredDeaths.containsKey(zombie)) {
                scoreDeath(zombie, tick);
            }
        }
        score.recordSimultaneousKillCount(deathsThisTick);
        if (context.getWorld().getOutcome() == GameOutcome.LOST) {
            state = State.LOST;
            finalizeScore(GameOutcome.LOST);
            return;
        }
        if (nextSpawn >= sequence.spawns().size()
                && context.getWorld().getZombieInstances().isEmpty()) {
            context.getWorld().setOutcome(GameOutcome.WON);
            state = State.WON;
            finalizeScore(GameOutcome.WON);
            context.emit("Scored game complete; final Mew Point: " + score.total());
        }
    }

    private void scoreDeath(ZombieInstance zombie, long tick) {
        if (scoredDeaths.put(zombie, Boolean.TRUE) != null) return;
        score.recordQuickKill(spawnTicks.getOrDefault(zombie, tick), tick);
        deathsThisTick++;
    }

    private void updateStateFromWorld() {
        GameOutcome outcome = simulation.getWorld().getOutcome();
        if (outcome == GameOutcome.WON) state = State.WON;
        else if (outcome == GameOutcome.LOST && state != State.FORFEITED) state = State.LOST;
    }

    private void finalizeScore(GameOutcome outcome) {
        boolean mowerUsed = false;
        for (int row = 0; row < simulation.getWorld().getRows(); row++) {
            mowerUsed |= simulation.getWorld().isLawnMowerUsed(row);
        }
        score.finalizeScore(outcome, simulation.getSunAmount(),
                simulation.getWorld().getPlantLossCount(), mowerUsed);
    }

    private PlantSelection selectionFor(User user) {
        user.applyDefaults();
        PlantSelection result = new PlantSelection();
        for (PlantDefinition definition : plants.findMandatory()) {
            if (user.getCollection().hasPlant(definition.getType())) {
                result.add(definition.getType());
                if (result.size() == 8) break;
            }
        }
        if (result.isEmpty()) {
            result.add(PlantType.PEASHOOTER);
        }
        return result;
    }

    private Result<String> failure(String message) {
        Result<String> result = new Result<>();
        result.appendToMessage(message);
        return result;
    }
}
