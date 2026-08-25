package model.sim.sun;

/**
 * A sun in play: either sitting on the plant that produced it, falling from the
 * sky, or resting on the ground. Positions are integer tile coordinates.
 */
public class Sun {

    /** Where a sun is in its life cycle. */
    public enum State {
        ON_PLANT,
        FALLING,
        ON_GROUND
    }

    private SunType type;
    private final int tileX;
    private final int tileY;
    private State state;
    private int remainingFallTicks;
    private final Integer customValue;

    private Sun(SunType type, int tileX, int tileY, State state,
                int remainingFallTicks, Integer customValue) {
        this.type = type;
        this.tileX = tileX;
        this.tileY = tileY;
        this.state = state;
        this.remainingFallTicks = remainingFallTicks;
        this.customValue = customValue;
    }

    /** A sun produced by a plant, resting on it until collected. */
    public static Sun onPlant(SunType type, int tileX, int tileY) {
        return new Sun(type, tileX, tileY, State.ON_PLANT, 0, null);
    }

    public static Sun onPlant(int tileX, int tileY, int value) {
        return new Sun(SunType.NORMAL, tileX, tileY, State.ON_PLANT,
                0, Math.max(0, value));
    }

    /** A sun falling from the sky toward the given tile. */
    public static Sun falling(SunType type, int tileX, int tileY, int fallTicks) {
        return new Sun(type, tileX, tileY, State.FALLING, fallTicks, null);
    }

    public SunType getType() {
        return type;
    }

    public int getTileX() {
        return tileX;
    }

    public int getTileY() {
        return tileY;
    }

    public State getState() {
        return state;
    }

    public boolean isFalling() {
        return state == State.FALLING;
    }

    public boolean isAt(int x, int y) {
        return tileX == x && tileY == y;
    }

    public int getValue() {
        return customValue == null ? type.getValue() : customValue;
    }

    /** Smooth presentation progress: 0 at spawn and 1 once landed. */
    public double getFallProgress() {
        if (state != State.FALLING) {
            return 1.0;
        }
        return Math.max(0.0, Math.min(1.0,
                1.0 - remainingFallTicks / (double) FallingSunSystem.FALL_TICKS));
    }

    /** Advances the fall by one tick; returns true when it has just landed. */
    public boolean tickFall() {
        if (state != State.FALLING) {
            return false;
        }

        remainingFallTicks--;

        if (remainingFallTicks <= 0) {
            land();
            return true;
        }

        return false;
    }

    /** A radioactive sun that reaches the ground becomes a normal sun. */
    private void land() {
        state = State.ON_GROUND;
        remainingFallTicks = 0;

        if (type == SunType.RADIOACTIVE) {
            type = SunType.NORMAL;
        }
    }
}
