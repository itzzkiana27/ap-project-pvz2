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
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Scaling;
import com.badlogic.gdx.utils.viewport.FitViewport;
import controller.App;
import network.client.MatchmakingClient;
import network.client.NetworkEventListener;
import network.protocol.ProtocolAction;
import network.protocol.matchmaking.MatchInvite;
import pvz.skin.PvzSkin;

import java.util.concurrent.CompletionException;

/** Full-screen modal popup for an incoming network I, Zombie invitation. */
public final class IZombieInviteScreen implements Screen {
    private static final float WIDTH = 1280f;
    private static final float HEIGHT = 720f;

    private final PvzGame game;
    private final App app;
    private final MatchInvite invite;
    private final MatchmakingClient matchmaking;

    private Stage stage;
    private Skin skin;
    private Texture backgroundTexture;
    private ToastManager toast;
    private TextButton acceptButton;
    private TextButton rejectButton;
    private Label statusLabel;
    private NetworkEventListener cancelledListener;
    private boolean answered;
    private boolean disposed;

    public IZombieInviteScreen(PvzGame game, App app, MatchInvite invite) {
        if (game == null || app == null || invite == null) {
            throw new IllegalArgumentException("Game, app and invitation are required.");
        }
        this.game = game;
        this.app = app;
        this.invite = invite;
        matchmaking = app.getMatchmakingClient();
    }

    @Override
    public void show() {
        stage = new Stage(new FitViewport(WIDTH, HEIGHT));
        skin = PvzSkin.get();
        toast = new ToastManager(stage, skin);
        backgroundTexture = TextureQuality.load("ui/mainmenu/background.png");
        buildScene();
        cancelledListener = matchmaking.onCancelled(reason -> post(() -> {
            if (!answered) {
                answered = true;
                statusLabel.setText(reason);
                disableButtons();
                Gdx.app.postRunnable(game::goToScreenForCurrentMenu);
            }
        }));
        Gdx.input.setInputProcessor(stage);
    }

    private void buildScene() {
        Stack root = new Stack();
        root.setFillParent(true);
        stage.addActor(root);

        Image background = new Image(backgroundTexture);
        background.setScaling(Scaling.fill);
        root.add(background);

        Table panel = new Table();
        panel.setBackground(skin.getDrawable("image_ui_dialog_asset_inner_bkgd_10"));
        panel.pad(40f, 55f, 40f, 55f);

        Label title = new Label("ONLINE MATCH INVITATION", skin, "medium_outline");
        title.setAlignment(Align.center);
        panel.add(title).width(560f).padBottom(24f).row();

        Label challenger = new Label(
                invite.fromUsername() + " challenged you to I, Zombie!",
                skin,
                "medium_outline"
        );
        challenger.setWrap(true);
        challenger.setAlignment(Align.center);
        panel.add(challenger).width(530f).padBottom(12f).row();

        Label level = new Label("LEVEL " + invite.levelNumber(), skin);
        level.setAlignment(Align.center);
        panel.add(level).padBottom(26f).row();

        Table buttons = new Table();
        acceptButton = new TextButton("ACCEPT", skin, "green");
        acceptButton.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                answer(true);
            }
        });
        rejectButton = new TextButton("REJECT", skin, "purple");
        rejectButton.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                answer(false);
            }
        });
        buttons.add(acceptButton).width(180f).height(56f).padRight(16f);
        buttons.add(rejectButton).width(180f).height(56f);
        panel.add(buttons).padBottom(18f).row();

        statusLabel = new Label("Accept to enter the match, or reject to continue.", skin);
        statusLabel.setAlignment(Align.center);
        panel.add(statusLabel).width(520f).height(36f);

        Table centered = new Table();
        centered.add(panel).width(680f);
        root.add(centered);
    }

    private void answer(boolean accepted) {
        if (answered) {
            return;
        }
        answered = true;
        disableButtons();
        statusLabel.setText(accepted ? "Joining match..." : "Rejecting invitation...");
        matchmaking.respond(invite.inviteId(), accepted)
                .whenComplete((assignment, failure) -> post(() -> {
                    if (failure != null) {
                        answered = false;
                        acceptButton.setDisabled(false);
                        rejectButton.setDisabled(false);
                        statusLabel.setText("The invitation could not be answered.");
                        toast.showError(message(failure));
                    } else if (!accepted) {
                        game.goToScreenForCurrentMenu();
                    }
                }));
    }

    private void disableButtons() {
        acceptButton.setDisabled(true);
        rejectButton.setDisabled(true);
    }

    private static String message(Throwable failure) {
        Throwable cause = failure;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause.getMessage() == null ? "Could not answer invitation." : cause.getMessage();
    }

    private static void post(Runnable task) {
        Gdx.app.postRunnable(task);
    }

    @Override
    public void render(float delta) {
        if (Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE) && !answered) {
            answer(false);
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
        detachListener();
        if (stage != null) {
            stage.dispose();
        }
        if (backgroundTexture != null) {
            backgroundTexture.dispose();
        }
    }

    private void detachListener() {
        if (cancelledListener != null) {
            app.getNetworkClient().removeEventListener(
                    ProtocolAction.MATCHMAKING_CANCELLED, cancelledListener);
            cancelledListener = null;
        }
    }
}
