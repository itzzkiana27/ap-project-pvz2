package screen.gameplay;

/**
 * The subset of mower state LawnMowerAnimationLayer needs, so the same visual
 * sweep logic works against Adventure's GameEngine and Scored Game's SimulationWorld.
 */
public interface MowerState {
    boolean isLawnMowerUsed(int row);
}