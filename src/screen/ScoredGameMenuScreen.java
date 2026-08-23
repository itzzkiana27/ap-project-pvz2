package screen;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.ImageButton;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Stack;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.ui.Window;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Scaling;
import com.badlogic.gdx.utils.viewport.FitViewport;
import controller.App;
import controller.MenuController;
import controller.ScoredGameController;
import model.Result;
import pvz.libpvz.pam.PamPlayer;
import pvz.skin.PvzSkin;
import screen.gameplay.MiowPointAwardLayer;
import service.ScoredGameAward;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Entrance / status menu for the daily Scored Game mode.
 *
 * <p>This screen does not render the mini-game board itself; it lets the
 * player attempt to start today's run, inspect the full status on demand,
 * and forfeit a running attempt, then return to Adventure. Wiring the actual
 * scored-game board screen (planting/sun-collection UI) is left for a
 * follow-up once that screen exists.</p>
 */
public final class ScoredGameMenuScreen implements Screen {

    private static final float VIRTUAL_WIDTH = 1280f;
    private static final float VIRTUAL_HEIGHT = 720f;
    private static final String SCORED_GAME_ASSET_ROOT = "ui/scoredgame/";
    private static final String ADVENTURE_ASSET_ROOT = "ui/adventure/";

    private final PvzGame game;
    private final ScoredGameController scoredGameController;
    private final MenuController menuController;
    private final Map<String, Texture> textures = new LinkedHashMap<>();

    // TODO: wire in this project's real PamPlayer + pam asset root (the same
    // instances GameplayScreen builds) so the MiowPoint award widget can
    // actually render its PAM clips. Left null-safe in the meantime.
    private final PamPlayer pamPlayer = null;
    private final FileHandle pamRoot = null;

    private Stage stage;
    private Skin skin;
    private ToastManager toast;
    private MiowPointAwardLayer miowLayer;
    private Window detailsWindow;

    public ScoredGameMenuScreen(PvzGame game, App app) {
        this.game = game;
        this.scoredGameController = app.getScoredGameController();
        this.menuController = app.getMenuController();
    }

    @Override
    public void show() {
        stage = new Stage(new FitViewport(VIRTUAL_WIDTH, VIRTUAL_HEIGHT));
        skin = PvzSkin.get();
        PvzSkinExtras.ensureDialogStyle(skin);
        toast = new ToastManager(stage, skin);
        Gdx.input.setInputProcessor(stage);
        miowLayer = new MiowPointAwardLayer(pamPlayer, pamRoot, skin);
        rebuild();
    }

    private void rebuild() {
        stage.clear();
        detailsWindow = null;

        Stack root = new Stack();
        root.setFillParent(true);
        stage.addActor(root);

        root.add(buildBackground());
        root.add(buildContent());
        root.add(buildBackButton());

        // Added directly to the stage (not the fill-parent Stack) so it keeps
        // a fixed left-side position and survives rebuild() re-attachment
        // without losing whatever animation state it's mid-way through.
        miowLayer.setPosition(36f, 210f);
        stage.addActor(miowLayer);
    }

    private Image buildBackground() {
        Image background = new Image(loadTexture(SCORED_GAME_ASSET_ROOT + "scoredgameBg.png"));
        background.setScaling(Scaling.fill);
        return background;
    }

    private Table buildBackButton() {
        Table hud = new Table();
        hud.top().left().pad(9f, 13f, 0f, 13f);

        ImageButton back = imageButton(
                ADVENTURE_ASSET_ROOT + "back_normal.png",
                ADVENTURE_ASSET_ROOT + "back_selected.png"
        );
        back.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                Result<String> result = menuController.enterMenu("adventure");
                if (result.getStatus()) {
                    game.goToScreenForCurrentMenu();
                } else {
                    toast.showError(result.getMessage());
                }
            }
        });
        hud.add(back).size(62f, 60f);
        return hud;
    }

    private Table buildContent() {
        Table content = new Table();
        content.center();

        Label title = new Label("SCORED GAME", skin, "medium_outline");
        content.add(title).padBottom(20f).row();

        String fullStatus = ScoredGameAward.stripAwardMarker(
                scoredGameController.status().getMessage());

        Label summaryLabel = new Label(summarize(fullStatus), skin);
        summaryLabel.setWrap(true);
        summaryLabel.setAlignment(Align.center);
        content.add(summaryLabel).width(560f).padBottom(16f).row();

        Table buttons = new Table();
        buttons.defaults().padRight(10f);

        TextButton start = new TextButton("START", skin, "purple");
        start.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                Result<String> result = scoredGameController.start();
                if (!result.getStatus()) {
                    toast.showError(ScoredGameAward.stripAwardMarker(result.getMessage()));
                    return;
                }
                rebuild();
                toast.showInfo("Scored-game board screen is not connected yet.");
                checkForMiowPointAward(result);
            }
        });
        buttons.add(start).width(180f).height(56f);

        TextButton details = new TextButton("DETAILS", skin, "purple");
        details.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                showDetailsWindow(fullStatus);
            }
        });
        buttons.add(details).width(180f).height(56f);

        TextButton forfeit = new TextButton("FORFEIT", skin, "purple");
        forfeit.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                Result<String> result = scoredGameController.forfeit();
                if (!result.getStatus()) {
                    toast.showError(ScoredGameAward.stripAwardMarker(result.getMessage()));
                    return;
                }
                String cleaned = ScoredGameAward.stripAwardMarker(result.getMessage());
                rebuild();
                toast.showInfo(cleaned);
                checkForMiowPointAward(result);
            }
        });
        buttons.add(forfeit).width(180f).height(56f);

        content.add(buttons);
        return content;
    }

    /** Short one-line preview shown by default; DETAILS opens the full text in a window. */
    private String summarize(String message) {
        if (message == null || message.isBlank()) {
            return "No scored-game attempt yet today. Start one below.";
        }
        String firstLine = message.split("\n", 2)[0];
        boolean hasMore = message.contains("\n") || firstLine.length() < message.length();
        if (firstLine.length() > 90) {
            firstLine = firstLine.substring(0, 87) + "...";
        }
        return hasMore ? firstLine + "  (see DETAILS)" : firstLine;
    }

    /**
     * Opens (or re-focuses) a modal window with the full status text. Built
     * fresh each time so it always reflects the status captured when
     * buildContent() last ran; closed via its own CLOSE button or by
     * clicking outside, since the window is modal.
     */
    private void showDetailsWindow(String fullStatus) {
        if (detailsWindow != null) {
            detailsWindow.remove();
            detailsWindow = null;
        }

        Window window = new Window("DETAILS", skin);
        window.setModal(true);
        window.setMovable(false);
        window.padTop(44f);

        Label body = new Label(fullStatus == null || fullStatus.isBlank()
                ? "No scored-game attempt yet today."
                : fullStatus, skin);
        body.setWrap(true);
        body.setAlignment(Align.left);
        window.add(body).width(480f).pad(10f).row();

        TextButton close = new TextButton("CLOSE", skin, "purple");
        close.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                window.remove();
                if (detailsWindow == window) {
                    detailsWindow = null;
                }
            }
        });
        window.add(close).width(140f).height(48f).padTop(16f);

        window.pack();
        window.setPosition(
                (VIRTUAL_WIDTH - window.getWidth()) / 2f,
                (VIRTUAL_HEIGHT - window.getHeight()) / 2f
        );

        stage.addActor(window);
        detailsWindow = window;
    }

    private void checkForMiowPointAward(Result<String> result) {
        Integer amount = ScoredGameAward.parseAwardedAmount(result.getMessage());
        if (amount != null && miowLayer != null) {
            miowLayer.award(amount);
        }
    }

    private ImageButton imageButton(String normalPath, String selectedPath) {
        ImageButton.ImageButtonStyle style = new ImageButton.ImageButtonStyle();
        style.imageUp = new TextureRegionDrawable(loadTexture(normalPath));
        style.imageOver = new TextureRegionDrawable(loadTexture(selectedPath));
        style.imageDown = new TextureRegionDrawable(loadTexture(selectedPath));
        ImageButton button = new ImageButton(style);
        button.getImage().setScaling(Scaling.fit);
        return button;
    }

    private Texture loadTexture(String path) {
        Texture cached = textures.get(path);
        if (cached != null) {
            return cached;
        }
        Texture texture = TextureQuality.load(path);
        textures.put(path, texture);
        return texture;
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
        if (stage != null) {
            stage.dispose();
        }
        for (Texture texture : textures.values()) {
            texture.dispose();
        }
        textures.clear();
    }
}