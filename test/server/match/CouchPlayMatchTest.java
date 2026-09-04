package server.match;

import network.protocol.match.MatchSnapshot;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class CouchPlayMatchTest {
    @Test
    void mousePlantsAndKeyboardZombiesCanShareOneLocalMatch() {
        NetworkIZombieMatch match = new NetworkIZombieMatch(
                "couch-test", "mouse-plants", "keyboard-zombies", 1);
        match.join("mouse-plants");
        MatchSnapshot running = match.join("keyboard-zombies");
        assertEquals("RUNNING", running.status());

        String plant = running.plantPrices().keySet().iterator().next();
        String zombie = running.zombiePrices().keySet().iterator().next();
        if (running.plants().stream().anyMatch(
                existing -> existing.column() == 0 && existing.row() == 0)) {
            match.shovelPlant("mouse-plants", 0, 0);
        }
        match.placePlant("mouse-plants", plant, 0, 0);
        match.placeZombie(
                "keyboard-zombies", zombie, running.redLineColumn(), 0);

        for (int tick = 0; tick < 20; tick++) match.advanceOneTick();
        MatchSnapshot shared = match.snapshot();
        assertFalse(shared.plants().isEmpty());
        assertFalse(shared.zombies().isEmpty());
        assertEquals("RUNNING", shared.status());
    }
}
