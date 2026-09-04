package screen.gameplay;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.actions.Actions;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Stack;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Scaling;
import com.badlogic.gdx.utils.viewport.FitViewport;
import controller.App;
import controller.MiniGameBoardController;
import model.Result;
import model.Store;
import model.enums.PlantType;
import model.inGame.GameOutcome;
import model.inGame.plant.PlantDefinition;
import model.inGame.plant.PlantRegistry;
import model.miniGame.MiniGameId;
import model.miniGame.MiniGameLifecycleState;
import model.miniGame.MiniGameSession;
import model.miniGame.ZombotanyProjectile;
import model.miniGame.ZombotanyState;
import model.miniGame.ZombotanyTrait;
import model.sim.SimulationWorld;
import model.sim.sun.Sun;
import model.sim.sun.SunType;
import model.sim.zombie.ZombieInstance;
import model.user.User;
import model.utility.TravelLogPage;
import pvz.libpvz.pam.PamPlayer;
import pvz.libpvz.textures.TextureBank;
import pvz.skin.PvzSkin;
import screen.PamAssetQuality;
import screen.PvzGame;
import screen.Phase2WalletHud;
import screen.TextureQuality;
import screen.TravelLogScreen;
import service.audio.AudioCue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Adventure-style Scene2D presentation for Zombotany.
 *
 * <p>The minigame keeps only its plant-headed-zombie rules locally. Board
 * calibration, plant PAMs, zombie PAMs, projectile art, mowers, seed cards,
 * sun pickups, pause/outcome UI, and the ten-tick clock are the same shared
 * battlefield components used by Adventure and the other playable mini-games.</p>
 */
public final class ZombotanyScreen implements Screen, BattlefieldSeedBank.SeedDragHandler {
    private static final float WIDTH = 1280f;
    private static final float HEIGHT = 720f;
    private static final float TICK_SECONDS = .1f;
    private static final float PLANT_PAM_SCALE = .62f;
    private static final float PLANT_BOUNDS_SCALE = 1.75f;
    private static final String HUD_ROOT = "ui/gameplay/hud/";
    private static final String SUN_PAM = "768/INITIAL/EFFECTS/SUN/SUN.PAM";
    private static final String HIGHLIGHT_PAM =
            "768/INITIAL/ZEN_GARDEN/HIGHLIGHT/HIGHLIGHT.PAM";
    private static final Color GOLD = new Color(1f, .80f, .10f, 1f);
    private static final Color GREEN = new Color(.36f, 1f, .42f, 1f);
    private static final Color RED = new Color(1f, .34f, .24f, 1f);

    private final PvzGame game;
    private final App app;
    private final MiniGameSession session;
    private final PlantRegistry plantRegistry = PlantRegistry.getDefault();
    private final Map<String, Texture> textures = new LinkedHashMap<>();
    private final List<Texture> generatedTextures = new ArrayList<>();
    private final Map<Sun, Actor> sunActors = new IdentityHashMap<>();
    private final Map<ZombieInstance, Group> traitActors = new IdentityHashMap<>();
    private final Map<ZombieInstance, Integer> renderedTraitAttacks =
            new IdentityHashMap<>();
    private final Map<ZombotanyProjectile, ProjectileVisualActor> peaActors =
            new IdentityHashMap<>();

    private Stage stage;
    private Skin skin;
    private BattlefieldLayout layout;
    private Texture whiteTexture;
    private FileHandle pamRoot;
    private TextureBank pamTextures;
    private PamPlayer pamPlayer;

    private Group entityLayer;
    private Group traitLayer;
    private Group effectLayer;
    private Group pickupLayer;
    private Group interactionLayer;
    private Group hudLayer;
    private SimulationPlantActorManager plantActors;
    private SimulationZombieActorManager zombieActors;
    private MiniGameMowerLayer mowerLayer;
    private BattlefieldSeedBank seedBank;
    private BattlefieldPauseOutcomeLayer pauseOutcomeLayer;
    private MiniGameBoardController boardController;
    private PamEnvironmentActor hoverHighlight;
    private Group dragGhost;

    private Label selectionCountLabel;
    private Label sunLabel;
    private Label plantFoodLabel;
    private Label defeatedLabel;
    private Label threatLabel;
    private Label timeLabel;
    private Label actionLabel;
    private Image progressFill;
    private Image progressHead;

    private ToolMode toolMode = ToolMode.NONE;
    private boolean battlefieldBuilt;
    private boolean dragging;
    private boolean paused;
    private boolean outcomeDisplayed;
    private boolean plantTestingCheatsEnabled;
    private float tickAccumulator;
    private float syncAccumulator;

    private enum ToolMode {
        NONE,
        SHOVEL,
        PLANT_FOOD
    }

    public ZombotanyScreen(PvzGame game, App app, MiniGameSession session) {
        if (game == null || app == null || session == null
                || session.getDefinition() == null
                || session.getDefinition().getId() != MiniGameId.ZOMBOTANY) {
            throw new IllegalArgumentException("A selected Zombotany session is required.");
        }
        this.game = game;
        this.app = app;
        this.session = session;
    }

    @Override
    public void show() {
        if (session.getState() == MiniGameLifecycleState.SELECTED) {
            game.setScreen(new screen.PlantSelectionScreen(game, app, session));
            return;
        }
        stage = new Stage(new FitViewport(WIDTH, HEIGHT));
        skin = PvzSkin.get();
        layout = new BattlefieldLayout(BattlefieldTheme.ANCIENT_EGYPT, WIDTH, HEIGHT);
        initializePam();
        whiteTexture = makeWhiteTexture();
        buildBattlefieldScene();
        Gdx.input.setInputProcessor(stage);
    }

    // ---------------------------------------------------------------- selection

    private void buildSelectionScene() {
        battlefieldBuilt = false;
        stage.clear();
        addBackground();

        Image shade = new Image(whiteTexture);
        shade.setColor(.015f, .025f, .04f, .72f);
        shade.setFillParent(true);
        stage.addActor(shade);

        Table root = new Table();
        root.setFillParent(true);
        root.pad(24f, 42f, 22f, 42f);
        stage.addActor(root);

        Label title = new Label("ZOMBOTANY — SELECT YOUR PLANTS", skin, "big_outline");
        title.setColor(GOLD);
        root.add(title).colspan(2).padBottom(8f).row();

        Label hint = new Label(
                "Choose up to " + state().getRules().getSelectionCapacity()
                        + " unlocked plants. Zombotany uses the Adventure seed bank in battle.",
                skin, "medium_outline");
        hint.setAlignment(Align.center);
        hint.setWrap(true);
        root.add(hint).colspan(2).width(940f).padBottom(10f).row();

        selectionCountLabel = new Label("", skin, "medium_outline");
        selectionCountLabel.setColor(GREEN);
        root.add(selectionCountLabel).colspan(2).padBottom(12f).row();
        syncSelectionCount();

        Table grid = new Table();
        grid.top().left();
        List<PlantDefinition> available = new ArrayList<>();
        for (PlantDefinition definition : plantRegistry.findMandatory()) {
            if (state().getAvailablePlants().contains(definition.getType())) {
                available.add(definition);
            }
        }
        available.sort(Comparator.comparing(definition -> definition.getType().name()));
        int column = 0;
        for (PlantDefinition definition : available) {
            grid.add(buildSelectionCard(definition)).size(145f, 126f).pad(6f);
            column++;
            if (column == 6) {
                column = 0;
                grid.row();
            }
        }

        ScrollPane scroll = new ScrollPane(grid, skin);
        scroll.setFadeScrollBars(false);
        scroll.setScrollingDisabled(true, false);
        root.add(scroll).colspan(2).grow().minHeight(0f).padBottom(12f).row();

        TextButton back = new TextButton("BACK", skin, "brown");
        back.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                Store.setActiveMiniGameSession(null);
                Store.setCurrentMenu(model.enums.MenuName.TRAVEL_LOG);
                game.setScreen(new TravelLogScreen(game, app, TravelLogPage.MINIGAME));
            }
        });
        root.add(back).width(220f).height(54f).left();

        TextButton start = new TextButton("LET'S ROCK!", skin, "purple");
        start.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                startBattlefield();
            }
        });
        root.add(start).width(280f).height(60f).right();
    }

    private Stack buildSelectionCard(PlantDefinition definition) {
        PlantType type = definition.getType();
        boolean selected = state().getSelection().contains(type);
        Stack card = new Stack();
        card.setTouchable(Touchable.enabled);

        Image background = new Image(whiteTexture);
        background.setColor(selected
                ? new Color(.08f, .52f, .24f, .96f)
                : new Color(.06f, .20f, .34f, .96f));
        card.add(background);

        Table content = new Table();
        Texture texture = plantTexture(type);
        if (texture != null) {
            Image icon = new Image(texture);
            icon.setScaling(Scaling.fit);
            content.add(icon).size(80f, 75f).padTop(4f).row();
        }
        Label name = new Label(displayName(type), skin, "medium_outline");
        name.setFontScale(.58f);
        name.setAlignment(Align.center);
        name.setWrap(true);
        content.add(name).width(132f).height(28f).row();
        Label status = new Label(selected ? "SELECTED" : "ADD", skin);
        status.setColor(selected ? GOLD : Color.WHITE);
        content.add(status).padBottom(4f);
        card.add(content);

        card.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                Result<String> result = session.executeStrategyCommand(
                        (state().getSelection().contains(type)
                                ? "remove plant -t " : "add plant -t ") + type.name());
                if (!result.getStatus()) {
                    selectionCountLabel.setColor(RED);
                    selectionCountLabel.setText(result.getMessage());
                    return;
                }
                buildSelectionScene();
            }
        });
        return card;
    }

    private void syncSelectionCount() {
        if (selectionCountLabel != null) {
            selectionCountLabel.setText("SELECTED  " + state().getSelection().size()
                    + "/" + state().getRules().getSelectionCapacity());
        }
    }

    private void startBattlefield() {
        Result<MiniGameSession> started = app.getMiniGameController()
                .start(Store.getLoggedInUser());
        if (!started.getStatus()) {
            selectionCountLabel.setColor(RED);
            selectionCountLabel.setText(started.getMessage());
            return;
        }
        buildBattlefieldScene();
    }

    // ---------------------------------------------------------------- battlefield

    private void buildBattlefieldScene() {
        battlefieldBuilt = true;
        stage.clear();
        addBackground();
        stage.addActor(buildGrid());

        mowerLayer = new MiniGameMowerLayer(
                BattlefieldTheme.ANCIENT_EGYPT,
                layout,
                pamPlayer,
                pamRoot,
                world());
        stage.addActor(mowerLayer);

        // Plant heads are part of the zombie silhouette, not foreground
        // effects. Draw them behind the canonical zombie body so arms, face,
        // hit reactions, and death animation remain visually correct.
        traitLayer = fullScreenGroup();
        traitLayer.setTouchable(Touchable.disabled);
        stage.addActor(traitLayer);
        entityLayer = fullScreenGroup();
        entityLayer.setTouchable(Touchable.disabled);
        stage.addActor(entityLayer);
        effectLayer = fullScreenGroup();
        effectLayer.setTouchable(Touchable.disabled);
        stage.addActor(effectLayer);
        pickupLayer = fullScreenGroup();
        pickupLayer.setTouchable(Touchable.disabled);
        stage.addActor(pickupLayer);

        plantActors = new SimulationPlantActorManager(
                entityLayer, effectLayer, layout, pamPlayer, pamTextures, pamRoot,
                this::plantTexture);
        if (pamPlayer != null) {
            zombieActors = new SimulationZombieActorManager(entityLayer, layout, pamPlayer);
        }

        List<PlantDefinition> selectedDefinitions = new ArrayList<>();
        for (PlantType type : state().getSelection().getChosen()) {
            selectedDefinitions.add(plantRegistry.requireMandatory(type));
        }
        seedBank = new BattlefieldSeedBank(
                skin,
                loadTexture("ui/collection/ready.png"),
                loadTexture("ui/collection/selected.png"),
                whiteTexture,
                this::plantTexture,
                selectedDefinitions,
                this);
        stage.addActor(seedBank.actor());

        interactionLayer = buildInteractionLayer();
        stage.addActor(interactionLayer);
        hudLayer = buildHud();
        stage.addActor(hudLayer);
        Phase2WalletHud.addFullBottomRight(stage, app.getGameController(), skin);

        boardController = new MiniGameBoardController(
                world(), state().getSelection(), app.getPlantSpecSource());
        pauseOutcomeLayer = new BattlefieldPauseOutcomeLayer(
                whiteTexture,
                loadTexture(HUD_ROOT + "pause_board_reference.png"),
                loadTexture(HUD_ROOT + "result_win.png"),
                loadTexture(HUD_ROOT + "progress_head.png"),
                loadTexture(HUD_ROOT + "objective_bullet.png"),
                loadTexture(HUD_ROOT + "button_brown.png"),
                loadTexture(HUD_ROOT + "button_brown_down.png"),
                loadTexture(HUD_ROOT + "button_purple_ref.png"),
                loadTexture(HUD_ROOT + "button_purple_ref_down.png"),
                loadTexture(HUD_ROOT + "audio_slider_track.png"),
                loadTexture(HUD_ROOT + "audio_slider_fill.png"),
                loadTexture(HUD_ROOT + "audio_slider_knob.png"),
                skin,
                game.getAudioManager(),
                false,
                missionInfo(),
                this::resumeFromPause,
                this::retryLevel,
                this::saveAndExit,
                this::leaveGame);
        stage.addActor(pauseOutcomeLayer.root());
        syncScene();
    }

    private void addBackground() {
        Image background = new Image(loadTexture(
                BattlefieldTheme.ANCIENT_EGYPT.backgroundAsset()));
        background.setScaling(Scaling.fill);
        background.setFillParent(true);
        stage.addActor(background);
    }

    private Group buildGrid() {
        Group grid = fullScreenGroup();
        grid.setTouchable(Touchable.disabled);
        if (!isGridVisible()) {
            return grid;
        }
        for (int row = 0; row < BattlefieldLayout.ROWS; row++) {
            for (int column = 0; column < BattlefieldLayout.COLUMNS; column++) {
                Rectangle cell = layout.cellBounds(row, column);
                Image tile = new Image(whiteTexture);
                tile.setColor(1f, .92f, .48f, .10f);
                tile.setBounds(cell.x + 1f, cell.y + 1f,
                        cell.width - 2f, cell.height - 2f);
                tile.setTouchable(Touchable.disabled);
                grid.addActor(tile);
            }
        }
        return grid;
    }

    private Group buildInteractionLayer() {
        Group layer = fullScreenGroup();
        layer.setTouchable(Touchable.disabled);
        if (pamPlayer != null && pamAssetExists(HIGHLIGHT_PAM)) {
            hoverHighlight = new PamEnvironmentActor(
                    pamPlayer, HIGHLIGHT_PAM, "hover", .47f, 0f, 0f);
            hoverHighlight.setVisible(false);
            hoverHighlight.setTouchable(Touchable.disabled);
            layer.addActor(hoverHighlight);
        }
        return layer;
    }

    private Group buildHud() {
        Group hud = fullScreenGroup();
        hud.setTouchable(Touchable.childrenOnly);

        Label title = new Label(
                "ZOMBOTANY  •  LEVEL " + session.getConfig().getLevelNumber(),
                skin, "medium_outline");
        title.setColor(GREEN);
        title.setAlignment(Align.center);
        title.setBounds(390f, 636f, 500f, 35f);
        hud.addActor(title);

        Image meter = new Image(loadTexture(HUD_ROOT + "progress_meter.png"));
        meter.setScaling(Scaling.stretch);
        meter.setBounds(500f, 681f, 273f, 33f);
        hud.addActor(meter);
        progressFill = new Image(loadTexture(HUD_ROOT + "progress_fill.png"));
        progressFill.setScaling(Scaling.stretch);
        progressFill.setBounds(512f, 689f, 0f, 17f);
        hud.addActor(progressFill);
        progressHead = new Image(loadTexture(HUD_ROOT + "progress_head.png"));
        progressHead.setScaling(Scaling.fit);
        progressHead.setBounds(495f, 666f, 34f, 38f);
        hud.addActor(progressHead);

        Image sun = new Image(loadTexture(HUD_ROOT + "sun.png"));
        sun.setScaling(Scaling.fit);
        sun.setBounds(126f, 647f, 52f, 52f);
        hud.addActor(sun);
        sunLabel = hudLabel("50", GOLD, 170f, 657f, 118f);
        hud.addActor(sunLabel);

        plantFoodLabel = hudLabel("0/3", GREEN, 306f, 658f, 75f);
        hud.addActor(plantFoodLabel);
        defeatedLabel = hudLabel("DEFEATED", GREEN, 790f, 678f, 175f);
        hud.addActor(defeatedLabel);
        threatLabel = hudLabel("THREATS", RED, 950f, 678f, 150f);
        hud.addActor(threatLabel);
        timeLabel = hudLabel("TIME", Color.WHITE, 1080f, 678f, 125f);
        hud.addActor(timeLabel);

        actionLabel = new Label("", skin, "medium_outline");
        actionLabel.setAlignment(Align.center);
        actionLabel.setColor(GOLD);
        actionLabel.setBounds(285f, 10f, 710f, 30f);
        hud.addActor(actionLabel);

        addToolButton(hud, HUD_ROOT + "shovel_button.png", 1020f, ToolMode.SHOVEL);
        addToolButton(hud, HUD_ROOT + "plantfood_leaf.png", 1090f, ToolMode.PLANT_FOOD);

        Image pause = new Image(loadTexture(HUD_ROOT + "pause_button.png"));
        pause.setScaling(Scaling.fit);
        pause.setBounds(1200f, 650f, 58f, 58f);
        pause.setTouchable(Touchable.enabled);
        pause.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                togglePause();
            }
        });
        hud.addActor(pause);
        return hud;
    }

    private Label hudLabel(String text, Color color, float x, float y, float width) {
        Label label = new Label(text, skin, "medium_outline");
        label.setColor(color);
        label.setAlignment(Align.center);
        label.setBounds(x, y, width, 28f);
        label.setTouchable(Touchable.disabled);
        return label;
    }

    private void addToolButton(Group hud, String asset, float x, ToolMode mode) {
        Image button = new Image(loadTexture(asset));
        button.setScaling(Scaling.fit);
        button.setBounds(x, 644f, 58f, 58f);
        button.setTouchable(Touchable.enabled);
        button.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float localX, float localY) {
                if (paused || !isRunning()) {
                    return;
                }
                toolMode = toolMode == mode ? ToolMode.NONE : mode;
                actionLabel.setText(toolMode == ToolMode.NONE
                        ? "" : toolMode.name().replace('_', ' '));
            }
        });
        hud.addActor(button);
    }

    private BattlefieldMissionObjectives.MissionInfo missionInfo() {
        return new BattlefieldMissionObjectives.MissionInfo(
                "ZOMBOTANY — LEVEL " + session.getConfig().getLevelNumber(),
                List.of(
                        "Plant your selected Adventure plants and defend the lawn.",
                        "Defeat every plant-headed zombie before time expires."));
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean onDragStart(PlantType type) {
        if (!battlefieldBuilt || paused || !isRunning() || toolMode != ToolMode.NONE
                || type == null || !state().getSelection().contains(type)) {
            return false;
        }
        var spec = app.getPlantSpecSource().specOf(type);
        if (spec == null || world().isOnCooldown(type)
                || world().getSunBalance() < spec.getSunCost()) {
            actionLabel.setText(spec == null ? "NO PLANT DATA"
                    : world().isOnCooldown(type) ? "SEED IS RECHARGING" : "NOT ENOUGH SUN");
            return false;
        }
        dragging = true;
        game.getAudioManager().play(AudioCue.PLANT_SELECT);
        dragGhost = createPlantGhost(type);
        if (dragGhost != null) {
            interactionLayer.addActor(dragGhost);
            dragGhost.toFront();
        }
        return true;
    }

    @Override
    public void onDragMove(PlantType type, float stageX, float stageY) {
        int[] cell = layout.screenToCell(stageX, stageY);
        if (cell[0] >= 0) {
            Rectangle bounds = layout.cellBounds(cell[0], cell[1]);
            showHover(bounds);
            positionGhost(bounds);
            return;
        }
        hideHover();
        if (dragGhost != null) {
            Rectangle sample = layout.cellBounds(0, 0);
            float width = sample.width * PLANT_BOUNDS_SCALE;
            float height = sample.height * PLANT_BOUNDS_SCALE;
            dragGhost.setBounds(stageX - width * .5f, stageY - height * .5f,
                    width, height);
        }
    }

    @Override
    public void onDragEnd(PlantType type, float stageX, float stageY) {
        dragging = false;
        removeDragGhost();
        hideHover();
        int[] cell = layout.screenToCell(stageX, stageY);
        if (cell[0] < 0 || !isRunning()) {
            return;
        }
        Result<String> result = session.executeStrategyCommand(
                "plant plant -t " + type.name() + " -l ("
                        + cell[1] + ", " + cell[0] + ")");
        showResult(result);
        if (result.getStatus()) {
            game.getAudioManager().play(AudioCue.PLANT_PLACE);
        }
        syncScene();
    }

    private Group createPlantGhost(PlantType type) {
        Group ghost = new Group();
        ghost.setTouchable(Touchable.disabled);
        String path = pamPlayer == null ? null
                : PlantAnimationCatalog.resolveExistingPamPath(type, pamRoot);
        if (path != null) {
            PamEnvironmentActor animation = new PamEnvironmentActor(
                    pamPlayer, path,
                    PlantAnimationCatalog.clipName(type, PlantAnimationState.IDLE),
                    PLANT_PAM_SCALE, 0f, 0f);
            animation.setFallbackTexture(plantTexture(type));
            animation.setIdleClips(PlantAnimationCatalog.idleClipSequence(type));
            animation.resumeIdleCycle();
            animation.setColor(1f, 1f, 1f, .72f);
            animation.setTouchable(Touchable.disabled);
            ghost.addActor(animation);
        } else {
            Texture texture = plantTexture(type);
            if (texture == null) {
                return null;
            }
            Image image = new Image(texture);
            image.setScaling(Scaling.fit);
            image.setColor(1f, 1f, 1f, .72f);
            image.setTouchable(Touchable.disabled);
            ghost.addActor(image);
        }
        return ghost;
    }

    private void positionGhost(Rectangle cell) {
        if (dragGhost == null) {
            return;
        }
        float width = cell.width * PLANT_BOUNDS_SCALE;
        float height = cell.height * PLANT_BOUNDS_SCALE;
        dragGhost.setBounds(
                cell.x + (cell.width - width) * .5f,
                cell.y + (cell.height - height) * .5f,
                width, height);
        for (Actor child : dragGhost.getChildren()) {
            child.setBounds(0f, 0f, width, height);
        }
    }

    private void showHover(Rectangle bounds) {
        if (hoverHighlight != null) {
            hoverHighlight.setBounds(bounds.x, bounds.y, bounds.width, bounds.height);
            hoverHighlight.setVisible(true);
        }
    }

    private void hideHover() {
        if (hoverHighlight != null) {
            hoverHighlight.setVisible(false);
        }
    }

    private void removeDragGhost() {
        if (dragGhost != null) {
            dragGhost.remove();
            dragGhost = null;
        }
    }

    private void handleToolClick() {
        if (!battlefieldBuilt || paused || !isRunning() || toolMode == ToolMode.NONE
                || !Gdx.input.isButtonJustPressed(Input.Buttons.LEFT)) {
            return;
        }
        Vector2 pointer = stage.getViewport().unproject(
                new Vector2(Gdx.input.getX(), Gdx.input.getY()));
        int[] cell = layout.screenToCell(pointer.x, pointer.y);
        if (cell[0] < 0) {
            return;
        }
        ToolMode appliedTool = toolMode;
        Result<String> result = appliedTool == ToolMode.SHOVEL
                ? boardController.pluckPlant(cell[1], cell[0])
                : boardController.feedPlant(cell[1], cell[0]);
        showResult(result);
        if (result.getStatus()) {
            game.getAudioManager().play(appliedTool == ToolMode.SHOVEL
                    ? AudioCue.SHOVEL : AudioCue.PLANT_FOOD_USE);
            toolMode = ToolMode.NONE;
        }
        syncScene();
    }

    // ---------------------------------------------------------------- synchronization

    private void syncScene() {
        if (!battlefieldBuilt) {
            return;
        }
        plantActors.sync(world());
        if (zombieActors != null) {
            zombieActors.sync(world());
        }
        syncTraitActors();
        syncPeaProjectiles();
        syncSuns();
        syncHud();
        if (mowerLayer != null) {
            mowerLayer.sync(world());
        }
        seedBank.sync(
                world().getSunBalance(),
                world()::isOnCooldown,
                type -> world().getCooldownRemaining(type) / 10d,
                ignored -> false);
    }

    private void syncTraitActors() {
        Map<ZombieInstance, ZombotanyTrait> live = state().getVariants();
        traitActors.entrySet().removeIf(entry -> {
            if (live.containsKey(entry.getKey()) && !entry.getKey().isDead()) {
                return false;
            }
            entry.getValue().addAction(Actions.sequence(
                    Actions.fadeOut(.18f), Actions.removeActor()));
            renderedTraitAttacks.remove(entry.getKey());
            return true;
        });
        for (Map.Entry<ZombieInstance, ZombotanyTrait> entry : live.entrySet()) {
            ZombieInstance zombie = entry.getKey();
            if (zombie.isDead()) {
                continue;
            }
            Group actor = traitActors.computeIfAbsent(
                    zombie, ignored -> createTraitActor(entry.getValue()));
            positionTraitActor(actor, zombie);
            syncTraitAnimation(actor, zombie, entry.getValue());
        }
    }

    private Group createTraitActor(ZombotanyTrait trait) {
        PlantType headType = plantTypeFor(trait);
        Group group = new Group();
        group.setName(trait.name());
        group.setTouchable(Touchable.disabled);
        String path = pamPlayer == null ? null
                : PlantAnimationCatalog.resolveExistingPamPath(headType, pamRoot);
        if (path != null) {
            PamEnvironmentActor head = new PamEnvironmentActor(
                    pamPlayer, path,
                    PlantAnimationCatalog.clipName(headType, PlantAnimationState.IDLE),
                    .36f, 0f, 0f);
            head.setFallbackTexture(plantTexture(headType));
            head.setName("trait-animation");
            head.setMirroredX(trait == ZombotanyTrait.PEASHOOTER);
            head.setIdleClips(PlantAnimationCatalog.idleClipSequence(headType));
            head.resumeIdleCycle();
            head.setTouchable(Touchable.disabled);
            group.addActor(head);
        } else {
            Texture texture = plantTexture(headType);
            if (texture != null) {
                Image head = new Image(texture);
                head.setScaling(Scaling.fit);
                if (trait == ZombotanyTrait.PEASHOOTER) {
                    head.setScaleX(-1f);
                }
                head.setTouchable(Touchable.disabled);
                group.addActor(head);
            }
        }
        traitLayer.addActor(group);
        return group;
    }

    private void syncTraitAnimation(
            Group group,
            ZombieInstance zombie,
            ZombotanyTrait trait
    ) {
        Actor visual = group.findActor("trait-animation");
        if (!(visual instanceof PamEnvironmentActor head)) {
            return;
        }
        int sequence = zombie.getIntState("ZOMBOTANY_ATTACK_SEQUENCE", 0);
        int rendered = renderedTraitAttacks.getOrDefault(zombie, 0);
        if (sequence <= rendered) {
            if (trait == ZombotanyTrait.WALL_NUT) {
                double hpRatio = zombie.getMaxHealth() <= 0 ? 0d
                        : zombie.getHp() / (double) zombie.getMaxHealth();
                String damageClip = PlantAnimationCatalog.damageStageClip(
                        PlantType.WALL_NUT, hpRatio);
                if (damageClip != null) {
                    head.setClip(damageClip);
                } else {
                    head.resumeIdleCycle();
                }
            }
            return;
        }
        renderedTraitAttacks.put(zombie, sequence);
        PlantType type = trait.getHeadPlantType();
        head.restartClip(PlantAnimationCatalog.attackClipName(type));
        group.clearActions();
        group.addAction(Actions.sequence(
                Actions.delay((float) ProjectileAssetCatalog.attackWindowSeconds(type)),
                Actions.run(head::resumeIdleCycle)));
    }

    private void positionTraitActor(Group actor, ZombieInstance zombie) {
        int column = MathUtils.clamp((int) Math.floor(zombie.getX()),
                0, BattlefieldLayout.COLUMNS - 1);
        Rectangle cell = layout.cellBounds(zombie.getRow(), column);
        float fraction = (float) (zombie.getX() - Math.floor(zombie.getX()));
        float centerX = cell.x + fraction * cell.width;
        float width = cell.width * .60f;
        float height = cell.height * .66f;
        actor.setBounds(centerX - width * .47f,
                cell.y + cell.height * .78f, width, height);
        for (Actor child : actor.getChildren()) {
            child.setBounds(0f, 0f, width, height);
            child.setOrigin(Align.center);
        }
    }

    private void syncPeaProjectiles() {
        List<ZombotanyProjectile> live = state().getProjectiles();
        peaActors.entrySet().removeIf(entry -> {
            if (live.contains(entry.getKey()) && entry.getKey().isActive()) {
                return false;
            }
            entry.getValue().remove();
            return true;
        });
        if (pamPlayer == null || pamTextures == null) {
            return;
        }
        ProjectileAssetCatalog.VisualSpec spec =
                ProjectileAssetCatalog.forPlantType(PlantType.PEASHOOTER);
        for (ZombotanyProjectile projectile : live) {
            if (!projectile.isActive()) {
                continue;
            }
            ProjectileVisualActor actor = peaActors.get(projectile);
            if (actor == null) {
                actor = new ProjectileVisualActor(pamPlayer, pamTextures);
                actor.updateStyle(spec);
                actor.setExternallyDriven(true);
                peaActors.put(projectile, actor);
                effectLayer.addActor(actor);
            }
            int column = MathUtils.clamp((int) Math.floor(projectile.getX()),
                    0, BattlefieldLayout.COLUMNS - 1);
            Rectangle cell = layout.cellBounds(projectile.getRow(), column);
            float fraction = (float) (projectile.getX() - Math.floor(projectile.getX()));
            float size = Math.min(cell.width, cell.height) * spec.sizeTiles();
            actor.setTarget(cell.x + fraction * cell.width,
                    cell.y + cell.height * .61f, size);
        }
    }

    private void syncSuns() {
        List<Sun> live = world().getSuns();
        sunActors.entrySet().removeIf(entry -> {
            if (live.contains(entry.getKey())) {
                return false;
            }
            entry.getValue().remove();
            return true;
        });
        for (Sun sun : live) {
            Actor actor = sunActors.get(sun);
            if (actor == null) {
                actor = createSunActor(sun);
                if (actor == null) {
                    continue;
                }
                sunActors.put(sun, actor);
                pickupLayer.addActor(actor);
            }
            if (actor instanceof PamEnvironmentActor animation) {
                animation.setClip(sunClip(sun.getType()));
            }
            positionSunActor(actor, sun);
        }
    }

    private Actor createSunActor(Sun sun) {
        if (pamPlayer != null && pamAssetExists(SUN_PAM)) {
            PamEnvironmentActor animation = new PamEnvironmentActor(
                    pamPlayer, SUN_PAM, sunClip(sun.getType()), .34f, 0f, 0f);
            animation.setTouchable(Touchable.disabled);
            return animation;
        }
        Texture texture = loadTexture(HUD_ROOT + "sun.png");
        if (texture == null) {
            return null;
        }
        Image image = new Image(texture);
        image.setScaling(Scaling.fit);
        image.setTouchable(Touchable.disabled);
        return image;
    }

    private void positionSunActor(Actor actor, Sun sun) {
        Rectangle cell = layout.cellBounds(sun.getTileY(), sun.getTileX());
        float x = cell.x;
        float y = cell.y;
        if (sun.isFalling()) {
            float progress = MathUtils.clamp((float) sun.getFallProgress(), 0f, 1f);
            float startY = HEIGHT + cell.height * .15f;
            y = startY + (cell.y - startY) * progress;
            x += MathUtils.sin(progress * MathUtils.PI * 3f) * cell.width * .045f;
        }
        actor.setBounds(x, y, cell.width, cell.height);
    }

    private void updateSunCollection() {
        if (!battlefieldBuilt || paused || !isRunning() || sunActors.isEmpty()) {
            return;
        }
        Vector2 pointer = stage.getViewport().unproject(
                new Vector2(Gdx.input.getX(), Gdx.input.getY()));
        for (Map.Entry<Sun, Actor> entry : new ArrayList<>(sunActors.entrySet())) {
            Actor actor = entry.getValue();
            float insetX = actor.getWidth() * .19f;
            float insetY = actor.getHeight() * .19f;
            if (pointer.x < actor.getX() + insetX
                    || pointer.x > actor.getX() + actor.getWidth() - insetX
                    || pointer.y < actor.getY() + insetY
                    || pointer.y > actor.getY() + actor.getHeight() - insetY) {
                continue;
            }
            var collected = session.getSimulation().collectSun(
                    entry.getKey().getTileX(), entry.getKey().getTileY());
            if (collected.isCollected()) {
                game.getAudioManager().play(AudioCue.SUN_COLLECT);
                actor.remove();
                sunActors.remove(entry.getKey());
                actionLabel.setText(collected.isExploded()
                        ? "RADIOACTIVE SUN EXPLODED"
                        : "COLLECTED " + collected.getGained() + " SUN");
                syncHud();
            }
            return;
        }
    }

    private String sunClip(SunType type) {
        if (type == SunType.SPECIAL) {
            return "blue";
        }
        if (type == SunType.RADIOACTIVE) {
            return "transition_red";
        }
        return "animation";
    }

    private void syncHud() {
        int spawned = state().getSpawnedCount();
        int total = state().getRules().getZombieCount();
        int live = 0;
        for (ZombieInstance zombie : world().getZombieInstances()) {
            if (!zombie.isDead()) {
                live++;
            }
        }
        int defeated = Math.max(0, spawned - live);
        sunLabel.setText(Integer.toString(world().getSunBalance()));
        plantFoodLabel.setText(world().getPlantFood() + "/" + SimulationWorld.MAX_PLANT_FOOD);
        defeatedLabel.setText("DEFEATED  " + defeated + "/" + total);
        threatLabel.setText("THREATS  " + live);
        long remaining = Math.max(0L, session.getConfig().getTimeLimitTicks()
                - session.getSimulation().getCurrentTick());
        timeLabel.setText("TIME  " + (int) Math.ceil(remaining / 10f) + "s");
        float ratio = total <= 0 ? 0f : defeated / (float) total;
        float width = 244f * MathUtils.clamp(ratio, 0f, 1f);
        progressFill.setBounds(512f, 689f, width, 17f);
        progressHead.setX(512f + width - 17f);
    }

    // ---------------------------------------------------------------- lifecycle

    private void advanceSimulation(float delta) {
        if (!battlefieldBuilt || !isRunning()) {
            showOutcomeIfNeeded();
            return;
        }
        if (paused) {
            return;
        }
        tickAccumulator += Math.min(delta * GameplaySettings.gameSpeedMultiplier(), .25f);
        int ticks = (int) (tickAccumulator / TICK_SECONDS);
        if (ticks > 0) {
            ticks = Math.min(ticks, 4);
            tickAccumulator -= ticks * TICK_SECONDS;
            Result<List<String>> result = app.getMiniGameController().advance(
                    Store.getLoggedInUser(), ticks);
            if (!result.getStatus()) {
                showResult(result);
            } else {
                game.getAudioManager().playEventMessages(result.getData());
            }
        }
        syncAccumulator += delta;
        if (syncAccumulator >= .03f) {
            syncAccumulator = 0f;
            syncScene();
        }
        showOutcomeIfNeeded();
    }

    private void showOutcomeIfNeeded() {
        if (!battlefieldBuilt || outcomeDisplayed || isRunning()
                || (session.getState() != MiniGameLifecycleState.WON
                && session.getState() != MiniGameLifecycleState.LOST)) {
            return;
        }
        outcomeDisplayed = true;
        paused = true;
        GameOutcome outcome = session.getState() == MiniGameLifecycleState.WON
                ? GameOutcome.WON : GameOutcome.LOST;
        pauseOutcomeLayer.showOutcome(outcome,
                "ZOMBOTANY — LEVEL " + session.getConfig().getLevelNumber());
    }

    private void togglePause() {
        if (outcomeDisplayed) {
            return;
        }
        paused = !paused;
        dragging = false;
        removeDragGhost();
        hideHover();
        pauseOutcomeLayer.setPaused(paused);
        actionLabel.setText(paused ? "PAUSED" : "");
    }

    private void resumeFromPause() {
        if (!paused || outcomeDisplayed) {
            return;
        }
        paused = false;
        tickAccumulator = 0f;
        pauseOutcomeLayer.setPaused(false);
        actionLabel.setText("");
    }

    private void retryLevel() {
        app.getTravelController().page("minigame");
        Result<MiniGameSession> selected = app.getTravelController().selectMiniGame(
                MiniGameId.ZOMBOTANY.getToken(), session.getConfig().getLevelNumber());
        if (!selected.getStatus() || selected.getData() == null) {
            showResult(selected);
            return;
        }
        game.openActiveMiniGame();
    }

    private void saveAndExit() {
        if (app.getUserService() != null) {
            app.getUserService().saveUsers();
        }
        leaveGame();
    }

    private void leaveGame() {
        if (isRunning()) {
            app.getMiniGameController().forfeit(Store.getLoggedInUser());
        } else if (session.getState() == MiniGameLifecycleState.SELECTED) {
            Store.setActiveMiniGameSession(null);
            Store.setCurrentMenu(model.enums.MenuName.TRAVEL_LOG);
        }
        game.setScreen(new TravelLogScreen(game, app, TravelLogPage.MINIGAME));
    }

    private void enablePlantTestingCheats() {
        if (!isDebugModeEnabled()) {
            actionLabel.setText("ENABLE DEBUG MODE IN SETTINGS");
            return;
        }
        Result<String> result = boardController.cheatEnablePlantTesting();
        plantTestingCheatsEnabled = result.getStatus();
        showResult(result);
    }

    private void addPlantFoodCheat() {
        if (!isDebugModeEnabled()) {
            actionLabel.setText("ENABLE DEBUG MODE IN SETTINGS");
            return;
        }
        showResult(boardController.cheatAddPlantFood());
    }

    private void showResult(Result<?> result) {
        if (result == null || actionLabel == null) {
            return;
        }
        String message = result.getMessage();
        actionLabel.setText(message == null ? "" : message.toUpperCase(Locale.ROOT));
        actionLabel.setColor(result.getStatus() ? GOLD : RED);
    }

    // ---------------------------------------------------------------- helpers

    private ZombotanyState state() {
        ZombotanyState state = session.getStrategyState(ZombotanyState.class);
        if (state == null) {
            throw new IllegalStateException("Zombotany state is not initialized.");
        }
        return state;
    }

    private SimulationWorld world() {
        return session.getSimulation().getWorld();
    }

    private boolean isRunning() {
        return session.getState() == MiniGameLifecycleState.RUNNING;
    }

    private boolean isDebugModeEnabled() {
        User user = Store.getLoggedInUser();
        return user != null && user.getSettings() != null
                && user.getSettings().isDebugMode();
    }

    private boolean isGridVisible() {
        User user = Store.getLoggedInUser();
        return user != null && user.getSettings() != null
                && user.getSettings().isGridVisible();
    }

    private PlantType plantTypeFor(ZombotanyTrait trait) {
        return trait.getHeadPlantType();
    }

    private String displayName(PlantType type) {
        String value = type.name().toLowerCase(Locale.ROOT).replace('_', ' ');
        StringBuilder result = new StringBuilder();
        for (String word : value.split(" ")) {
            if (!result.isEmpty()) {
                result.append(' ');
            }
            result.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return result.toString();
    }

    private Texture plantTexture(PlantType type) {
        return loadTexture(PlantIconCatalog.assetPath(type));
    }

    private void initializePam() {
        try {
            FileHandle assets = Gdx.files.internal("pvz-asset-browser/pvz-assets");
            if (!assets.exists()) {
                assets = Gdx.files.local("pvz-asset-browser/pvz-assets");
            }
            if (!assets.exists()) {
                return;
            }
            pamRoot = assets;
            pamTextures = new TextureBank(PamAssetQuality.bestResolution(assets), assets);
            pamPlayer = new PamPlayer(pamTextures, assets);
        } catch (RuntimeException exception) {
            pamRoot = null;
            pamTextures = null;
            pamPlayer = null;
            Gdx.app.error("ZombotanyScreen",
                    "Could not initialize Zombotany PAM assets", exception);
        }
    }

    private boolean pamAssetExists(String path) {
        return pamRoot != null && path != null
                && (pamRoot.child(path).exists()
                || pamRoot.child("IMAGES").child(path).exists());
    }

    private Texture loadTexture(String path) {
        if (path == null) {
            return null;
        }
        if (textures.containsKey(path)) {
            return textures.get(path);
        }
        try {
            Texture texture = TextureQuality.load(path);
            textures.put(path, texture);
            return texture;
        } catch (RuntimeException exception) {
            Gdx.app.error("ZombotanyScreen", "Missing optional texture " + path, exception);
            textures.put(path, null);
            return null;
        }
    }

    private Texture makeWhiteTexture() {
        Pixmap pixmap = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        pixmap.setColor(Color.WHITE);
        pixmap.fill();
        Texture texture = new Texture(pixmap);
        pixmap.dispose();
        generatedTextures.add(texture);
        return texture;
    }

    private Group fullScreenGroup() {
        Group group = new Group();
        group.setBounds(0f, 0f, WIDTH, HEIGHT);
        return group;
    }

    @Override
    public void render(float delta) {
        if (battlefieldBuilt) {
            if (!paused && Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) {
                togglePause();
            }
            if (!paused && Gdx.input.isKeyJustPressed(Input.Keys.C)) {
                enablePlantTestingCheats();
            }
            if (!paused && Gdx.input.isKeyJustPressed(Input.Keys.P)) {
                addPlantFoodCheat();
            }
            if (plantTestingCheatsEnabled) {
                boardController.maintainPlantTestingCheat();
            }
            advanceSimulation(delta);
            updateSunCollection();
            handleToolClick();
        }
        if (pamTextures != null) {
            pamTextures.update();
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

    @Override public void pause() { }
    @Override public void resume() { }
    @Override public void hide() { }

    @Override
    public void dispose() {
        if (plantActors != null) {
            plantActors.clear();
        }
        if (zombieActors != null) {
            zombieActors.clear();
        }
        traitActors.clear();
        renderedTraitAttacks.clear();
        peaActors.clear();
        sunActors.clear();
        if (stage != null) {
            stage.dispose();
        }
        for (Texture texture : textures.values()) {
            if (texture != null) {
                texture.dispose();
            }
        }
        for (Texture texture : generatedTextures) {
            texture.dispose();
        }
        textures.clear();
        generatedTextures.clear();
        if (pamTextures != null) {
            pamTextures.dispose();
            pamTextures = null;
        }
        pamPlayer = null;
        pamRoot = null;
    }
}
