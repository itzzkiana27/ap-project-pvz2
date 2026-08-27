package model.inGame.boss;

import model.GameEngine;
import model.Position;
import model.Tile;
import model.config.GameWorld;
import model.enums.ObstacleType;
import model.enums.ZombieType;
import model.inGame.GameOutcome;
import model.inGame.plant.Plant;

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
        }
        return accepted;
    }

    public void tick(GameEngine engine, double deltaSeconds) {
        if (engine == null || deltaSeconds <= 0.0) return;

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
