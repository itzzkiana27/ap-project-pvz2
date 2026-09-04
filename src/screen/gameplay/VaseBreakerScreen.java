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
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Scaling;
import com.badlogic.gdx.utils.viewport.FitViewport;
import controller.App;
import model.miniGame.MiniGameBoardController;
import model.Result;
import model.Store;
import model.enums.PlantType;
import model.enums.VaseContentType;
import model.enums.ZombieType;
import model.miniGame.MiniGameId;
import model.miniGame.MiniGameLifecycleState;
import model.miniGame.MiniGameSession;
import model.miniGame.SeedPacket;
import model.miniGame.Vase;
import model.miniGame.VaseBreakerState;
import model.sim.SimulationWorld;
import model.sim.board.DefaultPlantSpecSource;
import model.sim.board.PlantInstance;
import model.inGame.plant.PlantRegistry;
import model.inGame.GameOutcome;
import model.inGame.projectile.ProjectileFactory;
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
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Playable Scene2D front end for the existing three-level Vasebreaker model. */
public final class VaseBreakerScreen implements Screen, BattlefieldSeedBank.SeedDragHandler {
    private static final float WIDTH = 1280f;
    private static final float HEIGHT = 720f;
    private static final float TICK_SECONDS = 0.1f;
    private static final String HUD_ROOT = "ui/gameplay/hud/";
    private static final float VASE_PAM_SCALE = .42f;
    private static final float VASE_BREAK_SECONDS = 1.80f;
    private static final float PLANT_PAM_SCALE = .62f;
    private static final float PLANT_ANIMATION_SCALE = 1.75f;

    private static final String BROWN_VASE_PAM =
            "768/FULL/VASEBREAKER/VASE_BROWN/VASE_BROWN.PAM";
    private static final String GREEN_VASE_PAM =
            "768/FULL/VASEBREAKER/VASE_GREEN/VASE_GREEN.PAM";
    private static final String GARGANTUAR_VASE_PAM =
            "768/FULL/VASEBREAKER/VASE_GARGANTUAR/VASE_GARGANTUAR.PAM";
    private static final String HIGHLIGHT_PAM =
            "768/INITIAL/ZEN_GARDEN/HIGHLIGHT/HIGHLIGHT.PAM";
    private static final String PLANT_FOOD_PAM =
            "768/INITIAL/EFFECTS/PLANTFOOD_PICKUP/PLANTFOOD_PICKUP.PAM";
    private static final String PLANT_FOOD_FX_PAM =
            "768/INITIAL/EFFECTS/PLANTFOOD_FX/PLANTFOOD_FX.PAM";
    private static final String SUN_PAM =
            "768/INITIAL/EFFECTS/SUN/SUN.PAM";

    private static final Color HUD_BLUE = new Color(.035f, .18f, .30f, .96f);
    private static final Color GRID_LIGHT = new Color(1f, .91f, .49f, .12f);
    private static final Color GRID_DARK = new Color(.08f, .18f, .08f, .10f);
    private static final Color GOLD = new Color(1f, .78f, .08f, 1f);
    private static final Color CYAN = new Color(.18f, .92f, 1f, 1f);

    private final PvzGame game;
    private final App app;
    private final MiniGameSession session;
    private final Map<String, Texture> textures = new LinkedHashMap<>();
    private final ArrayList<Texture> generatedTextures = new ArrayList<>();

    private Stage stage;
    private Skin skin;
    private BattlefieldLayout layout;
    private Texture whiteTexture;
    private Texture normalVaseTexture;
    private Texture plantVaseTexture;
    private Texture gargantuarVaseTexture;
    private FileHandle pamRoot;
    private TextureBank pamTextures;
    private PamPlayer pamPlayer;

    private Group entityLayer;
    private Group pickupLayer;
    private Group effectLayer;
    private Group vaseLayer;
    private Group vaseBreakLayer;
    private BattlefieldConveyorBelt packetBelt;
    private Group interactionLayer;
    private Group hudLayer;
    private BattlefieldPauseOutcomeLayer pauseOutcomeLayer;
    private MiniGameMowerLayer mowerLayer;
    private SimulationPlantActorManager adventurePlantActors;
    private SimulationZombieActorManager adventureZombieActors;
    private PamEnvironmentActor dragGhost;
    private PamEnvironmentActor hoverHighlight;
    private PamEnvironmentActor selectedHighlight;
    private Image toolCursor;
    private Image plantFoodCursor;
    private Image shovelButtonBackground;
    private Image plantFoodButtonBackground;
    private Image waveFill;
    private Image waveHead;
    private Label sunLabel;
    private Label plantFoodLabel;
    private Label progressLabel;
    private Label threatLabel;
    private Label timeLabel;
    private Label instructionLabel;
    private Label actionLabel;

    private float tickAccumulator;
    private float syncAccumulator;
    private int armedPacketId = -1;
    private int renderedBrokenVaseCount = -1;
    private ToolMode toolMode = ToolMode.NONE;
    private boolean paused;
    private boolean outcomeDisplayed;
    private boolean plantTestingCheatsEnabled;
    private MiniGameBoardController boardController;
    private boolean draggingPlant;
    // Fallback-only actors retained for reduced asset packs without PAM data.
    private final Map<String, Group> plantActors = new LinkedHashMap<>();
    private final Map<Long, Group> zombieActors = new LinkedHashMap<>();
    private final Map<Long, ZombieType> zombieActorTypes = new LinkedHashMap<>();
    private final Map<PlantInstance, Double> renderedPlantAttacks =
            new IdentityHashMap<>();
    private final Map<Sun, PamEnvironmentActor> sunPickupActors =
            new IdentityHashMap<>();

    private enum ToolMode {
        NONE,
        SHOVEL,
        PLANT_FOOD
    }

    public VaseBreakerScreen(PvzGame game, App app, MiniGameSession session) {
        if (game == null || app == null || session == null
                || session.getDefinition().getId() != MiniGameId.VASE_BREAKER) {
            throw new IllegalArgumentException("A running Vasebreaker session is required.");
        }
        this.game = game;
        this.app = app;
        this.session = session;
    }

    @Override
    public void show() {
        System.out.println("[VaseBreaker] ACTIVE SCREEN = screen.gameplay.VaseBreakerScreen");
        stage = new Stage(new FitViewport(WIDTH, HEIGHT));
        skin = PvzSkin.get();
        layout = new BattlefieldLayout(BattlefieldTheme.ANCIENT_EGYPT, WIDTH, HEIGHT);
        initializePam();
        boardController = new MiniGameBoardController(
                session.getSimulation().getWorld(),
                null,
                new DefaultPlantSpecSource(PlantRegistry.getDefault()));
        whiteTexture = makeWhiteTexture();
        normalVaseTexture = makeVaseTexture(
                new Color(.82f, .50f, .22f, 1f), new Color(.39f, .18f, .07f, 1f));
        plantVaseTexture = makeVaseTexture(
                new Color(.37f, .78f, .31f, 1f), new Color(.10f, .34f, .10f, 1f));
        gargantuarVaseTexture = makeVaseTexture(
                new Color(.75f, .22f, .18f, 1f), new Color(.34f, .05f, .04f, 1f));
        buildScene();
        syncScene();
        Gdx.input.setInputProcessor(stage);
    }

    private void buildScene() {
        Image background = new Image(loadTexture(BattlefieldTheme.ANCIENT_EGYPT.backgroundAsset()));
        background.setScaling(Scaling.fill);
        background.setFillParent(true);
        stage.addActor(background);

        stage.addActor(buildGridAndInput());

        mowerLayer = new MiniGameMowerLayer(
                BattlefieldTheme.ANCIENT_EGYPT,
                layout,
                pamPlayer,
                pamRoot,
                session.getSimulation().getWorld());
        stage.addActor(mowerLayer);

        entityLayer = fullScreenGroup();
        stage.addActor(entityLayer);
        pickupLayer = fullScreenGroup();
        pickupLayer.setTouchable(Touchable.disabled);
        stage.addActor(pickupLayer);
        effectLayer = fullScreenGroup();
        effectLayer.setTouchable(Touchable.disabled);
        stage.addActor(effectLayer);
        if (pamPlayer != null) {
            adventurePlantActors = new SimulationPlantActorManager(
                    entityLayer,
                    effectLayer,
                    layout,
                    pamPlayer,
                    pamTextures,
                    pamRoot,
                    this::plantTexture);
            adventureZombieActors = new SimulationZombieActorManager(
                    entityLayer, layout, pamPlayer);
        }
        vaseLayer = fullScreenGroup();
        stage.addActor(vaseLayer);
        vaseBreakLayer = fullScreenGroup();
        stage.addActor(vaseBreakLayer);
        packetBelt = new BattlefieldConveyorBelt(
                whiteTexture,
                loadTexture("ui/collection/ready.png"),
                loadTexture("ui/collection/selected.png"),
                skin,
                this::plantTexture,
                this,
                pamTextures);
        stage.addActor(packetBelt.actor());
        interactionLayer = buildInteractionLayer();
        stage.addActor(interactionLayer);

        hudLayer = buildHud();
        stage.addActor(hudLayer);
        Phase2WalletHud.addFullBottomRight(stage, app.getGameController(), skin);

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
                vaseBreakerMissionInfo(),
                this::resumeFromPause,
                this::retryLevel,
                this::saveAndExitMiniGame,
                this::leaveGame
        );
        stage.addActor(pauseOutcomeLayer.root());
    }

    private BattlefieldMissionObjectives.MissionInfo vaseBreakerMissionInfo() {
        return new BattlefieldMissionObjectives.MissionInfo(
                "VASEBREAKER — LEVEL " + session.getConfig().getLevelNumber(),
                List.of(
                        "Break every vase and defeat every released zombie.",
                        "Drag collected plant packets onto empty lawn tiles."
                )
        );
    }

    private Group buildGridAndInput() {
        Group grid = fullScreenGroup();
        for (int row = 0; row < BattlefieldLayout.ROWS; row++) {
            for (int column = 0; column < BattlefieldLayout.COLUMNS; column++) {
                Rectangle cell = layout.cellBounds(row, column);
                Image hitArea = new Image(whiteTexture);
                hitArea.setBounds(cell.x + 1f, cell.y + 1f, cell.width - 2f, cell.height - 2f);
                hitArea.setColor((row + column) % 2 == 0 ? GRID_LIGHT : GRID_DARK);
                hitArea.setVisible(isGridVisible());
                // Board actions use the same cell-selector polling as adventure
                // gameplay, so decorative actors cannot swallow a tile click.
                hitArea.setTouchable(Touchable.disabled);
                grid.addActor(hitArea);
            }
        }
        return grid;
    }

    private Group buildInteractionLayer() {
        Group group = fullScreenGroup();
        group.setTouchable(Touchable.disabled);
        if (pamPlayer != null && pamAssetExists(HIGHLIGHT_PAM)) {
            hoverHighlight = new PamEnvironmentActor(
                    pamPlayer, HIGHLIGHT_PAM, "hover", .47f, 0f, 0f);
            hoverHighlight.setTouchable(Touchable.disabled);
            hoverHighlight.setVisible(false);
            group.addActor(hoverHighlight);

            selectedHighlight = new PamEnvironmentActor(
                    pamPlayer, HIGHLIGHT_PAM, "default", .44f, 0f, 0f);
            selectedHighlight.setTouchable(Touchable.disabled);
            selectedHighlight.setVisible(false);
            group.addActor(selectedHighlight);
        }

        toolCursor = new Image(loadTexture(HUD_ROOT + "shovel.png"));
        toolCursor.setScaling(Scaling.fit);
        toolCursor.setTouchable(Touchable.disabled);
        toolCursor.setVisible(false);
        toolCursor.setOrigin(Align.center);
        group.addActor(toolCursor);

        plantFoodCursor = new Image(loadTexture(HUD_ROOT + "plantfood_leaf.png"));
        plantFoodCursor.setScaling(Scaling.fit);
        plantFoodCursor.setTouchable(Touchable.disabled);
        plantFoodCursor.setVisible(false);
        plantFoodCursor.setOrigin(Align.center);
        group.addActor(plantFoodCursor);
        return group;
    }

    private Group buildHud() {
        Group hud = fullScreenGroup();
        hud.setTouchable(Touchable.childrenOnly);

        Image sunIcon = new Image(loadTexture(HUD_ROOT + "sun.png"));
        sunIcon.setScaling(Scaling.fit);
        sunIcon.setTouchable(Touchable.disabled);
        sunIcon.setBounds(18f, 654f, 52f, 52f);
        hud.addActor(sunIcon);

        Image sunBack = new Image(whiteTexture);
        sunBack.setColor(.02f, .03f, .025f, .58f);
        sunBack.setTouchable(Touchable.disabled);
        sunBack.setBounds(62f, 662f, 74f, 36f);
        hud.addActor(sunBack);

        sunLabel = new Label("0", skin, "medium_outline");
        sunLabel.setAlignment(Align.center);
        sunLabel.setTouchable(Touchable.disabled);
        sunLabel.setBounds(62f, 663f, 74f, 34f);
        hud.addActor(sunLabel);

        hud.addActor(buildPlantFoodButton());

        Label title = new Label(
                "VASEBREAKER  •  LEVEL " + session.getConfig().getLevelNumber(),
                skin, "medium_outline");
        title.setAlignment(Align.center);
        title.setColor(GOLD);
        title.setTouchable(Touchable.disabled);
        title.setBounds(430f, 638f, 420f, 32f);
        hud.addActor(title);

        Image waveTrack = new Image(loadTexture(HUD_ROOT + "progress_meter.png"));
        waveTrack.setScaling(Scaling.stretch);
        waveTrack.setTouchable(Touchable.disabled);
        waveTrack.setBounds(500f, 681f, 273f, 33f);
        hud.addActor(waveTrack);

        waveFill = new Image(loadTexture(HUD_ROOT + "progress_fill.png"));
        waveFill.setScaling(Scaling.stretch);
        waveFill.setTouchable(Touchable.disabled);
        waveFill.setBounds(512f, 689f, 0f, 17f);
        hud.addActor(waveFill);

        Image pole = new Image(loadTexture(HUD_ROOT + "progress_pole.png"));
        pole.setScaling(Scaling.fit);
        pole.setTouchable(Touchable.disabled);
        pole.setBounds(763f, 674f, 25f, 39f);
        hud.addActor(pole);

        Image flag = new Image(loadTexture(HUD_ROOT + "progress_flag.png"));
        flag.setScaling(Scaling.fit);
        flag.setTouchable(Touchable.disabled);
        flag.setBounds(767f, 702f, 27f, 18f);
        hud.addActor(flag);

        waveHead = new Image(loadTexture(HUD_ROOT + "progress_head.png"));
        waveHead.setScaling(Scaling.fit);
        waveHead.setTouchable(Touchable.disabled);
        waveHead.setBounds(491f, 666f, 34f, 38f);
        hud.addActor(waveHead);

        progressLabel = new Label("VASES", skin, "medium_outline");
        progressLabel.setColor(CYAN);
        progressLabel.setAlignment(Align.center);
        progressLabel.setTouchable(Touchable.disabled);
        progressLabel.setBounds(870f, 677f, 145f, 28f);
        hud.addActor(progressLabel);

        threatLabel = new Label("THREATS", skin, "medium_outline");
        threatLabel.setColor(new Color(1f, .52f, .30f, 1f));
        threatLabel.setAlignment(Align.center);
        threatLabel.setTouchable(Touchable.disabled);
        threatLabel.setBounds(1010f, 677f, 150f, 28f);
        hud.addActor(threatLabel);

        timeLabel = new Label("TIME", skin, "medium_outline");
        timeLabel.setAlignment(Align.center);
        timeLabel.setTouchable(Touchable.disabled);
        timeLabel.setBounds(1125f, 618f, 125f, 28f);
        hud.addActor(timeLabel);

        instructionLabel = new Label(
                "Break a vase • choose its plant on the belt • plant on an empty tile",
                skin, "medium_outline");
        instructionLabel.setAlignment(Align.center);
        instructionLabel.setColor(Color.WHITE);
        instructionLabel.setTouchable(Touchable.disabled);
        instructionLabel.setBounds(300f, 42f, 680f, 30f);
        hud.addActor(instructionLabel);

        actionLabel = new Label("", skin, "medium_outline");
        actionLabel.setAlignment(Align.center);
        actionLabel.setColor(GOLD);
        actionLabel.setTouchable(Touchable.disabled);
        actionLabel.setBounds(410f, 10f, 460f, 28f);
        hud.addActor(actionLabel);

        hud.addActor(buildShovelButton());
        hud.addActor(buildPauseButton());
        return hud;
    }

    private Actor buildPlantFoodButton() {
        Group button = new Group();
        button.setBounds(244f, 8f, 250f, 68f);
        button.setTouchable(Touchable.enabled);

        plantFoodButtonBackground = new Image(loadTexture(HUD_ROOT + "plantfood_bank3.png"));
        plantFoodButtonBackground.setScaling(Scaling.fit);
        plantFoodButtonBackground.setTouchable(Touchable.disabled);
        plantFoodButtonBackground.setBounds(0f, 0f, 150f, 68f);
        button.addActor(plantFoodButtonBackground);

        float[] centers = {79f, 102f, 124f};
        for (int index = 0; index < SimulationWorld.MAX_PLANT_FOOD; index++) {
            Image slot = new Image(loadTexture(HUD_ROOT + "plantfood_filled.png"));
            slot.setScaling(Scaling.fit);
            slot.setTouchable(Touchable.disabled);
            slot.setBounds(centers[index] - 9f, 24f, 18f, 18f);
            slot.setName("pf-slot-" + index);
            slot.setVisible(false);
            button.addActor(slot);
        }

        Image leaf = new Image(loadTexture(HUD_ROOT + "plantfood_leaf.png"));
        leaf.setScaling(Scaling.fit);
        leaf.setTouchable(Touchable.disabled);
        leaf.setBounds(9f, 14f, 42f, 42f);
        button.addActor(leaf);

        plantFoodLabel = new Label("0/3", skin, "medium_outline");
        plantFoodLabel.setAlignment(Align.left);
        plantFoodLabel.setTouchable(Touchable.disabled);
        plantFoodLabel.setBounds(151f, 21f, 54f, 26f);
        button.addActor(plantFoodLabel);

        Group plus = new Group();
        plus.setBounds(207f, 14f, 40f, 40f);
        plus.setTouchable(Touchable.enabled);
        Image plusBack = new Image(whiteTexture);
        plusBack.setColor(.24f, .62f, .15f, .96f);
        plusBack.setTouchable(Touchable.disabled);
        plusBack.setBounds(0f, 0f, 40f, 40f);
        plus.addActor(plusBack);
        Label glyph = new Label("+", skin, "medium_outline");
        glyph.setAlignment(Align.center);
        glyph.setTouchable(Touchable.disabled);
        glyph.setBounds(0f, 0f, 40f, 40f);
        plus.addActor(glyph);
        plus.setVisible(isDebugModeEnabled());
        plus.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                event.stop();
                Result<String> result = boardController.cheatAddPlantFood();
                showResult(result);
                animatePlantFoodPickup();
                syncScene();
            }
        });
        button.addActor(plus);

        button.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                if (world().getPlantFood() <= 0) {
                    actionLabel.setText("NO PLANT FOOD");
                    return;
                }
                toggleTool(ToolMode.PLANT_FOOD);
            }
        });
        return button;
    }

    private Actor buildShovelButton() {
        Group button = new Group();
        button.setBounds(1198f, 8f, 62f, 62f);
        button.setTouchable(Touchable.enabled);
        shovelButtonBackground = new Image(loadTexture(HUD_ROOT + "shovel_button.png"));
        shovelButtonBackground.setScaling(Scaling.fit);
        shovelButtonBackground.setTouchable(Touchable.disabled);
        shovelButtonBackground.setBounds(0f, 0f, 62f, 62f);
        button.addActor(shovelButtonBackground);
        button.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                toggleTool(ToolMode.SHOVEL);
            }
        });
        return button;
    }

    private Actor buildPauseButton() {
        Group button = new Group();
        button.setBounds(1200f, 650f, 58f, 58f);
        button.setTouchable(Touchable.enabled);
        Image image = new Image(loadTexture(HUD_ROOT + "pause_button.png"));
        image.setScaling(Scaling.fit);
        image.setTouchable(Touchable.disabled);
        image.setBounds(0f, 0f, 58f, 58f);
        button.addActor(image);
        button.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                togglePause();
            }
        });
        return button;
    }

    private void togglePause() {
        if (outcomeDisplayed) {
            return;
        }
        paused = !paused;
        toolMode = ToolMode.NONE;
        draggingPlant = false;
        if (dragGhost != null) {
            dragGhost.remove();
            dragGhost = null;
        }
        if (hoverHighlight != null) {
            hoverHighlight.setVisible(false);
        }
        if (pauseOutcomeLayer != null) {
            pauseOutcomeLayer.setPaused(paused);
        }
        actionLabel.setText(paused ? "PAUSED" : "");
    }

    private void resumeFromPause() {
        if (!paused || outcomeDisplayed) {
            return;
        }
        paused = false;
        tickAccumulator = 0f;
        if (pauseOutcomeLayer != null) {
            pauseOutcomeLayer.setPaused(false);
        }
        actionLabel.setText("");
    }

    private void saveAndExitMiniGame() {
        if (app.getUserService() != null) {
            app.getUserService().saveUsers();
        }
        leaveGame();
    }

    private SimulationWorld world() {
        return session.getSimulation().getWorld();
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

    private void toggleTool(ToolMode requested) {
        toolMode = toolMode == requested ? ToolMode.NONE : requested;
        if (shovelButtonBackground != null) {
            float tint = toolMode == ToolMode.SHOVEL ? 1f : .82f;
            shovelButtonBackground.setColor(tint, tint, tint, 1f);
        }
        if (plantFoodButtonBackground != null) {
            float tint = toolMode == ToolMode.PLANT_FOOD ? 1f : .84f;
            plantFoodButtonBackground.setColor(tint, tint, tint, 1f);
        }
        actionLabel.setText(switch (toolMode) {
            case SHOVEL -> "SHOVEL SELECTED — CHOOSE A PLANT";
            case PLANT_FOOD -> "PLANT FOOD SELECTED — CHOOSE A PLANT";
            default -> "";
        });
    }

    private void animatePlantFoodPickup() {
        if (pamPlayer == null || hudLayer == null || !pamAssetExists(PLANT_FOOD_PAM)) {
            return;
        }
        PamEnvironmentActor pickup = new PamEnvironmentActor(
                pamPlayer, PLANT_FOOD_PAM, "animation", .27f, 0f, 0f);
        pickup.setTouchable(Touchable.disabled);
        pickup.setBounds(286f, 78f, 90f, 90f);
        pickup.getColor().a = 0f;
        pickup.addAction(Actions.sequence(
                Actions.fadeIn(.12f),
                Actions.delay(.24f),
                Actions.parallel(
                        Actions.fadeOut(.22f),
                        Actions.moveTo(292f, 28f, .22f)),
                Actions.removeActor()));
        hudLayer.addActor(pickup);
        pickup.toFront();
    }

    private void spawnPlantFoodEffect(int row, int column) {
        if (pamPlayer == null || !pamAssetExists(PLANT_FOOD_FX_PAM)) {
            return;
        }
        Rectangle cell = layout.cellBounds(row, column);
        PamTransientEffectActor effect = new PamTransientEffectActor(
                pamPlayer, PLANT_FOOD_FX_PAM, "plantfood",
                .43f, 0f, 3f, 2.5f);
        effect.setBounds(
                cell.x - cell.width * .14f,
                cell.y - cell.height * .21f,
                cell.width * 1.28f,
                cell.height * 1.42f);
        effectLayer.addActor(effect);
    }

    private void syncScene() {
        VaseBreakerState state = vaseState();
        if (state == null) {
            return;
        }
        syncVases(state);
        syncPackets(state);
        syncEntities();
        syncSuns();
        syncHud(state);
    }

    private void syncVases(VaseBreakerState state) {
        int brokenVaseCount = state.getBrokenVaseCount();
        if (brokenVaseCount == renderedBrokenVaseCount) {
            return;
        }
        renderedBrokenVaseCount = brokenVaseCount;
        vaseLayer.clearChildren();
        for (Vase vase : state.getVases()) {
            if (vase.isBroken()) {
                continue;
            }
            Rectangle cell = layout.cellBounds(vase.getY(), vase.getX());
            Actor vaseActor = createVaseActor(vase.getContentType(), cell, "idle");
            // Input is handled by the root capture listener. This prevents an
            // overlay or a PAM actor refresh from swallowing the vase click.
            vaseActor.setTouchable(Touchable.disabled);
            vaseLayer.addActor(vaseActor);
        }
    }

    private Actor createVaseActor(VaseContentType type, Rectangle cell, String clip) {
        String pamPath = vasePamPath(type);
        if (pamPlayer != null && pamAssetExists(pamPath)) {
            PamEnvironmentActor actor = new PamEnvironmentActor(
                    pamPlayer, pamPath, clip, VASE_PAM_SCALE,
                    0f, -cell.height * .015f);
            // The full-cell bounds make the vase easy to select while the PAM
            // itself remains centered on its lawn square.
            actor.setBounds(cell.x, cell.y, cell.width, cell.height);
            return actor;
        }

        Image fallback = new Image(textureFor(type));
        float width = cell.width * .66f;
        float height = cell.height * .88f;
        fallback.setBounds(
                cell.x + (cell.width - width) * .5f,
                cell.y + (cell.height - height) * .50f,
                width, height);
        fallback.setOrigin(Align.center);
        return fallback;
    }

    private void breakVase(Vase vase) {
        if (!isRunning() || vase.isBroken()) {
            return;
        }
        // This screen already owns the exact running session. Execute against it
        // directly so an unrelated Store/menu transition cannot discard the click.
        Result<String> result = session.executeStrategyCommand(
                "break vase -l (" + vase.getX() + ", " + vase.getY() + ")");
        showResult(result);
        if (result.getStatus()) {
            game.getAudioManager().play(AudioCue.VASE_BREAK);
            collectNewPackets();
            Rectangle cell = layout.cellBounds(vase.getY(), vase.getX());
            Actor breakActor = createVaseActor(vase.getContentType(), cell, "break");
            breakActor.setTouchable(Touchable.disabled);
            if (breakActor instanceof PamEnvironmentActor) {
                breakActor.addAction(Actions.sequence(
                        Actions.delay(VASE_BREAK_SECONDS),
                        Actions.removeActor()));
            } else {
                breakActor.addAction(Actions.sequence(
                        Actions.parallel(
                                Actions.scaleTo(1.12f, .75f, .16f),
                                Actions.fadeOut(.16f)),
                        Actions.removeActor()));
            }
            vaseBreakLayer.addActor(breakActor);
        }
        // Execute first, then sync. Previously the frequent scene refresh removed
        // the clicked actor before its delayed action could send this command.
        syncScene();
    }

    private void updateBoardSelector() {
        if (!isRunning() || paused || stage == null || layout == null) {
            if (hoverHighlight != null) {
                hoverHighlight.setVisible(false);
            }
            return;
        }
        if (draggingPlant) {
            return;
        }

        Vector2 pointer = stage.getViewport().unproject(
                new Vector2(Gdx.input.getX(), Gdx.input.getY()));
        if (pointerInside(pointer, 244f, 8f, 250f, 68f)
                || pointerInside(pointer, 1198f, 8f, 62f, 62f)
                || pointerInside(pointer, 1200f, 650f, 58f, 58f)) {
            if (hoverHighlight != null) {
                hoverHighlight.setVisible(false);
            }
            return;
        }
        int[] cell = layout.screenToCell(pointer.x, pointer.y);
        if (cell[0] < 0) {
            if (hoverHighlight != null) {
                hoverHighlight.setVisible(false);
            }
            return;
        }

        int row = cell[0];
        int column = cell[1];
        Rectangle bounds = layout.cellBounds(row, column);
        if (hoverHighlight != null) {
            hoverHighlight.setBounds(bounds.x, bounds.y, bounds.width, bounds.height);
            hoverHighlight.setVisible(true);
        }
        updateToolCursor(bounds);

        if (!Gdx.input.justTouched()) {
            return;
        }

        if (selectedHighlight != null) {
            selectedHighlight.setBounds(bounds.x, bounds.y, bounds.width, bounds.height);
            selectedHighlight.setVisible(true);
        }

        if (toolMode == ToolMode.SHOVEL) {
            Result<String> result = boardController.pluckPlant(column, row);
            if (result.getStatus()) {
                game.getAudioManager().play(AudioCue.SHOVEL);
                toggleTool(ToolMode.NONE);
                syncScene();
            }
            showResult(result);
            return;
        }

        if (toolMode == ToolMode.PLANT_FOOD) {
            Result<String> result = boardController.feedPlant(column, row);
            if (result.getStatus()) {
                game.getAudioManager().play(AudioCue.PLANT_FOOD_USE);
                spawnPlantFoodEffect(row, column);
                toggleTool(ToolMode.NONE);
                syncScene();
            }
            showResult(result);
            return;
        }

        Vase vase = vaseAt(row, column);
        if (vase != null) {
            breakVase(vase);
            return;
        }

        plantArmedPacket(column, row);
    }

    private void updateToolCursor(Rectangle bounds) {
        if (toolCursor != null) {
            toolCursor.setVisible(toolMode == ToolMode.SHOVEL);
            if (toolMode == ToolMode.SHOVEL) {
                toolCursor.setBounds(
                        bounds.x + bounds.width * .18f,
                        bounds.y + bounds.height * .20f,
                        bounds.width * .64f,
                        bounds.height * .48f);
            }
        }
        if (plantFoodCursor != null) {
            plantFoodCursor.setVisible(toolMode == ToolMode.PLANT_FOOD);
            if (toolMode == ToolMode.PLANT_FOOD) {
                float size = Math.min(bounds.width, bounds.height) * .58f;
                plantFoodCursor.setBounds(
                        bounds.x + (bounds.width - size) * .5f,
                        bounds.y + (bounds.height - size) * .5f,
                        size, size);
            }
        }
    }

    private boolean pointerInside(
            Vector2 point, float x, float y, float width, float height) {
        return point.x >= x && point.x <= x + width
                && point.y >= y && point.y <= y + height;
    }

    private Vase vaseAt(int row, int column) {
        VaseBreakerState state = vaseState();
        if (state == null) {
            return null;
        }
        for (Vase vase : state.getVases()) {
            if (!vase.isBroken() && vase.getY() == row && vase.getX() == column) {
                return vase;
            }
        }
        return null;
    }

    private void syncPackets(VaseBreakerState state) {
        boolean armedStillAvailable = false;
        for (SeedPacket packet : state.getPackets()) {
            if (packet.getState() == SeedPacket.State.COLLECTED
                    && packet.getId() == armedPacketId) {
                armedStillAvailable = true;
            }
        }
        if (!armedStillAvailable) {
            armedPacketId = -1;
        }
        packetBelt.syncInventory(
                state.getPackets(), armedPacketId,
                (packetId, type) -> selectPacket(packetId, type));
    }

    private void collectNewPackets() {
        VaseBreakerState state = vaseState();
        if (state == null) {
            return;
        }
        for (SeedPacket packet : state.getPackets()) {
            if (packet.getState() == SeedPacket.State.DROPPED) {
                Result<String> collected = session.executeStrategyCommand(
                        "collect packet -i " + packet.getId());
                if (!collected.getStatus()) {
                    showResult(collected);
                }
            }
        }
    }

    private void selectPacket(int packetId, PlantType plantType) {
        if (!isRunning()) {
            return;
        }
        armedPacketId = packetId;
        actionLabel.setText(plantType.name().replace('_', ' ')
                + " selected — choose an empty lawn tile");
        syncScene();
    }

    @Override
    public boolean onDragStart(PlantType type) {
        if (!isRunning() || paused || type == null) {
            return false;
        }
        SeedPacket packet = firstCollectedPacket(type);
        if (packet == null) {
            actionLabel.setText("NO " + type.name().replace('_', ' ') + " PACKET");
            return false;
        }
        armedPacketId = packet.getId();
        draggingPlant = true;
        game.getAudioManager().play(AudioCue.PLANT_SELECT);
        actionLabel.setText(type.name().replace('_', ' ') + " — DRAG TO THE LAWN");

        String pamPath = pamPlayer == null ? null
                : PlantAnimationCatalog.resolveExistingPamPath(type, pamRoot);
        if (pamPlayer != null) {
            dragGhost = new PamEnvironmentActor(
                    pamPlayer,
                    pamPath,
                    PlantAnimationCatalog.clipName(type, PlantAnimationState.IDLE),
                    PLANT_PAM_SCALE,
                    0f,
                    0f);
            dragGhost.setFallbackTexture(plantTexture(type));
            dragGhost.setIdleClips(PlantAnimationCatalog.idleClipSequence(type));
            dragGhost.resumeIdleCycle();
            dragGhost.setTouchable(Touchable.disabled);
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
            if (hoverHighlight != null) {
                hoverHighlight.setBounds(bounds.x, bounds.y, bounds.width, bounds.height);
                hoverHighlight.setVisible(true);
            }
            if (dragGhost != null) {
                float[] ghostBounds = scaledBounds(bounds, PLANT_ANIMATION_SCALE);
                dragGhost.setBounds(
                        ghostBounds[0], ghostBounds[1], ghostBounds[2], ghostBounds[3]);
            }
            return;
        }
        if (hoverHighlight != null) {
            hoverHighlight.setVisible(false);
        }
        if (dragGhost != null) {
            Rectangle sample = layout.cellBounds(0, 0);
            float width = sample.width * PLANT_ANIMATION_SCALE;
            float height = sample.height * PLANT_ANIMATION_SCALE;
            dragGhost.setBounds(stageX - width * .5f, stageY - height * .5f,
                    width, height);
        }
    }

    @Override
    public void onDragEnd(PlantType type, float stageX, float stageY) {
        draggingPlant = false;
        if (dragGhost != null) {
            dragGhost.remove();
            dragGhost = null;
        }
        if (hoverHighlight != null) {
            hoverHighlight.setVisible(false);
        }
        int[] cell = layout.screenToCell(stageX, stageY);
        if (cell[0] < 0) {
            return;
        }
        plantArmedPacket(cell[1], cell[0]);
    }

    private SeedPacket firstCollectedPacket(PlantType type) {
        VaseBreakerState state = vaseState();
        if (state == null) {
            return null;
        }
        for (SeedPacket packet : state.getPackets()) {
            if (packet.getPlantType() == type
                    && packet.getState() == SeedPacket.State.COLLECTED) {
                return packet;
            }
        }
        return null;
    }

    private void plantArmedPacket(int column, int row) {
        if (!isRunning() || armedPacketId < 0) {
            return;
        }
        Result<String> planted = session.executeStrategyCommand(
                "plant packet -i " + armedPacketId + " -l (" + column + ", " + row + ")");
        showResult(planted);
        if (planted.getStatus()) {
            game.getAudioManager().play(AudioCue.PLANT_PLACE);
            armedPacketId = -1;
        }
        syncScene();
    }

    private void syncEntities() {
        SimulationWorld world = session.getSimulation().getWorld();
        if (adventurePlantActors != null) {
            // Use the exact plant animation/projectile adapter used by the other
            // Adventure-backed battlefields. The local renderer below is only a
            // reduced-asset fallback.
            adventurePlantActors.sync(world);
        } else {
        Set<String> livePlants = new HashSet<>();
        for (Object value : new ArrayList<>(world.getPlants())) {
            if (value instanceof PlantInstance plant && !plant.isDead()) {
                String key = plant.getTileX() + ":" + plant.getTileY();
                livePlants.add(key);
                Group actor = plantActors.get(key);
                String visualSignature = plant.getType() + ":" + plantVisualClip(plant);
                if (actor == null || !visualSignature.equals(actor.getName())) {
                    if (actor != null) {
                        actor.remove();
                    }
                    actor = createPlantActor(plant);
                    actor.setName(visualSignature);
                    plantActors.put(key, actor);
                    entityLayer.addActor(actor);
                }
                syncPlantAnimation(actor, plant);
            }
        }
        plantActors.entrySet().removeIf(entry -> {
            if (livePlants.contains(entry.getKey())) {
                return false;
            }
            entry.getValue().remove();
            return true;
        });
        renderedPlantAttacks.keySet().removeIf(plant ->
                plant == null || plant.isDead()
                        || !world.getPlants().contains(plant));
        }

        if (adventureZombieActors != null) {
            adventureZombieActors.sync(world);
        } else {
            Set<Long> liveZombies = new HashSet<>();
            for (ZombieInstance zombie : world.getZombieInstances()) {
                if (!zombie.isDead()) {
                    liveZombies.add(zombie.getId());
                    syncZombieActor(zombie);
                }
            }
            zombieActors.entrySet().removeIf(entry -> {
                if (liveZombies.contains(entry.getKey())) {
                    return false;
                }
                playZombieDeath(entry.getKey(), entry.getValue());
                return true;
            });
        }
        if (adventurePlantActors == null) {
            spawnProjectileVisuals(world);
        }
    }

    private void syncPlantAnimation(Group actor, PlantInstance plant) {
        Actor visual = actor == null ? null : actor.findActor("plant-animation");
        if (!(visual instanceof PamEnvironmentActor animation)) {
            return;
        }

        int plantFoodSequence = plant.getState(
                "PLANT_FOOD_SEQUENCE", Integer.class, 0);
        boolean plantFoodRestarted = animation.setPlantFoodSequence(plantFoodSequence);
        double plantFoodAt = plant.getState(
                "LAST_PLANT_FOOD_AT", Double.class, Double.NEGATIVE_INFINITY);
        PlantFoodAnimationCatalog.Step plantFoodStep = PlantFoodAnimationCatalog.stepAt(
                plant.getType(), plant.getAgeSeconds() - plantFoodAt);
        if (plantFoodStep != null) {
            if (plantFoodRestarted) {
                animation.restartClip(plantFoodStep.clip());
            } else {
                animation.setClip(plantFoodStep.clip());
            }
            animation.setTimeScale(1f);
            return;
        }

        double attackWindow = ProjectileAssetCatalog.attackWindowSeconds(plant.getType());
        if (plant.isAttackingWithin(Math.max(.35, attackWindow))) {
            animation.setClip(PlantAnimationCatalog.attackClipName(plant.getType()));
            return;
        }

        String restingClip = plantVisualClip(plant);
        String normalIdle = PlantAnimationCatalog.clipName(
                plant.getType(), PlantAnimationState.IDLE);
        if (restingClip != null && !restingClip.equals(normalIdle)) {
            animation.setClip(restingClip);
        } else {
            animation.resumeIdleCycle();
        }
    }

    private Group createPlantActor(PlantInstance plant) {
        Rectangle cell = layout.cellBounds(plant.getTileY(), plant.getTileX());
        float[] bounds = scaledBounds(cell, PLANT_ANIMATION_SCALE);
        Group actor = new Group();
        actor.setBounds(bounds[0], bounds[1], bounds[2], bounds[3]);
        String pamPath = pamPlayer == null ? null
                : PlantAnimationCatalog.resolveExistingPamPath(plant.getType(), pamRoot);
        if (pamPath != null) {
            String clip = plantVisualClip(plant);
            PamEnvironmentActor animation = new PamEnvironmentActor(
                    pamPlayer, pamPath, clip, PLANT_PAM_SCALE, 0f, 0f);
            animation.setFallbackTexture(plantTexture(plant.getType()));
            animation.setName("plant-animation");
            animation.setIdleClips(PlantAnimationCatalog.idleClipSequence(plant.getType()));
            if (java.util.Objects.equals(clip, PlantAnimationCatalog.clipName(
                    plant.getType(), PlantAnimationState.IDLE))) {
                animation.resumeIdleCycle();
            }
            animation.setTouchable(Touchable.disabled);
            animation.setBounds(0f, 0f, bounds[2], bounds[3]);
            actor.addActor(animation);
        } else {
            Texture texture = plantTexture(plant.getType());
            if (texture != null) {
                Image image = new Image(texture);
                image.setScaling(Scaling.fit);
                image.setBounds(cell.width * .12f, cell.height * .08f,
                        cell.width * .76f, cell.height * .82f);
                actor.addActor(image);
            }
        }
        return actor;
    }

    private String plantVisualClip(PlantInstance plant) {
        double hpRatio = plant.getSpec().getHp() <= 0 ? 0d
                : plant.getHp() / (double) plant.getSpec().getHp();
        String clip = PlantAnimationCatalog.damageStageClip(plant.getType(), hpRatio);
        return clip == null
                ? PlantAnimationCatalog.clipName(plant.getType(), PlantAnimationState.IDLE)
                : clip;
    }

    private static float[] scaledBounds(Rectangle cell, float scale) {
        float width = cell.width * scale;
        float height = cell.height * scale;
        float x = cell.x + (cell.width - width) * .5f;
        float y = cell.y + (cell.height - height) * .5f;
        return new float[]{x, y, width, height};
    }

    private void syncZombieActor(ZombieInstance zombie) {
        int column = MathUtils.clamp((int) Math.floor(zombie.getX()), 0,
                BattlefieldLayout.COLUMNS - 1);
        Rectangle cell = layout.cellBounds(zombie.getRow(), column);
        float fraction = (float) (zombie.getX() - Math.floor(zombie.getX()));
        float width = cell.width * (zombie.getType() == ZombieType.GARGANTUAR ? 1.05f : .74f);
        float height = cell.height * (zombie.getType() == ZombieType.GARGANTUAR ? 1.30f : 1.00f);
        Group actor = zombieActors.get(zombie.getId());
        if (actor == null) {
            actor = new Group();
            zombieActors.put(zombie.getId(), actor);
            zombieActorTypes.put(zombie.getId(), zombie.getType());
            entityLayer.addActor(actor);
        }
        actor.setBounds(
                cell.x + fraction * cell.width - width * .50f,
                cell.y - cell.height * .03f,
                width, height);
        Actor visual = actor.findActor("zombie-visual");
        if (visual == null) {
            Texture texture = zombieTexture(zombie.getType());
            if (texture != null) {
                Image image = new Image(texture);
                image.setName("zombie-visual");
                image.setScaling(Scaling.fit);
                image.setSize(width, height);
                actor.addActor(image);
            }
        }
    }

    private void playZombieDeath(long zombieId, Group actor) {
        zombieActorTypes.remove(zombieId);
        actor.addAction(Actions.sequence(
                Actions.fadeOut(.35f), Actions.removeActor()));
    }

    private void spawnProjectileVisuals(SimulationWorld world) {
        for (Object value : new ArrayList<>(world.getPlants())) {
            if (!(value instanceof PlantInstance plant) || !plant.isActive()) {
                continue;
            }

            double attackAt = plant.getState(
                    "LAST_ATTACK_AT", Double.class, Double.NEGATIVE_INFINITY);
            double renderedAt = renderedPlantAttacks.getOrDefault(
                    plant, Double.NEGATIVE_INFINITY);
            if (attackAt == Double.NEGATIVE_INFINITY || attackAt <= renderedAt) {
                continue;
            }
            renderedPlantAttacks.put(plant, attackAt);

            double targetX = plant.getState(
                    "LAST_TARGET_X", Double.class, (double) plant.getTileX() + 1.0);
            int targetRow = plant.getState(
                    "LAST_TARGET_ROW", Integer.class, plant.getTileY());
            int projectileCount = Math.max(1, plant.getState(
                    "LAST_PROJECTILE_COUNT", Integer.class, 1));

            ProjectileAssetCatalog.VisualSpec spec =
                    ProjectileAssetCatalog.forPlantType(plant.getType());
            if (pamPlayer == null || pamTextures == null
                    || (!spec.usesStaticImage() && !pamAssetExists(spec.pamPath()))) {
                continue;
            }

            Rectangle startCell = layout.cellBounds(plant.getTileY(), plant.getTileX());
            int targetColumn = MathUtils.clamp((int) Math.floor(targetX), 0,
                    BattlefieldLayout.COLUMNS - 1);
            Rectangle targetCell = layout.cellBounds(
                    MathUtils.clamp(targetRow, 0, BattlefieldLayout.ROWS - 1),
                    targetColumn);
            float size = Math.min(startCell.width, startCell.height)
                    * spec.sizeTiles();

            double distanceTiles = Math.max(.25,
                    targetX - (plant.getTileX() + .55));
            float duration = (float) Math.max(.08, Math.min(1.5,
                    distanceTiles / ProjectileFactory.DEFAULT_SPEED));

            for (int index = 0; index < projectileCount; index++) {
                ProjectileVisualActor shot = new ProjectileVisualActor(
                        pamPlayer, pamTextures);
                shot.updateStyle(spec);
                float delay = (float) ProjectileAssetCatalog.releaseDelaySeconds(
                        plant.getType()) + index * .08f;
                float startCenterX = startCell.x + startCell.width * .63f;
                float startCenterY = startCell.y
                        + startCell.height * (.60f + index * .025f);
                shot.setTarget(startCenterX, startCenterY, size);
                shot.setExternallyDriven(true);
                shot.setVisible(false);
                float targetFraction = (float) (targetX - Math.floor(targetX));
                float targetCenterX = targetCell.x
                        + targetFraction * targetCell.width
                        + targetCell.width * .08f;
                float targetCenterY = targetCell.y + targetCell.height * .60f;
                float targetLeft = targetCenterX - size * .5f;
                float targetBottom = targetCenterY - size * .5f;
                if (isLobber(plant.getType())) {
                    float middleX = (shot.getX() + targetLeft) * .5f;
                    float middleY = Math.max(shot.getY(), targetBottom)
                            + startCell.height * 1.35f;
                    shot.addAction(Actions.sequence(
                            Actions.delay(delay),
                            Actions.visible(true),
                            Actions.moveTo(middleX, middleY, duration * .5f),
                            Actions.moveTo(targetLeft, targetBottom, duration * .5f),
                            Actions.removeActor()));
                } else {
                    shot.addAction(Actions.sequence(
                            Actions.delay(delay),
                            Actions.visible(true),
                            Actions.moveTo(
                                    targetLeft,
                                    targetBottom,
                                    duration),
                            Actions.removeActor()));
                }
                effectLayer.addActor(shot);
            }
        }
    }

    private boolean isLobber(PlantType type) {
        return type == PlantType.CABBAGE_PULT
                || type == PlantType.KERNEL_PULT
                || type == PlantType.MELON_PULT
                || type == PlantType.WINTER_MELON
                || type == PlantType.PEPPER_PULT;
    }

    private ZombieInstance nearestVisualTarget(SimulationWorld world, PlantInstance plant) {
        ZombieInstance nearest = null;
        for (ZombieInstance zombie : world.getZombieInstances()) {
            if (zombie.isDead() || zombie.getRow() != plant.getTileY()
                    || zombie.getX() < plant.getTileX()) {
                continue;
            }
            if (nearest == null || zombie.getX() < nearest.getX()) {
                nearest = zombie;
            }
        }
        return nearest;
    }

    private void syncSuns() {
        if (pickupLayer == null || pamPlayer == null || !pamAssetExists(SUN_PAM)) {
            removeAllSunActors();
            return;
        }

        List<Sun> liveSuns = world().getSuns();
        sunPickupActors.entrySet().removeIf(entry -> {
            if (liveSuns.contains(entry.getKey())) {
                return false;
            }
            entry.getValue().remove();
            return true;
        });

        for (Sun sun : liveSuns) {
            PamEnvironmentActor actor = sunPickupActors.get(sun);
            if (actor == null) {
                actor = new PamEnvironmentActor(
                        pamPlayer, SUN_PAM, sunClip(sun.getType()), .34f, 0f, 0f);
                actor.setTouchable(Touchable.disabled);
                sunPickupActors.put(sun, actor);
                pickupLayer.addActor(actor);
            }
            actor.setClip(sunClip(sun.getType()));
            positionSunActor(actor, sun);
        }
    }

    private void positionSunActor(PamEnvironmentActor actor, Sun sun) {
        Rectangle cell = layout.cellBounds(sun.getTileY(), sun.getTileX());
        float x = cell.x;
        float y = cell.y;
        if (sun.isFalling()) {
            float progress = (float) sun.getFallProgress();
            progress += tickAccumulator / 5f;
            progress = MathUtils.clamp(progress, 0f, 1f);
            float startY = HEIGHT + cell.height * .15f;
            y = startY + (cell.y - startY) * progress;
            x += MathUtils.sin(progress * MathUtils.PI * 3f) * cell.width * .045f;
        }
        actor.setBounds(x, y, cell.width, cell.height);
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

    private void updateSunHoverCollection() {
        if (paused || !isRunning() || stage == null || sunPickupActors.isEmpty()) {
            return;
        }
        Vector2 pointer = stage.getViewport().unproject(
                new Vector2(Gdx.input.getX(), Gdx.input.getY()));
        for (Map.Entry<Sun, PamEnvironmentActor> entry
                : new ArrayList<>(sunPickupActors.entrySet())) {
            PamEnvironmentActor actor = entry.getValue();
            float hitWidth = actor.getWidth() * .62f;
            float hitHeight = actor.getHeight() * .62f;
            float hitX = actor.getX() + (actor.getWidth() - hitWidth) * .5f;
            float hitY = actor.getY() + (actor.getHeight() - hitHeight) * .5f;
            if (pointer.x < hitX || pointer.x > hitX + hitWidth
                    || pointer.y < hitY || pointer.y > hitY + hitHeight) {
                continue;
            }

            var outcome = session.getSimulation().collectSun(
                    entry.getKey().getTileX(), entry.getKey().getTileY());
            if (outcome.isCollected()) {
                game.getAudioManager().play(AudioCue.SUN_COLLECT);
                actor.remove();
                sunPickupActors.remove(entry.getKey());
                actionLabel.setText(outcome.isExploded()
                        ? "RADIOACTIVE SUN EXPLODED"
                        : "COLLECTED " + outcome.getGained() + " SUN");
                syncHud(vaseState());
            }
            return;
        }
    }

    private void removeAllSunActors() {
        for (PamEnvironmentActor actor : sunPickupActors.values()) {
            actor.remove();
        }
        sunPickupActors.clear();
    }

    private void syncHud(VaseBreakerState state) {
        progressLabel.setText("VASES  " + state.getBrokenVaseCount()
                + "/" + state.getVases().size());
        int threats = 0;
        for (ZombieInstance zombie : world().getZombieInstances()) {
            if (!zombie.isDead()) {
                threats++;
            }
        }
        threatLabel.setText("THREATS  " + threats);
        long remainingTicks = Math.max(0L,
                session.getConfig().getTimeLimitTicks()
                        - session.getSimulation().getCurrentTick());
        timeLabel.setText("TIME  " + (int) Math.ceil(remainingTicks / 10f) + "s");

        sunLabel.setText(String.valueOf(world().getSunBalance()));
        int plantFood = world().getPlantFood();
        plantFoodLabel.setText(plantFood + "/" + SimulationWorld.MAX_PLANT_FOOD);
        for (int index = 0; index < SimulationWorld.MAX_PLANT_FOOD; index++) {
            Actor slot = hudLayer.findActor("pf-slot-" + index);
            if (slot != null) {
                slot.setVisible(index < plantFood);
            }
        }

        float ratio = state.getVases().isEmpty() ? 0f
                : state.getBrokenVaseCount() / (float) state.getVases().size();
        float fillLeft = 512f;
        float fillMax = 244f;
        float fillWidth = fillMax * MathUtils.clamp(ratio, 0f, 1f);
        waveFill.setX(fillLeft + fillMax - fillWidth);
        waveFill.setWidth(fillWidth);
        waveHead.setX(fillLeft + fillMax * (1f - ratio) - 17f);

        if (mowerLayer != null) {
            mowerLayer.sync(world());
        }
    }

    private void enablePlantTestingCheats() {
        if (!isDebugModeEnabled()) {
            actionLabel.setText("ENABLE DEBUG MODE IN SETTINGS");
            return;
        }
        Result<String> result = boardController.cheatEnablePlantTesting();
        plantTestingCheatsEnabled = result.getStatus();
        actionLabel.setText(result.getMessage().toUpperCase(Locale.ROOT));
        syncHud(vaseState());
    }

    private void addPlantFoodCheat() {
        if (!isDebugModeEnabled()) {
            actionLabel.setText("ENABLE DEBUG MODE IN SETTINGS");
            return;
        }
        Result<String> result = boardController.cheatAddPlantFood();
        actionLabel.setText(result.getMessage().toUpperCase(Locale.ROOT));
        syncHud(vaseState());
    }

    private void advanceSimulation(float delta) {
        if (!isRunning()) {
            showOutcomeIfNeeded();
            return;
        }
        if (paused) {
            return;
        }
        // Keep the simulation clock identical to Adventure: ten fixed ticks
        // per real second, with a four-tick catch-up cap.  Multiplying this by
        // Settings.gameSpeed made every mini-game system run up to 3x faster.
        tickAccumulator += Math.min(delta * GameplaySettings.gameSpeedMultiplier(), .25f);
        int ticks = (int) (tickAccumulator / TICK_SECONDS);
        if (ticks > 0) {
            ticks = Math.min(ticks, 4);
            tickAccumulator -= ticks * TICK_SECONDS;
            Result<List<String>> advanced = app.getMiniGameController().advance(
                    Store.getLoggedInUser(), ticks);
            if (!advanced.getStatus()) {
                actionLabel.setText(advanced.getMessage());
            } else {
                game.getAudioManager().playEventMessages(advanced.getData());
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
        if (outcomeDisplayed || isRunning()
                || (session.getState() != MiniGameLifecycleState.WON
                && session.getState() != MiniGameLifecycleState.LOST)) {
            return;
        }
        outcomeDisplayed = true;
        boolean won = session.getState() == MiniGameLifecycleState.WON;
        paused = true;
        if (pauseOutcomeLayer != null) {
            pauseOutcomeLayer.showOutcome(
                    won ? GameOutcome.WON : GameOutcome.LOST,
                    "VASEBREAKER — LEVEL " + session.getConfig().getLevelNumber());
        }
    }

    private void retryLevel() {
        app.getTravelController().page("minigame");
        Result<MiniGameSession> selected = app.getTravelController().selectMiniGame(
                MiniGameId.VASE_BREAKER.getToken(), session.getConfig().getLevelNumber());
        if (!selected.getStatus()) {
            actionLabel.setText(selected.getMessage());
            return;
        }
        Result<MiniGameSession> started = app.getTravelController().startMiniGame();
        if (!started.getStatus() || started.getData() == null) {
            actionLabel.setText(started.getMessage());
            return;
        }
        game.setScreen(new VaseBreakerScreen(game, app, started.getData()));
    }

    private void leaveGame() {
        User user = Store.getLoggedInUser();
        if (isRunning()) {
            app.getMiniGameController().forfeit(user);
        }
        game.setScreen(new TravelLogScreen(
                game, app, TravelLogPage.MINIGAME));
    }

    private void showResult(Result<?> result) {
        actionLabel.setText(result == null ? "" : result.getMessage());
        if (result != null && !result.getStatus()) {
            actionLabel.setColor(new Color(1f, .36f, .25f, 1f));
        } else {
            actionLabel.setColor(GOLD);
        }
    }

    private boolean isRunning() {
        return session.getState() == MiniGameLifecycleState.RUNNING;
    }

    private VaseBreakerState vaseState() {
        return session.getStrategyState(VaseBreakerState.class);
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
            Gdx.app.error("VaseBreakerScreen",
                    "Could not initialize Vasebreaker PAM assets", exception);
        }
    }

    private boolean pamAssetExists(String path) {
        return pamRoot != null && path != null
                && (pamRoot.child(path).exists()
                || pamRoot.child("IMAGES").child(path).exists());
    }

    private String vasePamPath(VaseContentType type) {
        return switch (type) {
            case PLANT_VASE -> GREEN_VASE_PAM;
            case GARGANTUAR_VASE -> GARGANTUAR_VASE_PAM;
            default -> BROWN_VASE_PAM;
        };
    }

    private Texture textureFor(VaseContentType type) {
        return switch (type) {
            case PLANT_VASE -> plantVaseTexture;
            case GARGANTUAR_VASE -> gargantuarVaseTexture;
            default -> normalVaseTexture;
        };
    }

    private Texture plantTexture(PlantType type) {
        return loadTexture(PlantIconCatalog.assetPath(type));
    }

    private Texture zombieTexture(ZombieType type) {
        String file = switch (type) {
            case GARGANTUAR -> "GARGANTUAR";
            case BLOCKHEAD -> "BLOCKHEAD";
            case PARASOL_ZOMBIE -> "PARASOL_ZOMBIE";
            default -> type.name().toLowerCase(Locale.ROOT);
        };
        return loadTexture("ui/collection/zombies/" + file + ".png");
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
            Gdx.app.error("VaseBreakerScreen", "Missing optional texture " + path, exception);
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

    private Texture makeVaseTexture(Color body, Color outline) {
        Pixmap pixmap = new Pixmap(96, 120, Pixmap.Format.RGBA8888);
        pixmap.setColor(0f, 0f, 0f, 0f);
        pixmap.fill();

        pixmap.setColor(outline);
        pixmap.fillCircle(48, 74, 38);
        pixmap.fillRectangle(10, 44, 76, 35);
        pixmap.fillCircle(48, 43, 26);
        pixmap.fillRectangle(30, 12, 36, 32);
        pixmap.fillRectangle(24, 8, 48, 10);

        pixmap.setColor(body);
        pixmap.fillCircle(48, 72, 33);
        pixmap.fillRectangle(16, 44, 64, 31);
        pixmap.fillCircle(48, 42, 21);
        pixmap.fillRectangle(35, 16, 26, 29);
        pixmap.fillRectangle(29, 12, 38, 5);

        pixmap.setColor(new Color(1f, 1f, 1f, .20f));
        pixmap.fillCircle(35, 60, 8);
        Texture texture = new Texture(pixmap);
        pixmap.dispose();
        generatedTextures.add(texture);
        return texture;
    }

    private Group fullScreenGroup() {
        Group group = new Group();
        group.setSize(WIDTH, HEIGHT);
        return group;
    }

    @Override
    public void render(float delta) {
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
        if (pamTextures != null) {
            pamTextures.update();
        }
        updateSunHoverCollection();
        updateBoardSelector();
        Gdx.gl.glClearColor(0f, 0f, 0f, 1f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
        // Keep modal buttons and sliders interactive while simulation is paused.
        stage.act(delta);
        stage.draw();
    }

    @Override
    public void resize(int width, int height) {
        stage.getViewport().update(width, height, true);
    }

    @Override
    public void pause() {
        // The minigame simulation advances only from render(), so it is naturally paused.
    }

    @Override
    public void resume() {
    }

    @Override
    public void hide() {
    }

    @Override
    public void dispose() {
        removeAllSunActors();
        if (adventurePlantActors != null) {
            adventurePlantActors.clear();
            adventurePlantActors = null;
        }
        if (adventureZombieActors != null) {
            adventureZombieActors.clear();
            adventureZombieActors = null;
        }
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
