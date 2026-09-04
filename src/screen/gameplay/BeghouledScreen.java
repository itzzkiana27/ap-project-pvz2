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
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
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
import model.miniGame.Beghouled;
import model.miniGame.BeghouledState;
import model.miniGame.BeghouledUpgrade;
import model.miniGame.MiniGameId;
import model.miniGame.MiniGameLifecycleState;
import model.miniGame.MiniGameSession;
import model.sim.SimulationWorld;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Adventure-rendered Scene2D board for the Beghouled match-three mini-game. */
public final class BeghouledScreen implements Screen {
    private static final float WIDTH = 1280f;
    private static final float HEIGHT = 720f;
    private static final float TICK_SECONDS = .1f;
    private static final String HUD_ROOT = "ui/gameplay/hud/";
    private static final Color GOLD = new Color(1f, .80f, .10f, 1f);
    private static final Color GREEN = new Color(.36f, 1f, .42f, 1f);
    private static final Color RED = new Color(1f, .34f, .24f, 1f);
    private static final Color CYAN = new Color(.35f, .90f, 1f, 1f);

    private final PvzGame game;
    private final App app;
    private final MiniGameSession session;
    private final Map<String, Texture> textures = new LinkedHashMap<>();
    private final List<Texture> generatedTextures = new ArrayList<>();
    private final Map<String, Image> craterActors = new LinkedHashMap<>();

    private Stage stage;
    private Skin skin;
    private BattlefieldLayout layout;
    private Texture whiteTexture;
    private FileHandle pamRoot;
    private TextureBank pamTextures;
    private PamPlayer pamPlayer;

    private Group plantLayer;
    private Group zombieLayer;
    private Group effectLayer;
    private Group craterLayer;
    private SimulationPlantActorManager plantActors;
    private SimulationZombieActorManager zombieActors;
    private MiniGameMowerLayer mowerLayer;
    private BattlefieldPauseOutcomeLayer pauseOutcomeLayer;
    private MiniGameBoardController boardController;
    private Image hoverTile;
    private Image selectedTile;
    private Image progressFill;
    private Image progressHead;
    private Label sunLabel;
    private Label matchLabel;
    private Label threatLabel;
    private Label phaseLabel;
    private Label timeLabel;
    private Label actionLabel;

    private int selectedColumn = -1;
    private int selectedRow = -1;
    private float tickAccumulator;
    private float syncAccumulator;
    private boolean paused;
    private boolean outcomeDisplayed;
    private boolean plantTestingCheatsEnabled;

    public BeghouledScreen(PvzGame game, App app, MiniGameSession session) {
        if (game == null || app == null || session == null
                || session.getDefinition() == null
                || session.getDefinition().getId() != MiniGameId.BEGHOULED) {
            throw new IllegalArgumentException("A running Beghouled session is required.");
        }
        this.game = game;
        this.app = app;
        this.session = session;
    }

    @Override
    public void show() {
        if (session.getState() != MiniGameLifecycleState.RUNNING) {
            game.setScreen(new TravelLogScreen(game, app, TravelLogPage.MINIGAME));
            return;
        }
        stage = new Stage(new FitViewport(WIDTH, HEIGHT));
        skin = PvzSkin.get();
        layout = new BattlefieldLayout(BattlefieldTheme.ANCIENT_EGYPT, WIDTH, HEIGHT);
        initializePam();
        whiteTexture = makeWhiteTexture();
        boardController = new MiniGameBoardController(world(), null, app.getPlantSpecSource());
        buildScene();
        syncScene();
        Gdx.input.setInputProcessor(stage);
    }

    private void buildScene() {
        Image background = new Image(loadTexture(
                BattlefieldTheme.ANCIENT_EGYPT.backgroundAsset()));
        background.setScaling(Scaling.fill);
        background.setFillParent(true);
        stage.addActor(background);
        stage.addActor(buildGrid());

        mowerLayer = new MiniGameMowerLayer(
                BattlefieldTheme.ANCIENT_EGYPT, layout, pamPlayer, pamRoot, world());
        stage.addActor(mowerLayer);

        craterLayer = fullScreenGroup();
        craterLayer.setTouchable(Touchable.disabled);
        stage.addActor(craterLayer);

        // Plants remain behind zombies so large PAM bounds never cover zombie
        // bodies or their hit/death animation. Projectile effects remain above both.
        plantLayer = fullScreenGroup();
        plantLayer.setTouchable(Touchable.disabled);
        stage.addActor(plantLayer);
        zombieLayer = fullScreenGroup();
        zombieLayer.setTouchable(Touchable.disabled);
        stage.addActor(zombieLayer);
        effectLayer = fullScreenGroup();
        effectLayer.setTouchable(Touchable.disabled);
        stage.addActor(effectLayer);

        plantActors = new SimulationPlantActorManager(
                plantLayer, effectLayer, layout, pamPlayer, pamTextures, pamRoot,
                this::plantTexture);
        if (pamPlayer != null) {
            zombieActors = new SimulationZombieActorManager(zombieLayer, layout, pamPlayer);
        }

        stage.addActor(buildInteractionLayer());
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
                "BEGHOULED — LEVEL " + session.getConfig().getLevelNumber(),
                List.of(
                        "Swap adjacent plants to make rows or columns of three.",
                        "Reach the match target, then defeat the remaining zombies."
                ));
    }

    private Group buildGrid() {
        Group grid = fullScreenGroup();
        grid.setTouchable(Touchable.disabled);
        for (int row = 0; row < BattlefieldLayout.ROWS; row++) {
            for (int column = 0; column < BattlefieldLayout.COLUMNS; column++) {
                Rectangle bounds = layout.cellBounds(row, column);
                Image tile = new Image(whiteTexture);
                float alpha = isGridVisible() ? .14f : .055f;
                tile.setColor((row + column) % 2 == 0
                        ? new Color(.95f, .88f, .38f, alpha)
                        : new Color(.12f, .52f, .20f, alpha));
                tile.setBounds(bounds.x + 1f, bounds.y + 1f,
                        bounds.width - 2f, bounds.height - 2f);
                tile.setTouchable(Touchable.disabled);
                grid.addActor(tile);
            }
        }
        return grid;
    }

    private Group buildInteractionLayer() {
        Group layer = fullScreenGroup();
        layer.setTouchable(Touchable.disabled);
        hoverTile = new Image(whiteTexture);
        hoverTile.setColor(1f, 1f, .55f, .15f);
        hoverTile.setVisible(false);
        hoverTile.setTouchable(Touchable.disabled);
        layer.addActor(hoverTile);
        selectedTile = new Image(whiteTexture);
        selectedTile.setColor(.25f, 1f, .35f, .28f);
        selectedTile.setVisible(false);
        selectedTile.setTouchable(Touchable.disabled);
        layer.addActor(selectedTile);
        return layer;
    }

    private Group buildHud() {
        Group hud = fullScreenGroup();
        hud.setTouchable(Touchable.childrenOnly);

        Label title = hudLabel("BEGHOULED  •  LEVEL "
                + session.getConfig().getLevelNumber(), GREEN, 390f, 638f, 500f);
        hud.addActor(title);

        Image meter = new Image(loadTexture(HUD_ROOT + "progress_meter.png"));
        meter.setScaling(Scaling.stretch);
        meter.setBounds(500f, 681f, 273f, 33f);
        meter.setTouchable(Touchable.disabled);
        hud.addActor(meter);
        progressFill = new Image(loadTexture(HUD_ROOT + "progress_fill.png"));
        progressFill.setScaling(Scaling.stretch);
        progressFill.setBounds(512f, 689f, 0f, 17f);
        progressFill.setTouchable(Touchable.disabled);
        hud.addActor(progressFill);
        progressHead = new Image(loadTexture(HUD_ROOT + "progress_head.png"));
        progressHead.setScaling(Scaling.fit);
        progressHead.setBounds(495f, 666f, 34f, 38f);
        progressHead.setTouchable(Touchable.disabled);
        hud.addActor(progressHead);

        Image sun = new Image(loadTexture(HUD_ROOT + "sun.png"));
        sun.setScaling(Scaling.fit);
        sun.setBounds(35f, 649f, 48f, 48f);
        sun.setTouchable(Touchable.disabled);
        hud.addActor(sun);
        sunLabel = hudLabel("0", GOLD, 78f, 658f, 95f);
        hud.addActor(sunLabel);
        matchLabel = hudLabel("MATCHES", CYAN, 785f, 678f, 185f);
        hud.addActor(matchLabel);
        threatLabel = hudLabel("THREATS", RED, 960f, 678f, 145f);
        hud.addActor(threatLabel);
        timeLabel = hudLabel("TIME", Color.WHITE, 1085f, 616f, 120f);
        hud.addActor(timeLabel);
        phaseLabel = hudLabel("MATCHING", GOLD, 1080f, 678f, 125f);
        hud.addActor(phaseLabel);

        Label instruction = hudLabel(
                "Click one plant, then an adjacent plant to swap them",
                Color.WHITE, 300f, 72f, 680f);
        hud.addActor(instruction);
        actionLabel = hudLabel("", GOLD, 250f, 42f, 780f);
        hud.addActor(actionLabel);

        addUpgradeButtons(hud);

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

    private void addUpgradeButtons(Group hud) {
        List<BeghouledUpgrade> upgrades = new ArrayList<>(Beghouled.upgrades().values());
        float width = 176f;
        float gap = 8f;
        float total = upgrades.size() * width + (upgrades.size() - 1) * gap;
        float startX = (WIDTH - total) * .5f;
        for (int index = 0; index < upgrades.size(); index++) {
            BeghouledUpgrade upgrade = upgrades.get(index);
            TextButton button = new TextButton(
                    shortName(upgrade.from()) + " → " + shortName(upgrade.to())
                            + "  " + upgrade.cost(),
                    skin,
                    "green");
            button.setBounds(startX + index * (width + gap), 5f, width, 34f);
            button.addListener(new ChangeListener() {
                @Override
                public void changed(ChangeEvent event, Actor actor) {
                    if (paused || !isRunning()) {
                        return;
                    }
                    showResult(state().upgrade(session, upgrade.from().name()));
                    clearSelection();
                    syncScene();
                }
            });
            hud.addActor(button);
        }
    }

    private Label hudLabel(String text, Color color, float x, float y, float width) {
        Label label = new Label(text, skin, "medium_outline");
        label.setColor(color);
        label.setAlignment(Align.center);
        label.setBounds(x, y, width, 28f);
        label.setTouchable(Touchable.disabled);
        return label;
    }

    private void updatePointer() {
        if (paused || !isRunning()) {
            hoverTile.setVisible(false);
            return;
        }
        Vector2 pointer = pointerPosition();
        int[] cell = layout.screenToCell(pointer.x, pointer.y);
        if (cell[0] < 0) {
            hoverTile.setVisible(false);
            return;
        }
        Rectangle bounds = layout.cellBounds(cell[0], cell[1]);
        hoverTile.setBounds(bounds.x + 2f, bounds.y + 2f,
                bounds.width - 4f, bounds.height - 4f);
        hoverTile.setVisible(true);
    }

    private void handleBoardClick() {
        if (paused || !isRunning()
                || !Gdx.input.isButtonJustPressed(Input.Buttons.LEFT)) {
            return;
        }
        Vector2 pointer = pointerPosition();
        int[] cell = layout.screenToCell(pointer.x, pointer.y);
        if (cell[0] < 0) {
            return;
        }
        int row = cell[0];
        int column = cell[1];
        if (state().isCrater(column, row) || state().getPlantAt(column, row) == null) {
            showAction("A CRATER CANNOT BE SWAPPED", false);
            clearSelection();
            return;
        }
        if (selectedColumn < 0) {
            selectCell(column, row);
            return;
        }
        if (selectedColumn == column && selectedRow == row) {
            clearSelection();
            return;
        }
        int distance = Math.abs(selectedColumn - column) + Math.abs(selectedRow - row);
        if (distance != 1) {
            selectCell(column, row);
            showAction("SELECTED " + shortName(state().getPlantAt(column, row)), true);
            return;
        }
        Result<String> result = state().swap(
                session, selectedColumn, selectedRow, column, row);
        showResult(result);
        if (result.getStatus()) {
            game.getAudioManager().play(AudioCue.PROJECTILE_HIT);
        }
        clearSelection();
        syncScene();
    }

    private void selectCell(int column, int row) {
        selectedColumn = column;
        selectedRow = row;
        game.getAudioManager().play(AudioCue.PLANT_SELECT);
        Rectangle bounds = layout.cellBounds(row, column);
        selectedTile.setBounds(bounds.x + 2f, bounds.y + 2f,
                bounds.width - 4f, bounds.height - 4f);
        selectedTile.setVisible(true);
        showAction("SELECTED " + shortName(state().getPlantAt(column, row)), true);
    }

    private void clearSelection() {
        selectedColumn = -1;
        selectedRow = -1;
        if (selectedTile != null) {
            selectedTile.setVisible(false);
        }
    }

    private void syncScene() {
        if (plantActors != null) {
            plantActors.sync(world());
        }
        if (zombieActors != null) {
            zombieActors.sync(world());
        }
        if (mowerLayer != null) {
            mowerLayer.sync(world());
        }
        syncCraters();
        syncHud();
    }

    private void syncCraters() {
        java.util.Set<String> live = new java.util.HashSet<>();
        for (int row = 0; row < BattlefieldLayout.ROWS; row++) {
            for (int column = 0; column < BattlefieldLayout.COLUMNS; column++) {
                if (!state().isCrater(column, row)) {
                    continue;
                }
                String key = column + ":" + row;
                live.add(key);
                Image crater = craterActors.get(key);
                if (crater == null) {
                    crater = new Image(whiteTexture);
                    crater.setColor(.09f, .055f, .025f, .72f);
                    crater.setTouchable(Touchable.disabled);
                    craterActors.put(key, crater);
                    craterLayer.addActor(crater);
                }
                Rectangle bounds = layout.cellBounds(row, column);
                crater.setBounds(bounds.x + bounds.width * .16f,
                        bounds.y + bounds.height * .24f,
                        bounds.width * .68f, bounds.height * .42f);
            }
        }
        craterActors.entrySet().removeIf(entry -> {
            if (live.contains(entry.getKey())) {
                return false;
            }
            entry.getValue().remove();
            return true;
        });
    }

    private void syncHud() {
        int completed = state().getCompletedMatches();
        int target = state().getRules().getTargetMatches();
        int liveZombies = 0;
        for (ZombieInstance zombie : world().getZombieInstances()) {
            if (!zombie.isDead()) {
                liveZombies++;
            }
        }
        sunLabel.setText(Integer.toString(world().getSunBalance()));
        matchLabel.setText("MATCHES  " + completed + "/" + target);
        threatLabel.setText("THREATS  " + liveZombies);
        phaseLabel.setText(state().isCleanupPhase() ? "CLEANUP" : "MATCHING");
        long remaining = Math.max(0L, session.getConfig().getTimeLimitTicks()
                - session.getSimulation().getCurrentTick());
        timeLabel.setText("TIME  " + (int) Math.ceil(remaining / 10f) + "s");
        float ratio = target <= 0 ? 0f : completed / (float) target;
        float width = 244f * MathUtils.clamp(ratio, 0f, 1f);
        progressFill.setBounds(512f, 689f, width, 17f);
        progressHead.setX(512f + width - 17f);
    }

    private void advanceSimulation(float delta) {
        if (!isRunning()) {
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
        if (outcomeDisplayed || isRunning()
                || (session.getState() != MiniGameLifecycleState.WON
                && session.getState() != MiniGameLifecycleState.LOST)) {
            return;
        }
        outcomeDisplayed = true;
        paused = true;
        clearSelection();
        GameOutcome outcome = session.getState() == MiniGameLifecycleState.WON
                ? GameOutcome.WON : GameOutcome.LOST;
        pauseOutcomeLayer.showOutcome(outcome,
                "BEGHOULED — LEVEL " + session.getConfig().getLevelNumber());
    }

    private void togglePause() {
        if (outcomeDisplayed) {
            return;
        }
        paused = !paused;
        clearSelection();
        pauseOutcomeLayer.setPaused(paused);
        showAction(paused ? "PAUSED" : "", true);
    }

    private void resumeFromPause() {
        if (!paused || outcomeDisplayed) {
            return;
        }
        paused = false;
        tickAccumulator = 0f;
        pauseOutcomeLayer.setPaused(false);
        showAction("", true);
    }

    private void retryLevel() {
        app.getTravelController().page("minigame");
        Result<MiniGameSession> selected = app.getTravelController().selectMiniGame(
                MiniGameId.BEGHOULED.getToken(), session.getConfig().getLevelNumber());
        if (!selected.getStatus() || selected.getData() == null) {
            showResult(selected);
            return;
        }
        Result<MiniGameSession> started = app.getTravelController().startMiniGame();
        if (!started.getStatus() || started.getData() == null) {
            showResult(started);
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
        }
        game.setScreen(new TravelLogScreen(game, app, TravelLogPage.MINIGAME));
    }

    private void enablePlantTestingCheats() {
        if (!isDebugModeEnabled()) {
            showAction("ENABLE DEBUG MODE IN SETTINGS", false);
            return;
        }
        Result<String> result = boardController.cheatEnablePlantTesting();
        plantTestingCheatsEnabled = result.getStatus();
        showResult(result);
    }

    private void showResult(Result<?> result) {
        if (result == null) {
            return;
        }
        String message = result.getMessage();
        showAction(message == null ? "" : message.toUpperCase(Locale.ROOT),
                result.getStatus());
    }

    private void showAction(String message, boolean success) {
        if (actionLabel == null) {
            return;
        }
        actionLabel.setText(message == null ? "" : message);
        actionLabel.setColor(success ? GOLD : RED);
    }

    private BeghouledState state() {
        BeghouledState state = session.getStrategyState(BeghouledState.class);
        if (state == null) {
            throw new IllegalStateException("Beghouled state is not initialized.");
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

    private Vector2 pointerPosition() {
        return stage.getViewport().unproject(
                new Vector2(Gdx.input.getX(), Gdx.input.getY()));
    }

    private String shortName(PlantType type) {
        if (type == null) {
            return "EMPTY";
        }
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
            Gdx.app.error("BeghouledScreen",
                    "Could not initialize Beghouled PAM assets", exception);
        }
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
            Gdx.app.error("BeghouledScreen", "Missing optional texture " + path, exception);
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
        if (!paused && Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) {
            togglePause();
        }
        if (!paused && Gdx.input.isKeyJustPressed(Input.Keys.C)) {
            enablePlantTestingCheats();
        }
        if (plantTestingCheatsEnabled) {
            boardController.maintainPlantTestingCheat();
        }
        advanceSimulation(delta);
        updatePointer();
        handleBoardClick();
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
        craterActors.clear();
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
