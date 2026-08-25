package model.miniGame;

import model.inGame.PlantSelection;
import model.sim.SimulationWorld;
import model.sim.board.PlantSpecSource;

/**
 * Compatibility name retained for older mini-game strategy code.
 *
 * <p>All behavior lives in the single shared controller implementation so
 * placement, shovel removal, cooldowns, sun, and plant food cannot drift
 * between scored games and mandatory mini-games.</p>
 */
public final class MiniGameBoardController
        extends controller.MiniGameBoardController {

    public MiniGameBoardController(
            SimulationWorld world,
            PlantSelection selection,
            PlantSpecSource specSource
    ) {
        super(world, selection, specSource);
    }
}
