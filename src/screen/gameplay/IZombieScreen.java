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
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Scaling;
import com.badlogic.gdx.utils.viewport.FitViewport;
import controller.App;
import model.Result;
import model.Store;
import model.enums.PlantType;
import model.enums.ZombieType;
import model.miniGame.Brain;
import model.miniGame.IZombieState;
import model.miniGame.MiniGameBoardController;
import model.miniGame.MiniGameId;
import model.miniGame.MiniGameLifecycleState;
import model.miniGame.MiniGameSession;
import model.miniGame.SunProducingZombie;
import model.sim.SimulationWorld;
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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Playable Scene2D presentation for the three I, Zombie strategy levels. */
public final class IZombieScreen implements Screen, BattlefieldZombieSeedBank.Handler {
    private static final float WIDTH = 1280f;
    private static final float HEIGHT = 720f;
    private static final float TICK_SECONDS = .1f;
    private static final String HUD_ROOT = "ui/gameplay/hud/";
    private static final String BRAIN_PAM =
            "768/FULL/ZOMBIE/POWER_BRAIN_PROJECTILE/POWER_BRAIN_PROJECTILE.PAM";
    private static final String BRAIN_EFFECT_PAM =
            "768/FULL/EFFECTS/BRAIN_EFFECT/BRAIN_EFFECT.PAM";
    private static final String SUN_PAM = "768/INITIAL/EFFECTS/SUN/SUN.PAM";
    private static final String HIGHLIGHT_PAM =
            "768/INITIAL/ZEN_GARDEN/HIGHLIGHT/HIGHLIGHT.PAM";
    private static final Color GOLD = new Color(1f, .80f, .10f, 1f);
    private static final Color PURPLE = new Color(.86f, .46f, 1f, 1f);

    private final PvzGame game;
    private final App app;
    private final MiniGameSession session;
    private final Map<String, Texture> textures = new LinkedHashMap<>();
    private final List<Texture> generatedTextures = new ArrayList<>();
    private final Map<Integer, Actor> brainActors = new HashMap<>();
    private final Map<Integer, Boolean> renderedBrains = new HashMap<>();
    private final Map<Integer, Integer> producerCounts = new HashMap<>();

    private Stage stage;
    private Skin skin;
    private BattlefieldLayout layout;
    private Texture whiteTexture;
    private FileHandle pamRoot;
    private TextureBank pamTextures;
    private PamPlayer pamPlayer;
    private Group plantLayer;
    private Group zombieLayer;
    private Group brainLayer;
    private Group effectLayer;
    private Group interactionLayer;
    private SimulationPlantActorManager plantActors;
    private SimulationZombieActorManager zombieActors;
    private BattlefieldZombieSeedBank seedBank;
    private BattlefieldPauseOutcomeLayer pauseOutcomeLayer;
    private PamEnvironmentActor hoverHighlight;
    private Group dragGhost;
    private ZombieType selectedZombie;
    private Label sunLabel;
    private Label brainLabel;
    private Label plantLabel;
    private Label producerLabel;
    private Label timeLabel;
    private Label actionLabel;
    private Image progressFill;
    private Image progressHead;
    private MiniGameBoardController boardController;
    private boolean dragging;
    private boolean paused;
    private boolean outcomeDisplayed;
    private boolean plantTestingCheatsEnabled;
    private float tickAccumulator;
    private float syncAccumulator;

    public IZombieScreen(PvzGame game, App app, MiniGameSession session) {
        if (game == null || app == null || session == null
                || session.getDefinition() == null
                || session.getDefinition().getId() != MiniGameId.I_ZOMBIE) {
            throw new IllegalArgumentException("A running I, Zombie session is required.");
        }
        this.game = game;
        this.app = app;
        this.session = session;
    }

    @Override
    public void show() {
        stage = new Stage(new FitViewport(WIDTH, HEIGHT));
        skin = PvzSkin.get();
        layout = new BattlefieldLayout(BattlefieldTheme.DARK_AGES, WIDTH, HEIGHT);
        initializePam();
        whiteTexture = makeWhiteTexture();
        boardController = new MiniGameBoardController(world(), null, null);
        buildScene();
        syncScene();
        Gdx.input.setInputProcessor(stage);
    }

    private void buildScene() {
        Image background = new Image(loadTexture(BattlefieldTheme.DARK_AGES.backgroundAsset()));
        background.setScaling(Scaling.fill);
        background.setFillParent(true);
        stage.addActor(background);
        stage.addActor(buildGridAndRedLine());

        brainLayer = fullScreenGroup();
        brainLayer.setTouchable(Touchable.disabled);
        stage.addActor(brainLayer);
        plantLayer = fullScreenGroup();
        plantLayer.setTouchable(Touchable.disabled);
        stage.addActor(plantLayer);
        zombieLayer = fullScreenGroup();
        zombieLayer.setTouchable(Touchable.disabled);
        stage.addActor(zombieLayer);
        effectLayer = fullScreenGroup();
        effectLayer.setTouchable(Touchable.disabled);
        stage.addActor(effectLayer);

        if (pamPlayer != null) {
            plantActors = new SimulationPlantActorManager(
                    plantLayer, effectLayer, layout, pamPlayer, pamTextures, pamRoot,
                    this::plantTexture);
            zombieActors = new SimulationZombieActorManager(zombieLayer, layout, pamPlayer);
        }

        seedBank = new BattlefieldZombieSeedBank(
                whiteTexture,
                loadTexture("ui/collection/ready.png"),
                loadTexture("ui/collection/selected.png"),
                skin,
                this::zombieTexture,
                this);
        stage.addActor(seedBank.actor());

        interactionLayer = buildInteractionLayer();
        stage.addActor(interactionLayer);
        stage.addActor(buildHud());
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
                missionInfo(),
                this::resumeFromPause,
                this::retryLevel,
                this::saveAndExit,
                this::leaveGame);
        stage.addActor(pauseOutcomeLayer.root());
    }

    private BattlefieldMissionObjectives.MissionInfo missionInfo() {
        return new BattlefieldMissionObjectives.MissionInfo(
                "I, ZOMBIE — LEVEL " + session.getConfig().getLevelNumber(),
                List.of(
                        "Buy zombies with sun and place them on or right of the red line.",
                        "Eat the brain at the left end of every lane."));
    }

    private Group buildGridAndRedLine() {
        Group grid = fullScreenGroup();
        int red = state().getRules().getRedLineColumn();
        for (int row = 0; row < BattlefieldLayout.ROWS; row++) {
            for (int column = 0; column < BattlefieldLayout.COLUMNS; column++) {
                Rectangle cell = layout.cellBounds(row, column);
                Image tile = new Image(whiteTexture);
                tile.setBounds(cell.x + 1f, cell.y + 1f, cell.width - 2f, cell.height - 2f);
                boolean legal = column >= red;
                float alpha = isGridVisible() ? .14f : .045f;
                tile.setColor(legal
                        ? new Color(.68f, .22f, .82f, alpha + .035f)
                        : new Color(.08f, .18f, .10f, alpha));
                tile.setTouchable(Touchable.disabled);
                grid.addActor(tile);
            }
        }
        Rectangle firstLegal = layout.cellBounds(0, red);
        Rectangle board = layout.boardBounds();
        Image shadow = new Image(whiteTexture);
        shadow.setColor(0f, 0f, 0f, .55f);
        shadow.setBounds(firstLegal.x - 5f, board.y, 10f, board.height);
        grid.addActor(shadow);
        Image line = new Image(whiteTexture);
        line.setColor(1f, .10f, .12f, .96f);
        line.setBounds(firstLegal.x - 2f, board.y, 5f, board.height);
        grid.addActor(line);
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
                "I, ZOMBIE  •  LEVEL " + session.getConfig().getLevelNumber(),
                skin, "medium_outline");
        title.setAlignment(Align.center);
        title.setColor(PURPLE);
        title.setBounds(405f, 637f, 470f, 34f);
        title.setTouchable(Touchable.disabled);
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
        progressHead.setBounds(491f, 666f, 34f, 38f);
        hud.addActor(progressHead);

        Image sun = new Image(loadTexture(HUD_ROOT + "sun.png"));
        sun.setScaling(Scaling.fit);
        sun.setBounds(130f, 646f, 52f, 52f);
        hud.addActor(sun);
        sunLabel = hudLabel("150", GOLD, 171f, 656f, 125f);
        hud.addActor(sunLabel);
        brainLabel = hudLabel("BRAINS  0/5", PURPLE, 800f, 677f, 155f);
        hud.addActor(brainLabel);
        plantLabel = hudLabel("PLANTS", new Color(.40f, 1f, .40f, 1f), 945f, 677f, 140f);
        hud.addActor(plantLabel);
        producerLabel = hudLabel("PRODUCERS", GOLD, 1045f, 640f, 170f);
        hud.addActor(producerLabel);
        timeLabel = hudLabel("TIME", Color.WHITE, 1090f, 677f, 130f);
        hud.addActor(timeLabel);

        Label instruction = new Label(
                "Drag a zombie to any tile on or right of the red line",
                skin, "medium_outline");
        instruction.setAlignment(Align.center);
        instruction.setBounds(300f, 42f, 680f, 30f);
        hud.addActor(instruction);
        actionLabel = new Label("", skin, "medium_outline");
        actionLabel.setAlignment(Align.center);
        actionLabel.setColor(GOLD);
        actionLabel.setBounds(255f, 10f, 770f, 30f);
        hud.addActor(actionLabel);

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

    @Override
    public void select(ZombieType type) {
        if (!canUse(type)) return;
        selectedZombie = type;
        game.getAudioManager().play(AudioCue.PLANT_SELECT);
        actionLabel.setText(type.name().replace('_', ' ') + " SELECTED — CHOOSE A TILE");
        syncSeedBank();
    }

    @Override
    public boolean dragStart(ZombieType type) {
        if (!canUse(type)) return false;
        selectedZombie = type;
        dragging = true;
        game.getAudioManager().play(AudioCue.PLANT_SELECT);
        dragGhost = createZombieGhost(type);
        interactionLayer.addActor(dragGhost);
        actionLabel.setText("DROP ON OR RIGHT OF THE RED LINE");
        return true;
    }

    @Override
    public void dragMove(ZombieType type, float stageX, float stageY) {
        int[] cell = layout.screenToCell(stageX, stageY);
        if (cell[0] < 0) {
            hideHover();
            dragGhost.setPosition(stageX - 42f, stageY - 42f);
            return;
        }
        Rectangle bounds = layout.cellBounds(cell[0], cell[1]);
        showHover(bounds);
        dragGhost.setBounds(bounds.x - bounds.width * .18f,
                bounds.y - bounds.height * .10f,
                bounds.width * 1.35f, bounds.height * 1.35f);
        for (Actor actor : dragGhost.getChildren()) {
            actor.setBounds(0f, 0f, dragGhost.getWidth(), dragGhost.getHeight());
        }
    }

    @Override
    public void dragEnd(ZombieType type, float stageX, float stageY) {
        dragging = false;
        removeDragGhost();
        hideHover();
        int[] cell = layout.screenToCell(stageX, stageY);
        if (cell[0] >= 0) {
            selectedZombie = type;
            placeSelected(cell[1], cell[0]);
        }
    }

    private void updateBoardSelector() {
        if (!isRunning() || paused || dragging || stage == null) {
            if (!dragging) hideHover();
            return;
        }
        Vector2 pointer = stage.getViewport().unproject(
                new Vector2(Gdx.input.getX(), Gdx.input.getY()));
        int[] cell = layout.screenToCell(pointer.x, pointer.y);
        if (cell[0] < 0) {
            hideHover();
            return;
        }
        Rectangle bounds = layout.cellBounds(cell[0], cell[1]);
        showHover(bounds);
        if (Gdx.input.justTouched() && selectedZombie != null) {
            placeSelected(cell[1], cell[0]);
        }
    }

    private void placeSelected(int column, int row) {
        if (selectedZombie == null) {
            actionLabel.setText("SELECT OR DRAG A ZOMBIE FIRST");
            return;
        }
        Result<String> result = session.executeStrategyCommand(
                "place zombie -t " + selectedZombie.name()
                        + " -l (" + column + ", " + row + ")");
        showResult(result);
        if (result.getStatus()) {
            game.getAudioManager().play(AudioCue.PLANT_PLACE);
            if (!canAfford(selectedZombie)) {
                selectedZombie = null;
            }
        }
        syncScene();
    }

    private void syncScene() {
        IZombieState state = state();
        if (state == null) return;
        if (selectedZombie != null && !state.getRules().getZombiePrices().containsKey(selectedZombie)) {
            selectedZombie = null;
        }
        syncSeedBank();
        if (plantActors != null) plantActors.sync(world());
        if (zombieActors != null) zombieActors.sync(world());
        syncBrains(state);
        syncProducerSun(state);
        syncHud(state);
    }

    private void syncSeedBank() {
        if (seedBank != null && state() != null) {
            seedBank.sync(state().getRules().getZombiePrices(),
                    world().getSunBalance(), selectedZombie);
        }
    }

    private void syncBrains(IZombieState state) {
        for (Brain brain : state.getBrains()) {
            boolean wasEaten = renderedBrains.getOrDefault(brain.getRow(), false);
            if (brain.isEaten()) {
                Actor actor = brainActors.remove(brain.getRow());
                if (actor != null) {
                    spawnBrainEffect(actor.getX(), actor.getY(), actor.getWidth(), actor.getHeight());
                    actor.addAction(Actions.sequence(Actions.fadeOut(.18f), Actions.removeActor()));
                }
            } else if (!brainActors.containsKey(brain.getRow())) {
                Actor actor = createBrainActor(brain.getRow());
                brainActors.put(brain.getRow(), actor);
                brainLayer.addActor(actor);
            }
            if (!wasEaten && brain.isEaten()) {
                actionLabel.setText("BRAIN EATEN IN LANE " + (brain.getRow() + 1));
            }
            renderedBrains.put(brain.getRow(), brain.isEaten());
        }
    }

    private Actor createBrainActor(int row) {
        Rectangle first = layout.cellBounds(row, 0);
        if (pamPlayer != null && pamAssetExists(BRAIN_PAM)) {
            PamEnvironmentActor brain = new PamEnvironmentActor(
                    pamPlayer, BRAIN_PAM, "animation", .34f, 0f, 0f);
            brain.setBounds(first.x - first.width * .46f,
                    first.y - first.height * .05f,
                    first.width * .92f, first.height * 1.10f);
            brain.setTouchable(Touchable.disabled);
            return brain;
        }
        Image fallback = new Image(whiteTexture);
        fallback.setColor(1f, .18f, .25f, 1f);
        fallback.setBounds(first.x - 24f, first.y + first.height * .28f, 34f, 34f);
        fallback.setTouchable(Touchable.disabled);
        return fallback;
    }

    private void spawnBrainEffect(float x, float y, float width, float height) {
        if (pamPlayer == null || !pamAssetExists(BRAIN_EFFECT_PAM)) return;
        PamTransientEffectActor effect = new PamTransientEffectActor(
                pamPlayer, BRAIN_EFFECT_PAM, "use_action", .42f, 0f, 0f, .75f);
        effect.setBounds(x - width * .35f, y - height * .35f,
                width * 1.7f, height * 1.7f);
        effectLayer.addActor(effect);
    }

    private void syncProducerSun(IZombieState state) {
        for (SunProducingZombie producer : state.getProducers()) {
            int row = producer.getZombie().getRow();
            int previous = producerCounts.getOrDefault(row, producer.getProductionCount());
            if (producer.getProductionCount() > previous) {
                for (int index = previous; index < producer.getProductionCount(); index++) {
                    spawnSunEffect(row);
                }
            }
            producerCounts.put(row, producer.getProductionCount());
        }
    }

    private void spawnSunEffect(int row) {
        Rectangle cell = layout.cellBounds(row, BattlefieldLayout.COLUMNS - 1);
        if (pamPlayer != null && pamAssetExists(SUN_PAM)) {
            PamTransientEffectActor sun = new PamTransientEffectActor(
                    pamPlayer, SUN_PAM, "animation", .30f, 0f, 0f, .85f);
            sun.setBounds(cell.x, cell.y, cell.width, cell.height);
            sun.addAction(Actions.moveTo(128f, 642f, .80f));
            effectLayer.addActor(sun);
        }
    }

    private void syncHud(IZombieState state) {
        int alivePlants = (int) state.getPreplacedPlants().stream()
                .filter(plant -> !plant.isDead()).count();
        int eaten = state.getEatenBrainCount();
        int total = state.getBrains().size();
        sunLabel.setText(Integer.toString(world().getSunBalance()));
        brainLabel.setText("BRAINS  " + eaten + "/" + total);
        plantLabel.setText("PLANTS  " + alivePlants);
        producerLabel.setText("PRODUCERS  " + state.getLiveProducerCount() + "/5");
        long remaining = Math.max(0L, session.getConfig().getTimeLimitTicks()
                - session.getSimulation().getCurrentTick());
        timeLabel.setText("TIME  " + (int) Math.ceil(remaining / 10f) + "s");
        float ratio = total == 0 ? 0f : eaten / (float) total;
        float width = 244f * MathUtils.clamp(ratio, 0f, 1f);
        progressFill.setBounds(512f, 689f, width, 17f);
        progressHead.setX(512f + width - 17f);
    }

    private void advanceSimulation(float delta) {
        if (!isRunning()) {
            showOutcomeIfNeeded();
            return;
        }
        if (paused) return;
        // Use the exact Adventure clock. The old Settings speed multiplier
        // accelerated the timer, zombies, plants, projectiles and sun economy.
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
        if (outcomeDisplayed || isRunning()
                || (session.getState() != MiniGameLifecycleState.WON
                && session.getState() != MiniGameLifecycleState.LOST)) return;
        outcomeDisplayed = true;
        paused = true;
        model.inGame.GameOutcome outcome = session.getState() == MiniGameLifecycleState.WON
                ? model.inGame.GameOutcome.WON : model.inGame.GameOutcome.LOST;
        pauseOutcomeLayer.showOutcome(outcome,
                "I, ZOMBIE — LEVEL " + session.getConfig().getLevelNumber());
    }

    private void togglePause() {
        if (outcomeDisplayed) return;
        paused = !paused;
        dragging = false;
        removeDragGhost();
        hideHover();
        pauseOutcomeLayer.setPaused(paused);
        actionLabel.setText(paused ? "PAUSED" : "");
    }

    private void resumeFromPause() {
        if (!paused || outcomeDisplayed) return;
        paused = false;
        tickAccumulator = 0f;
        pauseOutcomeLayer.setPaused(false);
        actionLabel.setText("");
    }

    private void retryLevel() {
        app.getTravelController().page("minigame");
        Result<MiniGameSession> selected = app.getTravelController().selectMiniGame(
                MiniGameId.I_ZOMBIE.getToken(), session.getConfig().getLevelNumber());
        if (!selected.getStatus()) {
            showResult(selected);
            return;
        }
        Result<MiniGameSession> started = app.getTravelController().startMiniGame();
        if (!started.getStatus() || started.getData() == null) {
            showResult(started);
            return;
        }
        game.setScreen(new IZombieScreen(game, app, started.getData()));
    }

    private void saveAndExit() {
        if (app.getUserService() != null) app.getUserService().saveUsers();
        leaveGame();
    }

    private void leaveGame() {
        if (isRunning()) app.getMiniGameController().forfeit(Store.getLoggedInUser());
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
        if (result == null) return;
        actionLabel.setText(result.getMessage().toUpperCase(Locale.ROOT));
        actionLabel.setColor(result.getStatus() ? GOLD : new Color(1f, .35f, .24f, 1f));
    }

    private Group createZombieGhost(ZombieType type) {
        Group group = new Group();
        group.setSize(84f, 84f);
        group.setTouchable(Touchable.disabled);
        Texture texture = zombieTexture(type);
        if (texture != null) {
            Image image = new Image(texture);
            image.setScaling(Scaling.fit);
            image.setBounds(0f, 0f, 84f, 84f);
            group.addActor(image);
        }
        group.getColor().a = .78f;
        return group;
    }

    private void showHover(Rectangle bounds) {
        if (hoverHighlight != null) {
            hoverHighlight.setBounds(bounds.x, bounds.y, bounds.width, bounds.height);
            hoverHighlight.setVisible(true);
        }
    }

    private void hideHover() {
        if (hoverHighlight != null) hoverHighlight.setVisible(false);
    }

    private void removeDragGhost() {
        if (dragGhost != null) {
            dragGhost.remove();
            dragGhost = null;
        }
    }

    private boolean canUse(ZombieType type) {
        return isRunning() && !paused && type != null
                && state().getRules().getZombiePrices().containsKey(type)
                && canAfford(type);
    }

    private boolean canAfford(ZombieType type) {
        int price = state().getRules().priceOf(type);
        return price > 0 && world().getSunBalance() >= price;
    }

    private IZombieState state() {
        return session.getStrategyState(IZombieState.class);
    }

    private SimulationWorld world() {
        return session.getSimulation().getWorld();
    }

    private boolean isRunning() {
        return session.getState() == MiniGameLifecycleState.RUNNING;
    }

    private boolean isDebugModeEnabled() {
        User user = Store.getLoggedInUser();
        return user != null && user.getSettings() != null && user.getSettings().isDebugMode();
    }

    private boolean isGridVisible() {
        User user = Store.getLoggedInUser();
        return user != null && user.getSettings() != null && user.getSettings().isGridVisible();
    }

    private Texture zombieTexture(ZombieType type) {
        String file = switch (type) {
            case NORMAL -> "normal";
            case CONEHEAD -> "conehead";
            case BUCKETHEAD -> "buckethead";
            case IMP -> "imp";
            case PROSPECTOR -> "prospector";
            case NEWSPAPER_ZOMBIE, NEWSPAPER -> "newspaper_zombie";
            case EXPLORER -> "explorer";
            case KNIGHT -> "knight";
            case ALL_STAR -> "all_star";
            case PARASOL_ZOMBIE -> "PARASOL_ZOMBIE";
            case WIZARD -> "wizard";
            default -> type.name().toLowerCase(Locale.ROOT);
        };
        return loadTexture("ui/collection/zombies/" + file + ".png");
    }

    private Texture plantTexture(PlantType type) {
        return loadTexture(PlantIconCatalog.assetPath(type));
    }

    private void initializePam() {
        try {
            FileHandle assets = Gdx.files.internal("pvz-asset-browser/pvz-assets");
            if (!assets.exists()) assets = Gdx.files.local("pvz-asset-browser/pvz-assets");
            if (!assets.exists()) return;
            pamRoot = assets;
            pamTextures = new TextureBank(PamAssetQuality.bestResolution(assets), assets);
            pamPlayer = new PamPlayer(pamTextures, assets);
        } catch (RuntimeException exception) {
            pamRoot = null;
            pamTextures = null;
            pamPlayer = null;
            Gdx.app.error("IZombieScreen", "Could not initialize I, Zombie PAM assets", exception);
        }
    }

    private boolean pamAssetExists(String path) {
        return pamRoot != null && path != null
                && (pamRoot.child(path).exists() || pamRoot.child("IMAGES").child(path).exists());
    }

    private Texture loadTexture(String path) {
        if (path == null) return null;
        if (textures.containsKey(path)) return textures.get(path);
        try {
            Texture texture = TextureQuality.load(path);
            textures.put(path, texture);
            return texture;
        } catch (RuntimeException exception) {
            Gdx.app.error("IZombieScreen", "Missing optional texture " + path, exception);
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
        group.setSize(WIDTH, HEIGHT);
        return group;
    }

    @Override
    public void render(float delta) {
        if (!paused && Gdx.input.isKeyJustPressed(Input.Keys.C)) enablePlantTestingCheats();
        if (!paused && Gdx.input.isKeyJustPressed(Input.Keys.P)) addPlantFoodCheat();
        if (Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) togglePause();
        if (plantTestingCheatsEnabled) boardController.maintainPlantTestingCheat();
        advanceSimulation(delta);
        if (pamTextures != null) pamTextures.update();
        updateBoardSelector();
        Gdx.gl.glClearColor(0f, 0f, 0f, 1f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
        stage.act(delta);
        stage.draw();
    }

    @Override public void resize(int width, int height) {
        stage.getViewport().update(width, height, true);
    }
    @Override public void pause() { }
    @Override public void resume() { }
    @Override public void hide() { }

    @Override
    public void dispose() {
        if (plantActors != null) plantActors.clear();
        if (zombieActors != null) zombieActors.clear();
        if (stage != null) stage.dispose();
        for (Texture texture : textures.values()) if (texture != null) texture.dispose();
        for (Texture texture : generatedTextures) texture.dispose();
        textures.clear();
        generatedTextures.clear();
        if (pamTextures != null) pamTextures.dispose();
        pamTextures = null;
        pamPlayer = null;
        pamRoot = null;
    }
}
