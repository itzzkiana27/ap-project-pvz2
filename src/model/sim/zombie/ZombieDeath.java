package model.sim.zombie;

/**
 * A record of a zombie dying this advance, so the controller can apply rewards
 * afterwards. Cheat kills are flagged so their rewards can be suppressed.
 */
public final class ZombieDeath {

    private final ZombieSpec spec;
    private final int tileX;
    private final int row;
    private final double deathX;
    private final boolean glowing;
    private final boolean cheatKill;
    private final String killerPlantType;
    private final String killerPlantFamily;
    private final String cause;

    public ZombieDeath(ZombieSpec spec, int tileX, int row, double deathX,
                       boolean glowing, boolean cheatKill,
                       String killerPlantType, String killerPlantFamily, String cause) {
        this.spec = spec; this.tileX = tileX; this.row = row; this.deathX = deathX;
        this.glowing = glowing; this.cheatKill = cheatKill;
        this.killerPlantType = killerPlantType;
        this.killerPlantFamily = killerPlantFamily;
        this.cause = cause;
    }

    public ZombieDeath(ZombieSpec spec, int tileX, int row, boolean glowing, boolean cheatKill) {
        this(spec, tileX, row, tileX + 0.5, glowing, cheatKill, null, null, null);
    }

    public ZombieSpec getSpec() {
        return spec;
    }

    public int getTileX() {
        return tileX;
    }

    public int getRow() {
        return row;
    }

    /** Continuous board-space x coordinate at the instant of death. */
    public double getDeathX() {
        return deathX;
    }

    public boolean isGlowing() {
        return glowing;
    }

    public boolean isCheatKill() {
        return cheatKill;
    }

    public String getKillerPlantType() {
        return killerPlantType;
    }

    public String getKillerPlantFamily() {
        return killerPlantFamily;
    }

    public String getCause() {
        return cause;
    }
}
