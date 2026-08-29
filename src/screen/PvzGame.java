package screen;

import com.badlogic.gdx.Game;
import com.badlogic.gdx.Gdx;
import controller.App;
import model.Store;
import model.enums.MenuName;

import java.util.ArrayDeque;
import java.util.Deque;
import model.miniGame.MiniGameSession;
import model.user.User;
import model.utility.TravelLogPage;
import network.client.NetworkEventListener;
import network.protocol.ProtocolAction;
import network.protocol.matchmaking.MatchAssignment;
import screen.gameplay.BowlingWallnutScreen;
import screen.gameplay.BeghouledScreen;
import screen.gameplay.IZombieScreen;
import screen.gameplay.NetworkIZombieScreen;
import screen.gameplay.VaseBreakerScreen;
import screen.gameplay.ZombotanyScreen;

public final class PvzGame extends Game {

    private App app;
    private NetworkEventListener inviteListener;
    private NetworkEventListener matchFoundListener;

    /**
     * Phase-2 graphical shortcuts can open a menu from places that the original
     * Phase-1 command graph did not expose (for example Adventure -> Settings).
     * Keep a tiny origin stack so BACK returns to the screen whose icon was
     * clicked instead of the menu's Phase-1 default parent.
     */
    private final Deque<MenuShortcut> shortcutHistory = new ArrayDeque<>();

    private record MenuShortcut(MenuName source, MenuName destination) {
    }

    @Override
    public void create() {
        app = new App();
        System.out.println(app.start().getMessage());
        attachMatchmakingListeners();

        // Normal builds must honor the real authentication/menu state. The
        // developer cheat menu used to bypass this and install a local preview
        // user, leaving the network socket authenticated as a different user.
        if (Boolean.getBoolean("pvz.cheatMenu")) {
            setScreen(new CheatScreen(this, app));
        } else {
            goToScreenForCurrentMenu();
        }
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
            case NETWORK -> setScreen(new NetworkScreen(this, app));
            case PLANT_SELECTION -> setScreen(new PlantSelectionScreen(this, app));
            case SCORED_GAME -> setScreen(new ScoredGameMenuScreen(this, app));
            default -> setScreen(new RegisterScreen(this, app));
        }
    }


    /**
     * Opens an already-implemented menu from a Phase-2 HUD shortcut while
     * remembering where the player came from.  This deliberately does not
     * change the Phase-1 typed-command MenuGraph.
     */
    public void openMenuShortcut(MenuName destination) {
        if (destination == null) {
            return;
        }

        MenuName source = Store.getCurrentMenu();
        if (source == destination) {
            return;
        }

        shortcutHistory.push(new MenuShortcut(source, destination));
        Store.setCurrentMenu(destination);
        goToScreenForCurrentMenu();
    }

    /**
     * Returns from a graphical shortcut if the current menu was opened through
     * one.  Screens call this before falling back to their normal MenuController
     * exit route.
     */
    public boolean returnFromMenuShortcut() {
        if (shortcutHistory.isEmpty()) {
            return false;
        }

        MenuShortcut shortcut = shortcutHistory.peek();
        if (shortcut.destination() != Store.getCurrentMenu()) {
            return false;
        }

        shortcutHistory.pop();
        Store.setCurrentMenu(shortcut.source());
        goToScreenForCurrentMenu();
        return true;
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
            case I_ZOMBIE -> {
                if (session.getState()
                        == model.miniGame.MiniGameLifecycleState.SELECTED) {
                    setScreen(new IZombieMatchmakingScreen(this, app, session));
                } else {
                    setScreen(new IZombieScreen(this, app, session));
                }
            }
            case BEGHOULED -> setScreen(new BeghouledScreen(this, app, session));
            case ZOMBOTANY -> {
                if (session.getState() == model.miniGame.MiniGameLifecycleState.SELECTED) {
                    setScreen(new PlantSelectionScreen(this, app, session));
                } else {
                    setScreen(new ZombotanyScreen(this, app, session));
                }
            }
        }
    }

    private void openMiniGameTravelLog() {
        setScreen(new TravelLogScreen(this, app, TravelLogPage.MINIGAME));
    }

    public void openCouchIZombie(int level) {
        setScreen(new screen.gameplay.CouchIZombieScreen(this, app, level));
    }

    public App getApp() {
        return app;
    }

    private void attachMatchmakingListeners() {
        inviteListener = app.getMatchmakingClient().onInvite(invite ->
                Gdx.app.postRunnable(() -> setScreen(
                        new IZombieInviteScreen(this, app, invite))));
        matchFoundListener = app.getMatchmakingClient().onMatchFound(assignment ->
                Gdx.app.postRunnable(() -> beginNetworkIZombie(assignment)));
    }

    private void beginNetworkIZombie(MatchAssignment assignment) {
        User user = Store.getLoggedInUser();
        if (assignment == null || user == null) {
            return;
        }
        Store.setActiveNetworkMatch(assignment);
        setScreen(new NetworkIZombieScreen(this, app, assignment));
    }

    @Override
    public void dispose() {
        if (app != null && inviteListener != null) {
            app.getNetworkClient().removeEventListener(
                    ProtocolAction.MATCH_INVITE_RECEIVED, inviteListener);
        }
        if (app != null && matchFoundListener != null) {
            app.getNetworkClient().removeEventListener(
                    ProtocolAction.MATCH_FOUND, matchFoundListener);
        }
        if (getScreen() != null) {
            getScreen().dispose();
        }
        if (app != null) {
            app.shutdown();
        }
        super.dispose();
    }
}
