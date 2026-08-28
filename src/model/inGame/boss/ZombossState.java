package model.inGame.boss;

import model.GameEngine;
import model.Position;
import model.Tile;
import model.config.GameWorld;
import model.enums.ObstacleType;
import model.enums.PlantTag;
import model.enums.ZombieType;
import model.inGame.GameOutcome;
import model.inGame.plant.Plant;
import model.inGame.zombie.Zombie;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Shared Phase-2 Zomboss battle state.
 *
 * <p>The boss owns one health pool but exposes two lane hitboxes so plants in
 * either occupied row can target the same boss. Health is split into three
 * equal phases; crossing either phase boundary forces a short stun and caps the
 * triggering hit at that boundary so a single giant projectile cannot skip a
 * phase.</p>
 *
 * <p>The Ancient Egypt boss also owns the two attacks required by the Phase-2
 * document: a targeted missile that destroys the target plant and creates two
 * graves, and a two-row forward charge that wipes plants in both occupied
 * rows before the boss returns to the right side.</p>
 */
public final class ZombossState {
    public enum EgyptAttack {
        NONE,
        MISSILE,
        CHARGE
    }

    public enum DarkAttack {
        NONE,
        FIREBALL_VOLLEY,
        ROW_INFERNO
    }

    /** Frostbite mammoth's three Phase-2 special attacks. */
    public enum FrostAttack {
        NONE,
        ICE_MISSILE,
        ICY_WIND,
        FROZEN_COLUMN
    }

    /** Big Wave Beach shark boss attacks required by the Phase-2 document. */
    public enum BeachAttack {
        NONE,
        BABY_SHARKS,
        TURBINE
    }

    public static final int MAX_HEALTH = 30_000;
    public static final double STUN_SECONDS = 3.0;

    private static final double MOVE_INTERVAL_SECONDS = 10.0;
    private static final double SPAWN_INTERVAL_SECONDS = 6.5;
    private static final double BOSS_X = 8.30;

    // Ancient Egypt attack timing is presentation-friendly but intentionally
    // model-owned so the view and gameplay effect stay synchronized.
    private static final double EGYPT_ATTACK_INTERVAL_SECONDS = 6.0;
    private static final double EGYPT_MISSILE_IMPACT_SECONDS = 0.92;
    private static final double EGYPT_MISSILE_DURATION_SECONDS = 1.48;
    private static final double EGYPT_CHARGE_IMPACT_SECONDS = 1.00;
    private static final double EGYPT_CHARGE_DURATION_SECONDS = 2.05;

    // Dark Ages dragon attacks. Burning cells remain unavailable for planting
    // for the full four seconds required by the Phase-2 specification.
    public static final double DARK_BURN_SECONDS = 4.0;
    private static final double DARK_ATTACK_INTERVAL_SECONDS = 6.4;
    private static final double DARK_FIREBALL_IMPACT_SECONDS = 1.12;
    private static final double DARK_FIREBALL_DURATION_SECONDS = 1.82;
    private static final double DARK_ROW_INFERNO_IMPACT_SECONDS = 0.86;
    private static final double DARK_ROW_INFERNO_DURATION_SECONDS = 2.18;

    // Frostbite mammoth is stationary and never uses the common minion spawner.
    // Instead it cycles through the three chapter-specific attacks required by
    // the Phase-2 document.
    private static final double FROST_ATTACK_INTERVAL_SECONDS = 6.2;
    private static final double FROST_MISSILE_IMPACT_SECONDS = 0.98;
    private static final double FROST_MISSILE_DURATION_SECONDS = 1.55;
    private static final double FROST_WIND_IMPACT_SECONDS = 0.78;
    private static final double FROST_WIND_DURATION_SECONDS = 1.72;
    private static final double FROST_COLUMN_IMPACT_SECONDS = 0.92;
    private static final double FROST_COLUMN_DURATION_SECONDS = 1.72;
    private static final int FROST_ZOMBIE_ICE_HEALTH = 600;

    // Big Wave Beach: the original boss uses a roughly four-second suction
    // window.  Sharks are resolved only after their emerge/lunge presentation
    // has had time to reach the target water cells.
    private static final double BEACH_ATTACK_INTERVAL_SECONDS = 6.4;
    private static final double BEACH_SHARK_IMPACT_SECONDS = 1.12;
    private static final double BEACH_SHARK_DURATION_SECONDS = 1.90;
    public static final double BEACH_TURBINE_DURATION_SECONDS = 4.0;
    private static final double BEACH_TURBINE_PULL_SPEED = 2.15; // board columns / second
    private static final double BEACH_MOUTH_X = 7.86;

    private final GameWorld world;
    private final List<ZombossHitboxZombie> hitboxes = new ArrayList<>(2);
    private int health = MAX_HEALTH;
    private int topRow;
    private double stunRemaining;
    private double moveTimer;
    private double spawnTimer;
    private int stunSequence;
    private int rowMoveSequence;
    private int spawnSequence;
    private boolean phaseBreakPending;
    private boolean stunEndedPending;

    private double egyptAttackTimer;
    private EgyptAttack egyptAttack = EgyptAttack.NONE;
    private double egyptAttackElapsed;
    private boolean egyptAttackResolved;
    private boolean egyptNextAttackIsCharge;
    private int egyptMissileSequence;
    private int egyptChargeSequence;
    private int egyptTargetRow = -1;
    private int egyptTargetColumn = -1;

    private double darkAttackTimer;
    private DarkAttack darkAttack = DarkAttack.NONE;
    private double darkAttackElapsed;
    private boolean darkAttackResolved;
    private boolean darkNextAttackIsRowInferno;
    private int darkFireballSequence;
    private int darkRowInfernoSequence;
    private final List<Position> darkFireballTargets = new ArrayList<>();
    private final double[][] darkBurnRemaining = new double[5][9];

    private double frostAttackTimer;
    private FrostAttack frostAttack = FrostAttack.NONE;
    private double frostAttackElapsed;
    private boolean frostAttackResolved;
    private int frostAttackCycle;
    private int frostMissileSequence;
    private int frostWindSequence;
    private int frostColumnSequence;
    private int frostTargetRow = -1;
    private int frostTargetColumn = -1;
    private int frostFrozenColumn = -1;
    private final List<Integer> frostWindRows = new ArrayList<>(2);

    private double beachAttackTimer;
    private BeachAttack beachAttack = BeachAttack.NONE;
    private double beachAttackElapsed;
    private boolean beachAttackResolved;
    private boolean beachNextAttackIsTurbine;
    private int beachSharkSequence;
    private int beachTurbineSequence;
    private final List<Position> beachSharkTargets = new ArrayList<>();

    public ZombossState(GameWorld world) {
        if (world == null) {
            throw new IllegalArgumentException("Zomboss world is required.");
        }
        this.world = world;
        // Mammoth stays fixed in the middle; the other bosses begin in rows 2-3.
        this.topRow = 1;
    }

    public GameWorld getWorld() {
        return world;
    }

    public int getHealth() {
        return health;
    }

    public int getMaxHealth() {
        return MAX_HEALTH;
    }

    public double getHealthRatio() {
        return health / (double) MAX_HEALTH;
    }

    /** 1, 2 or 3. */
    public int getPhase() {
        if (health > 20_000) return 1;
        if (health > 10_000) return 2;
        return 3;
    }

    public boolean isStunned() {
        return stunRemaining > 0.0 && !isDefeated();
    }

    public double getStunRemaining() {
        return Math.max(0.0, stunRemaining);
    }

    public boolean isDefeated() {
        return health <= 0;
    }

    public int getTopRow() {
        return topRow;
    }

    public int getBottomRow() {
        return topRow + 1;
    }

    public double getX() {
        return BOSS_X;
    }

    public int getStunSequence() {
        return stunSequence;
    }

    public int getRowMoveSequence() {
        return rowMoveSequence;
    }

    public int getSpawnSequence() {
        return spawnSequence;
    }

    public EgyptAttack getEgyptAttack() {
        return egyptAttack;
    }

    public double getEgyptAttackElapsed() {
        return egyptAttackElapsed;
    }

    public double getEgyptAttackDuration() {
        return switch (egyptAttack) {
            case MISSILE -> EGYPT_MISSILE_DURATION_SECONDS;
            case CHARGE -> EGYPT_CHARGE_DURATION_SECONDS;
            default -> 0.0;
        };
    }

    public int getEgyptMissileSequence() {
        return egyptMissileSequence;
    }

    public int getEgyptChargeSequence() {
        return egyptChargeSequence;
    }

    public int getEgyptTargetRow() {
        return egyptTargetRow;
    }

    public int getEgyptTargetColumn() {
        return egyptTargetColumn;
    }

    public DarkAttack getDarkAttack() {
        return darkAttack;
    }

    public double getDarkAttackElapsed() {
        return darkAttackElapsed;
    }

    public double getDarkAttackDuration() {
        return switch (darkAttack) {
            case FIREBALL_VOLLEY -> DARK_FIREBALL_DURATION_SECONDS;
            case ROW_INFERNO -> DARK_ROW_INFERNO_DURATION_SECONDS;
            default -> 0.0;
        };
    }

    public int getDarkFireballSequence() {
        return darkFireballSequence;
    }

    public int getDarkRowInfernoSequence() {
        return darkRowInfernoSequence;
    }

    public List<Position> getDarkFireballTargets() {
        return List.copyOf(darkFireballTargets);
    }

    public FrostAttack getFrostAttack() {
        return frostAttack;
    }

    public double getFrostAttackElapsed() {
        return frostAttackElapsed;
    }

    public double getFrostAttackDuration() {
        return switch (frostAttack) {
            case ICE_MISSILE -> FROST_MISSILE_DURATION_SECONDS;
            case ICY_WIND -> FROST_WIND_DURATION_SECONDS;
            case FROZEN_COLUMN -> FROST_COLUMN_DURATION_SECONDS;
            default -> 0.0;
        };
    }

    public int getFrostMissileSequence() {
        return frostMissileSequence;
    }

    public int getFrostWindSequence() {
        return frostWindSequence;
    }

    public int getFrostColumnSequence() {
        return frostColumnSequence;
    }

    public int getFrostTargetRow() {
        return frostTargetRow;
    }

    public int getFrostTargetColumn() {
        return frostTargetColumn;
    }

    public int getFrostFrozenColumn() {
        return frostFrozenColumn;
    }

    public List<Integer> getFrostWindRows() {
        return List.copyOf(frostWindRows);
    }

    public BeachAttack getBeachAttack() {
        return beachAttack;
    }

    public double getBeachAttackElapsed() {
        return beachAttackElapsed;
    }

    public double getBeachAttackDuration() {
        return switch (beachAttack) {
            case BABY_SHARKS -> BEACH_SHARK_DURATION_SECONDS;
            case TURBINE -> BEACH_TURBINE_DURATION_SECONDS;
            default -> 0.0;
        };
    }

    public int getBeachSharkSequence() {
        return beachSharkSequence;
    }

    public int getBeachTurbineSequence() {
        return beachTurbineSequence;
    }

    public List<Position> getBeachSharkTargets() {
        return List.copyOf(beachSharkTargets);
    }

    /**
     * Visual pull fraction for a plant during the turbine.  Plants remain in
     * their logical tile until they reach the mouth so tile/layer invariants do
     * not get corrupted while the view still shows a continuous suction pull.
     */
    public double getBeachTurbinePlantPullFraction(Plant plant) {
        if (beachAttack != BeachAttack.TURBINE || plant == null
                || plant.isDead() || plant.getPosition() == null) {
            return 0.0;
        }
        int row = plant.getPosition().getRow();
        if (row < topRow || row > topRow + 1) {
            return 0.0;
        }
        double startX = plant.getPosition().getColumn() + 0.5;
        double distance = Math.max(0.05, BEACH_MOUTH_X - startX);
        return Math.max(0.0, Math.min(1.0,
                beachAttackElapsed * BEACH_TURBINE_PULL_SPEED / distance));
    }

    public boolean isCellBurning(Position position) {
        if (position == null) return false;
        int row = position.getRow();
        int column = position.getColumn();
        return row >= 0 && row < darkBurnRemaining.length
                && column >= 0 && column < darkBurnRemaining[row].length
                && darkBurnRemaining[row][column] > 0.0;
    }

    public double getDarkBurnRemaining(int row, int column) {
        if (row < 0 || row >= darkBurnRemaining.length
                || column < 0 || column >= darkBurnRemaining[row].length) {
            return 0.0;
        }
        return Math.max(0.0, darkBurnRemaining[row][column]);
    }

    /** Segment 0 is the first/left health third, segment 2 the last. */
    public double getSegmentFraction(int segment) {
        if (segment < 0 || segment > 2) return 0.0;
        int segmentSize = MAX_HEALTH / 3;
        int low = segmentSize * (2 - segment);
        int high = low + segmentSize;
        if (health <= low) return 0.0;
        if (health >= high) return 1.0;
        return (health - low) / (double) segmentSize;
    }

    public void attachHitboxes(List<ZombossHitboxZombie> proxies) {
        hitboxes.clear();
        if (proxies != null) {
            hitboxes.addAll(proxies);
        }
        syncHitboxRows();
    }

    /**
     * Applies boss damage and returns the amount actually accepted.
     * Ordinary freeze/stun/butter effects are intentionally handled by the
     * hitbox as immunities; phase transitions are the only boss stun source.
     */
    public int damage(int amount) {
        if (amount <= 0 || isDefeated() || isStunned()) {
            return 0;
        }
        int lowerBoundary = switch (getPhase()) {
            case 1 -> 20_000;
            case 2 -> 10_000;
            default -> 0;
        };
        int accepted = Math.min(amount, health - lowerBoundary);
        if (accepted <= 0) {
            return 0;
        }
        health -= accepted;
        if (health == lowerBoundary && lowerBoundary > 0) {
            stunRemaining = STUN_SECONDS;
            stunSequence++;
            phaseBreakPending = true;
            moveTimer = 0.0;
            spawnTimer = 0.0;
            cancelEgyptAttack();
            cancelDarkAttack();
            cancelFrostAttack();
            cancelBeachAttack();
        }
        return accepted;
    }

    public void tick(GameEngine engine, double deltaSeconds) {
        if (engine == null || deltaSeconds <= 0.0) return;

        // Burning ground is battlefield state, not an active boss animation.
        // It therefore keeps expiring even while the dragon is stunned.
        if (world == GameWorld.DARK_AGES) {
            tickDarkBurning(deltaSeconds);
        }

        if (isDefeated()) {
            if (engine.getOutcome() == GameOutcome.RUNNING) {
                engine.recordEvent("Zomboss has been defeated!");
                engine.setOutcome(GameOutcome.WON);
            }
            return;
        }

        if (phaseBreakPending) {
            phaseBreakPending = false;
            engine.recordEvent("Zomboss phase broken - boss stunned!");
        }

        if (stunRemaining > 0.0) {
            double before = stunRemaining;
            stunRemaining = Math.max(0.0, stunRemaining - deltaSeconds);
            if (before > 0.0 && stunRemaining <= 0.0) {
                stunEndedPending = true;
            }
            return;
        }
        if (stunEndedPending) {
            stunEndedPending = false;
            engine.recordEvent("Zomboss recovered and entered phase " + getPhase() + ".");
        }

        if (world == GameWorld.ANCIENT_EGYPT) {
            if (egyptAttack != EgyptAttack.NONE) {
                tickEgyptAttack(engine, deltaSeconds);
                return;
            }
            egyptAttackTimer += deltaSeconds;
            if (egyptAttackTimer >= EGYPT_ATTACK_INTERVAL_SECONDS) {
                egyptAttackTimer -= EGYPT_ATTACK_INTERVAL_SECONDS;
                startEgyptAttack(engine);
                return;
            }
        }

        if (world == GameWorld.DARK_AGES) {
            if (darkAttack != DarkAttack.NONE) {
                tickDarkAttack(engine, deltaSeconds);
                return;
            }
            darkAttackTimer += deltaSeconds;
            if (darkAttackTimer >= DARK_ATTACK_INTERVAL_SECONDS) {
                darkAttackTimer -= DARK_ATTACK_INTERVAL_SECONDS;
                startDarkAttack(engine);
                return;
            }
        }

        if (world == GameWorld.FROSTBITE_CAVES) {
            if (frostAttack != FrostAttack.NONE) {
                tickFrostAttack(engine, deltaSeconds);
                return;
            }
            frostAttackTimer += deltaSeconds;
            if (frostAttackTimer >= FROST_ATTACK_INTERVAL_SECONDS) {
                frostAttackTimer -= FROST_ATTACK_INTERVAL_SECONDS;
                startFrostAttack(engine);
            }
            return;
        }

        if (world == GameWorld.BIG_WAVE_BEACH) {
            if (beachAttack != BeachAttack.NONE) {
                tickBeachAttack(engine, deltaSeconds);
                return;
            }
            beachAttackTimer += deltaSeconds;
            if (beachAttackTimer >= BEACH_ATTACK_INTERVAL_SECONDS) {
                beachAttackTimer -= BEACH_ATTACK_INTERVAL_SECONDS;
                startBeachAttack(engine);
                return;
            }
        }

        // The Frostbite mammoth is the documented exception: no minion spawn
        // and no lane changes. Other bosses reuse these common mechanics.
        if (world != GameWorld.FROSTBITE_CAVES) {
            moveTimer += deltaSeconds;
            spawnTimer += deltaSeconds;
            if (moveTimer >= MOVE_INTERVAL_SECONDS) {
                moveTimer -= MOVE_INTERVAL_SECONDS;
                chooseNewRows(engine.getRandom(), engine);
            }
            if (spawnTimer >= SPAWN_INTERVAL_SECONDS) {
                spawnTimer -= SPAWN_INTERVAL_SECONDS;
                spawnMinions(engine);
            }
        }
    }

    private void startEgyptAttack(GameEngine engine) {
        egyptAttackElapsed = 0.0;
        egyptAttackResolved = false;
        if (egyptNextAttackIsCharge) {
            egyptAttack = EgyptAttack.CHARGE;
            egyptChargeSequence++;
            engine.recordEvent("Egypt Zomboss is charging rows " + (topRow + 1)
                    + " and " + (topRow + 2) + "!");
        } else {
            egyptAttack = EgyptAttack.MISSILE;
            egyptTargetRow = engine.getRandom().nextInt(engine.getGameMap().getRows());
            egyptTargetColumn = engine.getRandom().nextInt(engine.getGameMap().getColumns());
            egyptMissileSequence++;
            engine.recordEvent("Egypt Zomboss launched a missile at cell ("
                    + (egyptTargetColumn + 1) + ", " + (egyptTargetRow + 1) + ").");
        }
        egyptNextAttackIsCharge = !egyptNextAttackIsCharge;
    }

    private void tickEgyptAttack(GameEngine engine, double deltaSeconds) {
        egyptAttackElapsed += deltaSeconds;
        if (egyptAttack == EgyptAttack.MISSILE) {
            if (!egyptAttackResolved && egyptAttackElapsed >= EGYPT_MISSILE_IMPACT_SECONDS) {
                egyptAttackResolved = true;
                resolveEgyptMissile(engine);
            }
            if (egyptAttackElapsed >= EGYPT_MISSILE_DURATION_SECONDS) {
                finishEgyptAttack();
            }
            return;
        }

        if (egyptAttack == EgyptAttack.CHARGE) {
            if (!egyptAttackResolved && egyptAttackElapsed >= EGYPT_CHARGE_IMPACT_SECONDS) {
                egyptAttackResolved = true;
                resolveEgyptCharge(engine);
            }
            if (egyptAttackElapsed >= EGYPT_CHARGE_DURATION_SECONDS) {
                finishEgyptAttack();
            }
        }
    }

    private void resolveEgyptMissile(GameEngine engine) {
        if (egyptTargetRow < 0 || egyptTargetColumn < 0) {
            return;
        }
        Position target = new Position(egyptTargetRow, egyptTargetColumn);
        Tile tile = engine.getGameMap().getTile(target);
        for (Plant plant : new ArrayList<>(tile.getPlants())) {
            engine.destroyPlant(plant, "was destroyed by Zomboss's missile.");
        }
        int graves = createEgyptGraves(engine, 2);
        engine.recordEvent("Egypt Zomboss missile impacted cell ("
                + (egyptTargetColumn + 1) + ", " + (egyptTargetRow + 1)
                + ") and created " + graves + " grave" + (graves == 1 ? "" : "s") + ".");
    }

    private int createEgyptGraves(GameEngine engine, int requested) {
        List<Position> valid = new ArrayList<>();
        for (int row = 0; row < engine.getGameMap().getRows(); row++) {
            for (int column = 0; column < engine.getGameMap().getColumns(); column++) {
                Position position = new Position(row, column);
                Tile tile = engine.getGameMap().getTile(position);
                if (!tile.hasAnyPlant() && tile.getObstacle() == ObstacleType.NONE) {
                    valid.add(position);
                }
            }
        }

        int created = 0;
        while (created < requested && !valid.isEmpty()) {
            Position position = valid.remove(engine.getRandom().nextInt(valid.size()));
            engine.placeObstacle(position, ObstacleType.GRAVE, 700, "");
            created++;
        }
        return created;
    }

    private void resolveEgyptCharge(GameEngine engine) {
        int destroyed = 0;
        for (int row = topRow; row <= topRow + 1; row++) {
            for (int column = 0; column < engine.getGameMap().getColumns(); column++) {
                Tile tile = engine.getGameMap().getTile(row, column);
                for (Plant plant : new ArrayList<>(tile.getPlants())) {
                    engine.destroyPlant(plant, "was crushed by Zomboss's charge.");
                    destroyed++;
                }
            }
        }
        engine.recordEvent("Egypt Zomboss charge cleared rows " + (topRow + 1)
                + " and " + (topRow + 2) + " (" + destroyed + " plant"
                + (destroyed == 1 ? "" : "s") + ").");
    }

    private void finishEgyptAttack() {
        egyptAttack = EgyptAttack.NONE;
        egyptAttackElapsed = 0.0;
        egyptAttackResolved = false;
    }

    private void cancelEgyptAttack() {
        egyptAttack = EgyptAttack.NONE;
        egyptAttackElapsed = 0.0;
        egyptAttackResolved = false;
        egyptAttackTimer = 0.0;
    }


    private void startDarkAttack(GameEngine engine) {
        darkAttackElapsed = 0.0;
        darkAttackResolved = false;
        darkFireballTargets.clear();

        if (darkNextAttackIsRowInferno) {
            darkAttack = DarkAttack.ROW_INFERNO;
            darkRowInfernoSequence++;
            engine.recordEvent("Dark Ages Zomboss is igniting rows " + (topRow + 1)
                    + " and " + (topRow + 2) + "!");
        } else {
            darkAttack = DarkAttack.FIREBALL_VOLLEY;
            int targetCount = Math.min(5, 2 + getPhase());
            chooseDarkFireballTargets(engine, targetCount);
            darkFireballSequence++;
            engine.recordEvent("Dark Ages Zomboss launched " + darkFireballTargets.size()
                    + " fireball" + (darkFireballTargets.size() == 1 ? "" : "s") + "!");
        }
        darkNextAttackIsRowInferno = !darkNextAttackIsRowInferno;
    }

    private void chooseDarkFireballTargets(GameEngine engine, int requested) {
        List<Position> candidates = new ArrayList<>();
        for (int row = 0; row < engine.getGameMap().getRows(); row++) {
            for (int column = 0; column < engine.getGameMap().getColumns(); column++) {
                candidates.add(new Position(row, column));
            }
        }
        while (darkFireballTargets.size() < requested && !candidates.isEmpty()) {
            darkFireballTargets.add(candidates.remove(
                    engine.getRandom().nextInt(candidates.size())));
        }
    }

    private void tickDarkAttack(GameEngine engine, double deltaSeconds) {
        darkAttackElapsed += deltaSeconds;
        if (darkAttack == DarkAttack.FIREBALL_VOLLEY) {
            if (!darkAttackResolved && darkAttackElapsed >= DARK_FIREBALL_IMPACT_SECONDS) {
                darkAttackResolved = true;
                resolveDarkFireballVolley(engine);
            }
            if (darkAttackElapsed >= DARK_FIREBALL_DURATION_SECONDS) {
                finishDarkAttack();
            }
            return;
        }

        if (darkAttack == DarkAttack.ROW_INFERNO) {
            if (!darkAttackResolved && darkAttackElapsed >= DARK_ROW_INFERNO_IMPACT_SECONDS) {
                darkAttackResolved = true;
                resolveDarkRowInferno(engine);
            }
            if (darkAttackElapsed >= DARK_ROW_INFERNO_DURATION_SECONDS) {
                finishDarkAttack();
            }
        }
    }

    private void resolveDarkFireballVolley(GameEngine engine) {
        int impacts = 0;
        for (Position target : darkFireballTargets) {
            igniteDarkCell(engine, target, true);
            // The Phase-2 specification explicitly asks for an Imp Dragon in
            // every impacted cell. This project already implements DRAGON_IMP.
            engine.spawnZombie(ZombieType.DRAGON_IMP, target.getRow(),
                    Math.min(engine.getGameMap().getColumns() - 0.05,
                            target.getColumn() + 0.55));
            impacts++;
        }
        engine.recordEvent("Dark Ages fireballs burned " + impacts
                + " cell" + (impacts == 1 ? "" : "s") + " for 4 seconds.");
    }

    private void resolveDarkRowInferno(GameEngine engine) {
        int destroyed = 0;
        for (int row = topRow; row <= topRow + 1; row++) {
            for (int column = 0; column < engine.getGameMap().getColumns(); column++) {
                Position position = new Position(row, column);
                Tile tile = engine.getGameMap().getTile(position);
                for (Plant plant : new ArrayList<>(tile.getPlants())) {
                    engine.destroyPlant(plant, "was incinerated by the Dark Ages Zomboss.");
                    destroyed++;
                }
                darkBurnRemaining[row][column] = DARK_BURN_SECONDS;
            }
        }
        engine.recordEvent("Dark Ages Zomboss burned rows " + (topRow + 1)
                + " and " + (topRow + 2) + " completely (" + destroyed + " plant"
                + (destroyed == 1 ? "" : "s") + " destroyed).");
    }

    private void igniteDarkCell(GameEngine engine, Position position, boolean destroyPlants) {
        if (position == null || !engine.getGameMap().isInside(position)) return;
        Tile tile = engine.getGameMap().getTile(position);
        if (destroyPlants) {
            for (Plant plant : new ArrayList<>(tile.getPlants())) {
                engine.destroyPlant(plant, "was burned by a Dark Ages Zomboss fireball.");
            }
        }
        darkBurnRemaining[position.getRow()][position.getColumn()] = DARK_BURN_SECONDS;
    }

    private void tickDarkBurning(double deltaSeconds) {
        for (int row = 0; row < darkBurnRemaining.length; row++) {
            for (int column = 0; column < darkBurnRemaining[row].length; column++) {
                if (darkBurnRemaining[row][column] > 0.0) {
                    darkBurnRemaining[row][column] = Math.max(0.0,
                            darkBurnRemaining[row][column] - deltaSeconds);
                }
            }
        }
    }

    private void finishDarkAttack() {
        darkAttack = DarkAttack.NONE;
        darkAttackElapsed = 0.0;
        darkAttackResolved = false;
        darkFireballTargets.clear();
    }

    private void cancelDarkAttack() {
        darkAttack = DarkAttack.NONE;
        darkAttackElapsed = 0.0;
        darkAttackResolved = false;
        darkAttackTimer = 0.0;
        darkFireballTargets.clear();
    }

    private void startFrostAttack(GameEngine engine) {
        frostAttackElapsed = 0.0;
        frostAttackResolved = false;
        frostWindRows.clear();
        frostTargetRow = -1;
        frostTargetColumn = -1;
        frostFrozenColumn = -1;

        switch (frostAttackCycle % 3) {
            case 0 -> {
                frostAttack = FrostAttack.ICE_MISSILE;
                frostTargetRow = engine.getRandom().nextInt(engine.getGameMap().getRows());
                frostTargetColumn = engine.getRandom().nextInt(engine.getGameMap().getColumns());
                frostMissileSequence++;
                engine.recordEvent("Frostbite Zomboss launched an ice missile at cell ("
                        + (frostTargetColumn + 1) + ", " + (frostTargetRow + 1) + ").");
            }
            case 1 -> {
                frostAttack = FrostAttack.ICY_WIND;
                while (frostWindRows.size() < Math.min(2, engine.getGameMap().getRows())) {
                    int row = engine.getRandom().nextInt(engine.getGameMap().getRows());
                    if (!frostWindRows.contains(row)) {
                        frostWindRows.add(row);
                    }
                }
                frostWindSequence++;
                engine.recordEvent("Frostbite Zomboss is blowing icy wind across rows "
                        + frostWindRows + ".");
            }
            default -> {
                frostAttack = FrostAttack.FROZEN_COLUMN;
                frostFrozenColumn = engine.getRandom().nextInt(engine.getGameMap().getColumns());
                frostColumnSequence++;
                engine.recordEvent("Frostbite Zomboss is freezing column "
                        + (frostFrozenColumn + 1) + ".");
            }
        }
        frostAttackCycle++;
    }

    private void tickFrostAttack(GameEngine engine, double deltaSeconds) {
        frostAttackElapsed += deltaSeconds;
        double impact = switch (frostAttack) {
            case ICE_MISSILE -> FROST_MISSILE_IMPACT_SECONDS;
            case ICY_WIND -> FROST_WIND_IMPACT_SECONDS;
            case FROZEN_COLUMN -> FROST_COLUMN_IMPACT_SECONDS;
            default -> Double.MAX_VALUE;
        };
        if (!frostAttackResolved && frostAttackElapsed >= impact) {
            frostAttackResolved = true;
            switch (frostAttack) {
                case ICE_MISSILE -> resolveFrostMissile(engine);
                case ICY_WIND -> resolveFrostWind(engine);
                case FROZEN_COLUMN -> resolveFrostColumn(engine);
                default -> {
                }
            }
        }
        if (frostAttackElapsed >= getFrostAttackDuration()) {
            finishFrostAttack();
        }
    }

    private void resolveFrostMissile(GameEngine engine) {
        if (frostTargetRow < 0 || frostTargetColumn < 0) return;
        Position target = new Position(frostTargetRow, frostTargetColumn);
        Tile tile = engine.getGameMap().getTile(target);
        int destroyed = 0;
        for (Plant plant : new ArrayList<>(tile.getPlants())) {
            engine.destroyPlant(plant, "was shattered by Zomboss's ice missile.");
            destroyed++;
        }
        engine.recordEvent("Frostbite ice missile hit cell ("
                + (frostTargetColumn + 1) + ", " + (frostTargetRow + 1) + ")"
                + (destroyed > 0 ? " and destroyed its plant." : "."));
    }

    private void resolveFrostWind(GameEngine engine) {
        int affected = 0;
        for (Plant plant : new ArrayList<>(engine.getGameMap().getPlants())) {
            if (plant.isDead() || plant.getPosition() == null
                    || !frostWindRows.contains(plant.getPosition().getRow())
                    || plant.getEffectiveDefinition().hasTag(PlantTag.FIRE)) {
                continue;
            }
            engine.addIceHit(plant);
            affected++;
        }
        engine.recordEvent("Mammoth icy wind chilled " + affected + " plant"
                + (affected == 1 ? "" : "s") + " across rows " + frostWindRows + ".");
    }

    private void resolveFrostColumn(GameEngine engine) {
        if (frostFrozenColumn < 0) return;
        ZombieType[] pool = {ZombieType.HUNTER, ZombieType.DODO_RIDER, ZombieType.TROGLOBITE};
        int spawned = 0;
        for (int row = 0; row < engine.getGameMap().getRows(); row++) {
            ZombieType type = pool[engine.getRandom().nextInt(pool.length)];
            Zombie zombie = engine.spawnZombie(type, row, frostFrozenColumn + 0.50);
            zombie.encaseInIce(FROST_ZOMBIE_ICE_HEALTH);
            spawned++;
        }
        engine.recordEvent("Frostbite Zomboss planted " + spawned
                + " frozen zombies in column " + (frostFrozenColumn + 1) + ".");
    }

    private void finishFrostAttack() {
        frostAttack = FrostAttack.NONE;
        frostAttackElapsed = 0.0;
        frostAttackResolved = false;
        frostWindRows.clear();
        frostTargetRow = -1;
        frostTargetColumn = -1;
        frostFrozenColumn = -1;
    }

    private void cancelFrostAttack() {
        frostAttack = FrostAttack.NONE;
        frostAttackElapsed = 0.0;
        frostAttackResolved = false;
        frostAttackTimer = 0.0;
        frostWindRows.clear();
        frostTargetRow = -1;
        frostTargetColumn = -1;
        frostFrozenColumn = -1;
    }

    private void startBeachAttack(GameEngine engine) {
        beachAttackElapsed = 0.0;
        beachAttackResolved = false;
        beachSharkTargets.clear();

        if (beachNextAttackIsTurbine) {
            beachAttack = BeachAttack.TURBINE;
            beachTurbineSequence++;
            engine.recordEvent("Beach Zomboss started the turbine in rows "
                    + (topRow + 1) + " and " + (topRow + 2) + ".");
        } else {
            beachAttack = BeachAttack.BABY_SHARKS;
            chooseBeachSharkTargets(engine);
            beachSharkSequence++;
            engine.recordEvent("Beach Zomboss released " + beachSharkTargets.size()
                    + " baby shark" + (beachSharkTargets.size() == 1 ? "" : "s")
                    + " toward water plants.");
        }
        beachNextAttackIsTurbine = !beachNextAttackIsTurbine;
    }

    private void chooseBeachSharkTargets(GameEngine engine) {
        List<Position> plantedWater = new ArrayList<>();
        List<Position> emptyWater = new ArrayList<>();
        for (int row = 0; row < engine.getGameMap().getRows(); row++) {
            for (int column = 0; column < engine.getGameMap().getColumns(); column++) {
                Position position = new Position(row, column);
                Tile tile = engine.getGameMap().getTile(position);
                if (tile.getTerrain() != model.enums.TerrainType.WATER) continue;
                if (tile.hasAnyPlant()) {
                    plantedWater.add(position);
                } else {
                    emptyWater.add(position);
                }
            }
        }
        // Prefer cells where a shark can fulfill its gameplay purpose, then
        // fill the rest from water cells so the multi-shark emergence animation
        // remains visible even when the lawn currently has few water plants.
        int requested = getPhase() == 1 ? 5 : 6;
        while (beachSharkTargets.size() < requested && !plantedWater.isEmpty()) {
            beachSharkTargets.add(plantedWater.remove(
                    engine.getRandom().nextInt(plantedWater.size())));
        }
        while (beachSharkTargets.size() < requested && !emptyWater.isEmpty()) {
            beachSharkTargets.add(emptyWater.remove(
                    engine.getRandom().nextInt(emptyWater.size())));
        }
    }

    private void tickBeachAttack(GameEngine engine, double deltaSeconds) {
        beachAttackElapsed += deltaSeconds;
        if (beachAttack == BeachAttack.BABY_SHARKS) {
            if (!beachAttackResolved && beachAttackElapsed >= BEACH_SHARK_IMPACT_SECONDS) {
                beachAttackResolved = true;
                resolveBeachSharks(engine);
            }
            if (beachAttackElapsed >= BEACH_SHARK_DURATION_SECONDS) {
                finishBeachAttack();
            }
            return;
        }

        if (beachAttack == BeachAttack.TURBINE) {
            resolveBeachTurbineStep(engine, deltaSeconds);
            if (beachAttackElapsed >= BEACH_TURBINE_DURATION_SECONDS) {
                finishBeachAttack();
            }
        }
    }

    private void resolveBeachSharks(GameEngine engine) {
        int eaten = 0;
        for (Position target : beachSharkTargets) {
            if (!engine.getGameMap().isInside(target)) continue;
            Tile tile = engine.getGameMap().getTile(target);
            if (tile.getTerrain() != model.enums.TerrainType.WATER) continue;
            Plant victim = engine.getGameMap().getPlantForZombieAttack(target);
            if (victim != null && !victim.isDead()) {
                engine.destroyPlant(victim, "was swallowed by a baby shark.");
                eaten++;
            }
        }
        engine.recordEvent("Baby sharks swallowed " + eaten + " water plant"
                + (eaten == 1 ? "" : "s") + ".");
    }

    private void resolveBeachTurbineStep(GameEngine engine, double deltaSeconds) {
        // Zombies have continuous board-space X already, so physically move
        // them toward the boss every tick.  Zomboss lane proxies are excluded.
        for (Zombie zombie : new ArrayList<>(engine.getZombies())) {
            if (zombie == null || zombie.isDead() || zombie instanceof ZombossHitboxZombie
                    || zombie.getRow() < topRow || zombie.getRow() > topRow + 1) {
                continue;
            }
            double nextX = zombie.getX() + BEACH_TURBINE_PULL_SPEED * deltaSeconds;
            zombie.setX(nextX);
            if (nextX >= BEACH_MOUTH_X) {
                zombie.receiveDamage(Integer.MAX_VALUE, model.enums.DamageType.NORMAL, engine);
                engine.recordEvent("A zombie was swallowed by Zomboss's turbine.");
            }
        }

        // Plants use stable tile ownership in this codebase. Their actors read
        // getBeachTurbinePlantPullFraction() for smooth motion; when that visual
        // journey reaches the mouth, remove the corresponding model plant.
        for (Plant plant : new ArrayList<>(engine.getGameMap().getPlants())) {
            if (plant == null || plant.isDead() || plant.getPosition() == null) continue;
            int row = plant.getPosition().getRow();
            if (row < topRow || row > topRow + 1) continue;
            if (getBeachTurbinePlantPullFraction(plant) >= 1.0) {
                engine.destroyPlant(plant, "was swallowed by Zomboss's turbine.");
            }
        }
    }

    private void finishBeachAttack() {
        beachAttack = BeachAttack.NONE;
        beachAttackElapsed = 0.0;
        beachAttackResolved = false;
        beachSharkTargets.clear();
    }

    private void cancelBeachAttack() {
        beachAttack = BeachAttack.NONE;
        beachAttackElapsed = 0.0;
        beachAttackResolved = false;
        beachAttackTimer = 0.0;
        beachSharkTargets.clear();
    }

    private void chooseNewRows(Random random, GameEngine engine) {
        int next = topRow;
        for (int attempt = 0; attempt < 8 && next == topRow; attempt++) {
            next = random.nextInt(4); // top rows 0..3 -> always occupies two rows
        }
        if (next == topRow) {
            next = (topRow + 1) % 4;
        }
        topRow = next;
        syncHitboxRows();
        rowMoveSequence++;
        engine.recordEvent("Zomboss moved to rows " + (topRow + 1)
                + " and " + (topRow + 2) + ".");
    }

    private void syncHitboxRows() {
        if (hitboxes.size() >= 1) {
            hitboxes.get(0).moveToRow(topRow);
            hitboxes.get(0).setX(BOSS_X);
        }
        if (hitboxes.size() >= 2) {
            hitboxes.get(1).moveToRow(topRow + 1);
            hitboxes.get(1).setX(BOSS_X);
        }
    }

    private void spawnMinions(GameEngine engine) {
        ZombieType[] pool = minionPool();
        int count = getPhase() >= 3 && engine.getRandom().nextBoolean() ? 2 : 1;
        for (int i = 0; i < count; i++) {
            ZombieType type = pool[engine.getRandom().nextInt(pool.length)];
            int row = engine.getRandom().nextInt(engine.getGameMap().getRows());
            engine.spawnZombie(type, row, 8.85);
        }
        spawnSequence++;
        engine.recordEvent("Zomboss summoned " + count + " zombie"
                + (count == 1 ? "" : "s") + ".");
    }

    private ZombieType[] minionPool() {
        return switch (world) {
            case ANCIENT_EGYPT -> new ZombieType[]{
                    ZombieType.NORMAL, ZombieType.CONEHEAD, ZombieType.BUCKETHEAD,
                    ZombieType.RA_ZOMBIE, ZombieType.EXPLORER
            };
            case DARK_AGES -> new ZombieType[]{
                    ZombieType.NORMAL, ZombieType.CONEHEAD, ZombieType.KNIGHT,
                    ZombieType.JESTER, ZombieType.WIZARD, ZombieType.DRAGON_IMP
            };
            case BIG_WAVE_BEACH -> new ZombieType[]{
                    ZombieType.NORMAL, ZombieType.CONEHEAD, ZombieType.BUCKETHEAD,
                    ZombieType.SNORKEL, ZombieType.FISHERMAN, ZombieType.OCTOPUS_ZOMBIE
            };
            case FROSTBITE_CAVES -> new ZombieType[]{ZombieType.NORMAL};
        };
    }
}
