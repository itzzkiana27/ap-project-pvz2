package model.scored;

import controller.MiniGameBoardController;
import model.GameEngine;
import model.Result;
import model.enums.DamageType;
import model.enums.PlantType;
import model.inGame.PlantSelection;
import model.inGame.plant.PlantDefinition;
import model.inGame.plant.PlantRegistry;
import model.inGame.zombie.ZombieEffectType;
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
import java.util.*;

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
    private static final int COMBAT_MIRROR_HEALTH = 1_000_000_000;
    private static final double COMBAT_EFFECT_SYNC_SECONDS = 0.2;
    private boolean[] previousMowerUsed;
    private final Map<Integer, List<ZombieInstance>> preMowerRowZombies = new HashMap<>();

    private final GameEngine combatEngine = new GameEngine();

    private final Map<Long, model.inGame.zombie.Zombie> combatZombies = new IdentityHashMap<>();
    private final Map<Long, Integer> combatZombieHealthBefore = new HashMap<>();
    // Mirrors GameplayScreen/ScoredGameBoardScreen's MINT_TYPES set.
    private static final Set<PlantType> MINT_TYPES = Set.of(
            PlantType.ENLIGHTEN_MINT, PlantType.APPEASE_MINT, PlantType.ARMA_MINT,
            PlantType.BOMBARD_MINT, PlantType.ENFORCE_MINT, PlantType.REINFORCE_MINT,
            PlantType.ENCHANT_MINT);

    // Mirrors MintBehavior's own private constants — kept in sync manually since
// MintBehavior doesn't expose them.
    private static final double MINT_INTRO_SECONDS = 0.5;
    private static final double MINT_OUTRO_SECONDS = 0.5;

    // Real Plant per board slot, keyed "x,y" the same way PlantInstance reports tileX/tileY.
    private final Map<String, model.inGame.plant.Plant> combatPlants = new LinkedHashMap<>();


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

    /** Exposes the real combat engine so the board screen can render its
     * projectiles/impacts with the same ProjectileActorManager Adventure uses. */
    public GameEngine getCombatEngine() {
        return combatEngine;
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
        simulation.register(this::snapshotBeforeMower);
        simulation.register(new ZombieCombatSystem());
        simulation.register(this::scoreMowerKills);
        simulation.register(this::advanceProjectiles);
        simulation.register(this::tickCombatEngine);   // NEW — real Adventure-parity combat
        simulation.register(this::expireInstantProducers);
        simulation.register(this::scoreAndEvaluate);
        state = State.RUNNING;
        result.setStatus(true);
        result.setData(date.toString());
        result.appendToMessage("started daily scored game for " + date
                + "; selected plants: " + selection.getChosen());
        return result;
    }

    private void snapshotBeforeMower(TickContext context) {
        SimulationWorld world = context.getWorld();
        if (!world.isRunning()) {
            return;
        }
        if (previousMowerUsed == null) {
            previousMowerUsed = new boolean[world.getRows()];
        }
        preMowerRowZombies.clear();
        for (ZombieInstance zombie : world.getZombieInstances()) {
            if (zombie.isDead() || zombie.isBoss() || world.isLawnMowerUsed(zombie.getRow())) {
                continue;
            }
            preMowerRowZombies
                    .computeIfAbsent(zombie.getRow(), row -> new ArrayList<>())
                    .add(zombie);
        }
    }

    private void scoreMowerKills(TickContext context) {
        SimulationWorld world = context.getWorld();
        if (previousMowerUsed == null) {
            return;
        }
        long tick = context.getCurrentTick() + 1;
        for (int row = 0; row < world.getRows(); row++) {
            boolean usedNow = world.isLawnMowerUsed(row);
            if (usedNow && !previousMowerUsed[row]) {
                List<ZombieInstance> mowed = preMowerRowZombies.get(row);
                if (mowed != null) {
                    for (ZombieInstance zombie : mowed) {
                        scoreDeath(zombie, tick);
                    }
                }
            }
            previousMowerUsed[row] = usedNow;
        }
    }

    private void advancePlantAges(TickContext context) {
        double deltaSeconds = 1.0 / TickContext.TICKS_PER_SECOND;
        for (var damageable : context.getWorld().getPlants()) {
            if (damageable instanceof PlantInstance plant) {
                plant.advanceAge(deltaSeconds);
            }
        }
    }
    private void tickCombatEngine(TickContext context) {
        long tick = context.getCurrentTick() + 1;

        Set<Long> liveIds = new HashSet<>();
        for (ZombieInstance zi : context.getWorld().getZombieInstances()) {
            liveIds.add(zi.getId());
        }
        for (var it = combatZombies.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            Long zombieId = entry.getKey();
            model.inGame.zombie.Zombie mirror = entry.getValue();
            if (!liveIds.contains(zombieId)) {
                combatEngine.removeZombie(mirror);
                it.remove();
                combatZombieHealthBefore.remove(zombieId);
            }
        }

        for (var it = combatPlants.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            String[] coords = entry.getKey().split(",");
            int x = Integer.parseInt(coords[0]);
            int y = Integer.parseInt(coords[1]);
            var tile = context.getWorld().getBoard().tileAt(x, y);
            PlantInstance current = tile == null ? null
                    : (tile.getStackedPlant() != null ? tile.getStackedPlant() : tile.getSupportPlant());
            if (current == null || current.isDead()) {
                combatEngine.destroyPlant(entry.getValue(), "removed");
                it.remove();
            }
        }

        // Steps 2–4 unchanged — no entry-object access after mutation there.
        for (ZombieInstance zi : context.getWorld().getZombieInstances()) {
            model.inGame.zombie.Zombie mirror = combatZombies.get(zi.getId());
            if (mirror == null) {
                continue;
            }
            mirror.setX(zi.getX());
            if (mirror.getRow() != zi.getRow()) {
                mirror.moveToRow(zi.getRow());
            }
            combatZombieHealthBefore.put(zi.getId(), mirror.getHealth());
            // NEW — clear stale attribution so a kill this tick only groups with
            // an attack that actually landed *this* tick, never a leftover id
            // from an earlier tick (would otherwise wrongly merge an old melee/
            // AoE kill with an unrelated new one sharing a recycled null state).
            mirror.markKillerAttackId(null);
        }

        combatEngine.tick(1.0 / TickContext.TICKS_PER_SECOND);

        for (Map.Entry<String, model.inGame.plant.Plant> entry : combatPlants.entrySet()) {
            model.inGame.plant.Plant realPlant = entry.getValue();
            String[] coords = entry.getKey().split(",");
            int x = Integer.parseInt(coords[0]);
            int y = Integer.parseInt(coords[1]);
            var tile = context.getWorld().getBoard().tileAt(x, y);
            if (tile == null) {
                continue;
            }
            PlantInstance target = tile.getStackedPlant() != null
                    ? tile.getStackedPlant() : tile.getSupportPlant();
            if (target == null) {
                continue;
            }

            if (!realPlant.isDead() && realPlant.isAttackingWithin(1e-6)) {
                target.markAttacked();
            }

            if (MINT_TYPES.contains(realPlant.getEffectiveType())) {
                target.putState("MINT_CLIP", realPlant.getState("MINT_CLIP", String.class, "intro"));
            }
        }

        // FIXED — groups same-tick kills by the attacking event's own id
        // (Projectile.id for shots, a per-call attack id for damageArea/
        // damageLane/manual AoE loops — see Zombie.markKillerAttackId), instead
        // of the old flat per-tick counter that double-paid alongside
        // recordSimultaneousKillCount(...) whenever 2+ unrelated attacks
        // happened to kill on the same tick.
        Map<Integer, Integer> killsBySource = new HashMap<>();

        for (ZombieInstance zi : context.getWorld().getZombieInstances()) {
            if (zi.isDead()) {
                continue;
            }
            model.inGame.zombie.Zombie mirror = combatZombies.get(zi.getId());
            Integer before = combatZombieHealthBefore.get(zi.getId());
            if (mirror == null || before == null) {
                continue;
            }

            int dealt = before - mirror.getHealth();
            if (dealt > 0) {
                zi.takeDamage(dealt);
                if (zi.isDead()) {
                    scoreDeath(zi, tick);
                    Integer source = mirror.getLastKillerAttackId();
                    if (source != null) {
                        killsBySource.merge(source, 1, Integer::sum);
                    }
                }
            }

            if (mirror.isFrozen()) {
                zi.applyEffect(ZombieEffectType.FROZEN, COMBAT_EFFECT_SYNC_SECONDS, 0);
            } else if (mirror.isSlowed()) {
                zi.applyEffect(ZombieEffectType.CHILLED, COMBAT_EFFECT_SYNC_SECONDS, 0);
            }
        }

        for (int killedByOneSource : killsBySource.values()) {
            if (killedByOneSource > 1) {
                score.recordProjectileKillCount(killedByOneSource);
            }
        }
    }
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

            // Mirror the removal into the real combat engine too, or the real
            // Plant keeps existing (and attacking) on a tile that looks empty
            // on screen and in PlantInstance/board bookkeeping.
            removeCombatPlant(plant.getTileX(), plant.getTileY());
        }
    }

    /**
     * Call this from wherever plucking actually happens (ScoredGameController
     * or whatever wraps MiniGameBoardController.pluckPlant) so the mirrored
     * real Plant is removed from combatEngine too. Not yet wired: the pluck
     * code path wasn't available when this method was added, so plucked
     * plants currently keep existing (and attacking) inside combatEngine until
     * this is called.
     */
    public void notifyPlantRemoved(int x, int y) {
        removeCombatPlant(x, y);
    }

    private void removeCombatPlant(int x, int y) {
        model.inGame.plant.Plant realPlant = combatPlants.remove(x + "," + y);
        if (realPlant != null) {
            combatEngine.destroyPlant(realPlant, "removed");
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
        Result<String> result = board.plantPlant(type, x, y);
        if (result.getStatus()) {
            try {
                // PlantInstance reports tileX=column=x, tileY=row=y;
                // model.Position is (row, column) — so (y, x) here.
                model.Position position = new model.Position(y, x);
                model.inGame.plant.Plant realPlant = combatEngine.plant(type, 1, position, false, false);
                combatPlants.put(x + "," + y, realPlant);

                // NEW — nothing previously scheduled a mint's PlantInstance for
                // removal, so it lingered on the board forever after its real
                // Plant counterpart finished intro->loop->outro and expired.
                // MintBehavior.onPlant() has already run synchronously inside
                // combatEngine.plant() above and set MINT_BOOST_DURATION on
                // realPlant, so its total lifespan is known now.
                if (MINT_TYPES.contains(type)) {
                    var tile = simulation.getWorld().getBoard().tileAt(x, y);
                    PlantInstance target = tile == null ? null
                            : (tile.getStackedPlant() != null
                               ? tile.getStackedPlant() : tile.getSupportPlant());
                    if (target != null) {
                        double boostDuration = realPlant.getState(
                                "MINT_BOOST_DURATION", Double.class, 5.0);
                        double totalLifespan =
                                MINT_INTRO_SECONDS + boostDuration + MINT_OUTRO_SECONDS;
                        target.scheduleExpireAt(target.getAgeSeconds() + totalLifespan);
                    }
                }
            } catch (RuntimeException ignored) {
                // The real GameEngine's placement rules (GameMap terrain/stacking)
                // aren't confirmed identical to MiniGameBoardController's. If they
                // disagree on this tile, the plant still exists for sun/display via
                // PlantInstance, but has no real combat behavior this session —
                // it will render but never attack. This is a known open risk until
                // GameMap's placement logic is checked against MiniGameBoardController's.
            }
        }
        return result;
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

            // Mirror as a passive combat target only — the legacy Zombie
            // constructor builds a CompositeZombieBehavior-less zombie with no
            // movement/eating of its own (see Zombie's own doc comment on
            // that constructor), so ZombieInstance stays the sole authority
            // on position/eating/death. Health is set huge; we only ever read
            // the per-tick HP delta, never let this mirror actually die.
            model.inGame.zombie.Zombie realZombie = new model.inGame.zombie.Zombie(
                    spawn.type().name(), spawn.row(), zombie.getX(), COMBAT_MIRROR_HEALTH, 0, false);
            combatEngine.addZombie(realZombie);
            combatZombies.put(zombie.getId(), realZombie);

            spawnTicks.put(zombie, tick);
            context.emit("Scored-game zombie entered: " + spawn.type() + " row " + spawn.row() + ".");
        }
        attackWithPlants(context, tick);
    }

    /**
     * DISABLED — plant-attack damage is now applied exclusively by the real
     * combatEngine (see tickCombatEngine). This method is left in place
     * (per instruction not to delete anything) but intentionally no longer
     * spawns ScoredProjectiles or calls markAttacked, since doing both this
     * and the real engine would deal damage to zombies twice per attack.
     */
    private void attackWithPlants(TickContext context, long tick) {
        // no-op — see combatEngine / tickCombatEngine, which now owns all
        // plant-attack damage with full Adventure-parity behavior.
        return;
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
     * Left in place but now inert: attackWithPlants() no longer adds anything
     * to context.getWorld().getProjectiles(), so this loop has nothing to do.
     * Not deleted per instruction; safe to leave registered.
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
        // Scoring for real-combat kills now happens directly in
        // tickCombatEngine (step 4), the moment ZombieInstance.takeDamage(...)
        // kills it — the old dead-mirror sync loop that used to live here has
        // been removed since the passive mirror no longer dies in the normal
        // case (COMBAT_MIRROR_HEALTH), so mirror.isDead() would never fire.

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