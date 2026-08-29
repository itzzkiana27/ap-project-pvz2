package screen;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Stack;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Scaling;
import com.badlogic.gdx.utils.viewport.FitViewport;
import controller.App;
import model.Store;
import model.enums.MenuName;
import model.miniGame.MiniGameId;
import model.miniGame.MiniGameSession;
import network.client.MatchmakingClient;
import network.client.NetworkEventListener;
import network.protocol.ProtocolAction;
import pvz.skin.PvzSkin;

import java.util.concurrent.CompletionException;

/** Opponent selection and waiting room shown before networked I, Zombie. */
public final class IZombieMatchmakingScreen implements Screen {
    private static final float WIDTH = 1280f;
    private static final float HEIGHT = 720f;

    private final PvzGame game;
    private final App app;
    private final MiniGameSession session;
    private final MatchmakingClient matchmaking;

    private Stage stage;
    private Skin skin;
    private Texture backgroundTexture;
    private ToastManager toast;
    private TextField usernameField;
    private TextButton inviteButton;
    private TextButton randomButton;
    private TextButton cancelButton;
    private Label statusLabel;
    private String pendingInviteId;
    private boolean waitingRandom;
    private boolean disposed;
    private NetworkEventListener declinedListener;
    private NetworkEventListener cancelledListener;

    public IZombieMatchmakingScreen(PvzGame game, App app, MiniGameSession session) {
        if (game == null || app == null || session == null
                || session.getDefinition() == null
                || session.getDefinition().getId() != MiniGameId.I_ZOMBIE) {
            throw new IllegalArgumentException("A selected I, Zombie session is required.");
        }
        this.game = game;
        this.app = app;
        this.session = session;
        matchmaking = app.getMatchmakingClient();
    }

    @Override
    public void show() {
        stage = new Stage(new FitViewport(WIDTH, HEIGHT));
        skin = PvzSkin.get();
        toast = new ToastManager(stage, skin);
        backgroundTexture = TextureQuality.load("ui/mainmenu/background.png");
        buildScene();
        attachNetworkListeners();
        Gdx.input.setInputProcessor(stage);
    }

    private void buildScene() {
        Stack root = new Stack();
        root.setFillParent(true);
        stage.addActor(root);

        Image background = new Image(backgroundTexture);
        background.setScaling(Scaling.fill);
        root.add(background);

        Table shade = new Table();
        shade.setBackground(skin.getDrawable("image_ui_dialog_asset_inner_bkgd_10"));
        root.add(shade);

        Table panel = new Table();
        panel.setBackground(skin.getDrawable("image_ui_dialog_asset_inner_bkgd_10"));
        panel.pad(32f, 52f, 34f, 52f);

        Label title = new Label("I, ZOMBIE - ONLINE DUEL", skin, "medium_outline");
        title.setAlignment(Align.center);
        panel.add(title).width(620f).padBottom(8f).row();

        Label level = new Label(
                "LEVEL " + session.getConfig().getLevelNumber(),
                skin,
                "medium_outline"
        );
        level.setAlignment(Align.center);
        panel.add(level).padBottom(22f).row();

        Label explanation = new Label(
                "Challenge an online username or wait for a random opponent.",
                skin
        );
        explanation.setAlignment(Align.center);
        explanation.setWrap(true);
        panel.add(explanation).width(560f).padBottom(24f).row();

        Table direct = new Table();
        usernameField = new TextField("", skin);
        usernameField.setMessageText("Opponent username");
        direct.add(usernameField).width(320f).height(52f).padRight(10f);
        inviteButton = new TextButton("SEND INVITE", skin, "purple");
        inviteButton.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                sendInvite();
            }
        });
        direct.add(inviteButton).width(190f).height(52f);
        panel.add(direct).padBottom(18f).row();

        Label or = new Label("OR", skin, "medium_outline");
        panel.add(or).padBottom(14f).row();

        randomButton = new TextButton("FIND RANDOM OPPONENT", skin, "green");
        randomButton.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                joinRandomQueue();
            }
        });
        panel.add(randomButton).width(330f).height(56f).padBottom(18f).row();

        statusLabel = new Label("Choose how you want to find your opponent.", skin);
        statusLabel.setAlignment(Align.center);
        statusLabel.setWrap(true);
        panel.add(statusLabel).width(560f).height(48f).padBottom(12f).row();

        cancelButton = new TextButton("CANCEL SEARCH", skin, "purple");
        cancelButton.setVisible(false);
        cancelButton.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                cancelSearch(false);
            }
        });
        panel.add(cancelButton).width(220f).height(48f).padBottom(8f).row();

        TextButton back = new TextButton("BACK", skin, "purple");
        back.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                if (isSearching()) {
                    cancelSearch(true);
                } else {
                    returnToTravelLog();
                }
            }
        });
        panel.add(back).width(150f).height(44f);

        Table centered = new Table();
        centered.add(panel).width(720f);
        root.add(centered);
    }

    private void sendInvite() {
        String target = usernameField.getText() == null
                ? "" : usernameField.getText().trim();
        if (target.isBlank()) {
            toast.showError("Enter the opponent's username.");
            return;
        }
        setSearching(true, "Sending invitation to " + target + "...");
        cancelButton.setDisabled(true);
        matchmaking.invite(target, session.getConfig().getLevelNumber())
                .whenComplete((inviteId, failure) -> post(() -> {
                    if (failure != null) {
                        setSearching(false, "Choose another opponent or try random play.");
                        toast.showError(message(failure));
                        return;
                    }
                    pendingInviteId = inviteId;
                    cancelButton.setDisabled(false);
                    statusLabel.setText("Waiting for " + target + " to accept...");
                }));
    }

    private void joinRandomQueue() {
        waitingRandom = true;
        setSearching(true, "Searching for another level "
                + session.getConfig().getLevelNumber() + " player...");
        matchmaking.joinRandomQueue(session.getConfig().getLevelNumber())
                .whenComplete((assignment, failure) -> post(() -> {
                    if (failure != null) {
                        waitingRandom = false;
                        setSearching(false, "Choose how you want to find your opponent.");
                        toast.showError(message(failure));
                    } else if (assignment.isEmpty()) {
                        statusLabel.setText("Waiting in the random matchmaking queue...");
                    }
                }));
    }

    private void cancelSearch(boolean returnAfterwards) {
        if (!waitingRandom && pendingInviteId == null) {
            return;
        }
        cancelButton.setDisabled(true);
        var cancellation = waitingRandom
                ? matchmaking.leaveRandomQueue()
                : matchmaking.cancelInvite(pendingInviteId);
        cancellation.whenComplete((ignored, failure) -> post(() -> {
            if (failure != null) {
                cancelButton.setDisabled(false);
                toast.showError(message(failure));
                return;
            }
            waitingRandom = false;
            pendingInviteId = null;
            setSearching(false, "Search cancelled.");
            if (returnAfterwards) {
                returnToTravelLog();
            }
        }));
    }

    private void attachNetworkListeners() {
        declinedListener = matchmaking.onInviteDeclined(username -> post(() -> {
            pendingInviteId = null;
            setSearching(false, username + " declined the invitation.");
        }));
        cancelledListener = matchmaking.onCancelled(reason -> post(() -> {
            pendingInviteId = null;
            waitingRandom = false;
            setSearching(false, reason);
        }));
    }

    private void detachNetworkListeners() {
        if (declinedListener != null) {
            app.getNetworkClient().removeEventListener(
                    ProtocolAction.MATCH_INVITE_DECLINED, declinedListener);
            declinedListener = null;
        }
        if (cancelledListener != null) {
            app.getNetworkClient().removeEventListener(
                    ProtocolAction.MATCHMAKING_CANCELLED, cancelledListener);
            cancelledListener = null;
        }
    }

    private void setSearching(boolean searching, String status) {
        inviteButton.setDisabled(searching);
        randomButton.setDisabled(searching);
        usernameField.setDisabled(searching);
        cancelButton.setVisible(searching);
        cancelButton.setDisabled(false);
        statusLabel.setText(status);
    }

    private boolean isSearching() {
        return waitingRandom || pendingInviteId != null
                || (inviteButton != null && inviteButton.isDisabled());
    }

    private void returnToTravelLog() {
        Store.setCurrentMenu(MenuName.TRAVEL_LOG);
        Store.setCurrentMenu(model.enums.MenuName.NETWORK);
        game.setScreen(new NetworkScreen(game, app));
    }

    private static String message(Throwable failure) {
        Throwable cause = failure;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause.getMessage() == null ? "Matchmaking request failed." : cause.getMessage();
    }

    private static void post(Runnable task) {
        Gdx.app.postRunnable(task);
    }

    @Override
    public void render(float delta) {
        if (Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE) && !isSearching()) {
            returnToTravelLog();
            return;
        }
        Gdx.gl.glClearColor(0f, 0f, 0f, 1f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
        stage.act(delta);
        stage.draw();
    }

    @Override
    public void resize(int width, int height) {
        stage.getViewport().update(width, height, true);
    }

    @Override
    public void pause() {
    }

    @Override
    public void resume() {
    }

    @Override
    public void hide() {
        dispose();
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        detachNetworkListeners();
        if (stage != null) {
            stage.dispose();
        }
        if (backgroundTexture != null) {
            backgroundTexture.dispose();
        }
    }
}
