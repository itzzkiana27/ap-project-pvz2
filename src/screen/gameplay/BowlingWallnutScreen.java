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
import model.miniGame.BowlingBall;
import model.miniGame.BowlingPlantType;
import model.miniGame.ConveyorPacket;
import model.miniGame.MiniGameBoardController;
import model.miniGame.MiniGameId;
import model.miniGame.MiniGameLifecycleState;
import model.miniGame.MiniGameSession;
import model.miniGame.WallNutBowlingState;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Full Scene2D presentation for the deterministic Wall-nut Bowling strategy. */
public final class BowlingWallnutScreen implements Screen,
        BattlefieldBowlingConveyorBelt.Handler {
    private static final float WIDTH = 1280f;
    private static final float HEIGHT = 720f;
    private static final float TICK_SECONDS = .1f;
    private static final String HUD_ROOT = "ui/gameplay/hud/";

    private static final String WALL_NUT_PAM =
            "768/INITIAL/PLANT/WALLNUT/WALLNUT.PAM";
    private static final String EXPLODE_O_NUT_PAM =
            "768/INITIAL/PLANT/EXPLODEONUT/EXPLODEONUT.PAM";
    private static final String EXPLODE_BLINK_PAM =
            "768/INITIAL/EFFECTS/EXPLODEONUT_BLINK/EXPLODEONUT_BLINK.PAM";
    private static final String EXPLOSION_PAM =
            "768/INITIAL/EFFECTS/GENERIC_EXPLOSION_FRONT/GENERIC_EXPLOSION_FRONT.PAM";
    private static final String HIGHLIGHT_PAM =
            "768/INITIAL/ZEN_GARDEN/HIGHLIGHT/HIGHLIGHT.PAM";

    private static final Color GRID_LIGHT = new Color(1f, .91f, .49f, .10f);
    private static final Color GRID_DARK = new Color(.08f, .18f, .08f, .08f);
    private static final Color GOLD = new Color(1f, .78f, .08f, 1f);
    private static final Color CYAN = new Color(.18f, .92f, 1f, 1f);

    private final PvzGame game;
    private final App app;
    private final MiniGameSession session;
    private final Map<String, Texture> textures = new LinkedHashMap<>();
    private final List<Texture> generatedTextures = new ArrayList<>();
    private final Map<Integer, Group> ballActors = new HashMap<>();
    private final Map<Integer, BowlingPlantType> ballTypes = new HashMap<>();
    private final Map<Integer, Integer> renderedDeflections = new HashMap<>();

    private Stage stage;
    private Skin skin;
    private BattlefieldLayout layout;
    private Texture whiteTexture;
    private FileHandle pamRoot;
    private TextureBank pamTextures;
    private PamPlayer pamPlayer;
    private Group ballLayer;
    private Group zombieLayer;
    private Group effectLayer;
    private Group interactionLayer;
    private SimulationZombieActorManager zombieActors;
    private MiniGameMowerLayer mowerLayer;
    private BattlefieldBowlingConveyorBelt conveyorBelt;
    private BattlefieldPauseOutcomeLayer pauseOutcomeLayer;
    private PamEnvironmentActor hoverHighlight;
    private PamEnvironmentActor selectedHighlight;
    private Group dragGhost;
    private Label progressLabel;
    private Label threatLabel;
    private Label packetLabel;
    private Label timeLabel;
    private Label actionLabel;
    private Image waveFill;
    private Image waveHead;
    private MiniGameBoardController boardController;

    private int selectedPacketId = -1;
    private boolean dragging;
    private boolean paused;
    private boolean outcomeDisplayed;
    private boolean plantTestingCheatsEnabled;
    private float tickAccumulator;
    private float syncAccumulator;

    public BowlingWallnutScreen(PvzGame game, App app, MiniGameSession session) {
        if (game == null || app == null || session == null
                || session.getDefinition().getId() != MiniGameId.BOWLING_WALLNUT) {
            throw new IllegalArgumentException("A running Wall-nut Bowling session is required.");
        }
        this.game = game;
        this.app = app;
        this.session = session;
    }

    @Override
    public void show() {
        stage = new Stage(new FitViewport(WIDTH, HEIGHT));
        skin = PvzSkin.get();
        layout = new BattlefieldLayout(BattlefieldTheme.ANCIENT_EGYPT, WIDTH, HEIGHT);
        initializePam();
        whiteTexture = makeWhiteTexture();
        boardController = new MiniGameBoardController(world(), null, null);
        buildScene();
        syncScene();
        Gdx.input.setInputProcessor(stage);
    }

    private void buildScene() {
        Image background = new Image(loadTexture(BattlefieldTheme.ANCIENT_EGYPT.backgroundAsset()));
        background.setScaling(Scaling.fill);
        background.setFillParent(true);
        stage.addActor(background);

        stage.addActor(buildGridAndRedLine());
        mowerLayer = new MiniGameMowerLayer(
                BattlefieldTheme.ANCIENT_EGYPT, layout, pamPlayer, pamRoot, world());
        stage.addActor(mowerLayer);

        zombieLayer = fullScreenGroup();
        zombieLayer.setTouchable(Touchable.disabled);
        stage.addActor(zombieLayer);
        if (pamPlayer != null) {
            zombieActors = new SimulationZombieActorManager(zombieLayer, layout, pamPlayer);
        }
        ballLayer = fullScreenGroup();
        ballLayer.setTouchable(Touchable.disabled);
        stage.addActor(ballLayer);
        effectLayer = fullScreenGroup();
        effectLayer.setTouchable(Touchable.disabled);
        stage.addActor(effectLayer);

        conveyorBelt = new BattlefieldBowlingConveyorBelt(
                whiteTexture,
                loadTexture("ui/collection/ready.png"),
                loadTexture("ui/collection/selected.png"),
                skin,
                this::packetIcon,
                this,
                pamTextures);
        stage.addActor(conveyorBelt.actor());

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
                "WALL-NUT BOWLING — LEVEL " + session.getConfig().getLevelNumber(),
                List.of(
                        "Roll Wall-nuts from the conveyor before zombies reach the house.",
                        "Launch only on or behind the red line; clear every zombie."));
    }

    private Group buildGridAndRedLine() {
        Group grid = fullScreenGroup();
        int redLineColumn = state().getRules().getRedLineColumn();
        for (int row = 0; row < BattlefieldLayout.ROWS; row++) {
            for (int column = 0; column < BattlefieldLayout.COLUMNS; column++) {
                Rectangle cell = layout.cellBounds(row, column);
                Image tile = new Image(whiteTexture);
                tile.setBounds(cell.x + 1f, cell.y + 1f,
                        cell.width - 2f, cell.height - 2f);
                boolean legal = column <= redLineColumn;
                Color tint = (row + column) % 2 == 0 ? GRID_LIGHT : GRID_DARK;
                tile.setColor(legal
                        ? new Color(.25f, .85f, .25f, isGridVisible() ? .15f : .055f)
                        : new Color(tint.r, tint.g, tint.b, isGridVisible() ? .13f : .035f));
                tile.setTouchable(Touchable.disabled);
                grid.addActor(tile);
            }
        }
        Rectangle lastLegal = layout.cellBounds(0, redLineColumn);
        Rectangle board = layout.boardBounds();
        Image shadow = new Image(whiteTexture);
        shadow.setColor(0f, 0f, 0f, .45f);
        shadow.setBounds(lastLegal.x + lastLegal.width - 4f,
                board.y, 10f, board.height);
        shadow.setTouchable(Touchable.disabled);
        grid.addActor(shadow);
        Image line = new Image(whiteTexture);
        line.setColor(1f, .10f, .08f, .95f);
        line.setBounds(lastLegal.x + lastLegal.width - 2f,
                board.y, 5f, board.height);
        line.setTouchable(Touchable.disabled);
        grid.addActor(line);
        return grid;
    }

    private Group buildInteractionLayer() {
        Group group = fullScreenGroup();
        group.setTouchable(Touchable.disabled);
        if (pamPlayer != null && pamAssetExists(HIGHLIGHT_PAM)) {
            hoverHighlight = new PamEnvironmentActor(
                    pamPlayer, HIGHLIGHT_PAM, "hover", .47f, 0f, 0f);
            hoverHighlight.setVisible(false);
            hoverHighlight.setTouchable(Touchable.disabled);
            group.addActor(hoverHighlight);
            selectedHighlight = new PamEnvironmentActor(
                    pamPlayer, HIGHLIGHT_PAM, "default", .44f, 0f, 0f);
            selectedHighlight.setVisible(false);
            selectedHighlight.setTouchable(Touchable.disabled);
            group.addActor(selectedHighlight);
        }
        return group;
    }

    private Group buildHud() {
        Group hud = fullScreenGroup();
        hud.setTouchable(Touchable.childrenOnly);

        Label title = new Label(
                "WALL-NUT BOWLING  •  LEVEL " + session.getConfig().getLevelNumber(),
                skin, "medium_outline");
        title.setAlignment(Align.center);
        title.setColor(GOLD);
        title.setBounds(405f, 637f, 470f, 34f);
        title.setTouchable(Touchable.disabled);
        hud.addActor(title);

        Image waveTrack = new Image(loadTexture(HUD_ROOT + "progress_meter.png"));
        waveTrack.setScaling(Scaling.stretch);
        waveTrack.setBounds(500f, 681f, 273f, 33f);
        waveTrack.setTouchable(Touchable.disabled);
        hud.addActor(waveTrack);
        waveFill = new Image(loadTexture(HUD_ROOT + "progress_fill.png"));
        waveFill.setScaling(Scaling.stretch);
        waveFill.setBounds(512f, 689f, 0f, 17f);
        waveFill.setTouchable(Touchable.disabled);
        hud.addActor(waveFill);
        Image pole = new Image(loadTexture(HUD_ROOT + "progress_pole.png"));
        pole.setScaling(Scaling.fit);
        pole.setBounds(763f, 674f, 25f, 39f);
        pole.setTouchable(Touchable.disabled);
        hud.addActor(pole);
        Image flag = new Image(loadTexture(HUD_ROOT + "progress_flag.png"));
        flag.setScaling(Scaling.fit);
        flag.setBounds(767f, 702f, 27f, 18f);
        flag.setTouchable(Touchable.disabled);
        hud.addActor(flag);
        waveHead = new Image(loadTexture(HUD_ROOT + "progress_head.png"));
        waveHead.setScaling(Scaling.fit);
        waveHead.setBounds(491f, 666f, 34f, 38f);
        waveHead.setTouchable(Touchable.disabled);
        hud.addActor(waveHead);

        progressLabel = hudLabel("DEFEATED", CYAN, 835f, 677f, 150f);
        hud.addActor(progressLabel);
        threatLabel = hudLabel("THREATS", new Color(1f, .52f, .30f, 1f),
                975f, 677f, 145f);
        hud.addActor(threatLabel);
        packetLabel = hudLabel("PACKETS", GOLD, 1085f, 640f, 165f);
        hud.addActor(packetLabel);
        timeLabel = hudLabel("TIME", Color.WHITE, 1110f, 677f, 140f);
        hud.addActor(timeLabel);

        Label instruction = new Label(
                "Drag a nut to a launch tile on or behind the red line",
                skin, "medium_outline");
        instruction.setAlignment(Align.center);
        instruction.setBounds(300f, 42f, 680f, 30f);
        instruction.setTouchable(Touchable.disabled);
        hud.addActor(instruction);
        actionLabel = new Label("", skin, "medium_outline");
        actionLabel.setAlignment(Align.center);
        actionLabel.setColor(GOLD);
        actionLabel.setBounds(255f, 10f, 770f, 30f);
        actionLabel.setTouchable(Touchable.disabled);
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
    public void select(int packetId, BowlingPlantType type) {
        if (!isRunning() || paused || !packetAvailable(packetId)) {
            return;
        }
        selectedPacketId = packetId;
        game.getAudioManager().play(AudioCue.PLANT_SELECT);
        actionLabel.setText(type.getDisplayName().toUpperCase(Locale.ROOT)
                + " SELECTED — CHOOSE A LAUNCH TILE");
        syncConveyor();
    }

    @Override
    public boolean dragStart(int packetId, BowlingPlantType type) {
        if (!isRunning() || paused || !packetAvailable(packetId)) {
            return false;
        }
        selectedPacketId = packetId;
        dragging = true;
        game.getAudioManager().play(AudioCue.PLANT_SELECT);
        dragGhost = createNutVisual(type, true);
        if (dragGhost != null) {
            interactionLayer.addActor(dragGhost);
            dragGhost.toFront();
        }
        actionLabel.setText(type.getDisplayName().toUpperCase(Locale.ROOT)
                + " — DROP BEHIND THE RED LINE");
        return true;
    }

    @Override
    public void dragMove(BowlingPlantType type, float stageX, float stageY) {
        int[] cell = layout.screenToCell(stageX, stageY);
        if (cell[0] >= 0) {
            Rectangle bounds = layout.cellBounds(cell[0], cell[1]);
            showHover(bounds);
            positionGhost(bounds);
        } else {
            hideHover();
            if (dragGhost != null) {
                Rectangle sample = layout.cellBounds(0, 0);
                dragGhost.setBounds(stageX - sample.width * .65f,
                        stageY - sample.height * .70f,
                        sample.width * 1.3f, sample.height * 1.4f);
            }
        }
    }

    @Override
    public void dragEnd(
            int packetId,
            BowlingPlantType type,
            float stageX,
            float stageY
    ) {
        dragging = false;
        removeDragGhost();
        hideHover();
        int[] cell = layout.screenToCell(stageX, stageY);
        if (cell[0] < 0) {
            syncConveyor();
            return;
        }
        selectedPacketId = packetId;
        launchSelected(cell[1], cell[0]);
    }

    private void updateBoardSelector() {
        if (!isRunning() || paused || dragging || stage == null) {
            if (!dragging) {
                hideHover();
            }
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
        if (!Gdx.input.justTouched()) {
            return;
        }
        if (selectedHighlight != null) {
            selectedHighlight.setBounds(bounds.x, bounds.y, bounds.width, bounds.height);
            selectedHighlight.setVisible(true);
        }
        launchSelected(cell[1], cell[0]);
    }

    private void launchSelected(int column, int row) {
        if (selectedPacketId < 0) {
            actionLabel.setText("SELECT OR DRAG A WALL-NUT FROM THE CONVEYOR");
            return;
        }
        Result<String> result = session.executeStrategyCommand(
                "plant conveyor -i " + selectedPacketId
                        + " -l (" + column + ", " + row + ")");
        showResult(result);
        if (result.getStatus()) {
            game.getAudioManager().play(AudioCue.PLANT_PLACE);
            selectedPacketId = -1;
        }
        syncScene();
    }

    private void syncScene() {
        WallNutBowlingState state = state();
        if (state == null) {
            return;
        }
        if (!packetAvailable(selectedPacketId)) {
            selectedPacketId = -1;
        }
        syncConveyor();
        syncBalls(state);
        if (zombieActors != null) {
            zombieActors.sync(world());
        }
        if (mowerLayer != null) {
            mowerLayer.sync(world());
        }
        syncHud(state);
    }

    private void syncConveyor() {
        if (conveyorBelt != null && state() != null) {
            conveyorBelt.sync(state().getConveyor().getPackets(), selectedPacketId);
        }
    }

    private void syncBalls(WallNutBowlingState state) {
        Set<Integer> activeIds = new HashSet<>();
        for (BowlingBall ball : state.getBalls()) {
            if (!ball.isActive()) {
                removeBallActor(ball, true);
                continue;
            }
            activeIds.add(ball.getId());
            Group actor = ballActors.computeIfAbsent(ball.getId(), ignored -> {
                Group created = createNutVisual(ball.getType(), false);
                ballLayer.addActor(created);
                ballTypes.put(ball.getId(), ball.getType());
                renderedDeflections.put(ball.getId(), ball.getDeflectionCount());
                return created;
            });
            positionBall(actor, ball);
            int oldDeflections = renderedDeflections.getOrDefault(ball.getId(), 0);
            if (ball.getDeflectionCount() > oldDeflections) {
                spawnImpact(ball);
                renderedDeflections.put(ball.getId(), ball.getDeflectionCount());
            }
        }
        for (Integer id : new ArrayList<>(ballActors.keySet())) {
            if (!activeIds.contains(id)) {
                BowlingBall ball = findBall(id);
                if (ball != null) {
                    removeBallActor(ball, true);
                } else {
                    removeBallActor(id);
                }
            }
        }
    }

    private Group createNutVisual(BowlingPlantType type, boolean ghost) {
        Group group = new Group();
        group.setTransform(true);
        group.setTouchable(Touchable.disabled);
        String pam = type == BowlingPlantType.EXPLODE_O_NUT
                ? EXPLODE_O_NUT_PAM : WALL_NUT_PAM;
        if (pamPlayer != null && pamAssetExists(pam)) {
            float scale = switch (type) {
                case GIANT_WALL_NUT -> .70f;
                case EXPLODE_O_NUT -> .50f;
                case BOWLING_WALL_NUT -> .52f;
            };
            PamEnvironmentActor nut = new PamEnvironmentActor(
                    pamPlayer, pam, "idle", scale, 0f, -2f);
            nut.setBounds(0f, 0f, 100f, 100f);
            nut.setTouchable(Touchable.disabled);
            group.addActor(nut);
            if (type == BowlingPlantType.EXPLODE_O_NUT
                    && pamAssetExists(EXPLODE_BLINK_PAM)) {
                PamEnvironmentActor blink = new PamEnvironmentActor(
                        pamPlayer, EXPLODE_BLINK_PAM, "animation", .46f, 0f, 0f);
                blink.setBounds(0f, 0f, 100f, 100f);
                blink.setTouchable(Touchable.disabled);
                group.addActor(blink);
            }
        } else {
            Texture texture = packetIcon(type);
            if (texture != null) {
                Image image = new Image(texture);
                image.setScaling(Scaling.fit);
                image.setBounds(5f, 5f, 90f, 90f);
                group.addActor(image);
            }
        }
        if (ghost) {
            group.getColor().a = .78f;
        }
        return group;
    }

    private void positionBall(Group actor, BowlingBall ball) {
        Rectangle board = layout.boardBounds();
        float centerX = board.x + (float) ball.getX() * layout.cellWidth();
        float centerY = board.y + board.height
                - ((float) ball.getY() + .5f) * layout.cellHeight();
        float multiplier = ball.getType() == BowlingPlantType.GIANT_WALL_NUT ? 1.72f : 1.34f;
        float width = layout.cellWidth() * multiplier;
        float height = layout.cellHeight() * multiplier;
        actor.setBounds(centerX - width * .5f, centerY - height * .5f, width, height);
        actor.setOrigin(Align.center);
        actor.setRotation((float) (-ball.getX() * 150.0 - ball.getY() * 18.0));
        for (Actor child : actor.getChildren()) {
            child.setBounds(0f, 0f, width, height);
        }
    }

    private void positionGhost(Rectangle cell) {
        if (dragGhost == null) {
            return;
        }
        dragGhost.setBounds(
                cell.x - cell.width * .15f,
                cell.y - cell.height * .20f,
                cell.width * 1.3f,
                cell.height * 1.4f);
        for (Actor child : dragGhost.getChildren()) {
            child.setBounds(0f, 0f, dragGhost.getWidth(), dragGhost.getHeight());
        }
    }

    private void removeBallActor(BowlingBall ball, boolean effect) {
        Group actor = ballActors.remove(ball.getId());
        if (actor == null) {
            return;
        }
        if (effect && ball.getType() == BowlingPlantType.EXPLODE_O_NUT
                && ball.getX() < world().getColumns()) {
            spawnExplosion(actor);
        }
        actor.remove();
        ballTypes.remove(ball.getId());
        renderedDeflections.remove(ball.getId());
    }

    private void removeBallActor(int id) {
        Group actor = ballActors.remove(id);
        if (actor != null) {
            actor.remove();
        }
        ballTypes.remove(id);
        renderedDeflections.remove(id);
    }

    private void spawnImpact(BowlingBall ball) {
        if (pamPlayer == null || !pamAssetExists(EXPLODE_BLINK_PAM)) {
            return;
        }
        Rectangle board = layout.boardBounds();
        float x = board.x + (float) ball.getX() * layout.cellWidth();
        float y = board.y + board.height
                - ((float) ball.getY() + .5f) * layout.cellHeight();
        PamTransientEffectActor hit = new PamTransientEffectActor(
                pamPlayer, EXPLODE_BLINK_PAM, "animation", .28f, 0f, 0f, .30f);
        hit.setBounds(x - layout.cellWidth() * .5f,
                y - layout.cellHeight() * .5f,
                layout.cellWidth(), layout.cellHeight());
        effectLayer.addActor(hit);
    }

    private void spawnExplosion(Group source) {
        if (pamPlayer == null || !pamAssetExists(EXPLOSION_PAM)) {
            return;
        }
        PamTransientEffectActor explosion = new PamTransientEffectActor(
                pamPlayer, EXPLOSION_PAM, "animation", .58f, 0f, 0f, .95f);
        explosion.setBounds(
                source.getX() - layout.cellWidth(),
                source.getY() - layout.cellHeight(),
                source.getWidth() + layout.cellWidth() * 2f,
                source.getHeight() + layout.cellHeight() * 2f);
        effectLayer.addActor(explosion);
    }

    private void syncHud(WallNutBowlingState state) {
        int alive = 0;
        for (ZombieInstance zombie : world().getZombieInstances()) {
            if (!zombie.isDead()) {
                alive++;
            }
        }
        int defeated = Math.max(0, state.getSpawnedZombieCount() - alive);
        int total = state.getRules().getZombieCount();
        progressLabel.setText("DEFEATED  " + defeated + "/" + total);
        threatLabel.setText("THREATS  " + alive);
        packetLabel.setText("PACKETS  " + state.getConveyor().getAvailableCount());
        long remaining = Math.max(0L,
                session.getConfig().getTimeLimitTicks()
                        - session.getSimulation().getCurrentTick());
        timeLabel.setText("TIME  " + (int) Math.ceil(remaining / 10f) + "s");

        float ratio = total <= 0 ? 0f : defeated / (float) total;
        float fillLeft = 512f;
        float fillMax = 244f;
        float width = fillMax * MathUtils.clamp(ratio, 0f, 1f);
        waveFill.setX(fillLeft + fillMax - width);
        waveFill.setWidth(width);
        waveHead.setX(fillLeft + fillMax * (1f - ratio) - 17f);
    }

    private void advanceSimulation(float delta) {
        if (!isRunning()) {
            showOutcomeIfNeeded();
            return;
        }
        if (paused) {
            return;
        }
        // Bowling is intentionally paced 25% above Adventure while still using
        // one fixed clock for zombies, balls, conveyor and the countdown.
        tickAccumulator += Math.min(delta * GameplaySettings.gameSpeedMultiplier(), .25f) * 1.25f;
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
        model.inGame.GameOutcome outcome = session.getState() == MiniGameLifecycleState.WON
                ? model.inGame.GameOutcome.WON : model.inGame.GameOutcome.LOST;
        pauseOutcomeLayer.showOutcome(outcome,
                "WALL-NUT BOWLING — LEVEL " + session.getConfig().getLevelNumber());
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
                MiniGameId.BOWLING_WALLNUT.getToken(),
                session.getConfig().getLevelNumber());
        if (!selected.getStatus()) {
            showResult(selected);
            return;
        }
        Result<MiniGameSession> started = app.getTravelController().startMiniGame();
        if (!started.getStatus() || started.getData() == null) {
            showResult(started);
            return;
        }
        game.setScreen(new BowlingWallnutScreen(game, app, started.getData()));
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
        if (result == null) {
            return;
        }
        actionLabel.setText(result.getMessage().toUpperCase(Locale.ROOT));
        actionLabel.setColor(result.getStatus() ? GOLD : new Color(1f, .36f, .25f, 1f));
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

    private boolean packetAvailable(int id) {
        if (id < 0 || state() == null) {
            return false;
        }
        ConveyorPacket packet = state().getConveyor().find(id);
        return packet != null && packet.isAvailable();
    }

    private BowlingBall findBall(int id) {
        if (state() == null) {
            return null;
        }
        for (BowlingBall ball : state().getBalls()) {
            if (ball.getId() == id) {
                return ball;
            }
        }
        return null;
    }

    private WallNutBowlingState state() {
        return session.getStrategyState(WallNutBowlingState.class);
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

    private Texture packetIcon(BowlingPlantType type) {
        return switch (type) {
            case EXPLODE_O_NUT -> loadTexture("ui/collection/plants/explode_o_nut.png");
            case BOWLING_WALL_NUT, GIANT_WALL_NUT ->
                    loadTexture("ui/collection/plants/wall_nut.png");
        };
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
            Gdx.app.error("BowlingWallnutScreen",
                    "Could not initialize Wall-nut Bowling PAM assets", exception);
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
            Gdx.app.error("BowlingWallnutScreen", "Missing optional texture " + path, exception);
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
        if (!paused && Gdx.input.isKeyJustPressed(Input.Keys.C)) {
            enablePlantTestingCheats();
        }
        if (!paused && Gdx.input.isKeyJustPressed(Input.Keys.P)) {
            addPlantFoodCheat();
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) {
            togglePause();
        }
        if (plantTestingCheatsEnabled) {
            boardController.maintainPlantTestingCheat();
        }
        advanceSimulation(delta);
        if (pamTextures != null) {
            pamTextures.update();
        }
        updateBoardSelector();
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
    }

    @Override
    public void dispose() {
        if (zombieActors != null) {
            zombieActors.clear();
            zombieActors = null;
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
