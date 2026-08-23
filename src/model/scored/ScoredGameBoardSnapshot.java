package model.scored;

import model.enums.PlantType;
import model.enums.ZombieType;

import java.util.List;

/**
 * Read-only render data for a running Scored Game attempt, built by
 * {@link service.ScoredGameService} from its live {@link ScoredGameSession}.
 * Keeps screen.ScoredGameBoardScreen from needing direct access to
 * ScoredGameSession/MiniGameSimulation/SimulationWorld/ZombieInstance/PlantInstance.
 */
public record ScoredGameBoardSnapshot(
        ScoredGameSession.State state,
        int sun,
        List<PlantType> selection,
        List<PlacedPlant> plants,
        List<PlacedZombie> zombies
) {
    public record PlacedPlant(PlantType type, int row, int column) { }

    /** id is ZombieInstance#getId(), stable across ticks — use it as the actor map key. */
    public record PlacedZombie(long id, ZombieType type, int row, double x) { }
}