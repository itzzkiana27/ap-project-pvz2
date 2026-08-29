package screen;

import com.badlogic.gdx.Gdx;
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
import controller.MenuController;
import model.Result;
import model.Store;
import model.miniGame.MiniGameSession;
import model.user.User;
import pvz.skin.PvzSkin;

/** Main-menu network hub and entry point for online I, Zombie. */
public final class NetworkScreen implements Screen {
    private static final float WIDTH = 1280f;
    private static final float HEIGHT = 720f;

    private final PvzGame game;
    private final App app;
    private final MenuController menus;

    private Stage stage;
    private Skin skin;
    private Texture backgroundTexture;
    private Label connectionLabel;
    private boolean disposed;

    public NetworkScreen(PvzGame game, App app) {
        if (game == null || app == null) {
            throw new IllegalArgumentException("Game and application are required.");
        }
        this.game = game;
        this.app = app;
        menus = app.getMenuController();
    }

    @Override
    public void show() {
        stage = new Stage(new FitViewport(WIDTH, HEIGHT));
        skin = PvzSkin.get();
        backgroundTexture = TextureQuality.load("ui/mainmenu/background.png");
        buildScene();
        Gdx.input.setInputProcessor(stage);
        refreshConnection();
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
        panel.pad(34f, 56f, 38f, 56f);

        Label title = new Label("NETWORK PLAY", skin, "medium_outline");
        title.setAlignment(Align.center);
        title.setFontScale(1.45f);
        panel.add(title).width(620f).padBottom(12f).row();

        connectionLabel = new Label("CONNECTING TO SERVER...", skin);
        connectionLabel.setAlignment(Align.center);
        connectionLabel.setWrap(true);
        panel.add(connectionLabel).width(600f).height(52f).padBottom(18f).row();

        Label description = new Label(
                "Choose an I, Zombie level, then invite a username or join the random queue.",
                skin
        );
        description.setAlignment(Align.center);
        description.setWrap(true);
        panel.add(description).width(600f).padBottom(22f).row();

        Table levels = new Table();
        for (int level = 1; level <= 3; level++) {
            int selectedLevel = level;
            TextButton play = new TextButton("LEVEL " + level, skin, "green");
            play.addListener(new ChangeListener() {
                @Override
                public void changed(ChangeEvent event, Actor actor) {
                    openOnlineMatch(selectedLevel);
                }
            });
            levels.add(play).width(170f).height(58f).pad(6f);
        }
        panel.add(levels).padBottom(22f).row();

        TextButton retry = new TextButton("RECONNECT", skin, "purple");
        retry.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                refreshConnection();
            }
        });
        panel.add(retry).width(190f).height(48f).padBottom(10f).row();

        TextButton back = new TextButton("BACK", skin, "purple");
        back.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                Result<String> result = menus.exitMenu();
                if (result.getStatus()) game.goToScreenForCurrentMenu();
            }
        });
        panel.add(back).width(160f).height(46f);

        Table centered = new Table();
        centered.add(panel).width(760f);
        root.add(centered);
    }

    private void refreshConnection() {
        connectionLabel.setText("CONNECTING TO SERVER...");
        app.getNetworkClient().connectAsync().whenComplete((ignored, failure) ->
                Gdx.app.postRunnable(() -> {
                    if (disposed) return;
                    if (failure != null) {
                        connectionLabel.setText("SERVER OFFLINE - START runServer, THEN RETRY");
                    } else {
                        User user = Store.getLoggedInUser();
                        connectionLabel.setText("CONNECTED AS "
                                + (user == null ? "UNKNOWN" : user.getUsername()));
                    }
                }));
    }

    private void openOnlineMatch(int level) {
        User user = Store.getLoggedInUser();
        if (user == null || !app.getAccountClient().hasSessionCredentials()) {
            connectionLabel.setText("LOG IN TO YOUR SERVER ACCOUNT FIRST");
            return;
        }
        Result<MiniGameSession> selected = app.getMiniGameController()
                .selectNetworkIZombie(user, level);
        if (!selected.getStatus()) {
            connectionLabel.setText(selected.getMessage());
            return;
        }
        game.openActiveMiniGame();
    }

    @Override
    public void render(float delta) {
        Gdx.gl.glClearColor(0f, 0f, 0f, 1f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
        stage.act(delta);
        stage.draw();
    }

    @Override
    public void resize(int width, int height) {
        stage.getViewport().update(width, height, true);
    }

    @Override public void pause() { }
    @Override public void resume() { }
    @Override public void hide() { }

    @Override
    public void dispose() {
        disposed = true;
        if (stage != null) stage.dispose();
        if (backgroundTexture != null) backgroundTexture.dispose();
    }
}
