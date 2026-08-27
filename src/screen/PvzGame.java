package screen;

import com.badlogic.gdx.Game;
import controller.App;
import model.Store;
import model.miniGame.MiniGameSession;
import model.utility.TravelLogPage;
import screen.gameplay.BowlingWallnutScreen;
import screen.gameplay.IZombieScreen;
import screen.gameplay.VaseBreakerScreen;
import screen.gameplay.ZombotanyScreen;

public final class PvzGame extends Game {

    private App app;

    @Override
    public void create() {
        app = new App();
        System.out.println(app.start().getMessage());

        setScreen(new CheatScreen(this, app));
    }

    /** Routes the active model menu to its real LibGDX screen. */
    public void goToScreenForCurrentMenu() {
        switch (Store.getCurrentMenu()) {
            case REGISTER -> setScreen(new RegisterScreen(this, app));
            case LOGIN -> setScreen(new LoginScreen(this, app));
            case MAIN -> setScreen(new MainMenuScreen(this, app));
            case GAME -> setScreen(new AdventureMenuScreen(this, app));
            case GREENHOUSE -> setScreen(new GreenhouseScreen(this, app));
            case SHOP -> setScreen(new ShopScreen(this, app));
            case COLLECTION -> setScreen(new CollectionScreen(this, app));
            case GAMEPLAY -> setScreen(new GameplayScreen(this, app));
            case TRAVEL_LOG -> setScreen(new TravelLogScreen(this, app));
            case MINIGAME -> openActiveMiniGame();
            case SETTINGS -> setScreen(new SettingsScreen(this,app));
            case PROFILE -> setScreen(new ProfileScreen(this,app));
            case LEADERBOARD -> setScreen(new LeaderboardScreen(this, app));
            case PLANT_SELECTION -> setScreen(new PlantSelectionScreen(this, app));
            case SCORED_GAME -> setScreen(new ScoredGameMenuScreen(this, app));
            default -> setScreen(new RegisterScreen(this, app));
        }
    }

    /** Opens either a running minigame or a strategy-owned setup screen. */
    public void openActiveMiniGame() {
        MiniGameSession session = Store.getActiveMiniGameSession();
        if (session == null || session.getDefinition() == null) {
            openMiniGameTravelLog();
            return;
        }

        switch (session.getDefinition().getId()) {
            case VASE_BREAKER -> setScreen(new VaseBreakerScreen(this, app, session));
            case BOWLING_WALLNUT -> setScreen(new BowlingWallnutScreen(this, app, session));
            case I_ZOMBIE -> setScreen(new IZombieScreen(this, app, session));
            case ZOMBOTANY -> {
                if (session.getState() == model.miniGame.MiniGameLifecycleState.SELECTED) {
                    setScreen(new PlantSelectionScreen(this, app, session));
                } else {
                    setScreen(new ZombotanyScreen(this, app, session));
                }
            }
            // Beghouled still returns to the vault until its Scene2D board is implemented.
            case BEGHOULED -> openMiniGameTravelLog();
        }
    }

    private void openMiniGameTravelLog() {
        setScreen(new TravelLogScreen(this, app, TravelLogPage.MINIGAME));
    }

    public App getApp() {
        return app;
    }

    @Override
    public void dispose() {
        if (getScreen() != null) {
            getScreen().dispose();
        }
        if (app != null && app.getUserService() != null) {
            app.getUserService().shutdown();
        }
        super.dispose();
    }
}
