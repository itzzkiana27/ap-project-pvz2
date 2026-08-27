package screen.gameplay;

import model.Store;
import model.user.User;

/** Small read-only bridge from persisted user settings into graphical gameplay. */
public final class GameplaySettings {
    private GameplaySettings() {
    }

    /** Phase-2 progression-speed setting, clamped to its documented 1..3 range. */
    public static float gameSpeedMultiplier() {
        User user = Store.getLoggedInUser();
        if (user == null || user.getSettings() == null) {
            return 1f;
        }
        return Math.max(1, Math.min(3, user.getSettings().getGameSpeed()));
    }

    public static boolean isGridVisible() {
        User user = Store.getLoggedInUser();
        return user != null && user.getSettings() != null
                && user.getSettings().isGridVisible();
    }
}
