package screen;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.*;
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
import pvz.libpvz.textures.TextureBank;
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
 * and forfeit a running attempt, then return to Adventure. Pressing START
 * on a successful attempt hands off to {@link ScoredGameBoardScreen}, which
 * renders the actual planting/sun-collection board.</p>
 */
public final class ScoredGameMenuScreen implements Screen {

    private static final float VIRTUAL_WIDTH = 1280f;
    private static final float VIRTUAL_HEIGHT = 720f;
    private static final String SCORED_GAME_ASSET_ROOT = "ui/scoredgame/";
    private static final String ADVENTURE_ASSET_ROOT = "ui/adventure/";

    private final PvzGame game;
    private final App app;
    private final ScoredGameController scoredGameController;
    private final MenuController menuController;
    private final Map<String, Texture> textures = new LinkedHashMap<>();

    // Real PamPlayer + TextureBank instances built in initializePam(), mirroring
    // GameplayScreen's setup, so MiowPointAwardLayer can actually render its
    // PAM clips. Every call site null-checks pamPlayer before using it, so a
    // missing/failed asset load degrades to no PAM visuals rather than a crash.
    private PamPlayer pamPlayer;
    private FileHandle pamRoot;
    private TextureBank pamTextures;

    private Stage stage;
    private Skin skin;
    private ToastManager toast;
    private MiowPointAwardLayer miowLayer;
    private Window detailsWindow;

    public ScoredGameMenuScreen(PvzGame game, App app) {
        this.game = game;
        this.app = app;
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
        initializePam();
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
                Result<String> result = menuController.exitMenu();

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
        content.top().left();
        content.padLeft(180f);
        content.padTop(240f);

        Image logo = new Image(
                new Texture(SCORED_GAME_ASSET_ROOT + "scoredgameLogo.png"));

        content.add(logo)
                .left()
                .size(275f, 150f)
                .padTop(-100f)
                .padLeft(-50f)
                .row();

        String fullStatus = ScoredGameAward.stripAwardMarker(
                scoredGameController.status().getMessage());

        Label summaryLabel = new Label(summarize(fullStatus), skin);
        summaryLabel.setWrap(true);
        summaryLabel.setAlignment(Align.left);
        content.add(summaryLabel).width(560f).left().padBottom(16f).row();

        Table buttons = new Table();
        buttons.left();
        buttons.defaults().left().padBottom(10f);

        TextButton start = new TextButton("START", skin, "purple");
        start.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                Result<String> result = scoredGameController.start();
                if (!result.getStatus()) {
                    toast.showError(ScoredGameAward.stripAwardMarker(result.getMessage()));
                    return;
                }
                game.setScreen(new ScoredGameBoardScreen(game, app));
            }
        });
        buttons.add(start).width(180f).height(56f).row();

        TextButton details = new TextButton("DETAILS", skin, "purple");
        details.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                showDetailsWindow(fullStatus);
            }
        });
        buttons.add(details).width(180f).height(56f).row();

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

        content.add(buttons).left();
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

    private void showDetailsWindow(String fullStatus) {
        if (detailsWindow != null) {
            detailsWindow.remove();
            detailsWindow = null;
        }

        Dialog dialog = new Dialog("DETAILS", skin) {
            @Override
            protected void result(Object object) {
                detailsWindow = null;
            }
        };

        configureDetailsTitleBar(dialog);
        buildDetailsContent(dialog, fullStatus);

        dialog.show(stage);
        dialog.pack();
        dialog.setPosition(
                Math.round((stage.getWidth() - dialog.getWidth()) / 2f),
                Math.round((stage.getHeight() - dialog.getHeight()) / 2f)
        );

        detailsWindow = dialog;
    }

    private void configureDetailsTitleBar(Dialog dialog) {
        dialog.getTitleTable().pad(10f, 18f, 8f, 14f);
        dialog.getTitleTable().add().expandX();

        ImageButton closeButton = new ImageButton(skin, "generic_close_circle");
        closeButton.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                dialog.hide();
                detailsWindow = null;
            }
        });
        dialog.getTitleTable().add(closeButton).size(46f, 42f).right();
    }

    private void buildDetailsContent(Dialog dialog, String fullStatus) {
        Table panel = new Table();
        panel.setBackground(skin.getDrawable("image_ui_dialog_asset_inner_bkgd_10"));

        String text = fullStatus == null || fullStatus.isBlank()
                ? "No scored-game attempt yet today."
                : fullStatus;

        Label body = new Label(text, skin, "medium_outline");
        body.setWrap(true);
        body.setAlignment(Align.left);

        Table list = new Table();
        list.top().left();
        list.add(body).growX().width(480f).pad(6f, 8f, 6f, 8f);

        ScrollPane scrollPane = new ScrollPane(list, skin);
        scrollPane.setFadeScrollBars(false);
        scrollPane.setScrollingDisabled(true, false);

        panel.add(scrollPane).width(480f).height(280f).pad(12f);

        dialog.getContentTable().pad(18f, 22f, 22f, 22f);
        dialog.getContentTable().add(panel);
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

    private void initializePam() {
        try {
            FileHandle assets = Gdx.files.internal("pvz-asset-browser/pvz-assets");
            if (!assets.exists()) {
                assets = Gdx.files.local("pvz-asset-browser/pvz-assets");
            }
            if (!assets.exists()) {
                pamRoot = null;
                pamPlayer = null;
                return;
            }
            pamRoot = assets;
            pamTextures = new TextureBank(PamAssetQuality.bestResolution(assets), assets);
            pamPlayer = new PamPlayer(pamTextures, assets);
        } catch (RuntimeException exception) {
            pamRoot = null;
            pamPlayer = null;
            Gdx.app.error("ScoredGameMenuScreen", "Could not initialize gameplay PAM assets", exception);
        }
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
        if (pamTextures != null) {
            pamTextures.dispose();
            pamTextures = null;
        }
    }
}