package screen;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.scenes.scene2d.*;
import com.badlogic.gdx.scenes.scene2d.ui.*;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Scaling;
import com.badlogic.gdx.utils.viewport.FitViewport;
import controller.App;
import controller.MenuController;
import controller.ScoredGameController;
import model.Result;
import model.Store;
import model.enums.PlantType;
import model.inGame.GameOutcome;
import model.inGame.plant.PlantDefinition;
import model.scored.ScoredGameBoardSnapshot;
import model.scored.ScoredGameSession;
import model.sim.MiniGameSimulation;
import model.sim.SimulationWorld;
import model.sim.board.Board;
import model.sim.board.PlantInstance;
import model.sim.board.Tile;
import model.sim.zombie.ZombieInstance;
import model.user.User;
import pvz.libpvz.pam.PamPlayer;
import pvz.libpvz.textures.TextureBank;
import pvz.skin.PvzSkin;
import screen.gameplay.*;
import service.ScoredGameAward;
import service.audio.AudioCue;

import java.util.*;
import java.util.List;

public final class ScoredGameBoardScreen implements Screen {

    private static final float VIRTUAL_WIDTH = 1280f;
    private static final float VIRTUAL_HEIGHT = 720f;
    private static final float PLANT_PAM_SCALE = 0.62f;
    private static final float PLANT_ANIMATION_SCALE = 1.75f;
    private static final double GOLD_BLOOM_LIFESPAN_SECONDS = 1.2;


    private screen.gameplay.ProjectileActorManager realProjectileActorManager;
    private Label miowPointsLabel;


    // --- Ported constants from GameplayScreen ---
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
    private static final Set<PlantType> MINE_TYPES = Set.of(
            PlantType.POTATO_MINE, PlantType.PRIMAL_POTATO_MINE);
    private static final Set<PlantType> MINT_TYPES = Set.of(
            PlantType.ENLIGHTEN_MINT, PlantType.APPEASE_MINT, PlantType.ARMA_MINT,
            PlantType.BOMBARD_MINT, PlantType.ENFORCE_MINT, PlantType.REINFORCE_MINT,
            PlantType.ENCHANT_MINT);
    private static final Set<PlantType> DEFENDER_DAMAGE_TYPES = Set.of(
            PlantType.WALL_NUT, PlantType.TALL_NUT, PlantType.ENDURIAN,
            PlantType.GARLIC, PlantType.EXPLODE_O_NUT);
    private static final double MINE_PLANT_POSE_SECONDS = 0.5;
    private static final double MINE_RECOVER_POSE_SECONDS = 1.0;
    private static final Map<PlantType, Float> ATTACK_TIME_SCALE = Map.of(
            PlantType.SQUASH, 0.45f, PlantType.DOOM_SHROOM, 0.5f);
    private static final Map<PlantType, Double> ATTACK_WINDOW_SECONDS = Map.of(
            PlantType.SQUASH, 0.7, PlantType.DOOM_SHROOM, 1.1);
    private static final double CACTUS_MELEE_RANGE = 1.0;
    private static final float CACTUS_UP_POSE_SECONDS = 0.4f;
    private static final double BOWLING_BULB_RELOAD_STAGE_SECONDS = 0.3;
    private static final double SPLIT_PEA_RANGE = 20.0;
    private static final double CITRON_CHARGE_SECONDS = 0.5;
    private static final double CITRON_INTRO_IDLE_SECONDS = 0.3;
    private static final double CITRON_RECOVERY_SECONDS = 0.5;

    private final PvzGame game;
    private final App app;
    private final ScoredGameController scoredGameController;
    private final MenuController menuController;
    private final Map<String, Texture> textures = new LinkedHashMap<>();

    private PamPlayer pamPlayer;
    private FileHandle pamRoot;
    private TextureBank pamTextures;

    private Stage stage;
    private Skin skin;
    private ToastManager toast;

    private BattlefieldLayout layout;
    private Group entityLayer;
    private Group pickupLayer;
    private Group interactionLayer;
    private Group hudLayer;

    private PamEnvironmentActor hoverHighlight;
    private Label sunLabel;
    private Label statusLabel;

    private BattlefieldSeedBank seedBank;
    private ScoredGameZombieActorManager zombieActorManager;

    private final Map<String, PamEnvironmentActor> placedPlantActors = new LinkedHashMap<>();
    private final Map<String, PlantType> placedPlantTypes = new LinkedHashMap<>();
    private final Map<String, Double> spawnedEffectForAttackAt = new LinkedHashMap<>();
    private final Map<String, Boolean> cactusMeleeActive = new LinkedHashMap<>();
    private final Map<String, Float> cactusUpPoseRemaining = new LinkedHashMap<>();
    private final Map<String, Double> bowlingBulbLastAttackSeen = new LinkedHashMap<>();
    private final Map<String, Double> bowlingBulbReloadStartedAt = new LinkedHashMap<>();
    private LawnMowerAnimationLayer lawnMowerAnimationLayer;
    private MowerIdleLayer mowerIdleLayer;
    private Texture whiteTexture;


    private PamEnvironmentActor dragGhost;
    private boolean draggingPlant;

    private float tickAccumulator;
    private static final int TICKS_PER_SECOND = 10;
    private boolean plantTestingCheatsEnabled;
    private boolean paused;
    private Texture darkTintTexture;

    private static final int SCORED_TEST_CHEAT_SUN_TOPUP = 999_999;
    private static final int SCORED_TEST_CHEAT_SUN_THRESHOLD = 500;
    private BattlefieldPauseOutcomeLayer pauseOutcomeLayer;
    private MiowPointAwardLayer miowLayer;
    private boolean outcomeShown;
    Image sunNumberBack = new Image(loadTexture(HUD_ROOT + "sun.png"));
    private static final String SUN_PAM = "768/INITIAL/EFFECTS/SUN/SUN.PAM";
    private static final String ROLE_SUPPORT = "support";
    private static final String ROLE_STACKED = "stacked";

    private final Map<String, PlantInstance> placedPlantInstances = new LinkedHashMap<>();
    private final Map<String, Double> goldBloomLastAttackSeen = new HashMap<>();

    private final Map<model.sim.sun.Sun, PamEnvironmentActor> sunPickupActors = new IdentityHashMap<>();

    public ScoredGameBoardScreen(PvzGame game, App app) {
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
        initializePam();

        layout = new BattlefieldLayout(
                ScoredGameBoardTheme.INSTANCE,
                VIRTUAL_WIDTH,
                VIRTUAL_HEIGHT
        );

        stage.addActor(buildBackground());

        whiteTexture = makeWhiteTexture();
        darkTintTexture = makeDarkTintTexture();

        MiniGameSimulation initialSimulation = currentSimulation();

        /* ---------- ENTITY LAYER ---------- */

        entityLayer = new Group();
        entityLayer.setSize(VIRTUAL_WIDTH, VIRTUAL_HEIGHT);
        stage.addActor(entityLayer);

        /* ---------- MOWERS ---------- */

        mowerIdleLayer = new MowerIdleLayer(
                ScoredGameBoardTheme.INSTANCE,
                layout,
                pamPlayer,
                pamRoot,
                whiteTexture
        );

        mowerIdleLayer.sync(
                initialSimulation == null ? null : initialSimulation.getWorld(),
                false
        );

        stage.addActor(mowerIdleLayer);

        lawnMowerAnimationLayer = new LawnMowerAnimationLayer(
                ScoredGameBoardTheme.INSTANCE,
                layout,
                pamPlayer,
                pamRoot
        );

        lawnMowerAnimationLayer.prime(
                initialSimulation == null ? null : initialSimulation.getWorld(),
                false
        );

        stage.addActor(lawnMowerAnimationLayer);

        /* ---------- PICKUPS ---------- */

        pickupLayer = new Group();
        pickupLayer.setSize(VIRTUAL_WIDTH, VIRTUAL_HEIGHT);
        stage.addActor(pickupLayer);

        /* ---------- ZOMBIES ---------- */

        zombieActorManager = pamPlayer != null
                ? new ScoredGameZombieActorManager(
                entityLayer,
                layout,
                pamPlayer
        )
                : null;

        realProjectileActorManager = pamPlayer != null
                ? new screen.gameplay.ProjectileActorManager(entityLayer, layout, pamPlayer, pamTextures)
                : null;

        /* ---------- INTERACTION ---------- */

        interactionLayer = buildInteractionLayer();
        stage.addActor(interactionLayer);

        /* ---------- HUD ---------- */

        hudLayer = buildHud();
        stage.addActor(hudLayer);
        Phase2WalletHud.addFullTopRight(stage, app.getGameController(), skin);

        /* ---------- SEED BANK ---------- */

        seedBank = buildSeedBank();
        if (seedBank != null) {
            stage.addActor(seedBank.actor());
        }

        /* ---------- PAUSE ---------- */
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
                scoredMissionInfo(),
                this::resumeFromPause,
                null,                              // was: this::restartScoredAttempt
                this::saveAndExitScoredGame,
                this::leaveScoredGame
        );

        stage.addActor(pauseOutcomeLayer.root());

        /* ---------- MIOW ---------- */

        miowLayer = new MiowPointAwardLayer(
                pamPlayer,
                pamRoot,
                skin
        );

        miowLayer.setPosition(
                VIRTUAL_WIDTH - 260f,
                180f
        );
        stage.addActor(miowLayer);

        Gdx.input.setInputProcessor(stage);
    }

    private static final String HUD_ROOT = "ui/gameplay/hud/";

    private BattlefieldMissionObjectives.MissionInfo scoredMissionInfo() {
        return new BattlefieldMissionObjectives.MissionInfo(
                "SCORED GAME",
                List.of(
                        "Earn MiowPoints for quick, multi, and simultaneous kills." + "\n" + "Don't let the zombies reach the house."
                )
        );
    }

    private void checkForMiowPointAward(String message) {
        if (miowLayer == null) {
            return;
        }
        for (ScoredGameAward.Award award : ScoredGameAward.parseAwards(message)) {
            miowLayer.award(award.pattern(), award.amount());
        }
    }

    // small helper, same as GameplayScreen's:
    private Texture makeWhiteTexture() {
        com.badlogic.gdx.graphics.Pixmap pixel =
                new com.badlogic.gdx.graphics.Pixmap(1, 1, com.badlogic.gdx.graphics.Pixmap.Format.RGBA8888);
        pixel.setColor(com.badlogic.gdx.graphics.Color.WHITE);
        pixel.fill();
        Texture texture = new Texture(pixel);
        pixel.dispose();
        return texture;
    }

    private Texture makeDarkTintTexture() {
        com.badlogic.gdx.graphics.Pixmap pixmap =
                new com.badlogic.gdx.graphics.Pixmap(1, 1, com.badlogic.gdx.graphics.Pixmap.Format.RGBA8888);
        pixmap.setColor(0f, 0f, 0f, 0.65f);
        pixmap.fill();
        Texture texture = new Texture(pixmap);
        pixmap.dispose();
        return texture;
    }

    private Image buildBackground() {
        Image background = new Image(loadTexture(ScoredGameBoardTheme.INSTANCE.backgroundAsset()));
        background.setScaling(Scaling.fill);
        background.setBounds(0f, 0f, VIRTUAL_WIDTH, VIRTUAL_HEIGHT);
        return background;
    }

    private Group buildInteractionLayer() {
        Group group = new Group();
        group.setSize(VIRTUAL_WIDTH, VIRTUAL_HEIGHT);
        if (pamPlayer != null) {
            hoverHighlight = new PamEnvironmentActor(
                    pamPlayer, "768/INITIAL/ZEN_GARDEN/HIGHLIGHT/HIGHLIGHT.PAM", "hover", 0.47f, 0f, 0f);
            hoverHighlight.setVisible(false);
            group.addActor(hoverHighlight);
        }
        return group;
    }

    private Group buildHud() {
        Group hud = new Group();
        hud.setSize(VIRTUAL_WIDTH, VIRTUAL_HEIGHT);
        hud.setTouchable(Touchable.childrenOnly);

        Image sunNumberBack = new Image(loadTexture("ui/gameplay/hud/sun.png"));
        sunNumberBack.setScaling(Scaling.fit);
        sunNumberBack.setBounds(18f, 654f, 52f, 52f);
        hud.addActor(sunNumberBack);

        sunLabel = new Label("0", skin, "medium_outline");
        sunLabel.setAlignment(Align.center);
        sunLabel.setBounds(62f, 663f, 74f, 34f);
        hud.addActor(sunLabel);

        statusLabel = new Label("", skin, "medium_outline");
        statusLabel.setAlignment(Align.center);
        statusLabel.setColor(1f, 0.94f, 0.62f, 1f);
        statusLabel.setBounds(400f, 12f, 480f, 28f);
        hud.addActor(statusLabel);
        // was: TextButton forfeit + forfeitHud, calling scoredGameController.forfeit() directly.
        // Forfeit now lives inside the pause overlay; this button only opens/closes it.
        TextButton pauseButton = new TextButton("PAUSE", skin, "purple");
        pauseButton.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                togglePause();
            }
        });
        Table pauseHud = new Table();
        pauseHud.setBounds(1080f, 8f, 200f, 60f);
        pauseHud.add(pauseButton).width(180f).height(56f);
        hud.addActor(pauseHud);

        return hud;
    }

    private void togglePause() {
        if (outcomeShown) {
            return;
        }
        paused = !paused;
        if (pauseOutcomeLayer != null) {
            pauseOutcomeLayer.setPaused(paused);
        }
        if (paused && hoverHighlight != null) {
            hoverHighlight.setVisible(false);
        }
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

    private void saveAndExitScoredGame() {
        ScoredGameBoardSnapshot snapshot = currentSnapshot();
        if (snapshot != null && snapshot.state() == ScoredGameSession.State.RUNNING) {
            Result<String> result = scoredGameController.forfeit();
            if (result.getStatus()) {
                checkForMiowPointAward(result.getMessage());
            }
        }
        returnToScoredGameMenu();
    }

    private void leaveScoredGame() {
        returnToScoredGameMenu();
    }

    private boolean isDebugModeEnabled() {
        User user = Store.getLoggedInUser();
        return user != null
                && user.getSettings() != null
                && user.getSettings().isDebugMode();
    }

    /**
     * Scored Game has no per-plant cooldown to disable (see seedBank.sync's
     * onCooldown lambda, which is already hardcoded to false) — this cheat is
     * infinite sun only.
     */
    private void enablePlantTestingCheats() {
        if (!isDebugModeEnabled()) {
            showAction("ENABLE DEBUG MODE IN SETTINGS");
            return;
        }
        Result<String> result = scoredGameController.cheatAddSuns(SCORED_TEST_CHEAT_SUN_TOPUP);
        if (!result.getStatus()) {
            showAction(result.getMessage());
            return;
        }
        plantTestingCheatsEnabled = true;
        showAction("CHEAT: INFINITE SUN");
    }

    private void maintainPlantTestingCheats(ScoredGameBoardSnapshot snapshot) {
        if (!plantTestingCheatsEnabled || snapshot == null) {
            return;
        }
        if (snapshot.sun() < SCORED_TEST_CHEAT_SUN_THRESHOLD) {
            scoredGameController.cheatAddSuns(SCORED_TEST_CHEAT_SUN_TOPUP);
        }
    }

    private void returnToScoredGameMenu() {
        game.setScreen(new ScoredGameMenuScreen(game, app));
    }

    private BattlefieldSeedBank buildSeedBank() {
        ScoredGameBoardSnapshot snapshot = currentSnapshot();
        if (snapshot == null || snapshot.selection() == null || snapshot.selection().isEmpty()) {
            return null;
        }

        List<PlantDefinition> chosen = new ArrayList<>();
        for (PlantType type : snapshot.selection()) {
            PlantDefinition definition = findDefinition(type);
            if (definition != null) {
                chosen.add(definition);
            }
        }
        if (chosen.isEmpty()) {
            return null;
        }

        return new BattlefieldSeedBank(
                skin,
                loadTexture("ui/collection/ready.png"),
                loadTexture("ui/collection/selected.png"),
                darkTintTexture,
                this::loadPlantIcon,
                chosen,
                new BattlefieldSeedBank.SeedDragHandler() {
                    @Override
                    public boolean onDragStart(PlantType type) {
                        ScoredGameBoardSnapshot snap = currentSnapshot();
                        if (snap == null) {
                            return false;
                        }
                        PlantDefinition definition = findDefinition(type);
                        int cost = definition == null ? Integer.MAX_VALUE : definition.getCost();
                        if (snap.sun() < cost) {
                            showAction("NOT ENOUGH SUN");
                            return false;
                        }
                        draggingPlant = true;
                        game.getAudioManager().play(AudioCue.PLANT_SELECT);
                        if (pamPlayer != null) {
                            dragGhost = new PamEnvironmentActor(
                                    pamPlayer,
                                    PlantAnimationCatalog.resolveExistingPamPath(type, pamRoot),
                                    plantIdleClip(type),
                                    PLANT_PAM_SCALE, 0f, 0f);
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
                                float[] gb = scaledBounds(bounds, PLANT_ANIMATION_SCALE);
                                dragGhost.setBounds(gb[0], gb[1], gb[2], gb[3]);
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
                        if (cell[0] < 0) {
                            return;
                        }
                        Result<String> result = scoredGameController.plant(type.name(), cell[1], cell[0]);
                        if (result.getStatus()) {
                            game.getAudioManager().play(AudioCue.PLANT_PLACE);
                        }
                        checkForMiowPointAward(result.getMessage());
                        showAction(ScoredGameAward.stripAwardMarkers(result.getMessage()));
                    }
                }
        );
    }

    private ScoredGameBoardSnapshot currentSnapshot() {
        Result<ScoredGameBoardSnapshot> result = scoredGameController.boardSnapshot();
        return result.getStatus() ? result.getData() : null;
    }

    private MiniGameSimulation currentSimulation() {
        Result<MiniGameSimulation> result = scoredGameController.boardSimulation();
        return result.getStatus() ? result.getData() : null;
    }

    private List<PlantInstance> livePlants(MiniGameSimulation sim) {
        List<PlantInstance> result = new ArrayList<>();
        if (sim == null) {
            return result;
        }
        for (var damageable : sim.getWorld().getPlants()) {
            if (damageable instanceof PlantInstance plant && !plant.isDead()) {
                result.add(plant);
            }
        }
        return result;
    }

    private PlantInstance findPlantAt(List<PlantInstance> plants, int row, int column) {
        for (PlantInstance plant : plants) {
            if (plant.getTileY() == row && plant.getTileX() == column) {
                return plant;
            }
        }
        return null;
    }

    @Override
    public void render(float delta) {
        Gdx.gl.glClearColor(0f, 0f, 0f, 1f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);

        if (pamTextures != null) {
            pamTextures.update();
        }

        if (!paused && Gdx.input.isKeyJustPressed(Input.Keys.C)) {
            enablePlantTestingCheats();
        }

        if (!paused) {
            advanceSimulation(delta);
        }

        ScoredGameBoardSnapshot snapshot = currentSnapshot();
        MiniGameSimulation simulation = currentSimulation();
        List<PlantInstance> plants = livePlants(simulation);


        if (snapshot != null) {
            if (zombieActorManager != null) {
                zombieActorManager.sync(simulation == null
                        ? List.of() : simulation.getWorld().getZombieInstances());
            }

            if (realProjectileActorManager != null) {
                Result<model.GameEngine> combatResult = scoredGameController.combatEngine();
                realProjectileActorManager.sync(combatResult.getStatus() ? combatResult.getData() : null);
            }

            syncMissingPlantActors(simulation, plants);
            syncPlantAnimations(simulation, plants);
            removeFinishedPlantActors(simulation, plants);

            if (lawnMowerAnimationLayer != null) {
                lawnMowerAnimationLayer.sync(
                        simulation == null ? null : simulation.getWorld(), false);
            }

            if (mowerIdleLayer != null) {
                mowerIdleLayer.sync(simulation == null ? null : simulation.getWorld(), false);
            }

            syncSunPickups(simulation);

            maintainPlantTestingCheats(snapshot);

            sunLabel.setText(String.valueOf(snapshot.sun()));

            if (seedBank != null) {
                SimulationWorld world = simulation == null ? null : simulation.getWorld();
                seedBank.sync(
                        snapshot.sun(),
                        type -> world != null && world.isOnCooldown(type),
                        type -> world == null ? 0.0 : world.getCooldownRemaining(type) / (double) TICKS_PER_SECOND,
                        type -> false
                );
            }

            if (snapshot.state() != ScoredGameSession.State.RUNNING && !outcomeShown) {
                showScoredOutcome(snapshot.state());
                if (miowPointsLabel != null) {
                    miowPointsLabel.setText("MIOWPOINTS: " + snapshot.miowPoints());
                }
            }
        }

        updatePointerHighlight();
        updateSunHoverCollection();
        stage.act(paused ? 0f : delta);
        if (paused && miowLayer != null) {
            miowLayer.act(delta);   // NEW — let the award animation finish even after
            // the outcome pause freezes the rest of the stage
        }
        stage.draw();
    }

    private void showScoredOutcome(ScoredGameSession.State state) {
        outcomeShown = true;
        paused = true;
        GameOutcome mapped = state == ScoredGameSession.State.WON
                ? GameOutcome.WON
                : GameOutcome.LOST; // LOST and FORFEITED both read as a loss screen
        if (pauseOutcomeLayer != null) {
            pauseOutcomeLayer.showOutcome(mapped, "SCORED GAME");
        }
        if (hoverHighlight != null) {
            hoverHighlight.setVisible(false);
        }
        submitScoredGameResult();
    }

    private void submitScoredGameResult() {
        ScoredGameBoardSnapshot snapshot = currentSnapshot();
        if (snapshot == null || app.getAccountClient() == null
                || !app.getAccountClient().hasSessionCredentials()) {
            return; // offline / not logged in to the server — nothing to submit
        }
        int score = snapshot.miowPoints();
        app.getAccountClient().submitScoredGameResult(score)
                .whenComplete((profile, failure) -> Gdx.app.postRunnable(() -> {
                    if (failure != null) {
                        showAction("COULD NOT SAVE SCORE TO SERVER");
                    }
                }));
    }

    private void advanceSimulation(float delta) {
        tickAccumulator += Math.min(delta, 0.25f);
        int ticks = Math.min(4, (int) (tickAccumulator * TICKS_PER_SECOND));
        if (ticks <= 0) {
            return;
        }
        tickAccumulator -= ticks / (float) TICKS_PER_SECOND;

        Result<List<String>> advanced = scoredGameController.advance(ticks);
        if (advanced.getStatus() && !advanced.getData().isEmpty()) {
            game.getAudioManager().playEventMessages(advanced.getData());
            String last = advanced.getData().get(advanced.getData().size() - 1);
            showAction(ScoredGameAward.stripAwardMarkers(last));
        }
        checkForMiowPointAward(advanced.getMessage());
    }

    // ---------- Plant lifecycle (mirrors GameplayScreen) ----------

    private void syncMissingPlantActors(MiniGameSimulation simulation, List<PlantInstance> plants) {
        if (pamPlayer == null || simulation == null) {
            Gdx.app.log("SCORED_PLANTS", "pamPlayer or simulation == null");
            return;
        }
        Board board = simulation.getWorld().getBoard();

        for (PlantInstance plant : plants) {
            int row = plant.getTileY();
            int column = plant.getTileX();
            Tile tile = board.tileAt(column, row);
            if (tile == null) {
                continue;
            }
            if (tile.getSupportPlant() == plant) {
                registerPlantActorIfMissing(ROLE_SUPPORT, plant, row, column);
            } else if (tile.getStackedPlant() == plant) {
                registerPlantActorIfMissing(ROLE_STACKED, plant, row, column);
            }
        }
    }

    private void registerPlantActorIfMissing(String role, PlantInstance plant, int row, int column) {
        String key = plantKey(role, row, column);
        if (placedPlantInstances.get(key) == plant) {
            return; // same plant already has its actor
        }
        spawnPlantedIdleActor(role, plant.getEffectiveType(), row, column);
        placedPlantInstances.put(key, plant);
    }

    private void removeFinishedPlantActors(MiniGameSimulation simulation, List<PlantInstance> plants) {
        if (simulation == null || placedPlantActors.isEmpty()) {
            return;
        }
        Board board = simulation.getWorld().getBoard();

        for (String key : new ArrayList<>(placedPlantActors.keySet())) {
            String[] parsed = parsePlantKey(key);
            if (parsed == null) {
                continue;
            }
            String role = parsed[0];
            int row = Integer.parseInt(parsed[1]);
            int column = Integer.parseInt(parsed[2]);

            Tile tile = board.tileAt(column, row);
            // removeFinishedPlantActors
            PlantInstance current = tile == null ? null
                    : (ROLE_SUPPORT.equals(role) ? tile.getSupportPlant() : tile.getStackedPlant());
            if (current != null && current.isDead()) {
                current = null; // dead-but-not-yet-cleared plant counts as gone
            }
            PlantInstance tracked = placedPlantInstances.get(key);

            if (current != null && current == tracked) {
                continue;
            }

            PlantType vanishedType = placedPlantTypes.get(key);
            boolean alreadyHandled = spawnedEffectForAttackAt.containsKey(key);
            if (!alreadyHandled && vanishedType != null
                    && !MOVING_PROJECTILE_PLANTS.contains(vanishedType)
                    && PlantAttackEffectCatalog.forType(vanishedType) != null) {
                spawnAttackEffect(vanishedType, row, column);
            }
            removePlantedActor(role, row, column);
        }
    }

    private void spawnPlantedIdleActor(String role, PlantType type, int row, int column) {
        if (pamPlayer == null) {
            Gdx.app.log("SCORED_PLANTS", "Cannot spawn " + type + ": pamPlayer null");
            return;
        }

        removePlantedActor(role, row, column);

        String pamPath = PlantAnimationCatalog.resolveExistingPamPath(type, pamRoot);
        Rectangle cell = layout.cellBounds(row, column);
        String initialClip = MINE_TYPES.contains(type) ? "plant"
                : MINT_TYPES.contains(type) ? "intro"
                  : "idle";

        PamEnvironmentActor idle = new PamEnvironmentActor(
                pamPlayer, pamPath, initialClip, PLANT_PAM_SCALE, 0f, 0f);
        idle.setFallbackTexture(loadPlantIcon(type));
        setFallbackIdleAnimation(idle, type);
        idle.setIdleClips(PlantAnimationCatalog.idleClipSequence(type));
        if (!MINE_TYPES.contains(type) && !MINT_TYPES.contains(type)) {
            idle.resumeIdleCycle();
        }
        float[] idleBounds = scaledBounds(cell, PLANT_ANIMATION_SCALE);
        idle.setBounds(idleBounds[0], idleBounds[1], idleBounds[2], idleBounds[3]);
        entityLayer.addActor(idle);

        // A stacked plant (real plant on a Lily Pad, or Pumpkin on a land plant)
        // always renders above whatever occupies the support slot on this tile.
        if (ROLE_STACKED.equals(role)) {
            PamEnvironmentActor supportActor = placedPlantActors.get(plantKey(ROLE_SUPPORT, row, column));
            if (supportActor != null) {
                idle.setZIndex(Math.min(entityLayer.getChildren().size - 1, supportActor.getZIndex() + 1));
            }
        } else {
            PamEnvironmentActor stackedActor = placedPlantActors.get(plantKey(ROLE_STACKED, row, column));
            if (stackedActor != null) {
                idle.setZIndex(Math.max(0, stackedActor.getZIndex() - 1));
            }
        }

        String key = plantKey(role, row, column);
        placedPlantActors.put(key, idle);
        placedPlantTypes.put(key, type);
    }

    private void setFallbackIdleAnimation(PamEnvironmentActor actor, PlantType type) {
        String path = PlantAnimationCatalog.fallbackIdleAssetPath(type);
        if (path != null) actor.setFallbackAnimation(loadTexture(path), 4);
        path = PlantAnimationCatalog.fallbackActionAssetPath(type);
        if (path != null) actor.setFallbackActionAnimation(loadTexture(path), 4);
    }

    private void removePlantedActor(String role, int row, int column) {
        String key = plantKey(role, row, column);
        PamEnvironmentActor existing = placedPlantActors.remove(key);
        placedPlantTypes.remove(key);
        placedPlantInstances.remove(key);
        spawnedEffectForAttackAt.remove(key);
        cactusMeleeActive.remove(key);
        cactusUpPoseRemaining.remove(key);
        bowlingBulbLastAttackSeen.remove(key);
        bowlingBulbReloadStartedAt.remove(key);
        if (existing != null) {
            existing.remove();
        }
    }

    private String plantKey(String role, int row, int column) {
        return role + ":" + row + "," + column;
    }

    /** {role, row, column} as strings, or null if malformed. */
    private String[] parsePlantKey(String key) {
        int colon = key.indexOf(':');
        if (colon < 0) return null;
        String role = key.substring(0, colon);
        String[] coords = key.substring(colon + 1).split(",");
        if (coords.length != 2) return null;
        return new String[]{role, coords[0], coords[1]};
    }

    // ---------- Plant animation sync (ported from GameplayScreen) ----------

    private void syncPlantAnimations(MiniGameSimulation simulation, List<PlantInstance> plants) {
        if (simulation == null) {
            return;
        }
        Board board = simulation.getWorld().getBoard();

        for (Map.Entry<String, PamEnvironmentActor> entry : new ArrayList<>(placedPlantActors.entrySet())) {
            String key = entry.getKey();
            String[] parsed = parsePlantKey(key);
            if (parsed == null) {
                continue;
            }
            String role = parsed[0];
            int row = Integer.parseInt(parsed[1]);
            int column = Integer.parseInt(parsed[2]);

            Tile tile = board.tileAt(column, row);
            // syncPlantAnimations
            PlantInstance plant = tile == null ? null
                    : (ROLE_SUPPORT.equals(role) ? tile.getSupportPlant() : tile.getStackedPlant());
            if (plant == null || plant.isDead()) {
                continue; // removeFinishedPlantActors cleans this up next
            }

            PamEnvironmentActor actor = entry.getValue();
            PlantType type = plant.getEffectiveType();

            if (type == PlantType.SWEET_POTATO) {
                String damageClip = PlantAnimationCatalog.clipName(type, PlantAnimationState.DAMAGE);
                if (plant.isDamagedWithin(0.4)) {
                    actor.setClip(damageClip);
                } else {
                    actor.resumeIdleCycle();
                }
            } else if (DEFENDER_DAMAGE_TYPES.contains(type)) {
                double hpRatio = plant.getMaxHp() > 0
                        ? plant.getHp() / (double) plant.getMaxHp() : 1.0;
                String damageClip = PlantAnimationCatalog.damageStageClip(type, hpRatio);
                if (damageClip != null) {
                    actor.setClip(damageClip);
                } else {
                    actor.resumeIdleCycle();
                }
            } else if (MINE_TYPES.contains(type)) {
                updateMineAnimation(actor, plant, type);
            } else if (type == PlantType.CACTUS) {
                updateCactusAnimation(simulation, actor, plant, key);
            } else if (type == PlantType.BOWLING_BULB) {
                updateBowlingBulbAnimation(actor, plant, key);
            } else if (type == PlantType.CITRON) {
                updateCitronAnimation(actor, plant);
            } else if (type == PlantType.SPLIT_PEA) {
                updateSplitPeaAnimation(simulation, actor, plant);
            } else if (type == PlantType.BONK_CHOY) {
                updateBonkChoyAnimation(actor, plant);
            } else if (type == PlantType.KERNEL_PULT) {
                updateKernelPultAnimation(actor, plant);
            } else if (MINT_TYPES.contains(type)) {
                updateMintAnimation(actor, plant, type);
            } else if (type == PlantType.GOLD_BLOOM) {
                updateGoldBloomAnimation(actor, plant, key);
            } else {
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
    }

    private void updateBonkChoyAnimation(PamEnvironmentActor actor, PlantInstance plant) {
        // Scored Game's combat model has no BONK_CHOY_ATTACK_VARIANT resource
        // (that's set by Adventure's real attack behavior) — always cycles from
        // variant 1, same graceful-degradation pattern as Kernel Pult/Bowling Bulb.
        if (!plant.isAttackingWithin(0.28)) {
            actor.resumeIdleCycle();
            actor.setTimeScale(1f);
            return;
        }
        actor.setClip("attack");
        actor.setTimeScale(1.15f);
    }

    private void updateMintAnimation(PamEnvironmentActor actor, PlantInstance plant, PlantType type) {
        String phase = plant.getState("MINT_CLIP", String.class, "intro");
        PlantAnimationState state = switch (phase) {
            case "loop" -> PlantAnimationState.LOOP;
            case "outro" -> PlantAnimationState.OUTRO;
            default -> PlantAnimationState.INTRO;
        };
        actor.setClip(PlantAnimationCatalog.clipName(type, state));
    }

    private void updateGoldBloomAnimation(
            PamEnvironmentActor actor,
            PlantInstance plant,
            String key) {

        String attackClip = PlantAnimationCatalog.attackClipName(PlantType.GOLD_BLOOM);

        if (attackClip == null || attackClip.isEmpty()) {
            actor.resumeIdleCycle();
            return;
        }

        double lastAttackAt = plant.getState("LAST_ATTACK_AT", Double.class, Double.NEGATIVE_INFINITY);
        Double previousAttackAt = goldBloomLastAttackSeen.get(key);

        if (lastAttackAt != Double.NEGATIVE_INFINITY
                && (previousAttackAt == null || Double.compare(previousAttackAt, lastAttackAt) != 0)) {
            goldBloomLastAttackSeen.put(key, lastAttackAt);
            actor.restartClip(attackClip);
            actor.setTimeScale(1f);
            return;
        }

        // Hold the attack pose for the plant's entire (short) lifespan — it
        // expires and is swept off the board shortly after, so there's no
        // idle phase to show; falling back to idle here is what caused the
        // "attack finishes, then idle animation kicks in" flicker.
        if (plant.isAttackingWithin(GOLD_BLOOM_LIFESPAN_SECONDS)) {
            actor.setClip(attackClip);
            actor.setTimeScale(1f);
            return;
        }

        actor.resumeIdleCycle();
    }

    private void updateBowlingBulbAnimation(PamEnvironmentActor actor, PlantInstance plant, String key) {
        PlantAnimationState[] specialStages = {
                PlantAnimationState.SPECIAL, PlantAnimationState.SPECIAL2, PlantAnimationState.SPECIAL3};
        PlantAnimationState[] reloadStages = {
                PlantAnimationState.RELOAD, PlantAnimationState.RELOAD2, PlantAnimationState.RELOAD3};

        double lastAttackAt = plant.getState("LAST_ATTACK_AT", Double.class, Double.NEGATIVE_INFINITY);
        double age = plant.getAgeSeconds();
        boolean attacking = plant.isAttackingWithin(ATTACK_WINDOW_SECONDS.getOrDefault(PlantType.BOWLING_BULB, 0.6));

        if (attacking) {
            // Scored Game's combat model has no LAST_BOWLING_VARIANT concept
            // (no charge-level resource) — always show the strongest stage.
            int variant = Math.max(1, Math.min(3, plant.getState("LAST_BOWLING_VARIANT", Integer.class, 1)));
            Double seen = bowlingBulbLastAttackSeen.get(key);
            if (seen == null || seen < lastAttackAt) {
                bowlingBulbLastAttackSeen.put(key, lastAttackAt);
                if (variant == 1) {
                    bowlingBulbReloadStartedAt.put(key, age);
                }
            }
            actor.setClip(PlantAnimationCatalog.clipName(PlantType.BOWLING_BULB, specialStages[variant - 1]));
            return;
        }

        Double reloadStartedAt = bowlingBulbReloadStartedAt.get(key);
        if (reloadStartedAt != null) {
            double elapsed = age - reloadStartedAt;
            int stageIndex = (int) (elapsed / BOWLING_BULB_RELOAD_STAGE_SECONDS);
            if (stageIndex >= reloadStages.length) {
                bowlingBulbReloadStartedAt.remove(key);
            } else {
                actor.setClip(PlantAnimationCatalog.clipName(PlantType.BOWLING_BULB, reloadStages[stageIndex]));
                return;
            }
        }
        actor.resumeIdleCycle();
    }

    private void updateCitronAnimation(PamEnvironmentActor actor, PlantInstance plant) {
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

    private void updateKernelPultAnimation(PamEnvironmentActor actor, PlantInstance plant) {
        double window = ProjectileAssetCatalog.attackWindowSeconds(PlantType.KERNEL_PULT);
        if (!plant.isAttackingWithin(window)) {
            actor.resumeIdleCycle();
            return;
        }
        // Scored Game's combat model has no LAST_KERNEL_BUTTER resource —
        // always uses the plain kernel shot.
        actor.setClip(PlantAnimationCatalog.attackClipName(PlantType.KERNEL_PULT));
    }

    private void updateSplitPeaAnimation(MiniGameSimulation simulation, PamEnvironmentActor actor, PlantInstance plant) {
        if (!plant.isAttackingWithin(ATTACK_WINDOW_SECONDS.getOrDefault(PlantType.SPLIT_PEA, 0.6))) {
            actor.resumeIdleCycle();
            return;
        }
        boolean ahead = firstZombieInRange(simulation, plant, SPLIT_PEA_RANGE, true) != null;
        boolean behind = firstZombieInRange(simulation, plant, SPLIT_PEA_RANGE, false) != null;
        PlantAnimationState state;
        if (ahead && behind) {
            state = PlantAnimationState.ATTACK2;
        } else if (behind) {
            state = PlantAnimationState.ATTACK3;
        } else {
            state = PlantAnimationState.ATTACK;
        }
        actor.setClip(PlantAnimationCatalog.clipName(PlantType.SPLIT_PEA, state));
    }

    private void updateCactusAnimation(MiniGameSimulation simulation, PamEnvironmentActor actor, PlantInstance plant, String key) {
        boolean meleeZombiePresent = firstZombieInRange(simulation, plant, CACTUS_MELEE_RANGE, true) != null;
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

        if (plant.isAttackingWithin(ATTACK_WINDOW_SECONDS.getOrDefault(PlantType.CACTUS, 0.6))) {
            actor.setClip(PlantAnimationCatalog.attackClipName(PlantType.CACTUS));
        } else {
            actor.resumeIdleCycle();
        }
    }

    private void updateMineAnimation(PamEnvironmentActor actor, PlantInstance plant, PlantType type) {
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

    /** ahead=true looks for a zombie at/after the plant's column in its row; ahead=false looks behind it. */
    private ZombieInstance firstZombieInRange(MiniGameSimulation simulation, PlantInstance plant, double range, boolean ahead) {
        ZombieInstance nearest = null;
        for (ZombieInstance zombie : simulation.getWorld().getZombieInstances()) {
            if (zombie.isDead() || zombie.getRow() != plant.getTileY()) {
                continue;
            }
            double dx = ahead ? zombie.getX() - plant.getTileX() : plant.getTileX() - zombie.getX();
            if (dx < 0 || dx > range) {
                continue;
            }
            if (nearest == null || zombie.getX() < nearest.getX()) {
                nearest = zombie;
            }
        }
        return nearest;
    }

    private void spawnAttackEffect(PlantType type, int row, int column) {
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
        float[] bounds = scaledBounds(cell, PLANT_ANIMATION_SCALE);
        effect.setBounds(bounds[0], bounds[1], bounds[2], bounds[3]);
        entityLayer.addActor(effect);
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

    // ---------- Sun / pointer / misc (unchanged from before) ----------

    private void updatePointerHighlight() {
        if (hoverHighlight == null) {
            return;
        }
        if (paused) {
            hoverHighlight.setVisible(false);
            return;
        }
        Vector2 pointer = stage.getViewport().unproject(new Vector2(Gdx.input.getX(), Gdx.input.getY()));
        int[] cell = layout.screenToCell(pointer.x, pointer.y);
        if (cell[0] < 0) {
            hoverHighlight.setVisible(false);
            return;
        }
        Rectangle bounds = layout.cellBounds(cell[0], cell[1]);
        hoverHighlight.setBounds(bounds.x, bounds.y, bounds.width, bounds.height);
        hoverHighlight.setVisible(true);

        if (Gdx.input.justTouched() && !draggingPlant) {
            handleBoardClick(cell[0], cell[1]);
        }
    }

    private void handleBoardClick(int row, int column) {
        Result<String> result = scoredGameController.collectSun(column, row);
        if (result.getStatus()) {
            game.getAudioManager().play(AudioCue.SUN_COLLECT);
            showAction(result.getMessage());
        }
    }

    private void showAction(String message) {
        if (statusLabel == null || message == null) {
            return;
        }
        statusLabel.setText(message.toUpperCase(Locale.ROOT));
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
        return loadTexture("ui/collection/plants/" + type.name().toLowerCase(Locale.ROOT) + ".png");
    }

    private Texture whiteish() {
        return loadTexture("ui/collection/selected.png");
    }

    private void syncSunPickups(MiniGameSimulation simulation) {
        if (simulation == null || pamPlayer == null) {
            removeAllSunActors();
            return;
        }

        List<model.sim.sun.Sun> liveSuns = simulation.getWorld().getSuns();

        var iterator = sunPickupActors.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (!liveSuns.contains(entry.getKey())) {
                entry.getValue().remove();
                iterator.remove();
            }
        }

        for (model.sim.sun.Sun sun : liveSuns) {
            PamEnvironmentActor actor = sunPickupActors.get(sun);
            if (actor == null) {
                actor = createSunActor(sun);
                sunPickupActors.put(sun, actor);
                pickupLayer.addActor(actor);
            }
            actor.setClip(sunClip(sun.getType()));
            positionSunActor(actor, sun);
        }
    }

    private PamEnvironmentActor createSunActor(model.sim.sun.Sun sun) {
        PamEnvironmentActor actor = new PamEnvironmentActor(
                pamPlayer, SUN_PAM, sunClip(sun.getType()), 0.34f, 0f, 0f);
        actor.addListener(new com.badlogic.gdx.scenes.scene2d.utils.ClickListener() {
            @Override
            public void clicked(InputEvent event, float localX, float localY) {
                if (sun.isFalling()) {
                    return;
                }
                collectSunImmediately(actor, sun);
            }
        });
        return actor;
    }

    private void positionSunActor(PamEnvironmentActor actor, model.sim.sun.Sun sun) {
        Rectangle cell = layout.cellBounds(sun.getTileY(), sun.getTileX());
        float x = cell.x;
        float y = cell.y;

        if (sun.isFalling()) {
            float progress = (float) sun.getFallProgress();
            float startY = VIRTUAL_HEIGHT + cell.height * 0.15f;
            y = startY + (cell.y - startY) * progress;
            x += (float) Math.sin(progress * Math.PI * 3.0) * cell.width * 0.045f;
        }

        actor.setBounds(x, y, cell.width, cell.height);
    }

    private String sunClip(model.sim.sun.SunType type) {
        if (type == model.sim.sun.SunType.SPECIAL) {
            return "blue";
        }
        if (type == model.sim.sun.SunType.RADIOACTIVE) {
            return "transition_red";
        }
        return "animation";
    }

    private void collectSunImmediately(PamEnvironmentActor actor, model.sim.sun.Sun sun) {
        Result<String> result = scoredGameController.collectSun(sun.getTileX(), sun.getTileY());
        if (!result.getStatus()) {
            return;
        }
        game.getAudioManager().play(AudioCue.SUN_COLLECT);
        actor.remove();
        sunPickupActors.remove(sun);
        checkForMiowPointAward(result.getMessage());
        showAction(result.getMessage());
    }

    private void removeAllSunActors() {
        for (PamEnvironmentActor actor : sunPickupActors.values()) {
            actor.remove();
        }
        sunPickupActors.clear();
    }

    private void updateSunHoverCollection() {
        if (paused || pickupLayer == null) {
            return;
        }
        Vector2 pointer = stage.getViewport().unproject(
                new Vector2(Gdx.input.getX(), Gdx.input.getY()));

        for (var entry : new ArrayList<>(sunPickupActors.entrySet())) {
            PamEnvironmentActor actor = entry.getValue();
            if (actor.getStage() == null || entry.getKey().isFalling()) {
                continue;
            }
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
    }

    private static float[] scaledBounds(Rectangle cell, float scale) {
        float width = cell.width * scale;
        float height = cell.height * scale;
        float x = cell.x + (cell.width - width) * 0.5f;
        float y = cell.y + (cell.height - height) * 0.5f;
        return new float[]{x, y, width, height};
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
            Gdx.app.error("ScoredGameBoardScreen", "Could not initialize gameplay PAM assets", exception);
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
        if (whiteTexture != null) {
            whiteTexture.dispose();
            whiteTexture = null;
        }
        if (darkTintTexture != null) {
            darkTintTexture.dispose();
            darkTintTexture = null;
        }

        if (realProjectileActorManager != null) {
            realProjectileActorManager.dispose();
            realProjectileActorManager = null;
        }
    }
}
