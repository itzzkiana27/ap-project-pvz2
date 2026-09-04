package screen;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.InputMultiplexer;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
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
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Scaling;
import com.badlogic.gdx.utils.viewport.FitViewport;
import controller.App;
import controller.BoardController;
import controller.GameplayController;
import model.GameEngine;
import model.Result;
import model.Store;
import model.config.GameWorld;
import model.enums.MenuName;
import model.enums.PlantType;
import model.enums.ZombieType;
import model.inGame.GameOutcome;
import model.inGame.GameSession;
import model.inGame.boss.ZombossState;
import model.inGame.PlantFoodPickup;
import model.inGame.Sun;
import model.inGame.plant.Plant;
import model.level.SpecialLevelType;
import model.sim.adventure.AdventureRuntimeState;
import model.sim.Simulation;
import model.sim.adventure.AdventureInitializer;
import model.sim.adventure.AdventureRuleSystem;
import model.sim.wave.WaveSystem;
import model.sim.zombie.ChapterZombieSpecSource;
import model.sim.zombie.DefaultZombieSpecSource;
import model.sim.sun.SunType;
import model.inGame.zombie.ZombieRegistry;
import model.user.User;
import pvz.libpvz.pam.PamPlayer;
import pvz.libpvz.textures.TextureBank;
import pvz.skin.PvzSkin;
import screen.gameplay.*;
import model.inGame.plant.PlantDefinition;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import util.SeededRandomSource;
import service.audio.AudioCue;

/**
 * Phase-2 battlefield screen: shared environment, gameplay HUD and interaction tools.
 * Plants, zombies and projectiles intentionally remain outside this class and should
 * attach to {@link #entityLayer} using the shared {@link BattlefieldLayout}.
 */
public final class GameplayScreen implements Screen, BattlefieldSeedBank.SeedDragHandler {
    public static final float VIRTUAL_WIDTH = 1280f;
    public static final float VIRTUAL_HEIGHT = 720f;

    private static final String HUD_ROOT = "ui/gameplay/hud/";
    private static final String MAIN_MENU_ROOT = "ui/mainmenu/";
    private static final int DEBUG_COIN_INCREMENT = 100;
    private static final int DEBUG_GEM_INCREMENT = 10;

    // The progress-meter texture is 273 px wide, but its visible inner cavity
    // runs from x=9 through x=263. Match that cavity exactly so the green
    // fill reaches the right frame instead of leaving a cyan gap.
    private static final float WAVE_METER_FILL_LEFT = 509f;
    private static final float WAVE_METER_FILL_WIDTH = 255f;

    // Low-pass the model's health-based progress. Damage can arrive in fairly
    // large steps; this makes the head/fill glide to each new target instead
    // of snapping there. ~2 s^-1 gives a deliberately calm PvZ-style motion.
    private static final float WAVE_PROGRESS_SMOOTHING = 2.0f;
    private static final String SUN_PAM = "768/INITIAL/EFFECTS/SUN/SUN.PAM";
    private static final String PLANT_FOOD_PAM =
            "768/INITIAL/EFFECTS/PLANTFOOD_PICKUP/PLANTFOOD_PICKUP.PAM";
    private static final String PLANT_FOOD_FX_PAM =
            "768/INITIAL/EFFECTS/PLANTFOOD_FX/PLANTFOOD_FX.PAM";
    private static final String CITRON_PLANT_FOOD_LIGHTNING_PAM =
            "768/FULL/EFFECTS/CITRON_PLANTFOOD_LIGHTNING_CHARGE/"
                    + "CITRON_PLANTFOOD_LIGHTNING_CHARGE.PAM";
    private static final double WALL_NUT_ARMOR_BREAK_SECONDS = 0.2667;
    private static final String WALL_NUT_ATLAS = "PLANTWALLNUT_768_00.PNG";
    private static final String TALL_NUT_ATLAS = "PLANTTALLNUT_768_00.PNG";
    private static final String ENDURIAN_ATLAS = "PLANTENDURIAN_768_00.PNG";
    private static final String HIGHLIGHT_PAM =
            "768/INITIAL/ZEN_GARDEN/HIGHLIGHT/HIGHLIGHT.PAM";
    private static final String REMOVAL_CURSOR_PAM =
            "768/INITIAL/ZEN_GARDEN/CURSORS/REMOVAL_CURSOR/REMOVAL_CURSOR.PAM";

    private final PvzGame game;
    private final App app;
    private final Map<String, Texture> textures = new LinkedHashMap<>();

    private Stage stage;
    private Skin skin;
    private Texture whiteTexture;
    private Texture runeTexture;
    private TextureBank pamTextures;
    private PamPlayer pamPlayer;
    private FileHandle pamRoot;

    private BattlefieldTheme theme;
    private BattlefieldLayout layout;
    private BattlefieldEnvironmentLayer environmentLayer;
    private Group settingsGridLayer;
    private BattlefieldDarkAgesStateLayer darkAgesStateLayer;
    private BattlefieldFrostbiteStateLayer frostbiteStateLayer;
    private BattlefieldChapterEffects chapterEffects;
    private BattlefieldSpecialLevelLayer specialLevelLayer;
    private Group entityLayer;
    private ZombieActorManager zombieActorManager;
    private ProjectileActorManager projectileActorManager;
    private Group pickupLayer;
    private Group interactionLayer;
    private Group hudLayer;
    private BattlefieldPauseOutcomeLayer pauseOutcomeLayer;
    private BattlefieldMissionStartLayer missionStartLayer;
    private BattlefieldAnnouncementLayer announcementLayer;
    private BattlefieldRewardFeedbackLayer rewardFeedbackLayer;
    private LawnMowerAnimationLayer lawnMowerAnimationLayer;
    private ZombossBattleLayer zombossBattleLayer;

    private PamEnvironmentActor hoverHighlight;
    private PamEnvironmentActor selectedHighlight;
    private Image toolCursor;
    private Image plantFoodCursor;
    private Label sunLabel;
    private Label coinLabel;
    private Label gemLabel;
    private Label plantFoodLabel;
    private Label waveLabel;
    private Label previewLabel;
    private Label actionLabel;
    private Image waveTrack;
    private Image waveFill;
    private Image waveHead;
    private Image wavePole;
    private Image waveFlag;
    private Group bossHealthLayer;
    private final Image[] bossHealthFills = new Image[3];
    private Label bossHealthLabel;
    private Group waveMarkerLayer;
    private int renderedWaveMarkerCount = -1;
    private float displayedWaveProgress = Float.NaN;
    private Image shovelButtonBackground;
    private Image plantFoodButtonBackground;
    private Group plantFoodCheatButton;
    private Group coinCheatButton;
    private Group gemCheatButton;
    private final Map<String, PamEnvironmentActor> placedPlantActors = new LinkedHashMap<>();
    // Lily Pad occupies Tile.supportPlant, not Tile.primaryPlant. Keeping it in
    // its own actor map prevents the primary plant above it from replacing the
    // pad and prevents the cleanup pass from removing the pad simply because
    // getPrimaryPlant() is null.
    private final Map<String, PamEnvironmentActor> placedSupportPlantActors = new LinkedHashMap<>();
    // Pumpkin is a real armor-layer plant and must not replace/corrupt the
    // primary plant actor underneath it.
    private final Map<String, PamEnvironmentActor> placedArmorPlantActors = new LinkedHashMap<>();
    private final Map<String, NutPlantFoodArmorActor> nutPlantFoodArmorActors = new LinkedHashMap<>();
    private PamEnvironmentActor dragGhost;

    private BoardController boardController;
    private GameplayController gameplayController;

    private boolean previewMode;
    private boolean paused;
    private int selectedRow = -1;
    private int selectedColumn = -1;
    private ToolMode toolMode = ToolMode.NONE;
    private final Map<Sun, PamEnvironmentActor> sunPickupActors = new IdentityHashMap<>();
    private final Map<PlantFoodPickup, Group> plantFoodPickupActors = new IdentityHashMap<>();
    private float messageSeconds;
    private float tickAccumulator;
    private float cameraShakeSeconds;
    private int lastGargantuarStep = -1;
    private boolean outcomeShown;
    private GameOutcome pendingBossOutcome;
    private boolean bossResultDialogueQueued;
    private boolean missionIntroActive;
    private boolean draggingPlant;
    private GameEngine finishedEngine;
    private BattlefieldSeedBank seedBank;
    private BattlefieldConveyorBelt conveyorBelt;
    private PlantType armedPlantType;
    private Texture darkTintTexture;
    private final Map<String, Double> spawnedEffectForAttackAt = new LinkedHashMap<>();
    private static final Set<PlantType> MINE_TYPES = Set.of(
            PlantType.POTATO_MINE, PlantType.PRIMAL_POTATO_MINE);
    private static final Set<PlantType> CAMERA_SHAKE_PLANTS = Set.of(
            PlantType.CHERRY_BOMB, PlantType.POTATO_MINE, PlantType.PRIMAL_POTATO_MINE,
            PlantType.JALAPENO, PlantType.DOOM_SHROOM, PlantType.GRAPESHOT,
            PlantType.EXPLODE_O_NUT, PlantType.GRAVE_BUSTER);
    private static final Set<PlantType> MOVING_PROJECTILE_PLANTS = Set.of(
            PlantType.PEASHOOTER, PlantType.REPEATER, PlantType.THREEPEATER,
            PlantType.SNOW_PEA, PlantType.ROTOBAGA, PlantType.PEA_POD,
            PlantType.SPLIT_PEA, PlantType.CITRON, PlantType.CAULIPOWER,
            PlantType.ELECTRIC_BLUEBERRY, PlantType.BOWLING_BULB,
            PlantType.FIRE_PEASHOOTER, PlantType.STARFRUIT, PlantType.GOO_PEASHOOTER,
            PlantType.MEGA_GATLING_PEA, PlantType.SEA_SHROOM, PlantType.PUFF_SHROOM,
            PlantType.CACTUS, PlantType.FUME_SHROOM, PlantType.CABBAGE_PULT,
            PlantType.KERNEL_PULT, PlantType.MELON_PULT, PlantType.WINTER_MELON,
            PlantType.PEPPER_PULT, PlantType.CAT_TAIL
    );

    /** Mines show a brief planting pose, then a short recover pose, then idle forever
     *  — this visual sequence is independent of the real (gameplay) arm timer. */
    private static final double MINE_PLANT_POSE_SECONDS = 0.5;
    private static final double MINE_RECOVER_POSE_SECONDS = 1.0;
    private static final Map<PlantType, Float> ATTACK_TIME_SCALE = Map.of(
            PlantType.SQUASH, 0.45f,
            PlantType.DOOM_SHROOM, 0.5f);
    private static final Map<PlantType, Double> ATTACK_WINDOW_SECONDS = Map.of(
            PlantType.SQUASH, 0.7,
            PlantType.DOOM_SHROOM, 1.1,
            PlantType.TANGLE_KELP, 2.15,
            PlantType.KIWIBEAST, 1.47,
            PlantType.MAGNET_SHROOM, 0.67);
    /*
     * Actor bounds only position the PAM; PamEnvironmentActor's scale parameter
     * controls the actual rendered plant size. 0.42 made gameplay plants much
     * smaller than the same supplied PAMs in Greenhouse (roughly 0.61–0.70).
     */
    private static final float PLANT_ANIMATION_SCALE = 1.75f;
    private static final float PLANT_PAM_SCALE = 0.62f;

    private final Map<String, PlantType> placedPlantTypes = new LinkedHashMap<>();
    private Group imitaterPickerLayer;
    private int pendingImitaterRow = -1;
    private int pendingImitaterColumn = -1;
    private final Map<String, Boolean> cactusMeleeActive = new LinkedHashMap<>();
    private final Map<String, Float> cactusUpPoseRemaining = new LinkedHashMap<>();
    private static final double CACTUS_MELEE_RANGE = 1.0; // guessed adjacency threshold — verify
    private static final float CACTUS_UP_POSE_SECONDS = 0.4f; // guessed transition-pose duration — verify
    private final Map<String, Double> bowlingBulbLastAttackSeen = new LinkedHashMap<>();
    private final Map<String, Double> bowlingBulbReloadStartedAt = new LinkedHashMap<>();
    private static final double BOWLING_BULB_RELOAD_STAGE_SECONDS = 0.3; // guessed per-stage reload duration — verify
    private static final double SPLIT_PEA_RANGE = 20.0; // matches ShooterBehavior's default forward range; ignores RANGE stat bonus — verify

    private static final double GOLD_BLOOM_IDLE_SECONDS = 0.5; // guessed — verify; must sum with below to SunProducerBehavior.INSTANT_POSE_SECONDS
    private static final Set<PlantType> MINT_TYPES = Set.of(
            PlantType.ENLIGHTEN_MINT, PlantType.APPEASE_MINT, PlantType.ARMA_MINT,
            PlantType.BOMBARD_MINT, PlantType.ENFORCE_MINT, PlantType.REINFORCE_MINT,
            PlantType.ENCHANT_MINT, PlantType.PIERCE_MINT, PlantType.CATTAIL_MINT);

    private static final ZombieType[] ZOMBIE_TEST_TYPES = {
            ZombieType.NORMAL,
            ZombieType.CONEHEAD,
            ZombieType.BUCKETHEAD,
            ZombieType.KNIGHT,
            ZombieType.BLOCKHEAD,
            ZombieType.GARGANTUAR,
            ZombieType.IMP,
            ZombieType.ALL_STAR,
            ZombieType.ARCADE_ZOMBIE,
            ZombieType.PARASOL_ZOMBIE,
            ZombieType.TURQUOISE_ZOMBIE,
            ZombieType.PROSPECTOR,
            ZombieType.PIANIST,
            ZombieType.NEWSPAPER_ZOMBIE,
            ZombieType.BARREL_ROLLER,
            ZombieType.RA_ZOMBIE,
            ZombieType.EXPLORER,
            ZombieType.TOMBRAISER,
            ZombieType.DODO_RIDER,
            ZombieType.HUNTER,
            ZombieType.TROGLOBITE,
            ZombieType.FISHERMAN,
            ZombieType.SNORKEL,
            ZombieType.OCTOPUS_ZOMBIE,
            ZombieType.JESTER,
            ZombieType.WIZARD,
            ZombieType.KING,
            ZombieType.DRAGON_IMP
    };

    private static final int TEST_CHEAT_SUN = 999_999;

    private int zombieTestIndex;
    private boolean plantTestingCheatsEnabled;

    private static float[] scaledBounds(Rectangle cell, float scale) {
        float width = cell.width * scale;
        float height = cell.height * scale;
        float x = cell.x + (cell.width - width) * 0.5f;
        float y = cell.y + (cell.height - height) * 0.5f;
        return new float[]{x, y, width, height};
    }

    private String plantIdlePam(PlantType type) {
        // A null path is intentional for project-specific plants that have no
        // PAM in the supplied asset pack.  PamEnvironmentActor then renders
        // the plant's collection artwork instead of trying an invalid path.
        return PlantAnimationCatalog.resolveExistingPamPath(type, pamRoot);
    }

    private String plantIdleClip(PlantType type) {
        if (MINT_TYPES.contains(type)) {
            return "intro";
        }
        if (MINE_TYPES.contains(type)) {
            return "plant";
        }
        return PlantAnimationCatalog.clipName(type, PlantAnimationState.IDLE);
    }

    private enum ToolMode {
        NONE,
        SHOVEL,
        PLANT_FOOD,
    }

    public GameplayScreen(PvzGame game, App app) {
        this.game = game;
        this.app = app;
    }

    @Override
    public void show() {
        stage = new Stage(new FitViewport(VIRTUAL_WIDTH, VIRTUAL_HEIGHT));
        skin = PvzSkin.get();
        whiteTexture = makeWhiteTexture();
        runeTexture = makeRuneTexture();
        darkTintTexture = makeDarkTintTexture();
        initializePam();
        resolveInitialTheme();
        initializeGameplayControllers();
        rebuildScene();

        InputMultiplexer input = new InputMultiplexer();
        // Handle the few fixed gameplay HUD controls before Scene2D.  This is
        // intentional: full-screen presentation actors can legitimately sit above
        // the HUD, and relying only on Stage.hit() made Pause/Shovel unreliable.
        // BattlefieldKeys returns false for every other pointer event, so normal
        // Scene2D buttons, seed cards, dialogue and board interaction still work.
        input.addProcessor(new BattlefieldKeys());
        input.addProcessor(stage);
        Gdx.input.setInputProcessor(input);
    }

    private void resolveInitialTheme() {
        GameSession session = Store.getActiveSession();
        Simulation simulation = Store.getActiveSimulation();
        GameWorld world = session == null || session.getLevel() == null
                ? null : session.getLevel().getWorld();
        previewMode = simulation == null || session == null || world == null;
        theme = BattlefieldTheme.forWorld(world);
    }

    private void initializeGameplayControllers() {
        boardController = null;
        gameplayController = null;
        if (previewMode) {
            return;
        }
        GameEngine engine = engine();
        GameSession session = Store.getActiveSession();
        if (engine == null || session == null) {
            return;
        }
        boardController = new BoardController(
                engine,
                session.getSelection(),
                engine.getAdventureState(),
                app.getDomainEvents(),
                Store.getLoggedInUser(),
                session
        );
        gameplayController = new GameplayController(
                Store.getActiveSimulation(),
                boardController,
                app.getRewardService(),
                app.getConclusionService(),
                session,
                Store.getLoggedInUser(),
                app.getDomainEvents()
        );
    }

    private void rebuildScene() {
        stage.clear();
        selectedRow = -1;
        selectedColumn = -1;
        paused = false;
        toolMode = ToolMode.NONE;
        sunPickupActors.clear();
        plantFoodPickupActors.clear();
        tickAccumulator = 0f;
        outcomeShown = false;
        pendingBossOutcome = null;
        bossResultDialogueQueued = false;
        missionIntroActive = true;
        finishedEngine = null;
        placedPlantActors.clear();
        placedSupportPlantActors.clear();
        placedArmorPlantActors.clear();
        placedPlantTypes.clear();
        nutPlantFoodArmorActors.clear();
        dragGhost = null;
        plantTestingCheatsEnabled = false;

        layout = new BattlefieldLayout(theme, VIRTUAL_WIDTH, VIRTUAL_HEIGHT);
        stage.addActor(buildBackground());

        environmentLayer = new BattlefieldEnvironmentLayer(
                theme,
                layout,
                whiteTexture,
                runeTexture,
                loadTexture("ui/gameplay/frostbite/slippery_up.png"),
                loadTexture("ui/gameplay/frostbite/slippery_down.png"),
                loadTexture("ui/gameplay/dark_ages/necromancy_tile.png"),
                loadTexture("ui/gameplay/dark_ages/grave_noop.png"),
                loadTexture("ui/gameplay/dark_ages/grave_sun.png"),
                loadTexture("ui/gameplay/dark_ages/grave_plant_food.png"),
                skin,
                pamPlayer,
                pamRoot
        );
        environmentLayer.sync(engine(), previewMode);
        stage.addActor(environmentLayer);

        darkAgesStateLayer = new BattlefieldDarkAgesStateLayer(
                theme,
                layout,
                whiteTexture,
                loadTexture("ui/gameplay/dark_ages/necromancy_tile.png"),
                loadTexture("ui/gameplay/dark_ages/grave_noop.png"),
                loadTexture("ui/gameplay/dark_ages/grave_sun.png"),
                loadTexture("ui/gameplay/dark_ages/grave_plant_food.png")
        );
        darkAgesStateLayer.sync(engine(), previewMode);
        stage.addActor(darkAgesStateLayer);

        specialLevelLayer = new BattlefieldSpecialLevelLayer(
                layout,
                whiteTexture,
                loadTexture(HUD_ROOT + "sun.png"),
                loadTexture(HUD_ROOT + "progress_head.png"),
                skin,
                pamPlayer,
                pamRoot,
                this::showAction
        );
        specialLevelLayer.sync(
                engine(), Store.getActiveSession(), previewMode, gameplayController);
        stage.addActor(specialLevelLayer.boardLayer());

        chapterEffects = new BattlefieldChapterEffects(
                theme, layout, whiteTexture, runeTexture,
                loadTexture(HUD_ROOT + "effect_streak.png"),
                loadTexture("ui/gameplay/dark_ages/necromancy_active_aura.png"),
                loadTexture("ui/gameplay/dark_ages/necromancy_active_sigil.png"),
                pamPlayer, pamRoot);
        stage.addActor(chapterEffects.rearLayer());

        // Draw the optional red grid above every terrain/chapter overlay but
        // below plants and zombies so it stays readable without covering them.
        settingsGridLayer = buildSettingsGridLayer();
        stage.addActor(settingsGridLayer);

        entityLayer = new Group();
        entityLayer.setSize(VIRTUAL_WIDTH, VIRTUAL_HEIGHT);
        stage.addActor(entityLayer);

        zombossBattleLayer = new ZombossBattleLayer(layout, pamPlayer, whiteTexture);
        entityLayer.addActor(zombossBattleLayer.actor());
        zombossBattleLayer.sync(engine());

        // Mower runs are kept on their own layer so the idle mower can disappear
        // from the environment immediately while its activation animation continues
        // visibly across all nine lawn tiles.
        lawnMowerAnimationLayer = new LawnMowerAnimationLayer(
                theme, layout, pamPlayer, pamRoot);
        lawnMowerAnimationLayer.prime(engine(), previewMode);
        stage.addActor(lawnMowerAnimationLayer);

        zombieActorManager = null;

        if (!previewMode && pamPlayer != null && engine() != null) {
            zombieActorManager =
                    new ZombieActorManager(
                            entityLayer,
                            layout,
                            pamPlayer
                    );
            zombieActorManager.sync(engine());
        }

        projectileActorManager = null;
        if (!previewMode && engine() != null && pamPlayer != null) {
            /*
             * Keep the model authoritative, but defer graphical projectile
             * insertion until the plant PAM reaches its firing frame.
             * Headless/model tests never install this provider and therefore
             * retain the original immediate-spawn semantics.
             */
            engine().setProjectileReleaseDelayProvider(
                    ProjectileAssetCatalog::releaseDelaySeconds);
            projectileActorManager = new ProjectileActorManager(
                    entityLayer,
                    layout,
                    pamPlayer,
                    pamTextures
            );
            projectileActorManager.sync(engine());
        }

        frostbiteStateLayer = new BattlefieldFrostbiteStateLayer(
                theme,
                layout,
                whiteTexture,
                loadTexture("ui/gameplay/frostbite/frozen_zombie_block.png"),
                pamPlayer,
                pamRoot
        );
        frostbiteStateLayer.sync(engine(), previewMode);
        stage.addActor(frostbiteStateLayer);

        stage.addActor(chapterEffects.frontLayer());

        pickupLayer = new Group();
        pickupLayer.setSize(VIRTUAL_WIDTH, VIRTUAL_HEIGHT);
        stage.addActor(pickupLayer);

        interactionLayer = buildInteractionLayer();
        stage.addActor(interactionLayer);

        hudLayer = buildHud();
        stage.addActor(hudLayer);

        rewardFeedbackLayer = new BattlefieldRewardFeedbackLayer(
                whiteTexture,
                loadTexture(MAIN_MENU_ROOT + "coin.png"),
                loadTexture(MAIN_MENU_ROOT + "gem.png"),
                loadTexture("ui/greenhouse/pot.png"),
                skin
        );
        stage.addActor(rewardFeedbackLayer.root());

        stage.addActor(specialLevelLayer.hudLayer());

        BattlefieldMissionObjectives.MissionInfo missionInfo =
                BattlefieldMissionObjectives.forSession(
                        Store.getActiveSession(), theme.world());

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
                previewMode,
                missionInfo,
                this::resumeFromPause,
                this::restartCurrentSession,
                this::saveAndExitGameplay,
                this::leaveGameplay
        );
        stage.addActor(pauseOutcomeLayer.root());

        missionStartLayer = new BattlefieldMissionStartLayer(
                whiteTexture,
                loadTexture(HUD_ROOT + "objectives_board_reference.png"),
                loadTexture(HUD_ROOT + "objective_bullet.png"),
                loadTexture(HUD_ROOT + "button_purple_ref.png"),
                loadTexture(HUD_ROOT + "button_purple_ref_down.png"),
                skin,
                this::continueFromMissionIntro
        );
        missionStartLayer.show(missionInfo);
        stage.addActor(missionStartLayer.root());

        seedBank = buildSeedBank();
        if (seedBank != null) {
            stage.addActor(seedBank.actor());
        }

        conveyorBelt = buildConveyorBelt();
        if (conveyorBelt != null) {
            stage.addActor(conveyorBelt.actor());
        }

        announcementLayer = new BattlefieldAnnouncementLayer(
                whiteTexture,
                skin,
                pamPlayer
        );
        GameEngine liveEngine = engine();
        announcementLayer.queueLevelIntro(
                Store.getActiveSession(),
                !previewMode && liveEngine != null && liveEngine.areWavesStarted()
        );
        announcementLayer.setSuppressed(missionIntroActive);
        stage.addActor(announcementLayer.root());
    }

    /** Public integration hook for plant/zombie/projectile actors. */
    public Group getEntityLayer() {
        return entityLayer;
    }

    /** Public integration hook for the shared 5x9 coordinate contract. */
    public BattlefieldLayout getBattlefieldLayout() {
        return layout;
    }

    private Actor buildBackground() {
        Image background = new Image(loadTexture(theme.backgroundAsset()));
        background.setScaling(Scaling.stretch);
        background.setBounds(0f, 0f, VIRTUAL_WIDTH, VIRTUAL_HEIGHT);
        return background;
    }

    private Group buildInteractionLayer() {
        Group group = new Group();
        group.setSize(VIRTUAL_WIDTH, VIRTUAL_HEIGHT);

        if (pamPlayer != null) {
            hoverHighlight = new PamEnvironmentActor(
                    pamPlayer, HIGHLIGHT_PAM, "hover", 0.47f, 0f, 0f);
            hoverHighlight.setVisible(false);
            group.addActor(hoverHighlight);

            selectedHighlight = new PamEnvironmentActor(
                    pamPlayer, HIGHLIGHT_PAM, "default", 0.44f, 0f, 0f);
            selectedHighlight.setVisible(false);
            group.addActor(selectedHighlight);

        }

        // Use the supplied shovel texture for targeting instead of the zen-garden
        // removal PAM. The icon follows the mouse directly while the PAM tile
        // highlight (when available) still identifies the affected lawn cell.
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
        plantFoodCursor.addAction(Actions.forever(Actions.sequence(
                Actions.scaleTo(1.08f, 1.08f, 0.34f),
                Actions.scaleTo(0.94f, 0.94f, 0.34f)
        )));
        group.addActor(plantFoodCursor);
        return group;
    }

    private Group buildHud() {
        Group hud = new Group();
        hud.setSize(VIRTUAL_WIDTH, VIRTUAL_HEIGHT);
        // The HUD container itself is visual-only. Only its actual controls should
        // be hit targets; otherwise this 1280x720 group can steal board input.
        hud.setTouchable(Touchable.childrenOnly);

        // Compact real PVZ HUD: use the supplied in-game atlas pieces rather
        // than a large generic dark panel.
        Image sunIcon = new Image(loadTexture(HUD_ROOT + "sun.png"));
        sunIcon.setScaling(Scaling.fit);
        sunIcon.setBounds(18f, 654f, 52f, 52f);
        hud.addActor(sunIcon);

        Image sunNumberBack = new Image(whiteTexture);
        sunNumberBack.setColor(0.02f, 0.03f, 0.025f, 0.58f);
        sunNumberBack.setBounds(62f, 662f, 74f, 36f);
        hud.addActor(sunNumberBack);

        sunLabel = new Label("50", skin, "medium_outline");
        sunLabel.setAlignment(Align.center);
        sunLabel.setBounds(62f, 663f, 74f, 34f);
        hud.addActor(sunLabel);

        // Phase-2 requires the persistent wallet to remain visible during the
        // battlefield too, not only in menus. Debug mode exposes compact +
        // controls that use the existing GameMenuController persistence path.
        hud.addActor(buildGameplayWallet());

        hud.addActor(buildPlantFoodButton());

        // Chapter title stays independent from the wave meter so the grass/dirt
        // loading art no longer looks like a title plaque.
        Label chapterTitle = new Label(theme.world().getDisplayName().toUpperCase(),
                skin, "medium_outline");
        chapterTitle.setAlignment(Align.center);
        chapterTitle.setBounds(440f, 638f, 400f, 32f);
        hud.addActor(chapterTitle);

        previewLabel = new Label("", skin);
        previewLabel.setAlignment(Align.center);
        previewLabel.setBounds(480f, 613f, 320f, 22f);
        hud.addActor(previewLabel);

        // The supplied actual in-game wave meter sits at the bottom-right.
        waveTrack = new Image(loadTexture(HUD_ROOT + "progress_meter.png"));
        waveTrack.setScaling(Scaling.stretch);
        waveTrack.setBounds(500f, 681f, 273f, 33f);
        hud.addActor(waveTrack);

        waveFill = new Image(loadTexture(HUD_ROOT + "progress_fill.png"));
        waveFill.setScaling(Scaling.stretch);
        waveFill.setBounds(WAVE_METER_FILL_LEFT, 689f, 0f, 17f);
        hud.addActor(waveFill);

        // Individual wave positions are rendered above the track/fill and below
        // the moving zombie head. The layer is rebuilt only when wave count changes.
        waveMarkerLayer = new Group();
        waveMarkerLayer.setSize(VIRTUAL_WIDTH, VIRTUAL_HEIGHT);
        waveMarkerLayer.setTouchable(Touchable.disabled);
        renderedWaveMarkerCount = -1;
        hud.addActor(waveMarkerLayer);

        wavePole = new Image(loadTexture(HUD_ROOT + "progress_pole.png"));
        wavePole.setScaling(Scaling.fit);
        wavePole.setBounds(763f, 674f, 25f, 39f);
        hud.addActor(wavePole);

        waveFlag = new Image(loadTexture(HUD_ROOT + "progress_flag.png"));
        waveFlag.setScaling(Scaling.fit);
        waveFlag.setBounds(767f, 702f, 27f, 18f);
        hud.addActor(waveFlag);

        waveHead = new Image(loadTexture(HUD_ROOT + "progress_head.png"));
        waveHead.setScaling(Scaling.fit);
        waveHead.setBounds(491f, 666f, 34f, 38f);
        hud.addActor(waveHead);

        waveLabel = new Label("WAVE", skin, "medium_outline");
        waveLabel.setAlignment(Align.center);
        waveLabel.setBounds(510f, 594f, 260f, 20f);
        hud.addActor(waveLabel);

        bossHealthLayer = buildBossHealthLayer();
        hud.addActor(bossHealthLayer);

        actionLabel = new Label("", skin, "medium_outline");
        actionLabel.setAlignment(Align.center);
        actionLabel.setColor(1f, 0.94f, 0.62f, 1f);
        actionLabel.setBounds(470f, 12f, 360f, 28f);
        hud.addActor(actionLabel);

        hud.addActor(buildShovelButton());
        hud.addActor(buildPauseButton());
        return hud;
    }

    private Group buildBossHealthLayer() {
        Group group = new Group();
        group.setBounds(493f, 676f, 300f, 42f);
        group.setTouchable(Touchable.disabled);
        group.setVisible(false);

        Image back = new Image(whiteTexture);
        back.setColor(0.025f, 0.02f, 0.03f, 0.94f);
        back.setBounds(0f, 0f, 300f, 42f);
        group.addActor(back);

        // The shared UI skin only registers the default and medium_outline
        // label styles.  Keep the boss title compact by scaling the known-good
        // outlined style instead of requesting a non-existent small_outline.
        bossHealthLabel = new Label("ZOMBOSS", skin, "medium_outline");
        bossHealthLabel.setFontScale(0.72f);
        bossHealthLabel.setAlignment(Align.center);
        bossHealthLabel.setBounds(0f, 22f, 300f, 18f);
        group.addActor(bossHealthLabel);

        final float segmentWidth = 88f;
        final float gap = 5f;
        final float startX = 10f;
        for (int i = 0; i < 3; i++) {
            float x = startX + i * (segmentWidth + gap);

            // A bright frame around every third makes the phase boundaries
            // unmistakable even when all three red fills are still full.
            Image frame = new Image(whiteTexture);
            frame.setColor(0.92f, 0.72f, 0.20f, 1f);
            frame.setBounds(x, 5f, segmentWidth, 16f);
            group.addActor(frame);

            Image slot = new Image(whiteTexture);
            slot.setColor(0.19f, 0.09f, 0.10f, 1f);
            slot.setBounds(x + 2f, 7f, segmentWidth - 4f, 12f);
            group.addActor(slot);

            Image fill = new Image(whiteTexture);
            fill.setColor(0.88f, 0.12f, 0.16f, 1f);
            fill.setBounds(x + 3f, 8f, segmentWidth - 6f, 10f);
            group.addActor(fill);
            bossHealthFills[i] = fill;

            Label phaseNumber = new Label(Integer.toString(i + 1), skin);
            phaseNumber.setAlignment(Align.center);
            phaseNumber.setFontScale(0.62f);
            phaseNumber.setColor(1f, 0.96f, 0.74f, 1f);
            phaseNumber.setBounds(x, 3f, segmentWidth, 18f);
            phaseNumber.setTouchable(Touchable.disabled);
            group.addActor(phaseNumber);
        }
        return group;
    }

    private Actor buildGameplayWallet() {
        Group wallet = new Group();
        wallet.setBounds(820f, 660f, 358f, 48f);
        wallet.setTouchable(Touchable.childrenOnly);

        Group coins = buildWalletPill(true);
        coins.setPosition(0f, 0f);
        wallet.addActor(coins);

        Group gems = buildWalletPill(false);
        gems.setPosition(178f, 0f);
        wallet.addActor(gems);
        return wallet;
    }

    private Group buildWalletPill(boolean coins) {
        Group pill = new Group();
        pill.setSize(170f, 44f);
        pill.setTouchable(Touchable.childrenOnly);

        Image back = new Image(whiteTexture);
        back.setColor(0.02f, 0.03f, 0.025f, 0.66f);
        back.setBounds(0f, 2f, 170f, 40f);
        back.setTouchable(Touchable.disabled);
        pill.addActor(back);

        Image icon = new Image(loadTexture(MAIN_MENU_ROOT + (coins ? "coin.png" : "gem.png")));
        icon.setScaling(Scaling.fit);
        icon.setBounds(5f, 5f, 36f, 36f);
        icon.setTouchable(Touchable.disabled);
        pill.addActor(icon);

        Label amount = new Label("0", skin, "medium_outline");
        amount.setAlignment(Align.center);
        amount.setBounds(40f, 8f, 86f, 30f);
        amount.setTouchable(Touchable.disabled);
        pill.addActor(amount);
        if (coins) {
            coinLabel = amount;
        } else {
            gemLabel = amount;
        }

        Group plus = buildWalletCheatButton(coins ? "coin" : "diamond");
        plus.setPosition(134f, 6f);
        pill.addActor(plus);
        if (coins) {
            coinCheatButton = plus;
        } else {
            gemCheatButton = plus;
        }
        return pill;
    }

    private Group buildWalletCheatButton(String currency) {
        Group plus = new Group();
        plus.setSize(32f, 32f);
        plus.setTouchable(Touchable.enabled);

        Image back = new Image(whiteTexture);
        back.setColor(0.14f, 0.48f, 0.16f, 0.96f);
        back.setBounds(0f, 0f, 32f, 32f);
        back.setTouchable(Touchable.disabled);
        plus.addActor(back);

        Label glyph = new Label("+", skin, "medium_outline");
        glyph.setAlignment(Align.center);
        glyph.setBounds(0f, 0f, 32f, 32f);
        glyph.setTouchable(Touchable.disabled);
        plus.addActor(glyph);

        plus.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                event.stop();
                addWalletCheat(currency);
            }
        });
        return plus;
    }

    private void addWalletCheat(String currency) {
        if (!isDebugModeEnabled()) {
            showAction("ENABLE DEBUG MODE IN SETTINGS");
            return;
        }
        int amount = "coin".equalsIgnoreCase(currency)
                ? DEBUG_COIN_INCREMENT : DEBUG_GEM_INCREMENT;
        Result<Integer> result = app.getGameController().cheatAdd(amount, currency);
        showAction(result.getMessage());
    }

    private void addPlantFoodSlots(Group group) {
        // Holes in the displayed compact 3-slot bank are centered around x=79, 102, 124
        // in the local 163x88 source image.  The real filled-slot atlas sprite
        // is layered over those holes when Plant Food is available.
        float[] centers = {79f, 102f, 124f};
        for (int index = 0; index < GameEngine.MAX_PLANT_FOOD; index++) {
            Image slot = new Image(loadTexture(HUD_ROOT + "plantfood_filled.png"));
            slot.setScaling(Scaling.fit);
            slot.setBounds(centers[index] - 9f, 24f, 18f, 18f);
            slot.setTouchable(Touchable.disabled);
            slot.setName("pf-slot-" + index);
            slot.setVisible(false);
            group.addActor(slot);
        }
    }

    private Actor buildShovelButton() {
        Group button = new Group();
        button.setBounds(1198f, 8f, 62f, 62f);
        button.setTouchable(Touchable.enabled);

        shovelButtonBackground = new Image(loadTexture(HUD_ROOT + "shovel_button.png"));
        shovelButtonBackground.setScaling(Scaling.fit);
        shovelButtonBackground.setBounds(0f, 0f, 62f, 62f);
        shovelButtonBackground.setTouchable(Touchable.disabled);
        button.addActor(shovelButtonBackground);

        button.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                toggleTool(ToolMode.SHOVEL);
            }
        });
        return button;
    }

    /** The real Plant Food bank doubles as the Plant Food targeting button. */
    private Actor buildPlantFoodButton() {
        Group button = new Group();
        // Width includes the debug '+' control as well as the 205px bank area.
        button.setBounds(244f, 8f, 250f, 68f);
        button.setTouchable(Touchable.enabled);

        plantFoodButtonBackground = new Image(loadTexture(HUD_ROOT + "plantfood_bank3.png"));
        plantFoodButtonBackground.setScaling(Scaling.fit);
        plantFoodButtonBackground.setBounds(0f, 0f, 150f, 68f);
        plantFoodButtonBackground.setTouchable(Touchable.disabled);
        button.addActor(plantFoodButtonBackground);
        addPlantFoodSlots(button);

        Image leaf = new Image(loadTexture(HUD_ROOT + "plantfood_leaf.png"));
        leaf.setScaling(Scaling.fit);
        leaf.setBounds(9f, 14f, 42f, 42f);
        leaf.setTouchable(Touchable.disabled);
        button.addActor(leaf);

        plantFoodLabel = new Label("0 / 3", skin, "medium_outline");
        plantFoodLabel.setAlignment(Align.left);
        plantFoodLabel.setBounds(151f, 21f, 54f, 26f);
        plantFoodLabel.setTouchable(Touchable.disabled);
        button.addActor(plantFoodLabel);

        plantFoodCheatButton = buildPlantFoodCheatButton();
        button.addActor(plantFoodCheatButton);

        button.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                if (!previewMode && engine() != null && engine().getPlantFood() <= 0) {
                    showAction("NO PLANT FOOD");
                    return;
                }
                toggleTool(ToolMode.PLANT_FOOD);
            }
        });
        return button;
    }

    /**
     * Debug-only Phase-1/Phase-2 Plant Food cheat.  It is deliberately a
     * separate child control so clicking '+' does not also arm Plant Food.
     */
    private Group buildPlantFoodCheatButton() {
        Group plus = new Group();
        plus.setBounds(207f, 14f, 40f, 40f);
        plus.setTouchable(Touchable.enabled);

        Image back = new Image(whiteTexture);
        back.setColor(0.17f, 0.48f, 0.12f, 0.96f);
        back.setBounds(0f, 0f, 40f, 40f);
        back.setTouchable(Touchable.disabled);
        plus.addActor(back);

        Image inner = new Image(whiteTexture);
        inner.setColor(0.35f, 0.76f, 0.22f, 0.95f);
        inner.setBounds(3f, 3f, 34f, 34f);
        inner.setTouchable(Touchable.disabled);
        plus.addActor(inner);

        Label glyph = new Label("+", skin, "medium_outline");
        glyph.setAlignment(Align.center);
        glyph.setFontScale(1.18f);
        glyph.setBounds(0f, 0f, 40f, 40f);
        glyph.setTouchable(Touchable.disabled);
        plus.addActor(glyph);

        plus.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                // Prevent this click from bubbling to the Plant Food bank,
                // which would otherwise arm/disarm the targeting tool too.
                event.stop();
                addPlantFoodCheat();
                animatePlantFoodCheatPickup();
            }
        });
        return plus;
    }

    private Actor buildPauseButton() {
        Group button = new Group();
        button.setBounds(1200f, 650f, 58f, 58f);
        button.setTouchable(Touchable.enabled);

        Image pause = new Image(loadTexture(HUD_ROOT + "pause_button.png"));
        pause.setScaling(Scaling.fit);
        pause.setBounds(0f, 0f, 58f, 58f);
        pause.setTouchable(Touchable.disabled);
        button.addActor(pause);

        button.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                togglePause();
            }
        });
        return button;
    }

    private void togglePause() {
        if (outcomeShown || missionIntroActive) {
            return;
        }
        paused = !paused;
        if (pauseOutcomeLayer != null) {
            pauseOutcomeLayer.setPaused(paused);
        }
        if (paused || outcomeShown) {
            toolMode = ToolMode.NONE;
            updateToolButtonState();
        }
    }

    private void continueFromMissionIntro() {
        if (!missionIntroActive) {
            return;
        }
        missionIntroActive = false;
        tickAccumulator = 0f;
        if (missionStartLayer != null) {
            missionStartLayer.hide();
        }
        game.getAudioManager().play(AudioCue.READY_SET_PLANT);
    }

    private void saveAndExitGameplay() {
        if (!previewMode) {
            // The current model persists user/progression data, not a resumable
            // mid-battle snapshot. Save the supported persistent state before exit.
            app.getUserService().saveUsers();
        }
        leaveGameplay();
    }

    private void resumeFromPause() {
        if (!paused || outcomeShown) {
            return;
        }
        paused = false;
        if (pauseOutcomeLayer != null) {
            pauseOutcomeLayer.setPaused(false);
        }
    }

    private void requestOutcomePresentation(GameEngine source, GameOutcome outcome) {
        if (outcome == null || outcome == GameOutcome.RUNNING || outcomeShown) {
            return;
        }

        boolean bossBattle = source != null && source.getZombossState() != null;
        if (bossBattle && announcementLayer != null) {
            if (!bossResultDialogueQueued) {
                bossResultDialogueQueued = true;
                pendingBossOutcome = outcome;
                announcementLayer.queueBossResult(theme.world(), outcome);
                return;
            }
            if (announcementLayer.hasPendingOrActiveCues()) {
                return;
            }
            outcome = pendingBossOutcome == null ? outcome : pendingBossOutcome;
            pendingBossOutcome = null;
        }
        showOutcome(outcome);
    }

    private void showOutcome(GameOutcome outcome) {
        if (outcome == null || outcome == GameOutcome.RUNNING || outcomeShown) {
            return;
        }
        outcomeShown = true;
        paused = true;
        toolMode = ToolMode.NONE;
        updateToolButtonState();

        String levelName = theme.world().getDisplayName();
        GameSession session = Store.getActiveSession();
        if (session != null && session.getLevel() != null
                && session.getLevel().getName() != null) {
            levelName = session.getLevel().getName();
        }

        if (zombossBattleLayer != null && bossResultDialogueQueued) {
            // Phase-2 asks Zomboss to finish his result dialogue and then leave.
            // Result dialogue is drained before showOutcome(), so hiding the boss
            // here gives that ordering without changing the model outcome flow.
            zombossBattleLayer.actor().setVisible(false);
        }
        if (pauseOutcomeLayer != null) {
            pauseOutcomeLayer.showOutcome(outcome, levelName);
        }
        if (hoverHighlight != null) {
            hoverHighlight.setVisible(false);
        }
        if (toolCursor != null) {
            toolCursor.setVisible(false);
        }
    }

    private void leaveGameplay() {
        if (previewMode) {
            game.setScreen(new CheatScreen(game, app));
            return;
        }
        Store.setActiveSimulation(null);
        Store.setActiveSession(null);
        Store.setCurrentMenu(MenuName.GAME);
        game.goToScreenForCurrentMenu();
    }

    private void restartCurrentSession() {
        if (previewMode) {
            rebuildScene();
            return;
        }

        GameSession previous = Store.getActiveSession();
        User user = Store.getLoggedInUser();
        if (previous == null || previous.getLevel() == null || user == null) {
            leaveGameplay();
            return;
        }

        Set<PlantType> pendingBoosts = new LinkedHashSet<>();
        for (PlantType type : previous.getSelection().getChosen()) {
            Integer stored = user.getPlantBoosts().get(type);
            if (stored != null && stored > 0) {
                pendingBoosts.add(type);
            }
        }

        GameSession freshSession = new GameSession(
                previous.getLevel(),
                previous.getSelection(),
                previous.getDifficulty(),
                pendingBoosts
        );

        GameEngine freshEngine = new GameEngine();
        freshEngine.setDifficultyLevel(previous.getDifficulty());
        if (previous.getLevel().getAdventureConfig() != null) {
            AdventureInitializer.initialize(
                    freshEngine,
                    previous.getLevel().getAdventureConfig(),
                    user,
                    new SeededRandomSource()
            );
            freshEngine.setSkySunEnabled(
                    previous.getLevel().getAdventureConfig().isSkySunEnabled());
            freshEngine.setAdventureRuleSystem(new AdventureRuleSystem());
        }

        if (previous.getLevel().getWaveConfig() != null) {
            freshEngine.setWaveSystem(new WaveSystem(
                    previous.getLevel().getWaveConfig(),
                    new ChapterZombieSpecSource(
                            new DefaultZombieSpecSource(ZombieRegistry.getDefault()),
                            previous.getLevel().getName()
                    )
            ));
        }

        Store.setActiveSession(freshSession);
        Store.setActiveSimulation(new Simulation(freshEngine));
        Store.setCurrentMenu(MenuName.GAMEPLAY);

        previewMode = false;
        theme = BattlefieldTheme.forWorld(previous.getLevel().getWorld());
        initializeGameplayControllers();
        rebuildScene();
    }

    /**
     * User-selectable speed (1..3) multiplied by the Phase-1 difficulty speed
     * factor.  Difficulty 3 remains neutral, so the settings value maps exactly
     * to 1x / 2x / 3x there.
     */
    private float gameplayTimeScale() {
        if (previewMode) {
            return 1f;
        }
        float speed = GameplaySettings.gameSpeedMultiplier();
        GameEngine liveEngine = engine();
        float difficultySpeed = liveEngine == null
                ? 1f
                : (float) liveEngine.getDifficultyGameSpeedMultiplier();
        return speed * difficultySpeed;
    }

    private Group buildSettingsGridLayer() {
        Group grid = new Group();
        grid.setSize(VIRTUAL_WIDTH, VIRTUAL_HEIGHT);
        grid.setTouchable(Touchable.disabled);

        boolean visible = !previewMode && GameplaySettings.isGridVisible();
        if (!visible || layout == null || whiteTexture == null) {
            return grid;
        }

        Rectangle board = layout.boardBounds();
        final float thickness = 2.2f;
        final Color red = new Color(0.92f, 0.06f, 0.04f, 0.78f);

        for (int column = 0; column <= BattlefieldLayout.COLUMNS; column++) {
            float x = board.x + column * layout.cellWidth();
            Image line = new Image(whiteTexture);
            line.setColor(red);
            line.setBounds(x - thickness * 0.5f, board.y, thickness, board.height);
            line.setTouchable(Touchable.disabled);
            grid.addActor(line);
        }
        for (int row = 0; row <= BattlefieldLayout.ROWS; row++) {
            float y = board.y + row * layout.cellHeight();
            Image line = new Image(whiteTexture);
            line.setColor(red);
            line.setBounds(board.x, y - thickness * 0.5f, board.width, thickness);
            line.setTouchable(Touchable.disabled);
            grid.addActor(line);
        }
        return grid;
    }

    private void advanceGameplay(float delta) {
        if (previewMode || paused || missionIntroActive || outcomeShown
                || gameplayController == null
                || (announcementLayer != null && announcementLayer.isGameplayBlocked())) {
            return;
        }

        if (pendingBossOutcome != null && bossResultDialogueQueued
                && announcementLayer != null
                && !announcementLayer.hasPendingOrActiveCues()) {
            GameOutcome completedBossOutcome = pendingBossOutcome;
            pendingBossOutcome = null;
            showOutcome(completedBossOutcome);
            return;
        }

        GameEngine liveEngine = engine();
        if (liveEngine == null) {
            return;
        }
        if (!liveEngine.isRunning()) {
            finishedEngine = liveEngine;
            requestOutcomePresentation(liveEngine, liveEngine.getOutcome());
            return;
        }

        float scaledDelta = delta * gameplayTimeScale();
        tickAccumulator += Math.min(scaledDelta, 0.25f);
        int ticks = (int) (tickAccumulator * GameEngine.TICKS_PER_SECOND);
        if (ticks <= 0) {
            return;
        }

        // Avoid a huge simulation catch-up after dragging/resizing the window.
        ticks = Math.min(ticks, 4);
        tickAccumulator -= ticks / (float) GameEngine.TICKS_PER_SECOND;

        Result<List<String>> advanced = gameplayController.advanceTime(ticks);
        if (advanced.getStatus()) {
            game.getAudioManager().playEventMessages(advanced.getData());
            if (rewardFeedbackLayer != null) {
                rewardFeedbackLayer.consumeEvents(advanced.getData());
            }
            if (announcementLayer != null) {
                announcementLayer.consumeEvents(advanced.getData(), liveEngine.getCurrentWave());
            }
        }

        // GameplayController performs rewards/conclusion and may clear Store's
        // active simulation, but the captured engine still carries the outcome.
        if (liveEngine.getOutcome() != GameOutcome.RUNNING) {
            finishedEngine = liveEngine;
            requestOutcomePresentation(liveEngine, liveEngine.getOutcome());
        }
    }

    private void toggleTool(ToolMode requested) {
        toolMode = toolMode == requested ? ToolMode.NONE : requested;
        updateToolButtonState();
        if (toolMode == ToolMode.SHOVEL) {
            showAction("SHOVEL SELECTED");
        } else if (toolMode == ToolMode.PLANT_FOOD) {
            showAction("PLANT FOOD SELECTED");
        } else {
            showAction("");
        }
    }

    private void updateToolButtonState() {
        if (shovelButtonBackground != null) {
            shovelButtonBackground.setColor(
                    toolMode == ToolMode.SHOVEL ? 1f : 0.82f,
                    toolMode == ToolMode.SHOVEL ? 1f : 0.82f,
                    toolMode == ToolMode.SHOVEL ? 1f : 0.82f,
                    1f);
        }
        if (plantFoodButtonBackground != null) {
            plantFoodButtonBackground.setColor(
                    toolMode == ToolMode.PLANT_FOOD ? 1f : 0.84f,
                    toolMode == ToolMode.PLANT_FOOD ? 1f : 0.84f,
                    toolMode == ToolMode.PLANT_FOOD ? 1f : 0.84f,
                    1f);
        }
        if (toolMode != ToolMode.SHOVEL && toolCursor != null) {
            toolCursor.setVisible(false);
        }
        if (toolMode != ToolMode.PLANT_FOOD && plantFoodCursor != null) {
            plantFoodCursor.setVisible(false);
        }
    }

    private void updateHud() {
        GameEngine engine = engine();
        int sun = previewMode || engine == null ? 50 : engine.getSun();
        int plantFood = previewMode || engine == null ? 0 : engine.getPlantFood();
        sunLabel.setText(String.valueOf(sun));
        User user = Store.getLoggedInUser();
        if (coinLabel != null) {
            coinLabel.setText(user == null ? "0" : String.valueOf(user.getCoins()));
        }
        if (gemLabel != null) {
            gemLabel.setText(user == null ? "0" : String.valueOf(user.getGems()));
        }
        boolean debugMode = isDebugModeEnabled();
        if (coinCheatButton != null) {
            coinCheatButton.setVisible(debugMode);
        }
        if (gemCheatButton != null) {
            gemCheatButton.setVisible(debugMode);
        }
        plantFoodLabel.setText(plantFood + "/" + GameEngine.MAX_PLANT_FOOD);
        if (plantFoodCheatButton != null) {
            plantFoodCheatButton.setVisible(debugMode);
        }

        for (int index = 0; index < GameEngine.MAX_PLANT_FOOD; index++) {
            Actor slot = hudLayer.findActor("pf-slot-" + index);
            if (slot != null) {
                slot.setVisible(index < plantFood);
            }
        }
        sunLabel.setText(String.valueOf(sun));
        if (seedBank != null) {
            GameEngine liveEngine = engine();
            boolean freeSetup = !previewMode
                    && liveEngine != null
                    && isFreeSetupPhase(liveEngine);
            // Plant What You Get deliberately ignores both sun cost and cooldown
            // until the player presses START WAVE. Keep the seed cards visually
            // available too, so the HUD matches the actual planting rules.
            GameSession activeSession = Store.getActiveSession();
            seedBank.sync(
                    freeSetup ? Integer.MAX_VALUE : sun,
                    type -> !freeSetup && !previewMode
                            && liveEngine != null
                            && liveEngine.isOnCooldown(type),
                    type -> freeSetup || previewMode || liveEngine == null
                            ? 0.0
                            : liveEngine.getCooldown(type),
                    type -> activeSession != null
                            && ((activeSession.getSelection() != null
                            && activeSession.getSelection().isDiamondBoosted(type))
                            || activeSession.hasPendingGreenhouseBoost(type))
            );
        }
        if (conveyorBelt != null) {
            GameEngine liveEngine = engine();
            conveyorBelt.sync(liveEngine == null ? null : liveEngine.getAdventureState());
        }

        int currentWave = 0;
        int totalWaves = 0;
        GameSession session = Store.getActiveSession();
        if (!previewMode && engine != null) {
            currentWave = engine.getCurrentWave();
            totalWaves = session == null || session.getLevel() == null
                    || session.getLevel().getWaveConfig() == null
                    ? 0 : session.getLevel().getWaveConfig().getWaveCount();
        }

        ZombossState boss = !previewMode && engine != null ? engine.getZombossState() : null;
        boolean bossBattle = boss != null;
        updateBossHudVisibility(bossBattle);
        if (bossBattle) {
            updateBossHealthHud(boss);
        }

        float ratio;
        if (previewMode) {
            if (theme == BattlefieldTheme.DARK_AGES && darkAgesStateLayer != null) {
                previewLabel.setText(
                        "DEV PREVIEW  •  WAVE " + darkAgesStateLayer.getPreviewWave()
                                + "  •  N NEXT  •  SHIFT+N PREV");
            } else if (theme == BattlefieldTheme.ANCIENT_EGYPT) {
                previewLabel.setText(
                        "DEV PREVIEW  •  E TORNADO  •  PHASE-1 ADVANCE 1–4 CELLS");
            } else {
                previewLabel.setText("DEV PREVIEW");
            }
            waveLabel.setText("");
            ratio = 0.22f;
        } else {
            previewLabel.setText("");
            boolean freeSetup = engine != null && isFreeSetupPhase(engine);
            if (bossBattle) {
                waveLabel.setText("ZOMBOSS  •  PHASE " + boss.getPhase()
                        + (boss.isStunned() ? "  •  STUNNED" : ""));
                ratio = 0f;
            } else if (freeSetup) {
                waveLabel.setText("SETUP PHASE");
                ratio = 0f;
            } else if (totalWaves > 0) {
                waveLabel.setText("WAVE " + currentWave + " / " + totalWaves);
                ratio = (float) Math.max(0.0, Math.min(1.0, engine.getWaveProgress()));
            } else {
                waveLabel.setText("WAVE " + currentWave);
                ratio = Math.max(0f, Math.min(1f, currentWave / 5f));
            }
        }

        // Keep preview/setup values exact, but glide normal gameplay progress
        // toward the health-based target. This is purely visual; wave timing
        // and spawning remain controlled by WaveSystem.
        if (!previewMode && !bossBattle && !(engine != null && isFreeSetupPhase(engine))) {
            ratio = smoothDisplayedWaveProgress(ratio);
        } else {
            displayedWaveProgress = ratio;
        }

        updateWaveMarkers(previewMode || bossBattle ? 0 : totalWaves);

        // Zombies enter from the right side of the lawn, so the wave meter
        // advances from right to left as danger moves toward the house.
        float fillWidth = WAVE_METER_FILL_WIDTH * ratio;
        waveFill.setX(WAVE_METER_FILL_LEFT + WAVE_METER_FILL_WIDTH - fillWidth);
        waveFill.setWidth(fillWidth);
        if (waveHead != null) {
            float headCenterX = WAVE_METER_FILL_LEFT
                    + WAVE_METER_FILL_WIDTH * (1f - ratio);
            waveHead.setX(headCenterX - 17f);
        }

        if (messageSeconds > 0f) {
            messageSeconds -= Gdx.graphics.getDeltaTime();
            if (messageSeconds <= 0f && toolMode == ToolMode.NONE) {
                actionLabel.setText("");
            }
        }
    }

    private void updateBossHudVisibility(boolean bossBattle) {
        if (bossHealthLayer != null) bossHealthLayer.setVisible(bossBattle);
        if (waveTrack != null) waveTrack.setVisible(!bossBattle);
        if (waveFill != null) waveFill.setVisible(!bossBattle);
        if (waveHead != null) waveHead.setVisible(!bossBattle);
        if (wavePole != null) wavePole.setVisible(!bossBattle);
        if (waveFlag != null) waveFlag.setVisible(!bossBattle);
        if (waveMarkerLayer != null) waveMarkerLayer.setVisible(!bossBattle);
    }

    private void updateBossHealthHud(ZombossState boss) {
        if (boss == null) return;
        if (bossHealthLabel != null) {
            bossHealthLabel.setText("ZOMBOSS  •  PHASE " + boss.getPhase() + "  •  "
                    + boss.getHealth() + " / " + boss.getMaxHealth());
        }
        final float fullWidth = 82f;
        for (int i = 0; i < bossHealthFills.length; i++) {
            Image fill = bossHealthFills[i];
            if (fill != null) {
                fill.setWidth(fullWidth * (float) boss.getSegmentFraction(i));
            }
        }
    }

    private float smoothDisplayedWaveProgress(float target) {
        target = Math.max(0f, Math.min(1f, target));

        if (Float.isNaN(displayedWaveProgress) || target < displayedWaveProgress) {
            // A lower value means a new/reset level rather than backward wave
            // motion, so snap to it instead of animating in the wrong direction.
            displayedWaveProgress = target;
            return displayedWaveProgress;
        }

        float delta = Math.min(0.10f, Math.max(0f, Gdx.graphics.getDeltaTime()));
        float alpha = 1f - (float) Math.exp(-WAVE_PROGRESS_SMOOTHING * delta);
        displayedWaveProgress += (target - displayedWaveProgress) * alpha;

        if (Math.abs(target - displayedWaveProgress) < 0.0005f) {
            displayedWaveProgress = target;
        }
        return displayedWaveProgress;
    }

    private void updateWaveMarkers(int totalWaves) {
        if (waveMarkerLayer == null || renderedWaveMarkerCount == totalWaves) {
            return;
        }
        renderedWaveMarkerCount = totalWaves;
        waveMarkerLayer.clearChildren();
        if (totalWaves <= 1) {
            return;
        }

        // A marker is placed at each boundary between waves. Because progress
        // travels right-to-left, wave 1's boundary is nearest the right edge.
        for (int wave = 1; wave < totalWaves; wave++) {
            float boundaryX = WAVE_METER_FILL_LEFT
                    + WAVE_METER_FILL_WIDTH * (1f - wave / (float) totalWaves);

            Image pole = new Image(loadTexture(HUD_ROOT + "progress_pole.png"));
            pole.setScaling(Scaling.fit);
            pole.setBounds(boundaryX - 6f, 682f, 12f, 24f);
            pole.setTouchable(Touchable.disabled);
            waveMarkerLayer.addActor(pole);

            Image flag = new Image(loadTexture(HUD_ROOT + "progress_flag.png"));
            flag.setScaling(Scaling.fit);
            flag.setBounds(boundaryX - 5f, 700f, 14f, 9f);
            flag.setTouchable(Touchable.disabled);
            waveMarkerLayer.addActor(flag);
        }
    }

    private void syncPickups() {
        GameEngine engine = engine();
        if (previewMode || engine == null || pamPlayer == null) {
            removeAllSunActors();
            return;
        }

        List<Sun> liveSuns = engine.getSuns();

        // Remove visuals immediately when their model sun was collected or expired.
        var iterator = sunPickupActors.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Sun, PamEnvironmentActor> entry = iterator.next();
            if (!liveSuns.contains(entry.getKey())) {
                entry.getValue().remove();
                iterator.remove();
            }
        }

        for (Sun sun : liveSuns) {
            PamEnvironmentActor actor = sunPickupActors.get(sun);
            if (actor == null) {
                actor = createSunActor(sun);
                sunPickupActors.put(sun, actor);
                pickupLayer.addActor(actor);
            }

            actor.setClip(sunClip(sun.getType()));
            positionSunActor(actor, sun);
        }

        syncPlantFoodPickups(engine);
    }

    private void syncPlantFoodPickups(GameEngine engine) {
        List<PlantFoodPickup> livePickups = engine.getPlantFoodPickups();
        var iterator = plantFoodPickupActors.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<PlantFoodPickup, Group> entry = iterator.next();
            if (!livePickups.contains(entry.getKey())) {
                entry.getValue().remove();
                iterator.remove();
            }
        }

        for (PlantFoodPickup pickup : livePickups) {
            Group actor = plantFoodPickupActors.get(pickup);
            if (actor == null) {
                actor = createPlantFoodPickupActor(pickup);
                plantFoodPickupActors.put(pickup, actor);
                pickupLayer.addActor(actor);
            }
            positionPlantFoodPickup(actor, pickup);
        }
    }

    private PamEnvironmentActor createSunActor(Sun sun) {
        PamEnvironmentActor actor = new PamEnvironmentActor(
                pamPlayer, SUN_PAM, sunClip(sun.getType()), 0.34f, 0f, 0f);
        actor.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float localX, float localY) {
                collectSunImmediately(actor, sun);
            }
        });
        return actor;
    }

    private void positionSunActor(PamEnvironmentActor actor, Sun sun) {
        Rectangle cell = layout.cellBounds(sun.getTileY(), sun.getTileX());
        float x = cell.x;
        float y = cell.y;

        if (sun.isFalling()) {
            float progress = (float) sun.getFallProgress();
            double fallDuration = sun.getFallDurationSeconds();
            if (fallDuration > 1e-9) {
                // GameEngine advances at 10 Hz. Add the residual accumulator so
                // the visual position still moves smoothly every render frame.
                progress += (float) (tickAccumulator / fallDuration);
                progress = Math.max(0f, Math.min(1f, progress));
            }

            // Sky suns start above the visible lawn and continuously travel all
            // the way to their target cell instead of teleporting on landing.
            float startY = VIRTUAL_HEIGHT + cell.height * 0.15f;
            y = startY + (cell.y - startY) * progress;

            // A very small side-to-side drift keeps the fall readable and natural
            // without changing the tile in which the sun will land.
            x += (float) Math.sin(progress * Math.PI * 3.0) * cell.width * 0.045f;
        }

        actor.setBounds(x, y, cell.width, cell.height);
    }

    private Group createPlantFoodPickupActor(PlantFoodPickup pickup) {
        Group actor = new Group();
        actor.setOrigin(Align.center);

        // Use the actual leaf HUD artwork for the physical drop. The old PAM is
        // a pickup/effect animation and read more like an effect appearing on a
        // tile than a leaf falling out of the zombie's body.
        Image leaf = new Image(loadTexture(HUD_ROOT + "plantfood_leaf.png"));
        leaf.setScaling(Scaling.fit);
        leaf.setTouchable(Touchable.disabled);
        leaf.setOrigin(Align.center);
        leaf.setBounds(0f, 0f, 1f, 1f);
        leaf.addAction(Actions.forever(Actions.sequence(
                Actions.rotateBy(11f, 0.18f),
                Actions.rotateBy(-22f, 0.36f),
                Actions.rotateBy(11f, 0.18f)
        )));
        actor.addActor(leaf);

        actor.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float localX, float localY) {
                if (!pickup.isFalling()) {
                    collectPlantFoodImmediately(actor, pickup);
                }
            }
        });
        return actor;
    }

    private void positionPlantFoodPickup(Group actor, PlantFoodPickup pickup) {
        Rectangle board = layout.boardBounds();
        Rectangle cell = layout.cellBounds(pickup.getTileY(), pickup.getTileX());
        float size = Math.min(cell.width, cell.height) * 0.58f;
        float landingX = cell.x + (cell.width - size) * 0.5f;
        float landingY = cell.y + cell.height * 0.08f;
        float x = landingX;
        float y = landingY;

        if (pickup.isFalling()) {
            float progress = (float) pickup.getFallProgress();
            double fallDuration = pickup.getFallDurationSeconds();
            if (fallDuration > 1e-9) {
                progress += (float) (tickAccumulator / fallDuration);
                progress = Math.max(0f, Math.min(1f, progress));
            }

            // Start at the glowing zombie's exact horizontal death position, at
            // roughly torso height. First the leaf pops out of the body, then
            // gravity visibly brings it down to the lawn.
            float sourceCenterX = board.x + (float) pickup.getSourceX() * layout.cellWidth();
            float sourceX = sourceCenterX - size * 0.5f;
            float sourceY = cell.y + cell.height * 0.82f;
            float peakY = sourceY + cell.height * 0.48f;

            if (progress < 0.22f) {
                float pop = progress / 0.22f;
                float easedPop = 1f - (1f - pop) * (1f - pop);
                x = sourceX + cell.width * 0.08f * easedPop;
                y = sourceY + (peakY - sourceY) * easedPop;
            } else {
                float fall = (progress - 0.22f) / 0.78f;
                float gravity = fall * fall;
                float fallStartX = sourceX + cell.width * 0.08f;
                x = fallStartX + (landingX - fallStartX) * fall
                        + (float) Math.sin(fall * Math.PI) * cell.width * 0.08f;
                y = peakY + (landingY - peakY) * gravity;
            }
        } else {
            // Once landed, a small pulse makes the collectible readable without
            // making it look like it is still flying.
            float pulse = 1f + (float) Math.sin(
                    pickup.getRemainingVisibleSeconds() * Math.PI * 2.0) * 0.045f;
            actor.setScale(pulse);
        }

        actor.setBounds(x, y, size, size);
        if (actor.getChildren().size > 0) {
            actor.getChildren().first().setBounds(0f, 0f, size, size);
            actor.getChildren().first().setOrigin(Align.center);
        }
    }

    private void collectPlantFoodImmediately(
            Actor actor, PlantFoodPickup pickup) {
        if (gameplayController == null || actor == null || pickup == null) {
            return;
        }
        Result<Integer> result = gameplayController.collectPlantFood(
                pickup.getTileX(), pickup.getTileY());
        if (!result.getStatus()) {
            return;
        }
        actor.remove();
        plantFoodPickupActors.remove(pickup);
        game.getAudioManager().play(AudioCue.PLANT_FOOD_SPAWN);
        showAction(result.getMessage());
    }

    private void collectSunImmediately(PamEnvironmentActor actor, Sun sun) {
        if (gameplayController == null || actor == null || sun == null) {
            return;
        }
        Result<Integer> result = gameplayController.collectSun(sun.getTileX(), sun.getTileY());
        if (!result.getStatus()) {
            return;
        }

        // The model removes the sun synchronously. Remove its Scene2D actor in
        // this same input frame as well, so there is never a lingering asset.
        actor.remove();
        sunPickupActors.remove(sun);
        game.getAudioManager().play(AudioCue.SUN_COLLECT);
        showAction(result.getMessage());
    }

    private void removeAllSunActors() {
        for (PamEnvironmentActor actor : sunPickupActors.values()) {
            actor.remove();
        }
        sunPickupActors.clear();
        for (Group actor : plantFoodPickupActors.values()) {
            actor.remove();
        }
        plantFoodPickupActors.clear();
    }

    /**
     * Phase-2 specifies sun collection on mouse-over. Polling the visual actor
     * bounds makes pickup work while the sun is falling as well as after it lands.
     */
    private void updateSunHoverCollection() {
        if (previewMode || paused || missionIntroActive || outcomeShown
                || gameplayController == null || pickupLayer == null
                || (announcementLayer != null && announcementLayer.isGameplayBlocked())) {
            return;
        }

        Vector2 pointer = stage.getViewport().unproject(
                new Vector2(Gdx.input.getX(), Gdx.input.getY()));

        for (Map.Entry<Sun, PamEnvironmentActor> entry
                : new ArrayList<>(sunPickupActors.entrySet())) {
            PamEnvironmentActor actor = entry.getValue();
            if (actor.getStage() == null) {
                continue;
            }

            // Match the visible centre of the PAM rather than treating the
            // entire board cell as a pickup hotspot.
            float hitWidth = actor.getWidth() * 0.62f;
            float hitHeight = actor.getHeight() * 0.62f;
            float hitX = actor.getX() + (actor.getWidth() - hitWidth) * 0.5f;
            float hitY = actor.getY() + (actor.getHeight() - hitHeight) * 0.5f;
            if (pointer.x < hitX || pointer.x > hitX + hitWidth
                    || pointer.y < hitY || pointer.y > hitY + hitHeight) {
                continue;
            }

            collectSunImmediately(actor, entry.getKey());
            return;
        }

        GameEngine currentEngine = engine();
        if (currentEngine == null || currentEngine.getPlantFood() >= GameEngine.MAX_PLANT_FOOD) {
            return;
        }
        for (Map.Entry<PlantFoodPickup, Group> entry
                : new ArrayList<>(plantFoodPickupActors.entrySet())) {
            Group actor = entry.getValue();
            if (actor.getStage() == null || entry.getKey().isFalling()) {
                continue;
            }
            float hitWidth = actor.getWidth() * 0.72f;
            float hitHeight = actor.getHeight() * 0.72f;
            float hitX = actor.getX() + (actor.getWidth() - hitWidth) * 0.5f;
            float hitY = actor.getY() + (actor.getHeight() - hitHeight) * 0.5f;
            if (pointer.x < hitX || pointer.x > hitX + hitWidth
                    || pointer.y < hitY || pointer.y > hitY + hitHeight) {
                continue;
            }
            collectPlantFoodImmediately(actor, entry.getKey());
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

    private void updatePointerHighlights() {
        if (hoverHighlight == null) {
            return;
        }
        if (paused || missionIntroActive || outcomeShown || imitaterPickerLayer != null) {
            hoverHighlight.setVisible(false);
            if (toolCursor != null) {
                toolCursor.setVisible(false);
            }
            if (plantFoodCursor != null) {
                plantFoodCursor.setVisible(false);
            }
            return;
        }

        Vector2 pointer = stage.getViewport().unproject(
                new Vector2(Gdx.input.getX(), Gdx.input.getY()));
        updateShovelCursor(pointer);

        int[] cell = layout.screenToCell(pointer.x, pointer.y);
        if (cell[0] < 0) {
            hoverHighlight.setVisible(false);
            // Keep the shovel attached to the pointer even when the pointer is
            // between the HUD and the board.  It disappears only when shovel
            // mode is cancelled/used or gameplay is blocked.
            if (plantFoodCursor != null) {
                plantFoodCursor.setVisible(false);
            }
            return;
        }

        Rectangle bounds = layout.cellBounds(cell[0], cell[1]);
        hoverHighlight.setBounds(bounds.x, bounds.y, bounds.width, bounds.height);
        if (toolMode == ToolMode.PLANT_FOOD) {
            hoverHighlight.setColor(0.68f, 1f, 0.46f, 1f);
        } else if (toolMode == ToolMode.SHOVEL) {
            hoverHighlight.setColor(1f, 0.86f, 0.60f, 1f);
        } else {
            hoverHighlight.setColor(Color.WHITE);
        }
        hoverHighlight.setVisible(true);
        updateToolCursor(bounds);

        if (Gdx.input.justTouched() && !draggingPlant) {
            selectedRow = cell[0];
            selectedColumn = cell[1];
            if (selectedHighlight != null) {
                selectedHighlight.setBounds(bounds.x, bounds.y, bounds.width, bounds.height);
                selectedHighlight.setVisible(true);
            }
            handleBoardAction(selectedRow, selectedColumn);
        }
    }

    private void updateShovelCursor(Vector2 pointer) {
        if (toolCursor == null) {
            return;
        }
        if (toolMode != ToolMode.SHOVEL) {
            toolCursor.setVisible(false);
            return;
        }

        // Keep the image close to the real OS pointer while leaving the pointer
        // itself unobstructed enough to make the target tile obvious.
        float width = 92f;
        float height = 49f;
        toolCursor.setBounds(
                pointer.x - width * 0.44f,
                pointer.y - height * 0.46f,
                width, height);
        toolCursor.setVisible(true);
        toolCursor.toFront();
    }

    private void updateToolCursor(Rectangle bounds) {
        if (plantFoodCursor != null) {
            if (toolMode == ToolMode.PLANT_FOOD) {
                float size = Math.min(bounds.width, bounds.height) * 0.58f;
                plantFoodCursor.setBounds(
                        bounds.x + bounds.width * 0.5f - size * 0.5f,
                        bounds.y + bounds.height * 0.5f - size * 0.5f,
                        size, size);
                plantFoodCursor.setVisible(true);
            } else {
                plantFoodCursor.setVisible(false);
            }
        }
    }

    private void handleBoardAction(int row, int column) {
        if (previewMode) {
            return;
        }
        if (toolMode == ToolMode.SHOVEL && boardController != null) {
            Result<String> result = boardController.pluckPlant(column, row);
            showAction(result.getMessage());
            if (result.getStatus()) {
                removePlantedActor(row, column);
                game.getAudioManager().play(AudioCue.SHOVEL);
                toolMode = ToolMode.NONE;
                if (selectedHighlight != null) {
                    selectedHighlight.setVisible(false);
                }
                updateToolButtonState();
            }
            return;
        }
        if (toolMode == ToolMode.PLANT_FOOD && boardController != null) {
            Result<String> result = boardController.feedPlant(column, row);
            showAction(result.getMessage());
            if (result.getStatus()) {
                spawnPlantFoodEffect(row, column);
                game.getAudioManager().play(AudioCue.PLANT_FOOD_USE);
                toolMode = ToolMode.NONE;
                if (selectedHighlight != null) {
                    selectedHighlight.setVisible(false);
                }
                updateToolButtonState();
            }
        }
    }

    /**
     * Direct key polling makes the test selector reliable even when Stage
     * consumes arrow-key events.
     */
    private void updateZombieTestSelection() {
        if (previewMode || missionIntroActive || paused || outcomeShown) {
            return;
        }

        if (Gdx.input.isKeyJustPressed(Input.Keys.LEFT)) {
            zombieTestIndex--;

            if (zombieTestIndex < 0) {
                zombieTestIndex =
                        ZOMBIE_TEST_TYPES.length - 1;
            }

            showSelectedZombie();
        }

        if (Gdx.input.isKeyJustPressed(Input.Keys.RIGHT)) {
            zombieTestIndex =
                    (zombieTestIndex + 1)
                            % ZOMBIE_TEST_TYPES.length;

            showSelectedZombie();
        }
    }

    private void showSelectedZombie() {
        ZombieType selected =
                ZOMBIE_TEST_TYPES[zombieTestIndex];

        showAction(
                "TEST ZOMBIE "
                        + (zombieTestIndex + 1)
                        + "/"
                        + ZOMBIE_TEST_TYPES.length
                        + ": "
                        + selected.name()
        );

        System.out.println(
                "[ZombieTest] Selected "
                        + (zombieTestIndex + 1)
                        + "/"
                        + ZOMBIE_TEST_TYPES.length
                        + ": "
                        + selected
        );
    }

    /**
     * Developer-only force spawn.
     *
     * It intentionally bypasses GameplayController.spawnZombie(), because that
     * controller enforces the active level's allowed-zombie roster.
     */
    private void spawnSelectedZombieCheat() {
        GameEngine currentEngine = engine();

        if (previewMode || currentEngine == null) {
            showAction("ZOMBIE TEST REQUIRES ACTIVE GAMEPLAY");
            return;
        }

        ZombieType selected =
                ZOMBIE_TEST_TYPES[zombieTestIndex];

        try {
            currentEngine.spawnZombie(
                    selected,
                    2,
                    8.0
            );

            showAction(
                    "CHEAT SPAWN: "
                            + selected.name()
            );

            System.out.println(
                    "[ZombieTest] Force-spawned "
                            + selected
            );

            if (zombieActorManager != null) {
                zombieActorManager.sync(currentEngine);
            }
        } catch (RuntimeException exception) {
            showAction(
                    "CHEAT SPAWN FAILED: "
                            + selected.name()
            );

            System.out.println(
                    "[ZombieTest] Force-spawn failed for "
                            + selected
                            + ": "
                            + exception.getMessage()
            );
        }
    }

    private void enablePlantTestingCheats() {
        GameEngine currentEngine = engine();

        if (previewMode || currentEngine == null) {
            showAction("PLANT TEST CHEATS REQUIRE ACTIVE GAMEPLAY");
            return;
        }

        currentEngine.disableCooldowns();
        currentEngine.setSun(TEST_CHEAT_SUN);
        plantTestingCheatsEnabled = true;
        showAction("CHEAT: INFINITE SUN + NO COOLDOWN");
    }

    private void addPlantFoodCheat() {
        if (previewMode || boardController == null) {
            showAction("PLANT FOOD CHEAT REQUIRES ACTIVE GAMEPLAY");
            return;
        }
        if (!isDebugModeEnabled()) {
            showAction("ENABLE DEBUG MODE IN SETTINGS");
            return;
        }

        Result<String> result = boardController.cheatAddPlantFood();
        showAction(result.getMessage());
    }

    private boolean isDebugModeEnabled() {
        User user = Store.getLoggedInUser();
        return user != null
                && user.getSettings() != null
                && user.getSettings().isDebugMode();
    }

    /** Tiny pickup burst so the cheat reads as Plant Food entering the bank. */
    private void animatePlantFoodCheatPickup() {
        if (!isDebugModeEnabled() || pamPlayer == null || hudLayer == null) {
            return;
        }
        PamEnvironmentActor pickup = new PamEnvironmentActor(
                pamPlayer, PLANT_FOOD_PAM, "animation", 0.27f, 0f, 0f);
        pickup.setTouchable(Touchable.disabled);
        pickup.setBounds(286f, 78f, 90f, 90f);
        pickup.getColor().a = 0f;
        pickup.setScale(0.82f);
        pickup.setOrigin(Align.center);
        pickup.addAction(Actions.sequence(
                Actions.parallel(
                        Actions.fadeIn(0.12f),
                        Actions.scaleTo(1f, 1f, 0.16f),
                        Actions.moveBy(0f, 24f, 0.16f)
                ),
                Actions.delay(0.24f),
                Actions.parallel(
                        Actions.fadeOut(0.22f),
                        Actions.moveTo(292f, 28f, 0.22f),
                        Actions.scaleTo(0.70f, 0.70f, 0.22f)
                ),
                Actions.removeActor()
        ));
        hudLayer.addActor(pickup);
        pickup.toFront();
    }

    private void maintainPlantTestingCheats() {
        GameEngine currentEngine = engine();
        if (plantTestingCheatsEnabled && currentEngine != null) {
            currentEngine.setSun(TEST_CHEAT_SUN);
        }
    }

    private void showAction(String message) {
        if (actionLabel == null) {
            return;
        }
        String text = message == null ? "" : message.trim();
        if (text.length() > 52) {
            text = text.substring(0, 49) + "...";
        }
        actionLabel.setText(text.toUpperCase());
        messageSeconds = text.isEmpty() ? 0f : 2.3f;
    }

    private GameEngine engine() {
        Simulation simulation = Store.getActiveSimulation();
        return simulation == null ? null : simulation.getWorld();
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
            Gdx.app.error("GameplayScreen", "Could not initialize gameplay PAM assets", exception);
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

    private Texture makeWhiteTexture() {
        Pixmap pixel = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        pixel.setColor(Color.WHITE);
        pixel.fill();
        Texture texture = new Texture(pixel);
        pixel.dispose();
        return texture;
    }

    private Texture makeRuneTexture() {
        Pixmap pixmap = new Pixmap(128, 128, Pixmap.Format.RGBA8888);
        pixmap.setColor(0f, 0f, 0f, 0f);
        pixmap.fill();
        pixmap.setColor(Color.WHITE);
        pixmap.drawCircle(64, 64, 52);
        pixmap.drawCircle(64, 64, 38);
        pixmap.drawLine(64, 10, 64, 118);
        pixmap.drawLine(10, 64, 118, 64);
        pixmap.drawLine(25, 25, 103, 103);
        pixmap.drawLine(103, 25, 25, 103);
        Texture texture = new Texture(pixmap);
        pixmap.dispose();
        return texture;
    }

    private Texture makeDarkTintTexture() {
        Pixmap pixmap = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        pixmap.setColor(0f, 0f, 0f, 0.65f);
        pixmap.fill();
        Texture texture = new Texture(pixmap);
        pixmap.dispose();
        return texture;
    }

    private void switchPreview(BattlefieldTheme next) {
        if (!previewMode || next == null || next == theme) {
            return;
        }
        theme = next;
        rebuildScene();
    }

    private BattlefieldSeedBank buildSeedBank() {
        GameSession session = Store.getActiveSession();

        System.out.println("========== BUILD SEED BANK ==========");
        System.out.println("previewMode = " + previewMode);
        System.out.println("session = " + session);

        if (previewMode || session == null || session.getSelection() == null) {
            System.out.println("SEED BANK RETURNED NULL");
            return null;
        }

        List<PlantDefinition> chosen = new ArrayList<>();

        for (PlantType type : session.getSelection().getChosen()) {
            PlantDefinition definition = findDefinition(type);

            System.out.println(
                    "chosen type = " + type
                            + " definition = " + definition
            );

            if (definition != null) {
                chosen.add(definition);
            }
        }

        System.out.println("FINAL CHOSEN SIZE = " + chosen.size());

        if (chosen.isEmpty()) {
            System.out.println("SEED BANK EMPTY");
            return null;
        }

        return new BattlefieldSeedBank(
                skin,
                loadTexture("ui/collection/ready.png"),
                loadTexture("ui/collection/selected.png"),
                darkTintTexture,
                this::loadPlantIcon,
                chosen,
                this
        );
    }

    private BattlefieldConveyorBelt buildConveyorBelt() {
        GameEngine liveEngine = engine();
        if (previewMode || (!isSpecialLevel(liveEngine, SpecialLevelType.CONVEYOR_BELT)
                && !isBossLevel(liveEngine))) {
            return null;
        }
        BattlefieldConveyorBelt belt = new BattlefieldConveyorBelt(
                whiteTexture,
                loadTexture("ui/collection/ready.png"),
                loadTexture("ui/collection/selected.png"),
                skin,
                this::loadPlantIcon,
                this,
                pamTextures
        );
        belt.sync(liveEngine.getAdventureState());
        return belt;
    }

    private boolean isBossLevel(GameEngine liveEngine) {
        AdventureRuntimeState state = liveEngine == null ? null : liveEngine.getAdventureState();
        return state != null && state.getConfig() != null && state.getConfig().isBossDeferred();
    }

    private boolean isSpecialLevel(GameEngine liveEngine, SpecialLevelType type) {
        AdventureRuntimeState state = liveEngine == null ? null : liveEngine.getAdventureState();
        return state != null
                && state.getConfig() != null
                && state.getConfig().getSpecialType() == type;
    }

    private boolean isFreeSetupPhase(GameEngine liveEngine) {
        return isSpecialLevel(liveEngine, SpecialLevelType.PLANT_WHAT_YOU_GET)
                && !liveEngine.areWavesStarted();
    }

    private PlantDefinition findDefinition(PlantType type) {
        Result<ArrayList<PlantDefinition>> all = app.getCollectionController().showAllPlants();
        if (!all.getStatus() || all.getData() == null) {
            return null;
        }
        for (PlantDefinition definition : all.getData()) {
            if (definition.getType() == type) {
                return definition;
            }
        }
        return null;
    }

    private Texture loadPlantIcon(PlantType type) {
        return loadTexture(PlantIconCatalog.assetPath(type));
    }

    @Override
    public boolean onDragStart(PlantType type) {
        if (previewMode || boardController == null) {
            return false;
        }

        GameEngine liveEngine = engine();

        if (liveEngine == null) {
            return false;
        }

        AdventureRuntimeState adventureState = liveEngine.getAdventureState();
        boolean conveyor = isSpecialLevel(liveEngine, SpecialLevelType.CONVEYOR_BELT)
                || isBossLevel(liveEngine);
        boolean freeSetup = isFreeSetupPhase(liveEngine);

        if (conveyor) {
            if (adventureState == null || adventureState.getConveyorPacketCount(type) <= 0) {
                showAction("NO CONVEYOR PACKET");
                return false;
            }
        } else if (!freeSetup) {
            PlantDefinition definition = findDefinition(type);
            int cost = definition == null ? Integer.MAX_VALUE : definition.getCost();
            if (liveEngine.getSun() < cost) {
                showAction("NOT ENOUGH SUN");
                return false;
            }
            if (liveEngine.isOnCooldown(type)) {
                showAction("STILL RECHARGING");
                return false;
            }
        }

        draggingPlant = true;
        game.getAudioManager().play(AudioCue.PLANT_SELECT);

        if (pamPlayer != null) {
            dragGhost = new PamEnvironmentActor(
                    pamPlayer, plantIdlePam(type), plantIdleClip(type), PLANT_PAM_SCALE, 0f, 0f);
            dragGhost.setFallbackTexture(loadPlantIcon(type));
            setFallbackIdleAnimation(dragGhost, type);

            dragGhost.setVisible(true);
            pickupLayer.addActor(dragGhost);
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
                dragGhost.setBounds(ghostBounds[0], ghostBounds[1], ghostBounds[2], ghostBounds[3]);
            }
        } else {
            if (hoverHighlight != null) {
                hoverHighlight.setVisible(false);
            }
            if (dragGhost != null) {
                float size = layout.cellBounds(0, 0).width * PLANT_ANIMATION_SCALE;
                dragGhost.setBounds(stageX - size / 2f, stageY - size / 2f, size, size);
            }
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
        if (cell[0] < 0 || boardController == null) {
            return;
        }

        int row = cell[0];
        int column = cell[1];

        if (type == PlantType.IMITATER) {
            openImitaterPicker(row, column);
            return;
        }

        Result<String> result = boardController.plantPlant(type, column, row);
        showAction(result.getMessage());
        if (result.getStatus()) {
            spawnPlantedIdleActor(type, row, column);
            game.getAudioManager().play(AudioCue.PLANT_PLACE);
        }
    }

    private void openImitaterPicker(int row, int column) {
        GameSession session = Store.getActiveSession();
        if (session == null || session.getSelection() == null) {
            showAction("NO LOADOUT AVAILABLE");
            return;
        }

        List<PlantType> options = new ArrayList<>();
        for (PlantType candidate : session.getSelection().getChosen()) {
            if (candidate != PlantType.IMITATER) {
                options.add(candidate);
            }
        }
        if (options.isEmpty()) {
            showAction("NOTHING TO IMITATE");
            return;
        }

        showImitaterPickerLayer(options);
        pendingImitaterRow = row;
        pendingImitaterColumn = column;
    }

    private void showImitaterPickerLayer(List<PlantType> options) {
        removeImitaterPickerActor();

        Group layer = new Group();
        layer.setSize(VIRTUAL_WIDTH, VIRTUAL_HEIGHT);

        Image backdrop = new Image(darkTintTexture);
        backdrop.setScaling(Scaling.stretch);
        backdrop.setBounds(0f, 0f, VIRTUAL_WIDTH, VIRTUAL_HEIGHT);
        backdrop.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                cancelImitaterPicker();
            }
        });
        layer.addActor(backdrop);

        Label prompt = new Label("CHOOSE A PLANT TO IMITATE", skin, "medium_outline");
        prompt.setAlignment(Align.center);

        float iconSize = 74f;
        float spacing = 12f;
        float totalWidth = options.size() * iconSize + Math.max(0, options.size() - 1) * spacing;
        float startX = (VIRTUAL_WIDTH - totalWidth) / 2f;
        float iconY = VIRTUAL_HEIGHT / 2f - iconSize / 2f;

        prompt.setBounds(0f, iconY + iconSize + 20f, VIRTUAL_WIDTH, 30f);
        layer.addActor(prompt);

        for (int i = 0; i < options.size(); i++) {
            PlantType option = options.get(i);
            Image icon = new Image(loadPlantIcon(option));
            icon.setScaling(Scaling.fit);
            icon.setBounds(startX + i * (iconSize + spacing), iconY, iconSize, iconSize);
            icon.setTouchable(Touchable.enabled);
            icon.addListener(new ClickListener() {
                @Override
                public void clicked(InputEvent event, float x, float y) {
                    event.stop();
                    confirmImitaterChoice(option);
                }
            });
            layer.addActor(icon);
        }

        imitaterPickerLayer = layer;
        stage.addActor(imitaterPickerLayer);
        imitaterPickerLayer.toFront();
    }

    private void removeImitaterPickerActor() {
        if (imitaterPickerLayer != null) {
            imitaterPickerLayer.remove();
            imitaterPickerLayer = null;
        }
    }

    private void confirmImitaterChoice(PlantType copiedType) {
        int row = pendingImitaterRow;
        int column = pendingImitaterColumn;
        closeImitaterPicker();

        if (row < 0 || column < 0 || boardController == null) {
            return;
        }

        Result<String> result = boardController.plantImitater(copiedType, column, row);
        showAction(result.getMessage());
        if (result.getStatus()) {
            // The model immediately behaves as the copied plant.  Rendering the
            // Imitater PAM here made later copied attack/Plant-Food clip names get
            // applied to the wrong animation file, which could make the actor
            // disappear as soon as it acted.  Show the effective plant instead.
            spawnPlantedIdleActor(copiedType, row, column);
            game.getAudioManager().play(AudioCue.PLANT_PLACE);
        }
    }

    private void cancelImitaterPicker() {
        closeImitaterPicker();
        showAction("");
    }

    private void closeImitaterPicker() {
        removeImitaterPickerActor();
        pendingImitaterRow = -1;
        pendingImitaterColumn = -1;
    }

    private void spawnPlantedIdleActor(PlantType type, int row, int column) {
        if (pamPlayer == null) {
            return;
        }
        if (type == PlantType.LILY_PAD) {
            spawnSupportPlantIdleActor(type, row, column);
            return;
        }
        if (type == PlantType.PUMPKIN) {
            spawnArmorPlantIdleActor(type, row, column);
            return;
        }
        removePrimaryPlantActor(row, column);
        Rectangle cell = layout.cellBounds(row, column);
        String initialClip = MINE_TYPES.contains(type) ? "plant"
                : MINT_TYPES.contains(type) ? "intro"
                  : "idle";
        PamEnvironmentActor idle = new PamEnvironmentActor(
                pamPlayer, plantIdlePam(type), initialClip, PLANT_PAM_SCALE, 0f, 0f);
        idle.setFallbackTexture(loadPlantIcon(type));
        setFallbackIdleAnimation(idle, type);
        idle.setIdleClips(PlantAnimationCatalog.idleClipSequence(type));
        if (!MINE_TYPES.contains(type) && !MINT_TYPES.contains(type)) {
            idle.resumeIdleCycle();
        }
        float[] idleBounds = scaledBounds(cell, PLANT_ANIMATION_SCALE);
        idle.setBounds(idleBounds[0], idleBounds[1], idleBounds[2], idleBounds[3]);
        entityLayer.addActor(idle);
        String key = row + "," + column;
        placedPlantActors.put(key, idle);
        placedPlantTypes.put(key, type);
    }

    private void setFallbackIdleAnimation(PamEnvironmentActor actor, PlantType type) {
        String path = PlantAnimationCatalog.fallbackIdleAssetPath(type);
        if (path != null) actor.setFallbackAnimation(loadTexture(path), 4);
        path = PlantAnimationCatalog.fallbackActionAssetPath(type);
        if (path != null) actor.setFallbackActionAnimation(loadTexture(path), 4);
    }

    private void spawnSupportPlantIdleActor(PlantType type, int row, int column) {
        String key = row + "," + column;
        PamEnvironmentActor old = placedSupportPlantActors.remove(key);
        if (old != null) {
            old.remove();
        }
        Rectangle cell = layout.cellBounds(row, column);
        PamEnvironmentActor supportActor = new PamEnvironmentActor(
                pamPlayer, plantIdlePam(type), plantIdleClip(type), PLANT_PAM_SCALE, 0f, 0f);
        supportActor.setFallbackTexture(loadPlantIcon(type));
        supportActor.setIdleClips(PlantAnimationCatalog.idleClipSequence(type));
        supportActor.resumeIdleCycle();
        float[] bounds = scaledBounds(cell, PLANT_ANIMATION_SCALE);
        supportActor.setBounds(bounds[0], bounds[1], bounds[2], bounds[3]);
        entityLayer.addActor(supportActor);

        // A support plant must always stay behind the primary/armor layers in
        // the same tile. This also handles save/load where all three actors can
        // be reconstructed during the same frame.
        PamEnvironmentActor primary = placedPlantActors.get(key);
        if (primary != null) {
            supportActor.setZIndex(Math.max(0, primary.getZIndex() - 1));
        }
        placedSupportPlantActors.put(key, supportActor);
    }

    private void spawnArmorPlantIdleActor(PlantType type, int row, int column) {
        String key = row + "," + column;
        PamEnvironmentActor old = placedArmorPlantActors.remove(key);
        if (old != null) {
            old.remove();
        }
        Rectangle cell = layout.cellBounds(row, column);
        PamEnvironmentActor armorActor = new PamEnvironmentActor(
                pamPlayer, plantIdlePam(type), "idle", PLANT_PAM_SCALE, 0f, 0f);
        armorActor.setFallbackTexture(loadPlantIcon(type));
        armorActor.setIdleClips(PlantAnimationCatalog.idleClipSequence(type));
        armorActor.resumeIdleCycle();
        float[] bounds = scaledBounds(cell, PLANT_ANIMATION_SCALE);
        armorActor.setBounds(bounds[0], bounds[1], bounds[2], bounds[3]);
        entityLayer.addActor(armorActor);
        PamEnvironmentActor primary = placedPlantActors.get(key);
        if (primary != null) {
            armorActor.setZIndex(Math.min(
                    entityLayer.getChildren().size - 1, primary.getZIndex() + 1));
        }
        placedArmorPlantActors.put(key, armorActor);
    }

    private void removePrimaryPlantActor(int row, int column) {
        String key = row + "," + column;
        PamEnvironmentActor existing = placedPlantActors.remove(key);
        NutPlantFoodArmorActor armorOverlay = nutPlantFoodArmorActors.remove(key);
        placedPlantTypes.remove(key);
        spawnedEffectForAttackAt.remove(key);
        cactusMeleeActive.remove(key);
        cactusUpPoseRemaining.remove(key);
        bowlingBulbLastAttackSeen.remove(key);
        bowlingBulbReloadStartedAt.remove(key);
        if (existing != null) {
            existing.remove();
        }
        if (armorOverlay != null) {
            armorOverlay.remove();
        }
    }

    private void removePlantedActor(int row, int column) {
        String key = row + "," + column;
        PamEnvironmentActor existing = placedPlantActors.remove(key);
        PamEnvironmentActor supportPlantActor = placedSupportPlantActors.remove(key);
        PamEnvironmentActor armorPlantActor = placedArmorPlantActors.remove(key);
        NutPlantFoodArmorActor armorOverlay = nutPlantFoodArmorActors.remove(key);
        placedPlantTypes.remove(key);
        spawnedEffectForAttackAt.remove(key);
        cactusMeleeActive.remove(key);
        cactusUpPoseRemaining.remove(key);
        bowlingBulbLastAttackSeen.remove(key);
        bowlingBulbReloadStartedAt.remove(key);
        if (existing != null) {
            existing.remove();
        }
        if (supportPlantActor != null) {
            supportPlantActor.remove();
        }
        if (armorPlantActor != null) {
            armorPlantActor.remove();
        }
        if (armorOverlay != null) {
            armorOverlay.remove();
        }
    }
    /**
     * Keeps the graphical plant layer synchronized with plants that already exist
     * in the model before GameplayScreen creates them. This is important for
     * adventure levels such as Save Our Seeds, whose protected plants are
     * pre-placed by AdventureInitializer instead of being planted by drag/drop.
     *
     * Existing player-planted actors are left alone so their current animation
     * state is preserved.
     */
    private void syncMissingPlantActors(GameEngine currentEngine) {
        if (previewMode || currentEngine == null || pamPlayer == null) {
            return;
        }

        for (Plant plant : currentEngine.getGameMap().getPlants()) {
            if (plant == null || plant.isDead() || plant.getPosition() == null) {
                continue;
            }

            int row = plant.getPosition().getRow();
            int column = plant.getPosition().getColumn();

            model.Tile tile = currentEngine.getGameMap().getTile(row, column);
            String key = row + "," + column;
            if (tile.getSupportPlant() == plant && plant.getEffectiveType() == PlantType.LILY_PAD) {
                if (!placedSupportPlantActors.containsKey(key)) {
                    spawnSupportPlantIdleActor(PlantType.LILY_PAD, row, column);
                }
                continue;
            }
            if (tile.getArmorPlant() == plant && plant.getEffectiveType() == PlantType.PUMPKIN) {
                if (!placedArmorPlantActors.containsKey(key)) {
                    spawnArmorPlantIdleActor(PlantType.PUMPKIN, row, column);
                }
                continue;
            }
            if (tile.getPrimaryPlant() != plant) {
                continue;
            }


            if (placedPlantActors.containsKey(key)) {
                continue;
            }

            // Imitater already exposes the copied definition as its effective
            // type, so the restored actor must use that same PAM as its behavior.
            PlantType visualType = plant.getEffectiveType();
            spawnPlantedIdleActor(visualType, row, column);
        }
    }

    private void removeFinishedPlantActors(GameEngine currentEngine) {
        if (currentEngine == null
                || (placedPlantActors.isEmpty() && placedSupportPlantActors.isEmpty())) {
            return;
        }

        for (String key : new ArrayList<>(placedPlantActors.keySet())) {
            String[] coordinates = key.split(",");
            if (coordinates.length != 2) {
                continue;
            }

            int row;
            int column;

            try {
                row = Integer.parseInt(coordinates[0]);
                column = Integer.parseInt(coordinates[1]);
            } catch (NumberFormatException exception) {
                continue;
            }

            model.Tile tile = currentEngine.getGameMap().getTile(row, column);
            if (tile.getPrimaryPlant() == null) {
                PlantType vanishedType = placedPlantTypes.get(key);
                boolean alreadyHandledViaAttackClip = spawnedEffectForAttackAt.containsKey(key);
                if (!alreadyHandledViaAttackClip
                        && vanishedType != null
                        && !MOVING_PROJECTILE_PLANTS.contains(vanishedType)
                        && PlantAttackEffectCatalog.forType(vanishedType) != null) {
                    spawnAttackEffect(vanishedType, row, column);
                }
                if (tile.hasAnyPlant()) {
                    removePrimaryPlantActor(row, column);
                } else {
                    removePlantedActor(row, column);
                }
            }
        }

        // Support-layer cleanup is independent from the primary layer. Lily Pad
        // can legitimately exist by itself, so checking getPrimaryPlant() is
        // not a valid signal for whether its actor should survive.
        for (String key : new ArrayList<>(placedSupportPlantActors.keySet())) {
            String[] coordinates = key.split(",");
            if (coordinates.length != 2) {
                continue;
            }
            try {
                int row = Integer.parseInt(coordinates[0]);
                int column = Integer.parseInt(coordinates[1]);
                Plant support = currentEngine.getGameMap().getTile(row, column).getSupportPlant();
                if (support == null || support.isDead()) {
                    PamEnvironmentActor actor = placedSupportPlantActors.remove(key);
                    if (actor != null) {
                        actor.remove();
                    }
                }
            } catch (NumberFormatException ignored) {
                // Ignore malformed visual bookkeeping keys rather than breaking gameplay.
            }
        }
    }

    private void syncPlantAnimations() {
        if (previewMode) {
            return;
        }
        GameEngine currentEngine = engine();
        if (currentEngine == null) {
            return;
        }
        for (Map.Entry<String, PamEnvironmentActor> entry : placedPlantActors.entrySet()) {
            String key = entry.getKey();
            String[] coordinates = key.split(",");
            if (coordinates.length != 2) {
                continue;
            }
            int row;
            int column;
            try {
                row = Integer.parseInt(coordinates[0]);
                column = Integer.parseInt(coordinates[1]);
            } catch (NumberFormatException exception) {
                continue;
            }
            Plant plant = currentEngine.getGameMap().getTile(row, column).getPrimaryPlant();
            if (plant == null) {
                continue;
            }
            PamEnvironmentActor actor = entry.getValue();
            PlantType type = plant.getEffectiveType();
            syncBeachTurbinePlantPosition(currentEngine, plant, row, column, actor);
            syncNutPlantFoodArmor(key, plant, type, row, column, actor);

            // Drive damage feedback from a monotonically increasing model signal.
            // A time-window boolean can stay true across repeated bites and fail to
            // restart an animation; the sequence guarantees one visible reaction per hit.
            actor.setDamageSequence(plant.getState(
                    "HIT_REACTION_SEQUENCE", Integer.class, 0));

            boolean plantFoodAnimating = applyPlantFoodAnimation(actor, plant, type);
            if (!plantFoodAnimating && type == PlantType.SWEET_POTATO) {
                String damageClip = PlantAnimationCatalog.clipName(type, PlantAnimationState.DAMAGE);
                if (plant.isDamagedWithin(0.4)) {
                    actor.setClip(damageClip);
                } else {
                    actor.resumeIdleCycle();
                }
            } else if (!plantFoodAnimating && DEFENDER_DAMAGE_TYPES.contains(type)) {
                double hpRatio = plant.getMaxHp() > 0
                        ? plant.getHp() / (double) plant.getMaxHp() : 1.0;
                String damageClip = PlantAnimationCatalog.damageStageClip(type, hpRatio);
                if (damageClip != null) {
                    actor.setClip(damageClip);
                } else {
                    actor.resumeIdleCycle();
                }
            } else if (!plantFoodAnimating && MINE_TYPES.contains(type)) {
                updateMineAnimation(actor, plant, type);
            } else if (!plantFoodAnimating && type == PlantType.CACTUS) {
                updateCactusAnimation(actor, plant, key);
            } else if (!plantFoodAnimating && type == PlantType.BOWLING_BULB) {
                updateBowlingBulbAnimation(actor, plant, key);
            } else if (!plantFoodAnimating && type == PlantType.CITRON) {
                updateCitronAnimation(actor, plant);
            } else if (!plantFoodAnimating && type == PlantType.SPLIT_PEA) {
                updateSplitPeaAnimation(actor, plant);
            } else if (!plantFoodAnimating && type == PlantType.BONK_CHOY) {
                updateBonkChoyAnimation(actor, plant);
            } else if (!plantFoodAnimating && type == PlantType.KERNEL_PULT) {
                updateKernelPultAnimation(actor, plant);
            } else if (!plantFoodAnimating && type == PlantType.KIWIBEAST) {
                updateKiwibeastAnimation(actor, plant);
            } else if (!plantFoodAnimating && MINT_TYPES.contains(type)) {
                updateMintAnimation(actor, plant, type);
            } else if (!plantFoodAnimating && type == PlantType.GOLD_BLOOM) {
                updateGoldBloomAnimation(actor, plant);
            } else if (!plantFoodAnimating) {
                String attackClip = PlantAnimationCatalog.attackClipName(type);
                double window = Math.max(
                        ATTACK_WINDOW_SECONDS.getOrDefault(type, 0.6),
                        ProjectileAssetCatalog.attackWindowSeconds(type));
                if (plant.isAttackingWithin(window)) {
                    actor.setClip(attackClip);
                    actor.setTimeScale(ATTACK_TIME_SCALE.getOrDefault(type, 1f));
                } else {
                    actor.resumeIdleCycle();
                }
            }

            double lastAttackAt = plant.getState("LAST_ATTACK_AT", Double.class, Double.NEGATIVE_INFINITY);
            Double alreadySpawnedFor = spawnedEffectForAttackAt.get(key);
            if (type != PlantType.BOWLING_BULB
                    && lastAttackAt > Double.NEGATIVE_INFINITY
                    && (alreadySpawnedFor == null || alreadySpawnedFor < lastAttackAt)) {
                spawnedEffectForAttackAt.put(key, lastAttackAt);
                if (!MOVING_PROJECTILE_PLANTS.contains(type)) {
                    spawnAttackEffect(type, row, column);
                }
            }
        }
        syncSupportPlantAnimations(currentEngine);
        syncArmorPlantAnimations(currentEngine);
    }

    private void syncSupportPlantAnimations(GameEngine currentEngine) {
        for (String key : new ArrayList<>(placedSupportPlantActors.keySet())) {
            String[] coordinates = key.split(",");
            if (coordinates.length != 2) {
                continue;
            }
            int row;
            int column;
            try {
                row = Integer.parseInt(coordinates[0]);
                column = Integer.parseInt(coordinates[1]);
            } catch (NumberFormatException exception) {
                continue;
            }

            Plant support = currentEngine.getGameMap().getTile(row, column).getSupportPlant();
            PamEnvironmentActor actor = placedSupportPlantActors.get(key);
            if (support == null || support.isDead()) {
                if (actor != null) {
                    actor.remove();
                }
                placedSupportPlantActors.remove(key);
                continue;
            }

            syncBeachTurbinePlantPosition(currentEngine, support, row, column, actor);
            actor.setDamageSequence(support.getState(
                    "HIT_REACTION_SEQUENCE", Integer.class, 0));
            if (!applyPlantFoodAnimation(actor, support, support.getEffectiveType())) {
                actor.resumeIdleCycle();
            }
        }
    }

    private void syncArmorPlantAnimations(GameEngine currentEngine) {
        for (String key : new ArrayList<>(placedArmorPlantActors.keySet())) {
            String[] coordinates = key.split(",");
            if (coordinates.length != 2) {
                continue;
            }
            int row;
            int column;
            try {
                row = Integer.parseInt(coordinates[0]);
                column = Integer.parseInt(coordinates[1]);
            } catch (NumberFormatException exception) {
                continue;
            }
            Plant armorPlant = currentEngine.getGameMap().getTile(row, column).getArmorPlant();
            PamEnvironmentActor actor = placedArmorPlantActors.get(key);
            if (armorPlant == null || armorPlant.isDead()) {
                if (actor != null) {
                    actor.remove();
                }
                placedArmorPlantActors.remove(key);
                continue;
            }
            PlantType type = armorPlant.getEffectiveType();
            syncBeachTurbinePlantPosition(currentEngine, armorPlant, row, column, actor);
            actor.setDamageSequence(armorPlant.getState(
                    "HIT_REACTION_SEQUENCE", Integer.class, 0));
            if (!applyPlantFoodAnimation(actor, armorPlant, type)) {
                actor.resumeIdleCycle();
            }
        }
    }


    private void syncNutPlantFoodArmor(
            String key, Plant plant, PlantType type, int row, int column, PamEnvironmentActor plantActor
    ) {
        boolean nut = type == PlantType.WALL_NUT
                || type == PlantType.TALL_NUT
                || type == PlantType.ENDURIAN;
        int armor = plant.getArmor();
        if (!nut || armor <= 0 || plant.isDead() || pamRoot == null || entityLayer == null) {
            NutPlantFoodArmorActor old = nutPlantFoodArmorActors.remove(key);
            if (old != null) {
                old.remove();
            }
            return;
        }

        NutPlantFoodArmorActor overlay = nutPlantFoodArmorActors.get(key);
        if (overlay == null) {
            overlay = createNutPlantFoodArmorActor(type);
            if (overlay == null) {
                return;
            }
            Rectangle cell = layout.cellBounds(row, column);
            overlay.setBounds(cell.x, cell.y, cell.width, cell.height);
            entityLayer.addActor(overlay);
            if (plantActor != null) {
                overlay.setZIndex(Math.min(entityLayer.getChildren().size - 1, plantActor.getZIndex() + 1));
            }
            nutPlantFoodArmorActors.put(key, overlay);
        }

        int fallbackMax = type == PlantType.TALL_NUT ? 8_000
                : type == PlantType.ENDURIAN ? 3_000 : 4_000;
        int armorMax = Math.max(1, plant.getState(
                "PLANT_FOOD_ARMOR_MAX", Integer.class, fallbackMax));
        overlay.setArmorFraction((double) armor / armorMax);
        overlay.setDamageSequence(plant.getState(
                "ARMOR_HIT_REACTION_SEQUENCE", Integer.class, 0));
        syncBeachTurbineOverlayPosition(engine(), plant, row, column, overlay);
    }

    /**
     * During the Big Wave Beach turbine, keep the model plant in its tile until
     * it reaches the mouth but slide its actor continuously toward Zomboss.
     * This avoids corrupting support/primary/armor tile ownership while still
     * satisfying the visible pull behavior required by the boss attack.
     */
    private void syncBeachTurbinePlantPosition(
            GameEngine currentEngine, Plant plant, int row, int column, Actor actor
    ) {
        if (actor == null) return;
        Rectangle cell = layout.cellBounds(row, column);
        float[] base = scaledBounds(cell, PLANT_ANIMATION_SCALE);
        float shift = beachTurbineShiftX(currentEngine, plant, cell);
        actor.setBounds(base[0] + shift, base[1], base[2], base[3]);
    }

    private void syncBeachTurbineOverlayPosition(
            GameEngine currentEngine, Plant plant, int row, int column, Actor actor
    ) {
        if (actor == null) return;
        Rectangle cell = layout.cellBounds(row, column);
        float shift = beachTurbineShiftX(currentEngine, plant, cell);
        actor.setBounds(cell.x + shift, cell.y, cell.width, cell.height);
    }

    private float beachTurbineShiftX(GameEngine currentEngine, Plant plant, Rectangle cell) {
        if (currentEngine == null || currentEngine.getZombossState() == null
                || currentEngine.getZombossState().getWorld() != model.config.GameWorld.BIG_WAVE_BEACH) {
            return 0f;
        }
        double fraction = currentEngine.getZombossState()
                .getBeachTurbinePlantPullFraction(plant);
        if (fraction <= 0.0) return 0f;
        Rectangle mouthCell = layout.cellBounds(plant.getPosition().getRow(), 8);
        float startCenter = cell.x + cell.width * 0.5f;
        float mouthCenter = mouthCell.x + mouthCell.width * 0.36f;
        return (float) ((mouthCenter - startCenter) * fraction);
    }

    private NutPlantFoodArmorActor createNutPlantFoodArmorActor(PlantType type) {
        if (type == PlantType.WALL_NUT) {
            Texture atlas = loadPamAtlasTexture(WALL_NUT_ATLAS);
            if (atlas == null) {
                return null;
            }
            // These are the hidden armor symbols from WALLNUT.PAM. The logical
            // PAM coordinates matter: centering the atlas crops was the reason
            // the previous shield floated above/away from the nut.
            return new NutPlantFoodArmorActor(
                    armorFrame(atlas, 1, 123, 77, 89, 137.80f, 102.25f, 120f, 139f),
                    armorFrame(atlas, 125, 270, 77, 64, 137.90f, 140.50f, 120f, 100f),
                    armorFrame(atlas, 155, 420, 71, 33, 143.70f, 190.75f, 110f, 51f),
                    PLANT_PAM_SCALE);
        }
        if (type == PlantType.TALL_NUT) {
            Texture atlas = loadPamAtlasTexture(TALL_NUT_ATLAS);
            if (atlas == null) {
                return null;
            }
            return new NutPlantFoodArmorActor(
                    armorFrame(atlas, 104, 1, 89, 101, 127.00f, 36.95f, 138f, 157f),
                    armorFrame(atlas, 104, 104, 88, 90, 127.00f, 52.80f, 137f, 141f),
                    armorFrame(atlas, 1, 281, 89, 79, 127.05f, 71.00f, 138f, 123f),
                    PLANT_PAM_SCALE);
        }
        if (type == PlantType.ENDURIAN) {
            Texture atlas = loadPamAtlasTexture(ENDURIAN_ATLAS);
            if (atlas == null) {
                return null;
            }
            return new NutPlantFoodArmorActor(
                    armorFrame(atlas, 278, 1, 110, 117, 107.90f, 67.80f, 172f, 182f),
                    armorFrame(atlas, 278, 120, 110, 83, 107.90f, 120.35f, 172f, 129f),
                    armorFrame(atlas, 79, 218, 105, 49, 112.15f, 174.10f, 164f, 76f),
                    PLANT_PAM_SCALE);
        }
        return null;
    }

    private NutPlantFoodArmorActor.ArmorFrame armorFrame(
            Texture atlas, int x, int y, int width, int height,
            float pamX, float pamY, float logicalWidth, float logicalHeight
    ) {
        return new NutPlantFoodArmorActor.ArmorFrame(
                new TextureRegion(atlas, x, y, width, height),
                pamX, pamY, logicalWidth, logicalHeight);
    }

    private Texture loadPamAtlasTexture(String fileName) {
        if (pamRoot == null || fileName == null) {
            return null;
        }
        String cacheKey = "__pam_atlas__/" + fileName;
        Texture cached = textures.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        FileHandle atlas = pamRoot.child("ATLASES").child(fileName);
        if (!atlas.exists()) {
            Gdx.app.error("GameplayScreen", "Missing Plant Food armor atlas: " + atlas.path());
            return null;
        }
        Texture texture = new Texture(atlas);
        texture.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        textures.put(cacheKey, texture);
        return texture;
    }

    private boolean applyPlantFoodAnimation(
            PamEnvironmentActor actor, Plant plant, PlantType type
    ) {
        int sequence = plant.getState("PLANT_FOOD_SEQUENCE", Integer.class, 0);
        boolean restarted = actor.setPlantFoodSequence(sequence);
        double activatedAt = plant.getState(
                "LAST_PLANT_FOOD_AT", Double.class, Double.NEGATIVE_INFINITY);
        double elapsed = plant.getAgeSeconds() - activatedAt;
        PlantFoodAnimationCatalog.Step step = PlantFoodAnimationCatalog.stepAt(type, elapsed);

        if (restarted && type == PlantType.CITRON && plant.getPosition() != null) {
            spawnCitronPlantFoodChargeEffect(
                    plant.getPosition().getRow(), plant.getPosition().getColumn());
        }

        if (step != null) {
            if (restarted) {
                actor.restartClip(step.clip());
            } else {
                actor.setClip(step.clip());
            }
            actor.setTimeScale(1f);
            return true;
        }

        String persistentClip = persistentPlantFoodClip(plant, type);
        if (persistentClip != null) {
            actor.setClip(persistentClip);
            actor.setTimeScale(1f);
            return true;
        }

        if (type == PlantType.WALL_NUT || type == PlantType.EXPLODE_O_NUT) {
            // Breaking is the only moment the authored shell-removal clip runs.
            // It must never be played simply because the activation sequence ended.
            double brokeAt = plant.getState(
                    "PLANT_FOOD_ARMOR_BROKE_AT", Double.class, Double.NEGATIVE_INFINITY);
            if (plant.getArmor() <= 0
                    && plant.getAgeSeconds() - brokeAt < WALL_NUT_ARMOR_BREAK_SECONDS) {
                actor.setClip("plantfood_off");
                actor.setTimeScale(1f);
                return true;
            }
        }

        return false;
    }

    private String persistentPlantFoodClip(Plant plant, PlantType type) {
        int armor = plant.getArmor();
        int armorMax = Math.max(1, plant.getState(
                "PLANT_FOOD_ARMOR_MAX", Integer.class, Math.max(1, armor)));
        double fraction = armor / (double) armorMax;

        if (armor > 0) {
            if (type == PlantType.EXPLODE_O_NUT) {
                return fraction > 0.66 ? "plantfood"
                        : fraction > 0.33 ? "plantfood2" : "plantfood3";
            }
            if (type == PlantType.PUMPKIN) {
                if (fraction > 0.75) return "idle_plantfood";
                if (fraction > 0.50) return "idle_plantfood2";
                if (fraction > 0.25) return "idle_plantfood3";
                return "idle_plantfood4";
            }
            if (type == PlantType.SUN_BEAN) {
                return "plantfood";
            }
        }

        // Torchwood's blue flame is permanent model state, so its powered visual
        // must also remain after the short plantfood_on transition completes.
        if (type == PlantType.TORCHWOOD && plant.getBooleanState("BLUE_FLAME")) {
            return "plantfood";
        }

        // Cat-tail has no authored Plant Food clip in the supplied asset pack.
        // Keep its real attack clip active for the entire model-owned homing
        // barrage instead of falling back to idle after the generic power pulse.
        if (type == PlantType.CAT_TAIL && plant.getBooleanState("BONUS_PF_ACTIVE")) {
            return PlantAnimationCatalog.attackClipName(type);
        }
        return null;
    }

    private void updateMintAnimation(PamEnvironmentActor actor, Plant plant, PlantType type) {
        String phase = plant.getState("MINT_CLIP", String.class, "intro");
        PlantAnimationState state = switch (phase) {
            case "loop" -> PlantAnimationState.LOOP;
            case "outro" -> PlantAnimationState.OUTRO;
            default -> PlantAnimationState.INTRO;
        };
        actor.setClip(PlantAnimationCatalog.clipName(type, state));
    }

    private void updateGoldBloomAnimation(PamEnvironmentActor actor, Plant plant) {
        double age = plant.getAgeSeconds();
        if (age < GOLD_BLOOM_IDLE_SECONDS) {
            actor.resumeIdleCycle();
            return;
        }
        actor.setClip(PlantAnimationCatalog.attackClipName(PlantType.GOLD_BLOOM));
    }

    private void updateBowlingBulbAnimation(PamEnvironmentActor actor, Plant plant, String key) {
        PlantAnimationState[] specialStages = {
                PlantAnimationState.SPECIAL, PlantAnimationState.SPECIAL2, PlantAnimationState.SPECIAL3
        };
        PlantAnimationState[] reloadStages = {
                PlantAnimationState.RELOAD, PlantAnimationState.RELOAD2, PlantAnimationState.RELOAD3
        };

        double lastAttackAt = plant.getState("LAST_ATTACK_AT", Double.class, Double.NEGATIVE_INFINITY);
        double age = plant.getAgeSeconds();
        boolean attacking = plant.isAttackingWithin(ATTACK_WINDOW_SECONDS.getOrDefault(PlantType.BOWLING_BULB, 0.6));

        if (attacking) {
            int variant = Math.max(1, Math.min(3,
                    plant.getState("LAST_BOWLING_VARIANT", Integer.class, 1)));
            Double seen = bowlingBulbLastAttackSeen.get(key);
            if (seen == null || seen < lastAttackAt) {
                bowlingBulbLastAttackSeen.put(key, lastAttackAt);
                // The least-charged cyan bulb is the final depleted stage;
                // start the visible reload sequence after it leaves the plant.
                if (variant == 1) {
                    bowlingBulbReloadStartedAt.put(key, age);
                }
            }
            actor.setClip(PlantAnimationCatalog.clipName(
                    PlantType.BOWLING_BULB, specialStages[variant - 1]));
            return;
        }

        Double reloadStartedAt = bowlingBulbReloadStartedAt.get(key);
        if (reloadStartedAt != null) {
            double elapsed = age - reloadStartedAt;
            int reloadStageIndex = (int) (elapsed / BOWLING_BULB_RELOAD_STAGE_SECONDS);
            if (reloadStageIndex >= reloadStages.length) {
                bowlingBulbReloadStartedAt.remove(key);
            } else {
                actor.setClip(PlantAnimationCatalog.clipName(PlantType.BOWLING_BULB, reloadStages[reloadStageIndex]));
                return;
            }
        }
        actor.resumeIdleCycle();
    }

    private void spawnBowlingBulbEffect(PlantAnimationState stage, Plant plant) {
        if (pamPlayer == null) {
            return;
        }
        PlantAttackEffectCatalog.EffectSpec spec = PlantAttackEffectCatalog.forVariant(
                PlantType.BOWLING_BULB, stage.name().toLowerCase(Locale.ROOT));
        if (spec == null) {
            return;
        }
        Rectangle cell = layout.cellBounds(plant.getPosition().getRow(), plant.getPosition().getColumn());
        float[] bulbBounds = scaledBounds(cell, PLANT_ANIMATION_SCALE);
        PamTransientEffectActor effect = new PamTransientEffectActor(
                pamPlayer, spec.pamPath(), spec.clip(), 0.42f, 0f, 0f, spec.duration());
        effect.setBounds(bulbBounds[0], bulbBounds[1], bulbBounds[2], bulbBounds[3]);
        entityLayer.addActor(effect);
    }

    private static final double CITRON_CHARGE_SECONDS = 0.5; // guessed — verify
    private static final double CITRON_INTRO_IDLE_SECONDS = 0.3; // guessed — verify
    private static final double CITRON_RECOVERY_SECONDS = 0.5; // guessed — verify

    private void updateCitronAnimation(PamEnvironmentActor actor, Plant plant) {
        double age = plant.getAgeSeconds();
        if (age < CITRON_CHARGE_SECONDS) {
            actor.setClip(PlantAnimationCatalog.clipName(PlantType.CITRON, PlantAnimationState.CHARGE));
            return;
        }
        if (age < CITRON_CHARGE_SECONDS + CITRON_INTRO_IDLE_SECONDS) {
            actor.setClip(PlantAnimationCatalog.clipName(PlantType.CITRON, PlantAnimationState.IDLE));
            return;
        }
        if (plant.isAttackingWithin(ATTACK_WINDOW_SECONDS.getOrDefault(PlantType.CITRON, 0.6))) {
            actor.setClip(PlantAnimationCatalog.attackClipName(PlantType.CITRON));
            return;
        }
        double lastAttackAt = plant.getState("LAST_ATTACK_AT", Double.class, Double.NEGATIVE_INFINITY);
        if (lastAttackAt > Double.NEGATIVE_INFINITY && age - lastAttackAt < CITRON_RECOVERY_SECONDS) {
            actor.setClip(PlantAnimationCatalog.clipName(PlantType.CITRON, PlantAnimationState.RECOVERY));
            return;
        }
        actor.setClip(PlantAnimationCatalog.clipName(PlantType.CITRON, PlantAnimationState.IDLE2));
    }


    private void updateBonkChoyAnimation(PamEnvironmentActor actor, Plant plant) {
        // Bonk Choy's supplied PAM has five real punch clips: attack..attack5.
        // Cycling them keeps the 0.25 s melee cadence readable instead of
        // repeatedly restarting exactly the same first punch pose.
        if (!plant.isAttackingWithin(0.28)) {
            actor.resumeIdleCycle();
            actor.setTimeScale(1f);
            return;
        }
        int variant = Math.max(1, Math.min(5,
                plant.getState("BONK_CHOY_ATTACK_VARIANT", Integer.class, 1)));
        actor.setClip(variant == 1 ? "attack" : "attack" + variant);
        actor.setTimeScale(1.15f);
    }

    private void updateKernelPultAnimation(PamEnvironmentActor actor, Plant plant) {
        double window = ProjectileAssetCatalog.attackWindowSeconds(
                PlantType.KERNEL_PULT);
        if (!plant.isAttackingWithin(window)) {
            actor.resumeIdleCycle();
            return;
        }
        String clip = plant.getBooleanState("LAST_KERNEL_BUTTER")
                ? "attack2"
                : PlantAnimationCatalog.attackClipName(PlantType.KERNEL_PULT);
        actor.setClip(clip);
    }

    private void updateKiwibeastAnimation(PamEnvironmentActor actor, Plant plant) {
        int stage = Math.max(1, Math.min(3,
                plant.getState("KIWIBEAST_STAGE", Integer.class, 1)));

        double growthAt = plant.getState(
                "KIWIBEAST_GROWTH_AT", Double.class, Double.NEGATIVE_INFINITY);
        int growthFrom = plant.getState("KIWIBEAST_GROWTH_FROM", Integer.class, 1);
        double growthElapsed = plant.getAgeSeconds() - growthAt;
        double growthDuration = growthFrom <= 1 ? 0.7667 : 0.8000;
        if (growthAt > Double.NEGATIVE_INFINITY
                && growthElapsed >= 0.0
                && growthElapsed < growthDuration) {
            actor.setClip(PlantAnimationCatalog.kiwibeastGrowthClip(growthFrom));
            actor.setTimeScale(1f);
            return;
        }

        double attackWindow = Math.max(
                ATTACK_WINDOW_SECONDS.getOrDefault(PlantType.KIWIBEAST, 0.6),
                ProjectileAssetCatalog.attackWindowSeconds(PlantType.KIWIBEAST));
        if (plant.isAttackingWithin(attackWindow)) {
            actor.setClip(PlantAnimationCatalog.kiwibeastAttackClip(stage));
            actor.setTimeScale(ATTACK_TIME_SCALE.getOrDefault(PlantType.KIWIBEAST, 1f));
            return;
        }

        actor.setClip(PlantAnimationCatalog.kiwibeastIdleClip(stage));
        actor.setTimeScale(1f);
    }

    private void updateSplitPeaAnimation(PamEnvironmentActor actor, Plant plant) {
        if (!plant.isAttackingWithin(ATTACK_WINDOW_SECONDS.getOrDefault(PlantType.SPLIT_PEA, 0.6))) {
            actor.resumeIdleCycle();
            return;
        }
        GameEngine currentEngine = engine();
        boolean ahead = currentEngine != null
                && currentEngine.getFirstZombieAhead(plant, SPLIT_PEA_RANGE) != null;
        boolean behind = currentEngine != null
                && currentEngine.getFirstZombieBehind(plant, SPLIT_PEA_RANGE) != null;
        PlantAnimationState state;
        if (ahead && behind) {
            state = PlantAnimationState.ATTACK2; // both sides
        } else if (behind) {
            state = PlantAnimationState.ATTACK3; // left only
        } else {
            state = PlantAnimationState.ATTACK; // right only (default)
        }
        actor.setClip(PlantAnimationCatalog.clipName(PlantType.SPLIT_PEA, state));
    }

    private void updateCactusAnimation(PamEnvironmentActor actor, Plant plant, String key) {
        GameEngine currentEngine = engine();
        boolean meleeZombiePresent = currentEngine != null
                && currentEngine.getFirstZombieAhead(plant, CACTUS_MELEE_RANGE) != null;
        boolean wasMelee = cactusMeleeActive.getOrDefault(key, false);

        if (meleeZombiePresent) {
            cactusMeleeActive.put(key, true);
            cactusUpPoseRemaining.remove(key);
            boolean attacking = plant.isAttackingWithin(0.6);
            actor.setClip(PlantAnimationCatalog.clipName(PlantType.CACTUS,
                    attacking ? PlantAnimationState.DOWN_ATTACK : PlantAnimationState.DOWN_IDLE));
            return;
        }

        cactusMeleeActive.put(key, false);
        if (wasMelee) {
            cactusUpPoseRemaining.put(key, CACTUS_UP_POSE_SECONDS);
        }

        Float remaining = cactusUpPoseRemaining.get(key);
        if (remaining != null) {
            actor.setClip(PlantAnimationCatalog.clipName(PlantType.CACTUS, PlantAnimationState.UP));
            remaining -= Gdx.graphics.getDeltaTime();
            if (remaining <= 0f) {
                cactusUpPoseRemaining.remove(key);
            } else {
                cactusUpPoseRemaining.put(key, remaining);
            }
            return;
        }

        String attackClip = PlantAnimationCatalog.attackClipName(PlantType.CACTUS);
        if (plant.isAttackingWithin(ATTACK_WINDOW_SECONDS.getOrDefault(PlantType.CACTUS, 0.6))) {
            actor.setClip(attackClip);
        } else {
            actor.resumeIdleCycle();
        }
    }

    private void updateMineAnimation(PamEnvironmentActor actor, Plant plant, PlantType type) {
        if (plant.isAttackingWithin(0.6)) {
            actor.setClip(PlantAnimationCatalog.attackClipName(type));
            return;
        }
        double age = plant.getAgeSeconds();
        if (age < MINE_PLANT_POSE_SECONDS) {
            actor.setClip(PlantAnimationCatalog.clipName(type, PlantAnimationState.PLANT));
        } else if (age < MINE_PLANT_POSE_SECONDS + MINE_RECOVER_POSE_SECONDS) {
            actor.setClip(PlantAnimationCatalog.clipName(type, PlantAnimationState.RECOVER));
        } else {
            actor.resumeIdleCycle();
        }
    }

    private static final Set<PlantType> DEFENDER_DAMAGE_TYPES = Set.of(
            PlantType.WALL_NUT, PlantType.TALL_NUT, PlantType.ENDURIAN,
            PlantType.GARLIC, PlantType.EXPLODE_O_NUT);

    private void spawnAttackEffect(PlantType type, int row, int column) {
        if (CAMERA_SHAKE_PLANTS.contains(type)) {
            cameraShakeSeconds = 0.28f;
        }
        if (pamPlayer == null) {
            return;
        }
        PlantAttackEffectCatalog.EffectSpec spec = PlantAttackEffectCatalog.forType(type);
        if (spec == null) {
            return;
        }
        Rectangle cell = layout.cellBounds(row, column);
        PamTransientEffectActor effect = new PamTransientEffectActor(
                pamPlayer, spec.pamPath(), spec.clip(), 0.42f, 0f, 0f, spec.duration());
        float[] effectBounds = scaledBounds(cell, PLANT_ANIMATION_SCALE);
        effect.setBounds(effectBounds[0], effectBounds[1], effectBounds[2], effectBounds[3]);
        entityLayer.addActor(effect);
    }

    private void spawnCitronPlantFoodChargeEffect(int row, int column) {
        if (pamPlayer == null || entityLayer == null) {
            return;
        }
        Rectangle cell = layout.cellBounds(row, column);
        PamTransientEffectActor effect = new PamTransientEffectActor(
                pamPlayer, CITRON_PLANT_FOOD_LIGHTNING_PAM,
                "Citron_Plantfood_Lightning_Charge",
                0.46f, 0f, 8f, 0.70f);
        float width = cell.width * 1.50f;
        float height = cell.height * 1.85f;
        effect.setBounds(
                cell.x + (cell.width - width) * 0.5f,
                cell.y + (cell.height - height) * 0.5f,
                width, height);
        entityLayer.addActor(effect);
    }

    /**
     * Generic PVZ2 Plant Food glow. The gameplay effect itself remains model-owned;
     * this actor only makes a successful feed visually obvious and sits behind plants.
     */
    private void spawnPlantFoodEffect(int row, int column) {
        if (pamPlayer == null || entityLayer == null) {
            return;
        }
        Rectangle cell = layout.cellBounds(row, column);
        float width = cell.width * 1.28f;
        float height = cell.height * 1.42f;
        PamTransientEffectActor effect = new PamTransientEffectActor(
                pamPlayer, PLANT_FOOD_FX_PAM, "plantfood", 0.43f, 0f, 3f, 2.5f);
        effect.setBounds(
                cell.x + (cell.width - width) * 0.5f,
                cell.y + (cell.height - height) * 0.5f,
                width, height);
        entityLayer.addActor(effect);
        effect.toBack();
    }

    @Override
    public void render(float delta) {
        Gdx.gl.glClearColor(0f, 0f, 0f, 1f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);

        if (pamTextures != null) {
            pamTextures.update();
        }

        updateZombieTestSelection();
        maintainPlantTestingCheats();
        if (announcementLayer != null) {
            announcementLayer.setSuppressed(paused || missionIntroActive || outcomeShown);
            announcementLayer.update(delta);
        }
        advanceGameplay(delta);

        GameEngine displayEngine = engine() != null ? engine() : finishedEngine;

        if (displayEngine != null) {
            int step = (int) (displayEngine.getElapsedSeconds() * 1.5);
            if (!paused && step != lastGargantuarStep && displayEngine.getZombies().stream()
                    .anyMatch(zombie -> zombie.getType() == ZombieType.GARGANTUAR
                            && !zombie.isDead() && !zombie.isFrozen() && !zombie.isStunned())) {
                lastGargantuarStep = step;
                cameraShakeSeconds = Math.max(cameraShakeSeconds, 0.14f);
            }
            // Plants may already exist in the model when gameplay opens
            // (for example Save Our Seeds protected plants).
            syncMissingPlantActors(displayEngine);

            // FIRST: detect attacks and spawn their visual effects
            syncPlantAnimations();

            // SECOND: remove plants that no longer exist
            removeFinishedPlantActors(displayEngine);
        }


        if (zombieActorManager != null && displayEngine != null) {
            zombieActorManager.sync(displayEngine);
        }
        if (zombossBattleLayer != null && !outcomeShown) {
            // Keep the boss visible through its result dialogue, then preserve
            // showOutcome()'s explicit hide so it really leaves the scene.
            zombossBattleLayer.sync(displayEngine);
        }
        if (projectileActorManager != null && displayEngine != null) {
            // The model advances at 10 Hz. The residual accumulator lets the
            // presentation sample the projectile a fraction of a tick ahead so
            // shots move continuously on every rendered frame without changing
            // collision, damage, or simulation timing.
            projectileActorManager.sync(displayEngine, tickAccumulator);
        }

        environmentLayer.sync(displayEngine, previewMode);
        if (lawnMowerAnimationLayer != null) {
            lawnMowerAnimationLayer.sync(displayEngine, previewMode);
        }
        if (darkAgesStateLayer != null) {
            darkAgesStateLayer.sync(displayEngine, previewMode);
        }
        if (frostbiteStateLayer != null) {
            frostbiteStateLayer.sync(displayEngine, previewMode);
        }
        if (chapterEffects != null) {
            chapterEffects.sync(displayEngine, previewMode);
        }
        if (specialLevelLayer != null) {
            specialLevelLayer.sync(
                    displayEngine, Store.getActiveSession(), previewMode, gameplayController);
        }
        syncPickups();
        updateSunHoverCollection();
        float sceneDelta = delta;
        if (!previewMode && !paused && !missionIntroActive && !outcomeShown
                && (announcementLayer == null || !announcementLayer.isGameplayBlocked())) {
            sceneDelta *= gameplayTimeScale();
        }
        stage.act(paused && !outcomeShown ? 0f : sceneDelta);
        updateHud();
        updatePointerHighlights();
        drawStageWithShake(delta);
    }

    private void drawStageWithShake(float delta) {
        float strength = Math.min(1f, cameraShakeSeconds / 0.28f) * 9f;
        float x = (float) Math.sin(cameraShakeSeconds * 110f) * strength;
        float y = (float) Math.cos(cameraShakeSeconds * 87f) * strength;
        stage.getRoot().moveBy(x, y);
        try {
            stage.draw();
        } finally {
            stage.getRoot().moveBy(-x, -y);
        }
        cameraShakeSeconds = Math.max(0f, cameraShakeSeconds - delta);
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
        GameEngine activeEngine = engine();
        if (activeEngine != null) {
            activeEngine.setProjectileReleaseDelayProvider(null);
        }
        if (projectileActorManager != null) {
            projectileActorManager.dispose();
            projectileActorManager = null;
        }
        if (stage != null) {
            stage.dispose();
        }
        for (Texture texture : textures.values()) {
            texture.dispose();
        }
        textures.clear();
        if (whiteTexture != null) {
            whiteTexture.dispose();
            whiteTexture = null;
        }
        if (runeTexture != null) {
            runeTexture.dispose();
            runeTexture = null;
        }
        if (pamTextures != null) {
            pamTextures.dispose();
            pamTextures = null;
        }
        if (darkTintTexture != null) {
            darkTintTexture.dispose();
            darkTintTexture = null;
        }
    }

    /**
     * Returns true while a modal/dialogue owns pointer input.  Fixed HUD hit boxes
     * must respect those overlays instead of clicking through them.
     */
    private boolean hudPointerBlocked() {
        return missionIntroActive
                || outcomeShown
                || (announcementLayer != null && announcementLayer.isGameplayBlocked());
    }

    private boolean pointerInside(Vector2 point, float x, float y, float width, float height) {
        return point.x >= x && point.x <= x + width
                && point.y >= y && point.y <= y + height;
    }

    private final class BattlefieldKeys extends InputAdapter {
        @Override
        public boolean touchDown(int screenX, int screenY, int pointer, int button) {
            if (imitaterPickerLayer != null) {
                return false; // let Stage/backdrop handle it
            }

            if (button != Input.Buttons.LEFT || stage == null) {
                return false;
            }

            Vector2 point = stage.getViewport().unproject(new Vector2(screenX, screenY));

            // Do not click through mission/dialogue/outcome overlays.
            if (hudPointerBlocked()) {
                return false;
            }

            // Debug wallet buttons are handled before Stage for the same reason
            // as Pause/Shovel: presentation actors may temporarily overlap the HUD.
            if (isDebugModeEnabled() && pointerInside(point, 954f, 666f, 32f, 32f)) {
                addWalletCheat("coin");
                return true;
            }
            if (isDebugModeEnabled() && pointerInside(point, 1132f, 666f, 32f, 32f)) {
                addWalletCheat("diamond");
                return true;
            }

            // Pause: top-right 58x58 HUD control. This mirrors ESC and is handled
            // before Stage so no decorative Scene2D actor can swallow the click.
            if (pointerInside(point, 1200f, 650f, 58f, 58f)) {
                togglePause();
                return true;
            }

            if (paused) {
                return false;
            }

            // Shovel: bottom-right 62x62 HUD control.
            if (pointerInside(point, 1198f, 8f, 62f, 62f)) {
                toggleTool(ToolMode.SHOVEL);
                return true;
            }

            // Debug Plant Food '+'. Its stage-space bounds are the parent bank
            // position (244,8) plus the child's local bounds (207,14,40,40).
            if (isDebugModeEnabled()
                    && pointerInside(point, 451f, 22f, 40f, 40f)) {
                addPlantFoodCheat();
                animatePlantFoodCheatPickup();
                return true;
            }

            // Plant Food bank itself. Keep the '+' region separate above so a
            // cheat click never arms the targeting tool.
            if (pointerInside(point, 244f, 8f, 205f, 68f)) {
                if (!previewMode && engine() != null && engine().getPlantFood() <= 0) {
                    showAction("NO PLANT FOOD");
                } else {
                    toggleTool(ToolMode.PLANT_FOOD);
                }
                return true;
            }

            return false;
        }

        @Override
        public boolean keyDown(int keycode) {
            if (imitaterPickerLayer != null) {
                return keycode == Input.Keys.ESCAPE;
            }

            if (missionIntroActive) {
                if (keycode == Input.Keys.ENTER || keycode == Input.Keys.SPACE) {
                    continueFromMissionIntro();
                }
                return true;
            }
            if (keycode == Input.Keys.ESCAPE) {
                togglePause();
                return true;
            }
            if (keycode == Input.Keys.S) {
                toggleTool(ToolMode.SHOVEL);
                return true;
            }
            if (keycode == Input.Keys.F) {
                if (previewMode || engine() == null || engine().getPlantFood() > 0) {
                    toggleTool(ToolMode.PLANT_FOOD);
                }
                return true;
            }
            if (keycode == Input.Keys.E && previewMode && chapterEffects != null) {
                chapterEffects.previewPulse();
                if (theme == BattlefieldTheme.ANCIENT_EGYPT) {
                    showAction(
                            "EGYPT TORNADO  •  LANE "
                                    + (chapterEffects.getLastEgyptPreviewLane() + 1)
                                    + "  •  CARRIED "
                                    + chapterEffects.getLastEgyptPreviewAdvance()
                                    + " CELL"
                                    + (chapterEffects.getLastEgyptPreviewAdvance() == 1 ? "" : "S")
                    );
                } else {
                    showAction("");
                }
                return true;
            }
            if (keycode == Input.Keys.N
                    && previewMode
                    && theme == BattlefieldTheme.DARK_AGES
                    && darkAgesStateLayer != null) {
                boolean backwards =
                        Gdx.input.isKeyPressed(Input.Keys.SHIFT_LEFT)
                                || Gdx.input.isKeyPressed(Input.Keys.SHIFT_RIGHT);

                int wave = backwards
                        ? darkAgesStateLayer.previousPreviewWave()
                        : darkAgesStateLayer.nextPreviewWave();

                // Re-sync immediately so the grave pair visibly changes on this key press.
                darkAgesStateLayer.sync(engine(), true);
                showAction("DARK AGES  •  PREVIEW WAVE " + wave
                        + (backwards ? "  •  PREVIOUS" : "  •  NEXT"));
                return true;
            }
            if (keycode == Input.Keys.T && previewMode && specialLevelLayer != null) {
                specialLevelLayer.cyclePreview();
                if (actionLabel != null) {
                    actionLabel.setText("");
                }
                return true;
            }
            if (keycode == Input.Keys.V && previewMode) {
                showOutcome(GameOutcome.WON);
                return true;
            }
            if (keycode == Input.Keys.B && previewMode) {
                showOutcome(GameOutcome.LOST);
                return true;
            }

            if (keycode == Input.Keys.Z && !previewMode) {
                spawnSelectedZombieCheat();
                return true;
            }
            if (keycode == Input.Keys.C && !previewMode) {
                enablePlantTestingCheats();
                return true;
            }
            if (keycode == Input.Keys.P && !previewMode) {
                addPlantFoodCheat();
                return true;
            }

            if (!previewMode) {
                return false;
            }
            if (keycode == Input.Keys.NUM_1) {
                switchPreview(BattlefieldTheme.ANCIENT_EGYPT);
                return true;
            }
            if (keycode == Input.Keys.NUM_2) {
                switchPreview(BattlefieldTheme.FROSTBITE_CAVES);
                return true;
            }
            if (keycode == Input.Keys.NUM_3) {
                switchPreview(BattlefieldTheme.BIG_WAVE_BEACH);
                return true;
            }
            if (keycode == Input.Keys.NUM_4) {
                switchPreview(BattlefieldTheme.DARK_AGES);
                return true;
            }
            return false;
        }
    }
}
