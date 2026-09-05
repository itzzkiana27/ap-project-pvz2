package screen.gameplay;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.Screen;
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
import com.badlogic.gdx.scenes.scene2d.ui.ImageButton;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Scaling;
import com.badlogic.gdx.utils.viewport.FitViewport;
import controller.App;
import model.Store;
import model.enums.PlantType;
import model.enums.ZombieType;
import model.inGame.plant.PlantDefinition;
import model.inGame.plant.PlantRegistry;
import model.utility.TravelLogPage;
import network.client.NetworkEventListener;
import network.client.NetworkMatchClient;
import network.protocol.match.MatchReaction;
import network.protocol.match.MatchSnapshot;
import network.protocol.match.ReactionType;
import network.protocol.matchmaking.MatchAssignment;
import network.protocol.matchmaking.MatchRole;
import pvz.libpvz.pam.PamPlayer;
import pvz.libpvz.textures.TextureBank;
import pvz.skin.PvzSkin;
import screen.NetworkScreen;
import screen.PamAssetQuality;
import screen.PvzGame;
import screen.TextureQuality;
import screen.TravelLogScreen;
import server.match.MatchRuleException;
import server.match.NetworkIZombieMatch;
import service.audio.AudioCue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.stream.Collectors;

/** Shared-state battlefield for the server-authoritative two-player duel. */
public final class NetworkIZombieScreen implements Screen,
        BattlefieldSeedBank.SeedDragHandler, BattlefieldZombieSeedBank.Handler {
    private static final float WIDTH = 1280f;
    private static final float HEIGHT = 720f;
    private static final Color GOLD = new Color(1f, .80f, .10f, 1f);
    private static final Color PLANT_GREEN = new Color(.35f, 1f, .42f, 1f);
    private static final Color ZOMBIE_PURPLE = new Color(.82f, .43f, 1f, 1f);
    // Match Adventure mode's authored plant PAM scale. The actor bounds are
    // deliberately tighter because they only control the static fallback size;
    // PAM artwork itself is drawn at NETWORK_PLANT_PAM_SCALE around the cell center.
    private static final float NETWORK_PLANT_PAM_SCALE = .62f;
    private static final float NETWORK_PLANT_FALLBACK_BOUNDS_SCALE = 1.30f;
    private static final float NETWORK_TICK_SECONDS = .10f;
    private static final float PROJECTILE_PREDICTION_HORIZON_SECONDS = .14f;
    private static final float PROJECTILE_CORRECTION_SECONDS = .055f;
    private static final String HUD_ROOT = "ui/gameplay/hud/";
    private static final String REACTION_ROOT = "ui/network/reactions/";
    private static final String WALL_NUT_ATLAS = "PLANTWALLNUT_768_00.PNG";
    private static final String TALL_NUT_ATLAS = "PLANTTALLNUT_768_00.PNG";
    private static final int NETWORK_PLANT_FOOD_SLOTS = 3;
    private static final String BRAIN_IMAGE_ID =
            "IMAGE_ZOMBIE_POWER_BRAIN_PROJECTILE_POWER_BRAIN_PROJECTILE_112X82";
    private static final String BRAIN_PAM =
            "768/FULL/ZOMBIE/POWER_BRAIN_PROJECTILE/POWER_BRAIN_PROJECTILE.PAM";
    private static final String BRAIN_EFFECT_PAM =
            "768/FULL/EFFECTS/BRAIN_EFFECT/BRAIN_EFFECT.PAM";
    private static final String PLANT_FOOD_FX_PAM =
            "768/INITIAL/EFFECTS/PLANTFOOD_FX/PLANTFOOD_FX.PAM";
    private static final String HIGHLIGHT_PAM =
            "768/INITIAL/ZEN_GARDEN/HIGHLIGHT/HIGHLIGHT.PAM";
    private static final String WIZARD_SHEEPENING_PAM =
            "768/FULL/EFFECTS/DARK_WIZARD_SHEEPENING/DARK_WIZARD_SHEEPENING.PAM";
    private static final String WIZARD_LIGHTNING_PAM =
            "768/FULL/EFFECTS/DARK_WIZARD_LIGHTNINGBOLT/DARK_WIZARD_LIGHTNINGBOLT.PAM";
    private static final String COUCH_PLANT_PLAYER = "COUCH_MOUSE_PLANTS";
    private static final String COUCH_ZOMBIE_PLAYER = "COUCH_KEYBOARD_ZOMBIES";

    private final PvzGame game;
    private final App app;
    private final MatchAssignment assignment;
    private final NetworkMatchClient network;
    private final NetworkIZombieMatch couchMatch;
    private final boolean couchMode;
    private final Map<String, Texture> textures = new LinkedHashMap<>();
    private final Map<Long, ProjectileVisualActor> projectileActors = new HashMap<>();
    private final Map<Long, ProjectileMotion> projectileMotions = new HashMap<>();
    private final Set<Long> visibleProjectileImpactIds = new HashSet<>();
    private final Set<Long> previousZombieIds = new HashSet<>();
    private final Map<Long, PamEnvironmentActor> networkPlantActors = new HashMap<>();
    private final Map<Long, NutPlantFoodArmorActor> networkNutArmorActors = new HashMap<>();
    private final Map<Long, Long> fallbackPlantAttackSequences = new HashMap<>();
    private final Map<Long, Long> fallbackPlantFoodSequences = new HashMap<>();
    private final Map<Long, Long> networkPlantAttackUntilNanos = new HashMap<>();
    private final Map<Long, Long> networkPlantFoodStartedNanos = new HashMap<>();
    private final Map<Long, Integer> networkPlantCombinedHealth = new HashMap<>();
    private final Map<Long, Integer> networkPlantDamageSequences = new HashMap<>();
    private final Map<Long, Integer> networkPlantArmorHp = new HashMap<>();
    private final Map<Long, Integer> networkPlantArmorDamageSequences = new HashMap<>();
    private final Map<Long, Boolean> networkPlantTransformed = new HashMap<>();
    private final Map<Long, Image> fallbackZombieActors = new HashMap<>();
    private final Map<Long, Image> fallbackProjectileActors = new HashMap<>();
    private final Map<Integer, Actor> brainActors = new HashMap<>();
    private final Map<Integer, Boolean> renderedBrains = new HashMap<>();
    private final Map<ReactionType, Texture> reactionTextures = new HashMap<>();
    private final List<Texture> generatedTextures = new ArrayList<>();

    private Stage stage;
    private Skin skin;
    private BattlefieldLayout layout;
    private Texture whiteTexture;
    private FileHandle pamRoot;
    private TextureBank pamTextures;
    private PamPlayer pamPlayer;
    private NetworkMatchRenderWorld renderWorld;
    private SimulationPlantActorManager plantActors;
    private SimulationZombieActorManager zombieActors;
    private Group plantLayer;
    private Group plantArmorLayer;
    private Group zombieLayer;
    private Group projectileLayer;
    private Group effectLayer;
    private Group entityLayer;
    private Group boardInput;
    private BattlefieldSeedBank plantSeedBank;
    private BattlefieldZombieSeedBank zombieSeedBank;
    private Group plantToolHud;
    private Image shovelButtonBackground;
    private Image plantFoodButtonBackground;
    private Label plantFoodToolLabel;
    private Image[] plantFoodToolSlots;
    private Image toolCursor;
    private Image plantFoodCursor;
    private PamEnvironmentActor toolHoverHighlight;
    private Image toolHoverFallback;
    private PamEnvironmentActor placementHoverHighlight;
    private Image placementHoverFallback;
    private Label roleLabel;
    private Label timeLabel;
    private Label sunLabel;
    private Label brainLabel;
    private Label statusLabel;
    private Label actionLabel;
    private Group reactionPopup;
    private Table reactionMenu;
    private Group outcomeOverlay;
    private Image outcomeIcon;
    private Label outcomeTitle;
    private Label outcomeSubtitle;
    private String selectedUnit;
    private MatchRole selectedRole;
    private ToolMode toolMode = ToolMode.NONE;
    private Image dragGhost;
    private MatchSnapshot snapshot;
    private long snapshotReceivedNanos;
    private boolean paletteBuilt;
    private boolean matchReadyAnnounced;
    private boolean zombieAudioPrimed;
    private long lastZombieGroanAtMillis = Long.MIN_VALUE;
    private boolean outcomePresented;
    private boolean finished;
    private boolean disposed;
    private float couchTickAccumulator;
    private List<String> couchZombieTypes = List.of();
    private int couchZombieTypeIndex;
    private int couchZombieRow = 2;
    private int couchZombieColumn = 8;
    private Image couchZombieCursor;
    private Label couchZombieSelectionLabel;
    private NetworkEventListener stateListener;
    private NetworkEventListener endedListener;
    private NetworkEventListener reactionListener;

    public NetworkIZombieScreen(
            PvzGame game,
            App app,
            MatchAssignment assignment
    ) {
        if (game == null || app == null || assignment == null) {
            throw new IllegalArgumentException("A network match assignment is required.");
        }
        this.game = game;
        this.app = app;
        this.assignment = assignment;
        network = app.getNetworkMatchClient();
        couchMatch = null;
        couchMode = false;
        selectedRole = assignment.role();
    }

    static NetworkIZombieScreen couch(PvzGame game, App app, int level) {
        if (game == null || app == null || level < 1 || level > 3) {
            throw new IllegalArgumentException(
                    "Couch I, Zombie requires a level from 1 to 3.");
        }
        return new NetworkIZombieScreen(game, app, level);
    }

    private NetworkIZombieScreen(PvzGame game, App app, int level) {
        this.game = game;
        this.app = app;
        assignment = new MatchAssignment(
                "couch-level-" + level,
                "SAME DEVICE",
                MatchRole.PLANTS,
                level
        );
        network = null;
        couchMatch = new NetworkIZombieMatch(
                assignment.matchId(), COUCH_PLANT_PLAYER, COUCH_ZOMBIE_PLAYER, level);
        couchMode = true;
        selectedRole = MatchRole.PLANTS;
    }

    @Override
    public void show() {
        stage = new Stage(new FitViewport(WIDTH, HEIGHT));
        skin = PvzSkin.get();
        layout = new BattlefieldLayout(BattlefieldTheme.DARK_AGES, WIDTH, HEIGHT);
        initializePam();
        renderWorld = new NetworkMatchRenderWorld();
        whiteTexture = makeWhiteTexture();
        if (couchMode) {
            couchMatch.join(COUCH_PLANT_PLAYER);
            snapshot = couchMatch.join(COUCH_ZOMBIE_PLAYER);
            couchZombieTypes = new ArrayList<>(snapshot.zombiePrices().keySet());
            couchZombieColumn = Math.max(snapshot.redLineColumn(), 8);
        }
        buildScene();
        Gdx.input.setInputProcessor(stage);
        if (couchMode) {
            applySnapshot(snapshot);
        } else {
            attachListeners();
            network.join(assignment.matchId()).whenComplete((joined, failure) -> post(() -> {
                if (failure != null) {
                    statusLabel.setText("COULD NOT JOIN MATCH");
                    actionLabel.setText(message(failure));
                    finished = true;
                } else {
                    applySnapshot(joined);
                }
            }));
        }
    }

    private void buildScene() {
        Image background = image(BattlefieldTheme.DARK_AGES.backgroundAsset(), Color.WHITE);
        background.setScaling(Scaling.fill);
        background.setFillParent(true);
        stage.addActor(background);
        stage.addActor(buildGrid());

        entityLayer = fullScreenGroup();
        entityLayer.setTouchable(Touchable.disabled);
        stage.addActor(entityLayer);
        plantLayer = fullScreenGroup();
        plantArmorLayer = fullScreenGroup();
        zombieLayer = fullScreenGroup();
        projectileLayer = fullScreenGroup();
        effectLayer = fullScreenGroup();
        plantLayer.setTouchable(Touchable.disabled);
        plantArmorLayer.setTouchable(Touchable.disabled);
        zombieLayer.setTouchable(Touchable.disabled);
        projectileLayer.setTouchable(Touchable.disabled);
        effectLayer.setTouchable(Touchable.disabled);
        stage.addActor(plantLayer);
        stage.addActor(plantArmorLayer);
        stage.addActor(zombieLayer);
        stage.addActor(projectileLayer);
        stage.addActor(effectLayer);
        if (pamPlayer != null) {
            // Network plants are rendered directly from snapshot state below, using
            // PamEnvironmentActor at stage coordinates. Keeping them out of an extra
            // translated Group avoids the old invisible-PAM path while still using
            // the exact same authored plant PAMs/scale as Adventure mode.
            zombieActors = new SimulationZombieActorManager(zombieLayer, layout, pamPlayer);
        }
        stage.addActor(buildToolTargetLayer());
        stage.addActor(buildPlacementTargetLayer());

        boardInput = fullScreenGroup();
        boardInput.setTouchable(Touchable.enabled);
        boardInput.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                handleBoardClick(x, y);
            }
        });
        stage.addActor(boardInput);
        stage.addActor(buildHud());
        stage.addActor(buildToolCursorLayer());
        outcomeOverlay = buildNetworkOutcomeOverlay();
        stage.addActor(outcomeOverlay);
        buildRoleSeedBank();
    }

    private Group buildGrid() {
        Group grid = fullScreenGroup();
        grid.setTouchable(Touchable.disabled);
        int redLine = model.miniGame.IZombie.rulesFor(
                assignment.levelNumber()).getRedLineColumn();
        for (int row = 0; row < BattlefieldLayout.ROWS; row++) {
            for (int column = 0; column < BattlefieldLayout.COLUMNS; column++) {
                Rectangle bounds = layout.cellBounds(row, column);
                Image tile = new Image(whiteTexture);
                tile.setBounds(bounds.x + 1f, bounds.y + 1f,
                        bounds.width - 2f, bounds.height - 2f);
                tile.setColor(column < redLine
                        ? new Color(.08f, .42f, .14f, .13f)
                        : new Color(.48f, .12f, .66f, .13f));
                grid.addActor(tile);
            }
        }
        Rectangle firstLegal = layout.cellBounds(0, redLine);
        Rectangle board = layout.boardBounds();
        Image line = new Image(whiteTexture);
        line.setColor(1f, .10f, .12f, .96f);
        line.setBounds(firstLegal.x - 2f, board.y, 5f, board.height);
        grid.addActor(line);
        if (couchMode) {
            couchZombieCursor = new Image(whiteTexture);
            couchZombieCursor.setColor(1f, .25f, 1f, .30f);
            couchZombieCursor.setTouchable(Touchable.disabled);
            grid.addActor(couchZombieCursor);
        }
        return grid;
    }

    private Group buildHud() {
        Group hud = fullScreenGroup();
        hud.setTouchable(Touchable.childrenOnly);

        Label title = label("I, ZOMBIE - " + (couchMode ? "COUCH PLAY" : "ONLINE")
                + " - LEVEL "
                + assignment.levelNumber(), Color.WHITE, 365f, 681f, 530f, 30f);
        hud.addActor(title);
        roleLabel = label(couchMode
                        ? "MOUSE: PLANTS     KEYBOARD: ZOMBIES"
                        : "ROLE: " + assignment.role().name(),
                roleColor(),
                360f, 650f, 350f, 28f);
        hud.addActor(roleLabel);
        Label opponent = label(couchMode
                        ? "BOTH SIDES SHARE THIS BOARD"
                        : "VS  " + assignment.opponentUsername(), GOLD,
                705f, 650f, 300f, 28f);
        hud.addActor(opponent);
        timeLabel = label("TIME  120s", Color.WHITE, 1080f, 681f, 160f, 28f);
        hud.addActor(timeLabel);
        // Match the normal Adventure/Vasebreaker sun HUD instead of drawing
        // a plain text token. This makes the online mode feel like the same game.
        Image sunIcon = new Image(loadTexture(HUD_ROOT + "sun.png"));
        sunIcon.setScaling(Scaling.fit);
        sunIcon.setTouchable(Touchable.disabled);
        sunIcon.setBounds(18f, 654f, 52f, 52f);
        hud.addActor(sunIcon);

        Image sunBack = new Image(whiteTexture);
        sunBack.setColor(.02f, .03f, .025f, .58f);
        sunBack.setTouchable(Touchable.disabled);
        sunBack.setBounds(62f, 662f, couchMode ? 174f : 74f, 36f);
        hud.addActor(sunBack);

        sunLabel = new Label("--", skin, "medium_outline");
        sunLabel.setAlignment(Align.center);
        sunLabel.setTouchable(Touchable.disabled);
        sunLabel.setBounds(62f, 663f, couchMode ? 174f : 74f, 34f);
        hud.addActor(sunLabel);
        brainLabel = label("BRAINS  0/5", ZOMBIE_PURPLE,
                910f, 650f, 180f, 28f);
        hud.addActor(brainLabel);
        statusLabel = label("WAITING FOR BOTH PLAYERS", Color.WHITE,
                410f, 34f, 520f, 30f);
        hud.addActor(statusLabel);
        actionLabel = label("CONNECTING TO MATCH...", GOLD,
                340f, 5f, 660f, 28f);
        hud.addActor(actionLabel);

        if (!couchMode) {
            hud.addActor(buildCommunicationControl());
        }

        if (controlsRole(MatchRole.PLANTS)) {
            hud.addActor(buildPlantToolsHud());
        }
        if (couchMode) {
            hud.addActor(buildCouchKeyboardPanel());
        }

        TextButton leave = new TextButton("LEAVE", skin, "purple");
        leave.setBounds(1120f, 12f, 140f, 44f);
        leave.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                exitMatch();
            }
        });
        hud.addActor(leave);
        return hud;
    }

    private Table buildCouchKeyboardPanel() {
        Table keyboard = new Table();
        keyboard.setBackground(
                skin.getDrawable("image_ui_dialog_asset_inner_bkgd_10"));
        keyboard.setBounds(935f, 390f, 325f, 210f);
        keyboard.pad(10f);

        Label heading = new Label("ZOMBIE KEYBOARD", skin, "medium_outline");
        heading.setColor(ZOMBIE_PURPLE);
        keyboard.add(heading).width(300f).row();

        Label instructions = new Label(
                "1-9: zombie type\nArrow keys: target tile\nSPACE: deploy",
                skin
        );
        instructions.setAlignment(Align.center);
        keyboard.add(instructions).width(300f).height(82f).row();

        couchZombieSelectionLabel = new Label("", skin, "medium_outline");
        couchZombieSelectionLabel.setColor(GOLD);
        couchZombieSelectionLabel.setAlignment(Align.center);
        couchZombieSelectionLabel.setWrap(true);
        keyboard.add(couchZombieSelectionLabel).width(300f).height(62f);
        return keyboard;
    }

    private Group buildNetworkOutcomeOverlay() {
        Group overlay = fullScreenGroup();
        overlay.setTouchable(Touchable.enabled);
        overlay.setVisible(false);

        Image shade = new Image(whiteTexture);
        shade.setColor(0f, 0f, 0f, .72f);
        shade.setBounds(0f, 0f, WIDTH, HEIGHT);
        shade.setTouchable(Touchable.disabled);
        overlay.addActor(shade);

        Image board = image(HUD_ROOT + "pause_board_reference.png", new Color(.16f, .11f, .06f, 1f));
        board.setScaling(Scaling.stretch);
        board.setBounds(338f, 142f, 604f, 430f);
        board.setTouchable(Touchable.disabled);
        overlay.addActor(board);

        outcomeIcon = image(HUD_ROOT + "result_win.png", GOLD);
        outcomeIcon.setScaling(Scaling.fit);
        outcomeIcon.setBounds(525f, 425f, 230f, 118f);
        outcomeIcon.setTouchable(Touchable.disabled);
        overlay.addActor(outcomeIcon);

        outcomeTitle = new Label("MATCH COMPLETE", skin, "medium_outline");
        outcomeTitle.setAlignment(Align.center);
        outcomeTitle.setBounds(385f, 370f, 510f, 52f);
        outcomeTitle.setTouchable(Touchable.disabled);
        overlay.addActor(outcomeTitle);

        outcomeSubtitle = new Label("", skin, "medium_outline");
        outcomeSubtitle.setAlignment(Align.center);
        outcomeSubtitle.setWrap(true);
        outcomeSubtitle.setFontScale(.76f);
        outcomeSubtitle.setBounds(405f, 247f, 470f, 118f);
        outcomeSubtitle.setTouchable(Touchable.disabled);
        overlay.addActor(outcomeSubtitle);

        TextButton back = new TextButton(
                couchMode ? "BACK TO TRAVEL LOG" : "BACK TO NETWORK",
                skin,
                "purple"
        );
        back.setBounds(515f, 177f, 250f, 58f);
        back.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                exitMatch();
            }
        });
        overlay.addActor(back);
        return overlay;
    }

    private void showNetworkOutcome(MatchSnapshot value) {
        if (outcomePresented || outcomeOverlay == null || value == null
                || !"FINISHED".equals(value.status())) {
            return;
        }
        outcomePresented = true;
        boolean won = value.winnerRole() == assignment.role();
        game.getAudioManager().play(couchMode || won ? AudioCue.WIN : AudioCue.LOSS);
        outcomeTitle.setText(couchMode
                ? (value.winnerRole() == null
                ? "MATCH COMPLETE" : value.winnerRole() + " WIN!")
                : (won ? "NETWORK VICTORY!" : "NETWORK DEFEAT"));
        outcomeTitle.setColor(couchMode || won
                ? new Color(1f, .91f, .22f, 1f)
                : new Color(1f, .42f, .32f, 1f));

        boolean allBrainsEaten = !value.brains().isEmpty()
                && value.brains().stream().allMatch(MatchSnapshot.BrainState::eaten);
        String reason;
        if (value.winnerRole() == MatchRole.ZOMBIES && allBrainsEaten) {
            reason = "ALL BRAINS WERE EATEN";
        } else if (value.winnerRole() == MatchRole.PLANTS && value.remainingSeconds() <= 0) {
            reason = "THE BRAINS SURVIVED THE FULL 2 MINUTES";
        } else if (value.winnerRole() != null) {
            reason = "THE OTHER PLAYER LEFT THE MATCH";
        } else {
            reason = "MATCH COMPLETE";
        }
        String perspective;
        if (couchMode) {
            perspective = value.winnerRole() == null
                    ? "COUCH MATCH COMPLETE"
                    : value.winnerRole().name() + " PLAYER WON";
        } else {
            perspective = won
                    ? "YOU WON AS " + assignment.role().name()
                    : assignment.opponentUsername().toUpperCase(Locale.ROOT)
                            + " WON AS " + (value.winnerRole() == null
                            ? "OPPONENT" : value.winnerRole().name());
        }
        outcomeSubtitle.setText(
                perspective + "\n" + reason + "\nLEVEL " + assignment.levelNumber());

        Texture iconTexture = loadTexture(couchMode || won
                ? HUD_ROOT + "result_win.png"
                : HUD_ROOT + "progress_head.png");
        if (iconTexture != null) {
            outcomeIcon.setDrawable(new TextureRegionDrawable(iconTexture));
        }
        outcomeIcon.setColor(couchMode || won
                ? Color.WHITE : new Color(1f, .78f, .78f, 1f));

        if (reactionMenu != null) reactionMenu.setVisible(false);
        outcomeOverlay.clearActions();
        outcomeOverlay.getColor().a = 0f;
        outcomeOverlay.setVisible(true);
        outcomeOverlay.toFront();
        outcomeOverlay.addAction(Actions.fadeIn(.22f));
    }

    private Group buildCommunicationControl() {
        Group controls = fullScreenGroup();
        controls.setTouchable(Touchable.childrenOnly);

        reactionMenu = new Table();
        reactionMenu.setBackground(
                skin.getDrawable("image_ui_dialog_asset_inner_bkgd_10"));
        reactionMenu.setBounds(82f, 68f, 620f, 224f);
        reactionMenu.pad(10f);
        addReactionRow("MESSAGES", ReactionType.GOOD_GAME,
                ReactionType.WELL_PLAYED, ReactionType.WATCH_OUT);
        addReactionRow("EMOJIS", ReactionType.SMILE,
                ReactionType.ANGRY, ReactionType.BRAIN);
        addReactionRow("BONUS", ReactionType.SUNFLOWER_WAVE,
                ReactionType.ZOMBIE_DANCE, ReactionType.BRAIN_PARTY);
        reactionMenu.setVisible(false);
        controls.addActor(reactionMenu);

        ImageButton toggle = reactionImageButton(ReactionType.SMILE, () ->
                reactionMenu.setVisible(!reactionMenu.isVisible()));
        toggle.setBounds(16f, 68f, 58f, 58f);
        controls.addActor(toggle);
        return controls;
    }

    private void addReactionRow(
            String category,
            ReactionType first,
            ReactionType second,
            ReactionType third
    ) {
        Label heading = new Label(category, skin, "medium_outline");
        heading.setColor(GOLD);
        heading.setAlignment(Align.center);
        reactionMenu.add(heading).width(90f).height(54f).pad(2f);
        addReactionButton(first);
        addReactionButton(second);
        addReactionButton(third);
        reactionMenu.row();
    }

    private void addReactionButton(ReactionType reaction) {
        if ("TEXT".equals(reaction.getCategory())) {
            TextButton button = new TextButton(reaction.getDisplayText(), skin, "purple");
            button.addListener(new ChangeListener() {
                @Override
                public void changed(ChangeEvent event, Actor actor) {
                    sendReaction(reaction);
                }
            });
            reactionMenu.add(button).width(164f).height(52f).pad(2f);
            return;
        }

        Table graphicalButton = new Table();
        graphicalButton.setTouchable(Touchable.enabled);
        graphicalButton.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                sendReaction(reaction);
            }
        });
        ImageButton icon = reactionImageButton(reaction, () -> { });
        Label name = new Label(reactionCaption(reaction), skin);
        name.setAlignment(Align.center);
        name.setFontScale(.72f);
        name.setColor("STICKER".equals(reaction.getCategory())
                ? ZOMBIE_PURPLE : Color.WHITE);
        name.setTouchable(Touchable.disabled);
        graphicalButton.add(icon).size(54f).padLeft(3f);
        graphicalButton.add(name).width(100f).height(52f).padRight(3f);
        reactionMenu.add(graphicalButton).width(164f).height(56f).pad(1f);
    }

    private ImageButton reactionImageButton(ReactionType reaction, Runnable action) {
        TextureRegionDrawable graphic = new TextureRegionDrawable(
                new TextureRegion(reactionTexture(reaction)));
        TextButton.TextButtonStyle base =
                skin.get("purple", TextButton.TextButtonStyle.class);
        ImageButton.ImageButtonStyle style = new ImageButton.ImageButtonStyle();
        style.up = base.up;
        style.over = base.over == null ? base.up : base.over;
        style.down = base.down;
        style.imageUp = graphic;
        style.imageOver = graphic;
        style.imageDown = graphic;

        ImageButton button = new ImageButton(style);
        button.getImage().setScaling(Scaling.fit);
        button.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                action.run();
            }
        });
        return button;
    }

    private String reactionCaption(ReactionType reaction) {
        return switch (reaction) {
            case SMILE -> "HAPPY";
            case ANGRY -> "ANGRY";
            case BRAIN -> "BRAIN";
            case SUNFLOWER_WAVE -> "WAVE";
            case ZOMBIE_DANCE -> "DANCE";
            case BRAIN_PARTY -> "PARTY";
            default -> reaction.getDisplayText();
        };
    }

    private void sendReaction(ReactionType reaction) {
        if (reactionMenu != null) reactionMenu.setVisible(false);
        if (finished || snapshot == null || !"RUNNING".equals(snapshot.status())) {
            actionLabel.setText("REACTIONS ARE AVAILABLE DURING THE MATCH");
            return;
        }
        network.sendReaction(assignment.matchId(), reaction)
                .whenComplete((sent, failure) -> post(() -> {
                    if (failure != null) {
                        actionLabel.setColor(new Color(1f, .35f, .24f, 1f));
                        actionLabel.setText(message(failure).toUpperCase(Locale.ROOT));
                    } else {
                        actionLabel.setColor(GOLD);
                        actionLabel.setText("REACTION SENT: "
                                + reaction.getDisplayText());
                    }
                }));
    }

    private Group buildToolTargetLayer() {
        Group layer = fullScreenGroup();
        layer.setTouchable(Touchable.disabled);

        if (pamPlayer != null && pamAssetExists(HIGHLIGHT_PAM)) {
            toolHoverHighlight = new PamEnvironmentActor(
                    pamPlayer, HIGHLIGHT_PAM, "hover", .47f, 0f, 0f);
            toolHoverHighlight.setTouchable(Touchable.disabled);
            toolHoverHighlight.setVisible(false);
            layer.addActor(toolHoverHighlight);
        } else {
            toolHoverFallback = new Image(whiteTexture);
            toolHoverFallback.setTouchable(Touchable.disabled);
            toolHoverFallback.setVisible(false);
            layer.addActor(toolHoverFallback);
        }
        return layer;
    }

    private Group buildPlacementTargetLayer() {
        Group layer = fullScreenGroup();
        layer.setTouchable(Touchable.disabled);

        if (pamPlayer != null && pamAssetExists(HIGHLIGHT_PAM)) {
            placementHoverHighlight = new PamEnvironmentActor(
                    pamPlayer, HIGHLIGHT_PAM, "hover", .47f, 0f, 0f);
            placementHoverHighlight.setTouchable(Touchable.disabled);
            placementHoverHighlight.setVisible(false);
            layer.addActor(placementHoverHighlight);
        } else {
            placementHoverFallback = new Image(whiteTexture);
            placementHoverFallback.setTouchable(Touchable.disabled);
            placementHoverFallback.setVisible(false);
            layer.addActor(placementHoverFallback);
        }
        return layer;
    }

    private void updatePlacementTargetHover() {
        if (toolMode != ToolMode.NONE || selectedUnit == null || !canAct() || stage == null) {
            hidePlacementTargetHover();
            return;
        }

        Vector2 pointer = stage.getViewport().unproject(
                new Vector2(Gdx.input.getX(), Gdx.input.getY()));
        int[] cell = layout.screenToCell(pointer.x, pointer.y);
        if (cell[0] < 0) {
            hidePlacementTargetHover();
            return;
        }

        int row = cell[0];
        int column = cell[1];
        PlacementValidation validation = validatePlacement(row, column);
        Rectangle bounds = layout.cellBounds(row, column);
        Color color = validation.valid()
                ? new Color(.42f, 1f, .48f, .92f)
                : new Color(1f, .24f, .20f, .86f);

        if (placementHoverHighlight != null) {
            placementHoverHighlight.setBounds(bounds.x, bounds.y, bounds.width, bounds.height);
            placementHoverHighlight.setColor(color);
            placementHoverHighlight.setVisible(true);
            placementHoverHighlight.toFront();
        }
        if (placementHoverFallback != null) {
            placementHoverFallback.setBounds(bounds.x + 3f, bounds.y + 3f,
                    bounds.width - 6f, bounds.height - 6f);
            placementHoverFallback.setColor(color.r, color.g, color.b, .28f);
            placementHoverFallback.setVisible(true);
            placementHoverFallback.toFront();
        }
        if (dragGhost != null) {
            dragGhost.setColor(validation.valid()
                    ? new Color(1f, 1f, 1f, .82f)
                    : new Color(1f, .48f, .44f, .72f));
        }
    }

    private void hidePlacementTargetHover() {
        if (placementHoverHighlight != null) placementHoverHighlight.setVisible(false);
        if (placementHoverFallback != null) placementHoverFallback.setVisible(false);
        if (dragGhost != null) dragGhost.setColor(1f, 1f, 1f, .82f);
    }

    private PlacementValidation validatePlacement(int row, int column) {
        if (snapshot == null || selectedUnit == null) {
            return new PlacementValidation(false, "SELECT A UNIT FIRST");
        }
        if (row < 0 || row >= BattlefieldLayout.ROWS
                || column < 0 || column >= BattlefieldLayout.COLUMNS) {
            return new PlacementValidation(false, "DROP ON THE LAWN");
        }

        if (actingRole() == MatchRole.PLANTS) {
            PlantType type = parsePlant(selectedUnit);
            if (type == null || !snapshot.plantPrices().containsKey(type.name())) {
                return new PlacementValidation(false, "THAT PLANT IS NOT AVAILABLE");
            }
            if (column >= snapshot.redLineColumn()) {
                return new PlacementValidation(false, "PLANTS MUST STAY LEFT OF THE RED LINE");
            }
            boolean occupied = snapshot.plants().stream()
                    .anyMatch(plant -> plant.row() == row && plant.column() == column);
            if (occupied) {
                return new PlacementValidation(false, "THAT TILE ALREADY HAS A PLANT");
            }
            int cost = snapshot.plantPrices().getOrDefault(type.name(), Integer.MAX_VALUE);
            if (snapshot.plantSun() < cost) {
                return new PlacementValidation(false, "NOT ENOUGH PLANT SUN");
            }
            return new PlacementValidation(true, "READY");
        }

        ZombieType type = parseZombie(selectedUnit);
        if (type == null || !snapshot.zombiePrices().containsKey(type.name())) {
            return new PlacementValidation(false, "THAT ZOMBIE IS NOT AVAILABLE");
        }
        if (column < snapshot.redLineColumn()) {
            return new PlacementValidation(false, "ZOMBIES MUST START ON OR RIGHT OF THE RED LINE");
        }
        int cost = snapshot.zombiePrices().getOrDefault(type.name(), Integer.MAX_VALUE);
        if (snapshot.zombieSun() < cost) {
            return new PlacementValidation(false, "NOT ENOUGH ZOMBIE SUN");
        }
        return new PlacementValidation(true, "READY");
    }

    private void flashPlacementResult(int row, int column, boolean success) {
        if (row < 0 || row >= BattlefieldLayout.ROWS
                || column < 0 || column >= BattlefieldLayout.COLUMNS) return;
        Rectangle bounds = layout.cellBounds(row, column);
        Image flash = new Image(whiteTexture);
        flash.setTouchable(Touchable.disabled);
        flash.setBounds(bounds.x + 4f, bounds.y + 4f,
                bounds.width - 8f, bounds.height - 8f);
        flash.setColor(success
                ? new Color(.35f, 1f, .42f, .35f)
                : new Color(1f, .18f, .14f, .42f));
        flash.addAction(Actions.sequence(
                Actions.fadeOut(success ? .25f : .38f),
                Actions.removeActor()));
        effectLayer.addActor(flash);
        flash.toFront();
    }

    private void rejectPlacement(int row, int column, String message) {
        actionLabel.setColor(new Color(1f, .35f, .24f, 1f));
        actionLabel.setText(message == null ? "INVALID PLACEMENT" : message);
        flashPlacementResult(row, column, false);
        if (dragGhost != null) {
            dragGhost.clearActions();
            dragGhost.addAction(Actions.sequence(
                    Actions.moveBy(-7f, 0f, .045f),
                    Actions.moveBy(14f, 0f, .09f),
                    Actions.moveBy(-7f, 0f, .045f)));
        }
    }

    /**
     * Mirrors Adventure's targeting feedback for the network-only tools. A valid
     * plant target is highlighted in the tool's color; empty/invalid cells are
     * shown red so the player knows the click will be rejected before sending a
     * request to the server.
     */
    private void updateToolTargetHover() {
        if (!controlsRole(MatchRole.PLANTS) || toolMode == ToolMode.NONE
                || !canAct() || stage == null) {
            hideToolTargetHover();
            return;
        }

        Vector2 pointer = stage.getViewport().unproject(
                new Vector2(Gdx.input.getX(), Gdx.input.getY()));
        int[] cell = layout.screenToCell(pointer.x, pointer.y);
        if (cell[0] < 0) {
            hideToolTargetHover();
            return;
        }

        int row = cell[0];
        int column = cell[1];
        MatchSnapshot.PlantState targetPlant = snapshot == null ? null : snapshot.plants().stream()
                .filter(plant -> plant.row() == row && plant.column() == column)
                .findFirst().orElse(null);
        boolean valid = targetPlant != null && (toolMode != ToolMode.PLANT_FOOD
                || (snapshot.plantFood() > 0 && !targetPlant.transformed()));
        Rectangle bounds = layout.cellBounds(row, column);

        Color color;
        if (!valid) {
            color = new Color(1f, .25f, .22f, .82f);
        } else if (toolMode == ToolMode.PLANT_FOOD) {
            color = new Color(.60f, 1f, .38f, .92f);
        } else {
            color = new Color(1f, .84f, .48f, .92f);
        }

        if (toolHoverHighlight != null) {
            toolHoverHighlight.setBounds(bounds.x, bounds.y, bounds.width, bounds.height);
            toolHoverHighlight.setColor(color);
            toolHoverHighlight.setVisible(true);
            toolHoverHighlight.toFront();
        }
        if (toolHoverFallback != null) {
            toolHoverFallback.setBounds(bounds.x + 3f, bounds.y + 3f,
                    bounds.width - 6f, bounds.height - 6f);
            toolHoverFallback.setColor(color.r, color.g, color.b, .27f);
            toolHoverFallback.setVisible(true);
            toolHoverFallback.toFront();
        }
    }

    private void hideToolTargetHover() {
        if (toolHoverHighlight != null) toolHoverHighlight.setVisible(false);
        if (toolHoverFallback != null) toolHoverFallback.setVisible(false);
    }

    private Group buildToolCursorLayer() {
        Group group = fullScreenGroup();
        group.setTouchable(Touchable.disabled);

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
                Actions.scaleTo(1.08f, 1.08f, .30f),
                Actions.scaleTo(.95f, .95f, .30f)
        )));
        group.addActor(plantFoodCursor);
        return group;
    }

    private Group buildPlantToolsHud() {
        plantToolHud = new Group();
        plantToolHud.setBounds(985f, 582f, 232f, 74f);
        plantToolHud.setTouchable(Touchable.childrenOnly);

        Group shovelButton = new Group();
        shovelButton.setBounds(0f, 6f, 66f, 66f);
        shovelButton.setTouchable(Touchable.enabled);
        shovelButtonBackground = new Image(loadTexture(HUD_ROOT + "shovel_button.png"));
        shovelButtonBackground.setScaling(Scaling.fit);
        shovelButtonBackground.setBounds(0f, 0f, 66f, 66f);
        shovelButtonBackground.setTouchable(Touchable.disabled);
        shovelButton.addActor(shovelButtonBackground);
        shovelButton.addListener(toolListener(ToolMode.SHOVEL));
        plantToolHud.addActor(shovelButton);

        Group foodButton = new Group();
        foodButton.setBounds(74f, 4f, 150f, 68f);
        foodButton.setTouchable(Touchable.enabled);
        plantFoodButtonBackground = new Image(loadTexture(HUD_ROOT + "plantfood_bank3.png"));
        plantFoodButtonBackground.setScaling(Scaling.fit);
        plantFoodButtonBackground.setBounds(0f, 0f, 150f, 68f);
        plantFoodButtonBackground.setTouchable(Touchable.disabled);
        foodButton.addActor(plantFoodButtonBackground);
        addPlantFoodToolSlots(foodButton);

        Image leaf = new Image(loadTexture(HUD_ROOT + "plantfood_leaf.png"));
        leaf.setScaling(Scaling.fit);
        leaf.setBounds(10f, 12f, 44f, 44f);
        leaf.setTouchable(Touchable.disabled);
        foodButton.addActor(leaf);

        plantFoodToolLabel = new Label("0 / " + NETWORK_PLANT_FOOD_SLOTS, skin, "medium_outline");
        plantFoodToolLabel.setAlignment(Align.left);
        plantFoodToolLabel.setBounds(54f, 18f, 68f, 26f);
        plantFoodToolLabel.setTouchable(Touchable.disabled);
        foodButton.addActor(plantFoodToolLabel);
        foodButton.addListener(toolListener(ToolMode.PLANT_FOOD));
        plantToolHud.addActor(foodButton);

        refreshToolHud();
        return plantToolHud;
    }

    private void addPlantFoodToolSlots(Group group) {
        plantFoodToolSlots = new Image[NETWORK_PLANT_FOOD_SLOTS];
        float[] centers = {79f, 102f, 124f};
        for (int index = 0; index < NETWORK_PLANT_FOOD_SLOTS; index++) {
            Image slot = new Image(loadTexture(HUD_ROOT + "plantfood_filled.png"));
            slot.setScaling(Scaling.fit);
            slot.setBounds(centers[index] - 9f, 24f, 18f, 18f);
            slot.setTouchable(Touchable.disabled);
            slot.setVisible(false);
            group.addActor(slot);
            plantFoodToolSlots[index] = slot;
        }
    }

    private void refreshToolHud() {
        if (!controlsRole(MatchRole.PLANTS)) {
            return;
        }
        int plantFood = snapshot == null ? 0 : Math.max(0, snapshot.plantFood());
        if (toolMode == ToolMode.PLANT_FOOD && plantFood <= 0) {
            toolMode = ToolMode.NONE;
        }
        if (plantFoodToolLabel != null) {
            plantFoodToolLabel.setText(plantFood + " / " + NETWORK_PLANT_FOOD_SLOTS);
            plantFoodToolLabel.setColor(plantFood > 0
                    ? Color.WHITE : new Color(.82f, .86f, .90f, .95f));
        }
        if (plantFoodToolSlots != null) {
            int visible = Math.min(plantFoodToolSlots.length, plantFood);
            for (int i = 0; i < plantFoodToolSlots.length; i++) {
                if (plantFoodToolSlots[i] != null) {
                    plantFoodToolSlots[i].setVisible(i < visible);
                }
            }
        }
        updateToolButtonState();
    }

    private void updateToolButtonState() {
        if (shovelButtonBackground != null) {
            float tint = toolMode == ToolMode.SHOVEL ? 1f : .86f;
            shovelButtonBackground.setColor(tint, tint, tint, 1f);
        }
        if (plantFoodButtonBackground != null) {
            boolean available = snapshot != null && snapshot.plantFood() > 0;
            if (!available) {
                plantFoodButtonBackground.setColor(.58f, .60f, .64f, .95f);
            } else {
                float tint = toolMode == ToolMode.PLANT_FOOD ? 1f : .93f;
                plantFoodButtonBackground.setColor(tint, tint, tint, 1f);
            }
        }
        if (toolMode != ToolMode.SHOVEL && toolCursor != null) {
            toolCursor.setVisible(false);
        }
        if (toolMode != ToolMode.PLANT_FOOD && plantFoodCursor != null) {
            plantFoodCursor.setVisible(false);
        }
    }

    private void clearToolSelection() {
        toolMode = ToolMode.NONE;
        updateToolButtonState();
        hideToolTargetHover();
    }

    private void updateToolCursor() {
        if (stage == null || dragGhost != null || !canAct() || toolMode == ToolMode.NONE) {
            if (toolCursor != null) toolCursor.setVisible(false);
            if (plantFoodCursor != null) plantFoodCursor.setVisible(false);
            return;
        }

        Vector2 pointer = stage.getViewport().unproject(
                new Vector2(Gdx.input.getX(), Gdx.input.getY()));
        if (toolMode == ToolMode.SHOVEL && toolCursor != null) {
            float width = 92f;
            float height = 49f;
            toolCursor.setBounds(
                    pointer.x - width * .44f,
                    pointer.y - height * .46f,
                    width, height);
            toolCursor.setVisible(true);
            toolCursor.toFront();
            if (plantFoodCursor != null) plantFoodCursor.setVisible(false);
            return;
        }

        if (toolMode == ToolMode.PLANT_FOOD && plantFoodCursor != null) {
            float size = 58f;
            plantFoodCursor.setBounds(pointer.x - size * .5f, pointer.y - size * .5f, size, size);
            plantFoodCursor.setVisible(true);
            plantFoodCursor.toFront();
            if (toolCursor != null) toolCursor.setVisible(false);
            return;
        }

        if (toolCursor != null) toolCursor.setVisible(false);
        if (plantFoodCursor != null) plantFoodCursor.setVisible(false);
    }
    private void rebuildPalette() {
        if (plantSeedBank == null && zombieSeedBank == null) {
            buildRoleSeedBank();
        }
        syncRoleSeedBank();
        paletteBuilt = true;
    }

    private void buildRoleSeedBank() {
        if (snapshot == null) return;
        if (controlsRole(MatchRole.PLANTS)) {
            List<PlantDefinition> definitions = snapshot.plantPrices().keySet().stream()
                    .map(this::parsePlant)
                    .filter(java.util.Objects::nonNull)
                    .map(type -> PlantRegistry.getDefault().findByType(type))
                    .filter(java.util.Objects::nonNull)
                    .toList();
            plantSeedBank = new BattlefieldSeedBank(
                    skin, loadTexture("ui/collection/ready.png"),
                    loadTexture("ui/collection/selected.png"), whiteTexture,
                    type -> loadTexture(PlantIconCatalog.assetPath(type)),
                    definitions, this);
            stage.addActor(plantSeedBank.actor());
        }
        if (controlsRole(MatchRole.ZOMBIES)) {
            zombieSeedBank = new BattlefieldZombieSeedBank(
                    whiteTexture, loadTexture("ui/collection/ready.png"),
                    loadTexture("ui/collection/selected.png"), skin,
                    type -> loadTexture(zombieIconAsset(type)), this);
            if (couchMode) {
                zombieSeedBank.actor().setPosition(1162f, 278f);
            }
            stage.addActor(zombieSeedBank.actor());
        }
        syncRoleSeedBank();
    }

    private void syncRoleSeedBank() {
        if (snapshot == null) return;
        if (plantSeedBank != null) {
            plantSeedBank.sync(snapshot.plantSun(), ignored -> false,
                    ignored -> 0d, ignored -> false);
        }
        if (zombieSeedBank != null) {
            Map<ZombieType, Integer> prices = new LinkedHashMap<>();
            snapshot.zombiePrices().forEach((key, value) -> {
                ZombieType type = ZombieType.fromToken(key);
                if (type != null) prices.put(type, value);
            });
            ZombieType selectedZombie = selectedRole == MatchRole.ZOMBIES
                    ? parseZombie(selectedUnit) : null;
            zombieSeedBank.sync(prices, snapshot.zombieSun(), selectedZombie);
        }
    }

    private void handleBoardClick(float x, float y) {
        if (finished || snapshot == null || !"RUNNING".equals(snapshot.status())) {
            return;
        }
        int[] cell = layout.screenToCell(x, y);
        if (cell[0] < 0) return;
        int row = cell[0];
        int column = cell[1];
        if (toolMode != ToolMode.NONE) {
            submitTool(column, row);
            return;
        }
        if (selectedUnit == null) {
            actionLabel.setColor(GOLD);
            actionLabel.setText("SELECT A UNIT FIRST");
            return;
        }

        PlacementValidation validation = validatePlacement(row, column);
        if (!validation.valid()) {
            rejectPlacement(row, column, validation.message());
            return;
        }

        String unitToken = selectedUnit;
        MatchRole role = actingRole();
        CompletableFuture<MatchSnapshot> request = submitUnit(
                role, unitToken, column, row);
        request.whenComplete((updated, failure) -> post(() -> {
            if (failure != null) {
                rejectPlacement(row, column, message(failure).toUpperCase(Locale.ROOT));
            } else {
                actionLabel.setColor(GOLD);
                actionLabel.setText(readable(unitToken) + " DEPLOYED");
                game.getAudioManager().play(AudioCue.PLANT_PLACE);
                flashPlacementResult(row, column, true);
                selectedUnit = null;
                removeDragGhost();
                hidePlacementTargetHover();
                applySnapshot(updated);
                syncRoleSeedBank();
            }
        }));
    }

    private ClickListener toolListener(ToolMode mode) {
        return new ClickListener() {
            @Override public void clicked(InputEvent event, float x, float y) {
                event.stop();
                if (!canAct()) {
                    return;
                }
                if (mode == ToolMode.PLANT_FOOD && (snapshot == null || snapshot.plantFood() <= 0)) {
                    toolMode = ToolMode.NONE;
                    updateToolButtonState();
                    actionLabel.setColor(new Color(1f, .35f, .24f, 1f));
                    actionLabel.setText("NO PLANT FOOD");
                    return;
                }
                toolMode = toolMode == mode ? ToolMode.NONE : mode;
                selectedRole = MatchRole.PLANTS;
                selectedUnit = null;
                removeDragGhost();
                updateToolButtonState();
                actionLabel.setColor(GOLD);
                actionLabel.setText(toolMode == ToolMode.NONE ? "TOOL CANCELLED"
                        : mode == ToolMode.SHOVEL
                        ? "SHOVEL SELECTED - CHOOSE A PLANT"
                        : "PLANT FOOD SELECTED (" + snapshot.plantFood()
                        + ") - CHOOSE A PLANT");
            }
        };
    }

    private void submitTool(int column, int row) {
        MatchSnapshot.PlantState target = snapshot == null ? null : snapshot.plants().stream()
                .filter(plant -> plant.row() == row && plant.column() == column)
                .findFirst().orElse(null);
        if (target == null) {
            rejectPlacement(row, column, "THERE IS NO PLANT ON THAT TILE");
            return;
        }
        if (toolMode == ToolMode.PLANT_FOOD) {
            if (snapshot.plantFood() <= 0) {
                rejectPlacement(row, column, "NO PLANT FOOD");
                return;
            }
            if (target.transformed()) {
                rejectPlacement(row, column, "A TRANSFORMED PLANT CANNOT USE PLANT FOOD");
                return;
            }
        }

        ToolMode appliedTool = toolMode;
        CompletableFuture<MatchSnapshot> request = submitToolAction(
                toolMode, column, row);
        request.whenComplete((updated, failure) -> post(() -> {
            if (failure != null) {
                rejectPlacement(row, column, message(failure).toUpperCase(Locale.ROOT));
                return;
            }
            toolMode = ToolMode.NONE;
            updateToolButtonState();
            hideToolTargetHover();
            flashPlacementResult(row, column, true);
            actionLabel.setColor(GOLD);
            actionLabel.setText("ACTION APPLIED");
            game.getAudioManager().play(appliedTool == ToolMode.SHOVEL
                    ? AudioCue.SHOVEL : AudioCue.PLANT_FOOD_USE);
            applySnapshot(updated);
        }));
    }

    @Override public boolean onDragStart(PlantType type) {
        if (!canAct() || !controlsRole(MatchRole.PLANTS)) return false;
        int cost = snapshot.plantPrices().getOrDefault(type.name(), Integer.MAX_VALUE);
        if (snapshot.plantSun() < cost) {
            actionLabel.setColor(new Color(1f, .35f, .24f, 1f));
            actionLabel.setText("NOT ENOUGH PLANT SUN");
            return false;
        }
        clearToolSelection();
        selectedRole = MatchRole.PLANTS;
        selectedUnit = type.name();
        game.getAudioManager().play(AudioCue.PLANT_SELECT);
        createDragGhost(PlantIconCatalog.assetPath(type));
        return true;
    }

    @Override public void onDragMove(PlantType type, float stageX, float stageY) {
        moveDragGhost(stageX, stageY);
    }

    @Override public void onDragEnd(PlantType type, float stageX, float stageY) {
        finishDrag(type.name(), stageX, stageY);
    }

    @Override public void select(ZombieType type) {
        if (!canAct() || !controlsRole(MatchRole.ZOMBIES)) return;
        clearToolSelection();
        selectedRole = MatchRole.ZOMBIES;
        selectedUnit = type.name();
        game.getAudioManager().play(AudioCue.PLANT_SELECT);
        actionLabel.setText("SELECTED " + readable(type.name()) + " - CHOOSE A TILE");
        syncRoleSeedBank();
    }

    @Override public boolean dragStart(ZombieType type) {
        if (!canAct() || !controlsRole(MatchRole.ZOMBIES)) return false;
        clearToolSelection();
        selectedRole = MatchRole.ZOMBIES;
        selectedUnit = type.name();
        game.getAudioManager().play(AudioCue.PLANT_SELECT);
        createDragGhost(zombieIconAsset(type));
        return true;
    }

    @Override public void dragMove(ZombieType type, float stageX, float stageY) {
        moveDragGhost(stageX, stageY);
    }

    @Override public void dragEnd(ZombieType type, float stageX, float stageY) {
        finishDrag(type.name(), stageX, stageY);
    }

    private boolean canAct() {
        return !finished && snapshot != null && "RUNNING".equals(snapshot.status());
    }

    private void handleCouchKeyboard() {
        if (!couchMode || !canAct() || couchZombieTypes.isEmpty()) return;

        for (int index = 0; index < Math.min(9, couchZombieTypes.size()); index++) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.NUM_1 + index)) {
                couchZombieTypeIndex = index;
                selectedRole = MatchRole.ZOMBIES;
                selectedUnit = couchZombieTypes.get(index);
                clearToolSelection();
                game.getAudioManager().play(AudioCue.PLANT_SELECT);
            }
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.UP)) {
            couchZombieRow = Math.max(0, couchZombieRow - 1);
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.DOWN)) {
            couchZombieRow = Math.min(BattlefieldLayout.ROWS - 1, couchZombieRow + 1);
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.LEFT)) {
            couchZombieColumn = Math.max(
                    snapshot.redLineColumn(), couchZombieColumn - 1);
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.RIGHT)) {
            couchZombieColumn = Math.min(
                    BattlefieldLayout.COLUMNS - 1, couchZombieColumn + 1);
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.SPACE)) {
            clearToolSelection();
            selectedRole = MatchRole.ZOMBIES;
            selectedUnit = couchZombieTypes.get(couchZombieTypeIndex);
            Rectangle cell = layout.cellBounds(couchZombieRow, couchZombieColumn);
            handleBoardClick(
                    cell.x + cell.width * .5f,
                    cell.y + cell.height * .5f
            );
        }
        updateCouchZombieSelection();
    }

    private void updateCouchZombieSelection() {
        if (!couchMode || couchZombieTypes.isEmpty()) return;
        String type = couchZombieTypes.get(couchZombieTypeIndex);
        int price = snapshot.zombiePrices().getOrDefault(type, 0);
        if (couchZombieSelectionLabel != null) {
            couchZombieSelectionLabel.setText((couchZombieTypeIndex + 1) + ": "
                    + readable(type) + "  " + price
                    + "\nROW " + (couchZombieRow + 1)
                    + "  COLUMN " + (couchZombieColumn + 1));
        }
        if (couchZombieCursor != null) {
            Rectangle cell = layout.cellBounds(couchZombieRow, couchZombieColumn);
            couchZombieCursor.setBounds(cell.x + 3f, cell.y + 3f,
                    cell.width - 6f, cell.height - 6f);
        }
    }

    private boolean controlsRole(MatchRole role) {
        return couchMode || assignment.role() == role;
    }

    private MatchRole actingRole() {
        return selectedRole == null ? assignment.role() : selectedRole;
    }

    private CompletableFuture<MatchSnapshot> submitUnit(
            MatchRole role,
            String unitToken,
            int column,
            int row
    ) {
        if (!couchMode) {
            return role == MatchRole.PLANTS
                    ? network.placePlant(assignment.matchId(), unitToken, column, row)
                    : network.placeZombie(assignment.matchId(), unitToken, column, row);
        }
        try {
            if (role == MatchRole.PLANTS) {
                couchMatch.placePlant(COUCH_PLANT_PLAYER, unitToken, column, row);
            } else {
                couchMatch.placeZombie(COUCH_ZOMBIE_PLAYER, unitToken, column, row);
            }
            return CompletableFuture.completedFuture(couchMatch.snapshot());
        } catch (MatchRuleException exception) {
            return CompletableFuture.failedFuture(exception);
        }
    }

    private CompletableFuture<MatchSnapshot> submitToolAction(
            ToolMode mode,
            int column,
            int row
    ) {
        if (!couchMode) {
            return mode == ToolMode.SHOVEL
                    ? network.shovelPlant(assignment.matchId(), column, row)
                    : network.usePlantFood(assignment.matchId(), column, row);
        }
        try {
            if (mode == ToolMode.SHOVEL) {
                couchMatch.shovelPlant(COUCH_PLANT_PLAYER, column, row);
            } else {
                couchMatch.usePlantFood(COUCH_PLANT_PLAYER, column, row);
            }
            return CompletableFuture.completedFuture(couchMatch.snapshot());
        } catch (MatchRuleException exception) {
            return CompletableFuture.failedFuture(exception);
        }
    }

    private void createDragGhost(String asset) {
        removeDragGhost();
        dragGhost = image(asset, Color.WHITE);
        dragGhost.setTouchable(Touchable.disabled);
        dragGhost.setColor(1f, 1f, 1f, .82f);
        dragGhost.setSize(100f, 100f);
        stage.addActor(dragGhost);
    }

    private void moveDragGhost(float stageX, float stageY) {
        if (dragGhost != null) dragGhost.setPosition(stageX - 50f, stageY - 50f);
    }

    private void finishDrag(String type, float stageX, float stageY) {
        selectedUnit = type;
        int[] cell = layout.screenToCell(stageX, stageY);
        if (cell[0] < 0) {
            actionLabel.setColor(new Color(1f, .35f, .24f, 1f));
            actionLabel.setText("DROP ON THE LAWN");
            removeDragGhost();
            hidePlacementTargetHover();
            return;
        }
        removeDragGhost();
        handleBoardClick(stageX, stageY);
    }

    private void removeDragGhost() {
        if (dragGhost != null) dragGhost.remove();
        dragGhost = null;
    }

    private PlantType parsePlant(String token) {
        try { return PlantType.fromCanonicalName(token); }
        catch (IllegalArgumentException ignored) { return null; }
    }

    private ZombieType parseZombie(String token) {
        return token == null ? null : ZombieType.fromToken(token);
    }

    private String zombieIconAsset(ZombieType type) {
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
        return "ui/collection/zombies/" + file + ".png";
    }

    private void attachListeners() {
        stateListener = network.onState(value -> post(() -> {
            if (assignment.matchId().equals(value.matchId())) applySnapshot(value);
        }));
        endedListener = network.onEnded(value -> post(() -> {
            if (assignment.matchId().equals(value.matchId())) applySnapshot(value);
        }));
        reactionListener = network.onReaction(value -> post(() -> {
            if (assignment.matchId().equals(value.matchId())) showReaction(value);
        }));
    }

    private void showReaction(MatchReaction value) {
        if (reactionPopup != null) reactionPopup.remove();
        reactionPopup = new Group();
        reactionPopup.setBounds(892f, 438f, 356f, 210f);
        reactionPopup.setOrigin(178f, 105f);
        reactionPopup.setScale(.78f);
        reactionPopup.setTouchable(Touchable.disabled);

        Image background = new Image(
                skin.getDrawable("image_ui_dialog_asset_inner_bkgd_10"));
        background.setColor(.08f, .13f, .22f, .98f);
        background.setBounds(0f, 0f, 356f, 210f);
        reactionPopup.addActor(background);
        addReactionPopupBar(0f, 205f, 356f, 5f, GOLD);
        addReactionPopupBar(0f, 0f, 356f, 5f, GOLD);

        String categoryText = "STICKER".equals(value.reaction().getCategory())
                ? "BONUS STICKER" : value.reaction().getCategory();
        Label category = new Label(categoryText, skin);
        category.setColor("STICKER".equals(value.reaction().getCategory())
                ? ZOMBIE_PURPLE : PLANT_GREEN);
        category.setAlignment(Align.center);
        category.setFontScale(.76f);
        category.setBounds(18f, 160f, 320f, 20f);
        reactionPopup.addActor(category);

        Label sender = new Label(value.senderUsername(), skin, "medium_outline");
        sender.setColor(GOLD);
        sender.setAlignment(Align.center);
        sender.setBounds(18f, 181f, 320f, 24f);
        reactionPopup.addActor(sender);

        if (!"TEXT".equals(value.reaction().getCategory())) {
            Image graphic = new Image(reactionTexture(value.reaction()));
            graphic.setScaling(Scaling.fit);
            graphic.setBounds(108f, 16f, 140f, 140f);
            graphic.setOrigin(70f, 70f);
            if ("STICKER".equals(value.reaction().getCategory())) {
                animateSticker(graphic, value.reaction());
            } else {
                animateEmoji(graphic);
            }
            reactionPopup.addActor(graphic);
        } else {
            Label text = new Label(value.reaction().getDisplayText(), skin,
                    "medium_outline");
            text.setColor(Color.WHITE);
            text.setAlignment(Align.center);
            text.setWrap(true);
            text.setBounds(28f, 46f, 300f, 108f);
            reactionPopup.addActor(text);
        }

        float visibleSeconds = "STICKER".equals(value.reaction().getCategory())
                ? 3.8f : 3f;
        reactionPopup.getColor().a = 0f;
        reactionPopup.addAction(Actions.sequence(
                Actions.parallel(
                        Actions.fadeIn(.16f),
                        Actions.scaleTo(1f, 1f, .22f)),
                Actions.delay(visibleSeconds),
                Actions.parallel(
                        Actions.fadeOut(.30f),
                        Actions.scaleTo(.86f, .86f, .30f)),
                Actions.removeActor()));
        stage.addActor(reactionPopup);
    }

    private void addReactionPopupBar(
            float x, float y, float width, float height, Color color
    ) {
        Image bar = new Image(whiteTexture);
        bar.setColor(color);
        bar.setBounds(x, y, width, height);
        bar.setTouchable(Touchable.disabled);
        reactionPopup.addActor(bar);
    }

    private void animateSticker(Image graphic, ReactionType reaction) {
        if (reaction == ReactionType.SUNFLOWER_WAVE) {
            graphic.addAction(Actions.forever(Actions.sequence(
                    Actions.parallel(
                            Actions.rotateBy(12f, .18f),
                            Actions.moveBy(0f, 4f, .18f)),
                    Actions.parallel(
                            Actions.rotateBy(-24f, .36f),
                            Actions.moveBy(0f, -8f, .36f)),
                    Actions.parallel(
                            Actions.rotateBy(12f, .18f),
                            Actions.moveBy(0f, 4f, .18f)))));
        } else if (reaction == ReactionType.ZOMBIE_DANCE) {
            graphic.addAction(Actions.forever(Actions.sequence(
                    Actions.parallel(
                            Actions.moveBy(14f, 4f, .15f),
                            Actions.rotateBy(6f, .15f)),
                    Actions.parallel(
                            Actions.moveBy(-28f, -8f, .30f),
                            Actions.rotateBy(-12f, .30f)),
                    Actions.parallel(
                            Actions.moveBy(14f, 4f, .15f),
                            Actions.rotateBy(6f, .15f)))));
        } else {
            graphic.addAction(Actions.forever(Actions.sequence(
                    Actions.parallel(
                            Actions.scaleTo(1.16f, 1.16f, .20f),
                            Actions.rotateBy(7f, .20f)),
                    Actions.parallel(
                            Actions.scaleTo(.92f, .92f, .24f),
                            Actions.rotateBy(-14f, .24f)),
                    Actions.parallel(
                            Actions.scaleTo(1f, 1f, .16f),
                            Actions.rotateBy(7f, .16f)))));
        }
    }

    private void animateEmoji(Image graphic) {
        graphic.addAction(Actions.forever(Actions.sequence(
                Actions.scaleTo(1.06f, 1.06f, .32f),
                Actions.scaleTo(.98f, .98f, .32f),
                Actions.scaleTo(1f, 1f, .12f))));
    }

    private Texture reactionTexture(ReactionType reaction) {
        Texture existing = reactionTextures.get(reaction);
        if (existing != null) return existing;
        Texture authored = loadTexture(reactionAsset(reaction));
        if (authored != null) {
            reactionTextures.put(reaction, authored);
            return authored;
        }
        Pixmap pixmap = new Pixmap(72, 72, Pixmap.Format.RGBA8888);
        pixmap.setColor(0f, 0f, 0f, 0f);
        pixmap.fill();
        if (reaction == ReactionType.SUNFLOWER_WAVE) {
            pixmap.setColor(1f, .78f, .08f, 1f);
            for (int angle = 0; angle < 360; angle += 45) {
                double radians = Math.toRadians(angle);
                pixmap.fillCircle(36 + (int) (Math.cos(radians) * 24),
                        36 + (int) (Math.sin(radians) * 24), 12);
            }
            pixmap.setColor(.42f, .20f, .05f, 1f);
            pixmap.fillCircle(36, 36, 22);
            pixmap.setColor(Color.WHITE);
            pixmap.fillCircle(29, 31, 3);
            pixmap.fillCircle(43, 31, 3);
            pixmap.drawLine(27, 45, 36, 50);
            pixmap.drawLine(36, 50, 46, 44);
        } else if (reaction == ReactionType.ZOMBIE_DANCE) {
            pixmap.setColor(.38f, .72f, .32f, 1f);
            pixmap.fillCircle(36, 31, 27);
            pixmap.fillRectangle(16, 30, 40, 25);
            pixmap.setColor(.90f, .96f, .65f, 1f);
            pixmap.fillCircle(27, 30, 6);
            pixmap.fillCircle(46, 27, 7);
            pixmap.setColor(.12f, .08f, .14f, 1f);
            pixmap.fillCircle(28, 30, 2);
            pixmap.fillCircle(47, 27, 2);
            pixmap.drawLine(27, 47, 47, 43);
        } else if (reaction == ReactionType.BRAIN_PARTY) {
            drawBrain(pixmap);
            pixmap.setColor(1f, .82f, .08f, 1f);
            pixmap.fillTriangle(18, 18, 26, 4, 32, 18);
            pixmap.fillTriangle(28, 18, 37, 2, 44, 18);
            pixmap.fillTriangle(41, 18, 51, 5, 56, 20);
            pixmap.fillRectangle(18, 16, 38, 6);
        } else if (reaction == ReactionType.BRAIN) {
            drawBrain(pixmap);
        } else {
            pixmap.setColor(reaction == ReactionType.ANGRY
                    ? new Color(1f, .24f, .16f, 1f)
                    : new Color(1f, .82f, .08f, 1f));
            pixmap.fillCircle(36, 36, 31);
            pixmap.setColor(Color.BLACK);
            pixmap.fillCircle(25, 29, 4);
            pixmap.fillCircle(47, 29, 4);
            if (reaction == ReactionType.ANGRY) {
                pixmap.drawLine(18, 20, 30, 25);
                pixmap.drawLine(54, 20, 42, 25);
                pixmap.drawLine(24, 51, 36, 44);
                pixmap.drawLine(36, 44, 48, 51);
            } else {
                pixmap.drawLine(22, 44, 30, 51);
                pixmap.drawLine(30, 51, 42, 51);
                pixmap.drawLine(42, 51, 50, 44);
            }
        }
        Texture texture = new Texture(pixmap);
        pixmap.dispose();
        reactionTextures.put(reaction, texture);
        generatedTextures.add(texture);
        return texture;
    }

    private String reactionAsset(ReactionType reaction) {
        return REACTION_ROOT + switch (reaction) {
            case SMILE -> "emoji_happy.png";
            case ANGRY -> "emoji_angry.png";
            case BRAIN -> "emoji_brain.png";
            case SUNFLOWER_WAVE -> "sticker_sunflower_wave.png";
            case ZOMBIE_DANCE -> "sticker_zombie_dance.png";
            case BRAIN_PARTY -> "sticker_brain_party.png";
            default -> "emoji_happy.png";
        };
    }

    private void drawBrain(Pixmap pixmap) {
        pixmap.setColor(1f, .42f, .68f, 1f);
        pixmap.fillCircle(27, 36, 22);
        pixmap.fillCircle(45, 36, 22);
        pixmap.fillCircle(36, 47, 21);
        pixmap.setColor(.55f, .08f, .35f, 1f);
        pixmap.drawLine(36, 20, 36, 56);
        pixmap.drawLine(20, 32, 31, 37);
        pixmap.drawLine(52, 32, 41, 37);
        pixmap.drawLine(20, 48, 31, 42);
        pixmap.drawLine(52, 48, 41, 42);
    }

    private void applySnapshot(MatchSnapshot value) {
        if (value == null || !assignment.matchId().equals(value.matchId())) return;
        snapshot = value;
        snapshotReceivedNanos = System.nanoTime();
        if (!paletteBuilt) rebuildPalette();
        timeLabel.setText("TIME  " + value.remainingSeconds() + "s");
        if (couchMode) {
            sunLabel.setText("P " + value.plantSun() + "   Z " + value.zombieSun());
        } else {
            int sun = assignment.role() == MatchRole.PLANTS
                    ? value.plantSun() : value.zombieSun();
            sunLabel.setText(Integer.toString(sun));
        }
        syncRoleSeedBank();
        refreshToolHud();
        long eaten = value.brains().stream().filter(MatchSnapshot.BrainState::eaten).count();
        brainLabel.setText("BRAINS  " + eaten + "/" + value.brains().size());
        statusLabel.setText(switch (value.status()) {
            case "WAITING" -> "WAITING FOR THE OTHER PLAYER";
            case "RUNNING" -> "MATCH RUNNING";
            case "FINISHED" -> outcomeText(value);
            default -> value.status();
        });
        if ("RUNNING".equals(value.status()) && !matchReadyAnnounced) {
            matchReadyAnnounced = true;
            actionLabel.setColor(GOLD);
            actionLabel.setText(couchMode
                    ? "PLANTS: MOUSE     ZOMBIES: KEYBOARD OR RIGHT BANK"
                    : assignment.role() == MatchRole.PLANTS
                    ? "SELECT A PLANT OR TOOL"
                    : "SELECT A ZOMBIE");
        }
        syncBrains(value);
        syncZombieAudio(value);
        var visualWorld = renderWorld.apply(value);
        // Plants remain server-authoritative, but their client presentation uses
        // the real PvZ PAMs (idle/attack/Plant Food/damage clips) at Adventure scale.
        // If a PAM is unavailable, PamEnvironmentActor falls back to the seed-bank art.
        syncNetworkPlants(value);
        if (zombieActors != null) {
            clearImages(fallbackZombieActors);
            zombieActors.sync(visualWorld);
        } else {
            syncFallbackZombies(value);
        }
        syncProjectiles(value);
        syncProjectileImpacts(value);
        updateCouchZombieSelection();
        if ("FINISHED".equals(value.status())) {
            finished = true;
            selectedUnit = null;
            clearToolSelection();
            if (couchMode) {
                actionLabel.setColor(GOLD);
                actionLabel.setText(value.winnerRole() == null
                        ? "MATCH COMPLETE"
                        : value.winnerRole() + " PLAYER WINS");
            } else {
                actionLabel.setColor(value.winnerRole() == assignment.role()
                        ? PLANT_GREEN : new Color(1f, .35f, .24f, 1f));
                actionLabel.setText(value.winnerRole() == assignment.role()
                        ? "YOU WON" : "YOU LOST");
            }
            showNetworkOutcome(value);
        }
    }

    private void syncBrains(MatchSnapshot value) {
        for (MatchSnapshot.BrainState state : value.brains()) {
            boolean wasEaten = renderedBrains.getOrDefault(state.row(), false);
            if (state.eaten()) {
                Actor actor = brainActors.remove(state.row());
                if (actor != null) {
                    spawnBrainEffect(actor.getX(), actor.getY(),
                            actor.getWidth(), actor.getHeight());
                    actor.addAction(Actions.sequence(
                            Actions.fadeOut(.18f), Actions.removeActor()));
                }
            } else if (!brainActors.containsKey(state.row())) {
                Actor actor = createBrainActor(state.row());
                brainActors.put(state.row(), actor);
                entityLayer.addActor(actor);
            }
            if (!wasEaten && state.eaten()) {
                actionLabel.setText("BRAIN EATEN IN LANE " + (state.row() + 1));
                game.getAudioManager().play(AudioCue.ZOMBIE_BITE);
            }
            renderedBrains.put(state.row(), state.eaten());
        }
    }

    private Actor createBrainActor(int row) {
        Rectangle first = layout.cellBounds(row, 0);

        // POWER_BRAIN_PROJECTILE.PAM also contains a large glow layer; using the
        // whole PAM made the objective read like a glowing orb. Pull the actual
        // pink brain image out of the same official PvZ atlas instead.
        if (pamTextures != null) {
            try {
                var region = pamTextures.region(BRAIN_IMAGE_ID);
                if (region != null && region.getRegionWidth() > 0
                        && region.getRegionHeight() > 0) {
                    Image brain = new Image(region);
                    brain.setScaling(Scaling.fit);
                    float width = Math.min(58f, first.width * .68f);
                    float height = width * region.getRegionHeight()
                            / (float) region.getRegionWidth();
                    brain.setBounds(first.x - width * .90f,
                            first.y + (first.height - height) * .50f,
                            width, height);
                    brain.setTouchable(Touchable.disabled);
                    return brain;
                }
            } catch (RuntimeException exception) {
                Gdx.app.error("NetworkIZombieScreen",
                        "Could not resolve the brain atlas image", exception);
            }
        }

        // Last-resort fallback for reduced asset packs.
        Image fallback = new Image(reactionTexture(ReactionType.BRAIN));
        fallback.setScaling(Scaling.fit);
        fallback.setBounds(first.x - 48f,
                first.y + first.height * .22f, 46f, 46f);
        fallback.setTouchable(Touchable.disabled);
        return fallback;
    }

    private void spawnPlantFoodEffect(int row, int column) {
        if (pamPlayer == null || entityLayer == null || !pamAssetExists(PLANT_FOOD_FX_PAM)) {
            return;
        }
        Rectangle cell = layout.cellBounds(row, column);
        float width = cell.width * 1.28f;
        float height = cell.height * 1.42f;
        PamTransientEffectActor effect = new PamTransientEffectActor(
                pamPlayer, PLANT_FOOD_FX_PAM, "plantfood", .43f, 0f, 3f, 2.5f);
        effect.setBounds(
                cell.x + (cell.width - width) * .5f,
                cell.y + (cell.height - height) * .5f,
                width, height);
        entityLayer.addActor(effect);
        effect.toBack();
    }

    private void spawnBrainEffect(float x, float y, float width, float height) {
        if (pamPlayer == null || !pamAssetExists(BRAIN_EFFECT_PAM)) return;
        PamTransientEffectActor effect = new PamTransientEffectActor(
                pamPlayer, BRAIN_EFFECT_PAM, "use_action", .42f, 0f, 0f, .75f);
        effect.setBounds(x - width * .35f, y - height * .35f,
                width * 1.7f, height * 1.7f);
        effectLayer.addActor(effect);
    }

    private void syncProjectiles(MatchSnapshot value) {
        Set<Long> live = value.projectiles().stream()
                .map(MatchSnapshot.ProjectileState::id).collect(Collectors.toSet());

        for (Long id : new ArrayList<>(projectileMotions.keySet())) {
            if (!live.contains(id)) projectileMotions.remove(id);
        }

        if (pamPlayer == null || pamTextures == null) {
            clearProjectilePams();
            syncFallbackProjectiles(value);
            return;
        }
        clearImages(fallbackProjectileActors);
        for (Long id : new ArrayList<>(projectileActors.keySet())) {
            if (!live.contains(id)) projectileActors.remove(id).remove();
        }

        long now = System.nanoTime();
        for (MatchSnapshot.ProjectileState projectile : value.projectiles()) {
            ProjectileVisualActor actor = projectileActors.computeIfAbsent(
                    projectile.id(), ignored -> {
                ProjectileVisualActor created = new ProjectileVisualActor(pamPlayer, pamTextures);
                PlantType type = parsePlant(projectile.type());
                created.updateStyle(ProjectileAssetCatalog.forPlantType(type));
                created.setExternallyDriven(true);
                projectileLayer.addActor(created);
                return created;
            });
            ProjectileMotion motion = projectileMotions.computeIfAbsent(
                    projectile.id(), ignored -> new ProjectileMotion());
            motion.accept(projectile, value.tick(), now);
            positionProjectile(actor, motion.sample(now));
        }
    }

    /**
     * Server snapshots arrive at 10 Hz, while Scene2D normally renders much faster.
     * Interpolate each authoritative projectile step every frame so peas and lobbed
     * shots move continuously instead of jumping one network tick at a time.
     */
    private void updateProjectileInterpolation() {
        if (projectileMotions.isEmpty()) return;
        long now = System.nanoTime();
        for (Map.Entry<Long, ProjectileMotion> entry : projectileMotions.entrySet()) {
            ProjectileMotion.Sample sample = entry.getValue().sample(now);
            ProjectileVisualActor pamActor = projectileActors.get(entry.getKey());
            if (pamActor != null) {
                positionProjectile(pamActor, sample);
                continue;
            }
            Image fallback = fallbackProjectileActors.get(entry.getKey());
            if (fallback != null) positionFallbackProjectile(fallback, sample);
        }
    }

    private void positionProjectile(
            ProjectileVisualActor actor, ProjectileMotion.Sample sample
    ) {
        if (actor == null || sample == null) return;
        Rectangle board = layout.boardBounds();
        Rectangle rowCell = layout.cellBounds(sample.row(), 0);
        float x = board.x + sample.x() * layout.cellWidth();
        float y = rowCell.y + rowCell.height * .60f
                + sample.heightTiles() * rowCell.height;
        float size = layout.cellWidth() * actor.getProjectileSizeTiles()
                * Math.max(.5f, sample.scale());
        actor.setTarget(x, y, size);
    }

    private void positionFallbackProjectile(
            Image actor, ProjectileMotion.Sample sample
    ) {
        if (actor == null || sample == null) return;
        Rectangle board = layout.boardBounds();
        Rectangle rowCell = layout.cellBounds(sample.row(), 0);
        float x = board.x + sample.x() * layout.cellWidth();
        float y = rowCell.y + rowCell.height * .60f
                + sample.heightTiles() * rowCell.height;
        float size = 14f * Math.max(.5f, sample.scale());
        actor.setBounds(x - size * .5f, y - size * .5f, size, size);
    }

    /** Render server-confirmed splats so both clients see the hit on the same target. */
    private void syncProjectileImpacts(MatchSnapshot value) {
        Set<Long> live = value.impacts().stream()
                .map(MatchSnapshot.ImpactState::id).collect(Collectors.toSet());
        for (MatchSnapshot.ImpactState impact : value.impacts()) {
            if (!visibleProjectileImpactIds.add(impact.id())) continue;

            boolean targetDefeated = impact.targetZombieId() >= 0L
                    && value.zombies().stream().noneMatch(
                    zombie -> zombie.id() == impact.targetZombieId());
            game.getAudioManager().play(targetDefeated
                    ? AudioCue.ZOMBIE_DEFEAT : AudioCue.PROJECTILE_HIT);

            if (pamPlayer != null) {
                if (impact.blocked() && zombieActors != null && impact.targetZombieId() >= 0L) {
                    zombieActors.flashParasolBlock(impact.targetZombieId());
                }
                PlantType source = parsePlant(impact.type());
                ProjectileAssetCatalog.ImpactSpec spec =
                        ProjectileAssetCatalog.forNetworkImpact(
                                source, impact.plantFoodVisual(), impact.secondary());
                if (spec == null || !pamAssetExists(spec.pamPath())) continue;

                Rectangle board = layout.boardBounds();
                Rectangle rowCell = layout.cellBounds(impact.row(), 0);
                float centerX = board.x + (float) impact.x() * layout.cellWidth();
                float centerY = rowCell.y + rowCell.height * .58f;
                PamTransientEffectActor splat = new PamTransientEffectActor(
                        pamPlayer, spec.pamPath(), spec.clip(), spec.scale(),
                        0f, 0f, spec.durationSeconds());
                splat.setBounds(
                        centerX - layout.cellWidth() * .5f,
                        centerY - layout.cellHeight() * .5f,
                        layout.cellWidth(), layout.cellHeight());
                effectLayer.addActor(splat);
                splat.toFront();
            }
        }
        visibleProjectileImpactIds.retainAll(live);
    }

    /** Plays one restrained, authoritative groan when a zombie enters the match. */
    private void syncZombieAudio(MatchSnapshot value) {
        Set<Long> live = value.zombies().stream()
                .map(MatchSnapshot.ZombieState::id).collect(Collectors.toSet());
        if (!zombieAudioPrimed) {
            previousZombieIds.addAll(live);
            zombieAudioPrimed = true;
            return;
        }

        for (MatchSnapshot.ZombieState zombie : value.zombies()) {
            if (!previousZombieIds.contains(zombie.id())) {
                playZombieGroan(zombie.id());
                break;
            }
        }
        previousZombieIds.clear();
        previousZombieIds.addAll(live);
    }

    private void playZombieGroan(long zombieId) {
        long now = System.currentTimeMillis();
        if (lastZombieGroanAtMillis != Long.MIN_VALUE
                && now - lastZombieGroanAtMillis < 900L) {
            return;
        }
        lastZombieGroanAtMillis = now;
        AudioCue cue = switch ((int) Math.floorMod(zombieId, 3L)) {
            case 0 -> AudioCue.ZOMBIE_GROAN_1;
            case 1 -> AudioCue.ZOMBIE_GROAN_2;
            default -> AudioCue.ZOMBIE_GROAN_3;
        };
        game.getAudioManager().play(cue);
    }

    private void syncNetworkPlants(MatchSnapshot value) {
        Set<Long> live = value.plants().stream()
                .map(MatchSnapshot.PlantState::id).collect(Collectors.toSet());
        long now = System.nanoTime();

        for (Long id : new ArrayList<>(networkPlantActors.keySet())) {
            if (live.contains(id)) continue;
            PamEnvironmentActor actor = networkPlantActors.remove(id);
            if (actor != null) actor.remove();
            fallbackPlantAttackSequences.remove(id);
            fallbackPlantFoodSequences.remove(id);
            networkPlantAttackUntilNanos.remove(id);
            networkPlantFoodStartedNanos.remove(id);
            networkPlantCombinedHealth.remove(id);
            networkPlantDamageSequences.remove(id);
            networkPlantArmorHp.remove(id);
            networkPlantArmorDamageSequences.remove(id);
            networkPlantTransformed.remove(id);
            NutPlantFoodArmorActor armorActor = networkNutArmorActors.remove(id);
            if (armorActor != null) armorActor.remove();
        }

        for (MatchSnapshot.PlantState plant : value.plants()) {
            PlantType type = parsePlant(plant.type());
            if (type == null) continue;

            boolean createdNow = !networkPlantActors.containsKey(plant.id());
            PamEnvironmentActor actor = networkPlantActors.get(plant.id());
            if (actor == null) {
                String rest = networkPlantRestingClip(type, plant);
                String pamPath = PlantAnimationCatalog.resolveExistingPamPath(type, pamRoot);
                actor = new PamEnvironmentActor(
                        pamPlayer, pamPath, rest,
                        NETWORK_PLANT_PAM_SCALE, 0f, 0f);
                String fallbackPath = PlantIconCatalog.assetPath(type);
                actor.setFallbackTexture(fallbackPath == null ? null : loadTexture(fallbackPath));
                String fallbackIdle = PlantAnimationCatalog.fallbackIdleAssetPath(type);
                if (fallbackIdle != null) actor.setFallbackAnimation(loadTexture(fallbackIdle), 4);
                String fallbackAction = PlantAnimationCatalog.fallbackActionAssetPath(type);
                if (fallbackAction != null) actor.setFallbackActionAnimation(loadTexture(fallbackAction), 4);
                actor.setIdleClips(PlantAnimationCatalog.idleClipSequence(type));
                if (rest.equals(PlantAnimationCatalog.clipName(
                        type, PlantAnimationState.IDLE))) {
                    actor.resumeIdleCycle();
                }
                actor.setTouchable(Touchable.disabled);
                plantLayer.addActor(actor);
                networkPlantActors.put(plant.id(), actor);
                fallbackPlantAttackSequences.put(plant.id(), plant.attackSequence());
                fallbackPlantFoodSequences.put(plant.id(), plant.plantFoodSequence());
                networkPlantCombinedHealth.put(
                        plant.id(), Math.max(0, plant.hp()) + Math.max(0, plant.armorHp()));
                networkPlantDamageSequences.put(plant.id(), 0);
                networkPlantArmorHp.put(plant.id(), Math.max(0, plant.armorHp()));
                networkPlantArmorDamageSequences.put(plant.id(), 0);
                actor.setDamageSequence(0);
                actor.setPlantFoodSequence(safeVisualSequence(plant.plantFoodSequence()));
            }

            Rectangle cell = layout.cellBounds(plant.row(), plant.column());
            float boundsWidth = cell.width * NETWORK_PLANT_FALLBACK_BOUNDS_SCALE;
            float boundsHeight = cell.height * NETWORK_PLANT_FALLBACK_BOUNDS_SCALE;
            actor.setBounds(
                    cell.x + (cell.width - boundsWidth) * .5f,
                    cell.y + (cell.height - boundsHeight) * .5f,
                    boundsWidth,
                    boundsHeight);

            boolean previousTransformed = networkPlantTransformed.getOrDefault(
                    plant.id(), plant.transformed());
            if (!createdNow && plant.transformed() && !previousTransformed) {
                spawnWizardTransformEffect(plant.row(), plant.column());
            }
            networkPlantTransformed.put(plant.id(), plant.transformed());

            if (plant.transformed()) {
                actor.setColor(new Color(.66f, .46f, .80f, .72f));
            } else {
                // Nut Plant Food armor is a separate authored atlas symbol in the
                // real game, not a tint on the plant body. Keep the body untouched
                // and render that metal shell through NutPlantFoodArmorActor below.
                actor.setColor(Color.WHITE);
            }

            int combinedHealth = Math.max(0, plant.hp()) + Math.max(0, plant.armorHp());
            int previousCombinedHealth = networkPlantCombinedHealth.getOrDefault(
                    plant.id(), combinedHealth);
            if (!createdNow && combinedHealth < previousCombinedHealth) {
                int damageSequence = networkPlantDamageSequences.getOrDefault(
                        plant.id(), 0) + 1;
                networkPlantDamageSequences.put(plant.id(), damageSequence);
                actor.setDamageSequence(damageSequence);
                game.getAudioManager().play(AudioCue.ZOMBIE_BITE);
            }
            networkPlantCombinedHealth.put(plant.id(), combinedHealth);

            int currentArmorHp = Math.max(0, plant.armorHp());
            int previousArmorHp = networkPlantArmorHp.getOrDefault(
                    plant.id(), currentArmorHp);
            if (!createdNow && currentArmorHp < previousArmorHp && previousArmorHp > 0) {
                int armorDamageSequence = networkPlantArmorDamageSequences.getOrDefault(
                        plant.id(), 0) + 1;
                networkPlantArmorDamageSequences.put(plant.id(), armorDamageSequence);
            }
            networkPlantArmorHp.put(plant.id(), currentArmorHp);
            syncNetworkNutPlantFoodArmor(plant, type);

            long previousAttack = fallbackPlantAttackSequences.getOrDefault(
                    plant.id(), plant.attackSequence());
            long previousFood = fallbackPlantFoodSequences.getOrDefault(
                    plant.id(), plant.plantFoodSequence());

            if (!createdNow && plant.plantFoodSequence() > previousFood) {
                spawnPlantFoodEffect(plant.row(), plant.column());
                actor.clearActions();
                actor.setPlantFoodSequence(safeVisualSequence(plant.plantFoodSequence()));
                // Keep this map only as a local fallback for old snapshots. New
                // snapshots carry the authoritative activation tick.
                networkPlantFoodStartedNanos.put(plant.id(), now);
                double elapsed = networkPlantFoodElapsedSeconds(value, plant, now);
                PlantFoodAnimationCatalog.Position position =
                        PlantFoodAnimationCatalog.positionAt(type, elapsed);
                if (position != null) {
                    actor.restartClipAt(position.step().clip(),
                            (float) position.secondsIntoStep());
                }
            }

            boolean showingPlantFood = false;
            double elapsedSeconds = networkPlantFoodElapsedSeconds(value, plant, now);
            PlantFoodAnimationCatalog.Position foodPosition =
                    PlantFoodAnimationCatalog.positionAt(type, elapsedSeconds);
            if (foodPosition != null && plant.plantFoodSequence() > 0L) {
                actor.setClip(foodPosition.step().clip());
                showingPlantFood = true;
            } else if (networkPlantFoodStartedNanos.containsKey(plant.id())) {
                networkPlantFoodStartedNanos.remove(plant.id());
            }

            if (!showingPlantFood) {
                if (!createdNow && plant.attackSequence() > previousAttack) {
                    actor.restartClip(PlantAnimationCatalog.attackClipName(type));
                    double seconds = Math.max(.12,
                            ProjectileAssetCatalog.attackWindowSeconds(type));
                    networkPlantAttackUntilNanos.put(
                            plant.id(), now + (long) (seconds * 1_000_000_000L));
                }

                long attackUntil = networkPlantAttackUntilNanos.getOrDefault(plant.id(), 0L);
                if (now >= attackUntil) {
                    networkPlantAttackUntilNanos.remove(plant.id());
                    String rest = networkPlantRestingClip(type, plant);
                    String idle = PlantAnimationCatalog.clipName(type, PlantAnimationState.IDLE);
                    if (rest.equals(idle)) {
                        actor.resumeIdleCycle();
                    } else {
                        actor.setClip(rest);
                    }
                }
            }

            fallbackPlantAttackSequences.put(plant.id(), plant.attackSequence());
            fallbackPlantFoodSequences.put(plant.id(), plant.plantFoodSequence());
        }
    }

    /**
     * Wall-nut/Tall-nut Plant Food armor is stored as hidden symbols in the PAM
     * atlas. The normal GameplayScreen extracts those exact atlas regions into a
     * persistent overlay; network mode must do the same because simply switching
     * the plant PAM to a plantfood clip does not draw the metal shell.
     */
    private void syncNetworkNutPlantFoodArmor(
            MatchSnapshot.PlantState plant, PlantType type
    ) {
        boolean supportedNut = type == PlantType.WALL_NUT || type == PlantType.TALL_NUT;
        if (!supportedNut || plant.armorHp() <= 0 || plant.maxArmorHp() <= 0
                || pamRoot == null || plantArmorLayer == null) {
            NutPlantFoodArmorActor old = networkNutArmorActors.remove(plant.id());
            if (old != null) old.remove();
            return;
        }

        NutPlantFoodArmorActor overlay = networkNutArmorActors.get(plant.id());
        if (overlay == null) {
            overlay = createNetworkNutPlantFoodArmorActor(type);
            if (overlay == null) return;
            networkNutArmorActors.put(plant.id(), overlay);
            plantArmorLayer.addActor(overlay);
        }

        Rectangle cell = layout.cellBounds(plant.row(), plant.column());
        overlay.setBounds(cell.x, cell.y, cell.width, cell.height);
        overlay.setArmorFraction(plant.armorHp() / (double) Math.max(1, plant.maxArmorHp()));
        overlay.setDamageSequence(networkPlantArmorDamageSequences.getOrDefault(plant.id(), 0));
    }

    private NutPlantFoodArmorActor createNetworkNutPlantFoodArmorActor(PlantType type) {
        if (type == PlantType.WALL_NUT) {
            Texture atlas = loadPamAtlasTexture(WALL_NUT_ATLAS);
            if (atlas == null) return null;
            return new NutPlantFoodArmorActor(
                    armorFrame(atlas, 1, 123, 77, 89, 137.80f, 102.25f, 120f, 139f),
                    armorFrame(atlas, 125, 270, 77, 64, 137.90f, 140.50f, 120f, 100f),
                    armorFrame(atlas, 155, 420, 71, 33, 143.70f, 190.75f, 110f, 51f),
                    NETWORK_PLANT_PAM_SCALE);
        }
        if (type == PlantType.TALL_NUT) {
            Texture atlas = loadPamAtlasTexture(TALL_NUT_ATLAS);
            if (atlas == null) return null;
            return new NutPlantFoodArmorActor(
                    armorFrame(atlas, 104, 1, 89, 101, 127.00f, 36.95f, 138f, 157f),
                    armorFrame(atlas, 104, 104, 88, 90, 127.00f, 52.80f, 137f, 141f),
                    armorFrame(atlas, 1, 281, 89, 79, 127.05f, 71.00f, 138f, 123f),
                    NETWORK_PLANT_PAM_SCALE);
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
        if (pamRoot == null || fileName == null) return null;
        String cacheKey = "__pam_atlas__/" + fileName;
        Texture cached = textures.get(cacheKey);
        if (cached != null) return cached;
        FileHandle atlasFile = pamRoot.child("ATLASES").child(fileName);
        if (!atlasFile.exists()) {
            Gdx.app.error("NetworkIZombieScreen",
                    "Missing Plant Food armor atlas: " + atlasFile.path());
            return null;
        }
        Texture texture = new Texture(atlasFile);
        texture.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        textures.put(cacheKey, texture);
        return texture;
    }

    private void spawnWizardTransformEffect(int row, int column) {
        if (pamPlayer == null) return;
        Rectangle cell = layout.cellBounds(row, column);
        float size = Math.max(cell.width, cell.height) * 1.55f;
        float x = cell.x + cell.width * .5f - size * .5f;
        float y = cell.y + cell.height * .5f - size * .5f;

        if (pamAssetExists(WIZARD_LIGHTNING_PAM)) {
            PamTransientEffectActor bolt = new PamTransientEffectActor(
                    pamPlayer, WIZARD_LIGHTNING_PAM, "animation", .46f,
                    0f, 0f, .50f);
            bolt.setBounds(x, y, size, size);
            effectLayer.addActor(bolt);
            bolt.toFront();
        }
        if (pamAssetExists(WIZARD_SHEEPENING_PAM)) {
            PamTransientEffectActor sheepening = new PamTransientEffectActor(
                    pamPlayer, WIZARD_SHEEPENING_PAM, "animation", .46f,
                    0f, 0f, 1.70f);
            sheepening.setBounds(x, y, size, size);
            effectLayer.addActor(sheepening);
            sheepening.toFront();
        }
    }

    private double networkPlantFoodElapsedSeconds(
            MatchSnapshot value, MatchSnapshot.PlantState plant, long nowNanos
    ) {
        if (plant.plantFoodActivatedTick() >= 0L) {
            double serverSeconds = Math.max(0L, value.tick() - plant.plantFoodActivatedTick())
                    * NETWORK_TICK_SECONDS;
            // Continue the authoritative timeline smoothly between the latest
            // 10 Hz snapshot and this render frame, but never extrapolate more
            // than one network interval.
            double localSeconds = Math.max(0L, nowNanos - snapshotReceivedNanos)
                    / 1_000_000_000.0;
            return serverSeconds + Math.min(.11, localSeconds);
        }
        Long localStart = networkPlantFoodStartedNanos.get(plant.id());
        return localStart == null ? Double.POSITIVE_INFINITY
                : Math.max(0L, nowNanos - localStart) / 1_000_000_000.0;
    }

    private static String networkPlantRestingClip(
            PlantType type, MatchSnapshot.PlantState plant
    ) {
        double hpRatio = plant.maxHp() <= 0
                ? 0.0 : plant.hp() / (double) plant.maxHp();
        String damage = PlantAnimationCatalog.damageStageClip(type, hpRatio);
        return damage == null
                ? PlantAnimationCatalog.clipName(type, PlantAnimationState.IDLE)
                : damage;
    }

    private static int safeVisualSequence(long sequence) {
        if (sequence <= 0L) return 0;
        return sequence >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sequence;
    }

    private void syncFallbackZombies(MatchSnapshot value) {
        Set<Long> live = value.zombies().stream()
                .map(MatchSnapshot.ZombieState::id).collect(Collectors.toSet());
        removeMissingImages(fallbackZombieActors, live);
        Rectangle board = layout.boardBounds();
        for (MatchSnapshot.ZombieState zombie : value.zombies()) {
            Image actor = fallbackZombieActors.computeIfAbsent(zombie.id(), ignored -> {
                Image created = image(zombieAsset(zombie.type()), ZOMBIE_PURPLE);
                created.setTouchable(Touchable.disabled);
                zombieLayer.addActor(created);
                return created;
            });
            Rectangle rowCell = layout.cellBounds(zombie.row(), 0);
            float centerX = board.x + (float) zombie.x() * layout.cellWidth();
            actor.setBounds(centerX - layout.cellWidth() * .52f,
                    rowCell.y - rowCell.height * .02f,
                    layout.cellWidth() * 1.05f, rowCell.height * 1.05f);
        }
    }

    private void syncFallbackProjectiles(MatchSnapshot value) {
        Set<Long> live = value.projectiles().stream()
                .map(MatchSnapshot.ProjectileState::id).collect(Collectors.toSet());
        removeMissingImages(fallbackProjectileActors, live);
        long now = System.nanoTime();
        for (MatchSnapshot.ProjectileState projectile : value.projectiles()) {
            Image actor = fallbackProjectileActors.computeIfAbsent(
                    projectile.id(), ignored -> {
                Image created = new Image(whiteTexture);
                created.setColor(projectile.type().contains("SNOW") ? Color.CYAN : GOLD);
                created.setTouchable(Touchable.disabled);
                projectileLayer.addActor(created);
                return created;
            });
            ProjectileMotion motion = projectileMotions.computeIfAbsent(
                    projectile.id(), ignored -> new ProjectileMotion());
            motion.accept(projectile, value.tick(), now);
            positionFallbackProjectile(actor, motion.sample(now));
        }
    }

    private static void removeMissingImages(Map<Long, Image> actors, Set<Long> live) {
        for (Long id : new ArrayList<>(actors.keySet())) {
            if (!live.contains(id)) actors.remove(id).remove();
        }
    }

    private static void clearImages(Map<Long, Image> actors) {
        for (Image actor : actors.values()) actor.remove();
        actors.clear();
    }

    private void clearProjectilePams() {
        for (ProjectileVisualActor actor : projectileActors.values()) actor.remove();
        projectileActors.clear();
    }

    private String outcomeText(MatchSnapshot value) {
        if (value.winnerRole() == null) return "MATCH FINISHED";
        if (couchMode) return value.winnerRole() + " PLAYER WINS";
        return value.winnerRole() == assignment.role()
                ? "VICTORY - " + value.winnerRole() + " WON"
                : "DEFEAT - " + value.winnerRole() + " WON";
    }

    private void exitMatch() {
        if (couchMode) {
            game.setScreen(new TravelLogScreen(game, app, TravelLogPage.MINIGAME));
            dispose();
            return;
        }
        if (!finished) {
            network.leave(assignment.matchId()).exceptionally(ignored -> null);
        }
        Store.setActiveNetworkMatch(null);
        detachListeners();
        Store.setCurrentMenu(model.enums.MenuName.NETWORK);
        game.setScreen(new NetworkScreen(game, app));
        dispose();
    }

    private Label label(
            String text, Color color, float x, float y, float width, float height
    ) {
        Label label = new Label(text, skin, "medium_outline");
        label.setColor(color);
        label.setAlignment(Align.center);
        label.setBounds(x, y, width, height);
        label.setTouchable(Touchable.disabled);
        return label;
    }

    private Image image(String path, Color fallbackColor) {
        Texture texture = loadTexture(path);
        Image image = texture == null ? new Image(whiteTexture) : new Image(texture);
        image.setScaling(Scaling.fit);
        if (texture == null) image.setColor(fallbackColor);
        return image;
    }

    private Texture loadTexture(String path) {
        if (path == null) return null;
        if (textures.containsKey(path)) return textures.get(path);
        try {
            Texture texture = TextureQuality.load(path);
            textures.put(path, texture);
            return texture;
        } catch (RuntimeException exception) {
            textures.put(path, null);
            return null;
        }
    }

    private String zombieAsset(String token) {
        ZombieType type;
        try {
            type = ZombieType.valueOf(token);
        } catch (IllegalArgumentException exception) {
            return null;
        }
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
        return "ui/collection/zombies/" + file + ".png";
    }

    private Color roleColor() {
        if (couchMode) return GOLD;
        return assignment.role() == MatchRole.PLANTS ? PLANT_GREEN : ZOMBIE_PURPLE;
    }

    private Group fullScreenGroup() {
        Group group = new Group();
        group.setSize(WIDTH, HEIGHT);
        return group;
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

    private boolean pamAssetExists(String path) {
        return pamRoot != null && path != null
                && (pamRoot.child(path).exists()
                || pamRoot.child("IMAGES").child(path).exists());
    }

    private void initializePam() {
        try {
            FileHandle assets = Gdx.files.internal("pvz-asset-browser/pvz-assets");
            if (!assets.exists()) assets = Gdx.files.local("pvz-asset-browser/pvz-assets");
            if (!assets.exists()) assets = Gdx.files.internal("pvz-assets");
            if (!assets.exists()) assets = Gdx.files.local("pvz-assets");
            if (!assets.exists()) return;
            pamRoot = assets;
            pamTextures = new TextureBank(PamAssetQuality.bestResolution(assets), assets);
            pamPlayer = new PamPlayer(pamTextures, assets);
        } catch (RuntimeException exception) {
            pamRoot = null;
            pamTextures = null;
            pamPlayer = null;
            Gdx.app.error("NetworkIZombieScreen", "Could not initialize PAM assets", exception);
        }
    }

    private void post(Runnable runnable) {
        Gdx.app.postRunnable(() -> {
            if (!disposed) runnable.run();
        });
    }

    private static String message(Throwable failure) {
        Throwable cause = failure;
        while ((cause instanceof CompletionException
                || cause instanceof java.util.concurrent.ExecutionException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause.getMessage() == null ? "Network request failed." : cause.getMessage();
    }

    private static String readable(String token) {
        return token == null ? "" : token.replace('_', ' ');
    }

    private static final class ProjectileMotion {
        private boolean initialized;
        private int row;
        private float anchorX;
        private float anchorHeight;
        private float anchorScale = 1f;
        private float velocityX;
        private float velocityHeight;
        private float correctionX;
        private float correctionHeight;
        private float correctionScale;
        private long anchorNanos;

        private void accept(
                MatchSnapshot.ProjectileState state, long serverTick, long nowNanos
        ) {
            Sample visibleBeforePacket = initialized ? sample(nowNanos) : null;
            row = state.row();
            anchorX = (float) state.x();
            anchorHeight = (float) state.heightTiles();
            anchorScale = (float) state.scale();
            velocityX = (float) state.velocityXTilesPerSecond();
            velocityHeight = (float) state.velocityHeightTilesPerSecond();
            anchorNanos = nowNanos;

            if (visibleBeforePacket == null) {
                correctionX = 0f;
                correctionHeight = 0f;
                correctionScale = 0f;
                initialized = true;
                return;
            }

            // Keep the actor exactly where the previous render frame left it, then
            // bleed the network correction away very quickly. Meanwhile velocity
            // hints from the authoritative server keep the projectile moving between
            // 10 Hz packets instead of pausing at each received coordinate.
            correctionX = visibleBeforePacket.x() - anchorX;
            correctionHeight = visibleBeforePacket.heightTiles() - anchorHeight;
            correctionScale = visibleBeforePacket.scale() - anchorScale;
            initialized = true;
        }

        private Sample sample(long nowNanos) {
            if (!initialized) return null;
            float elapsed = Math.max(0f,
                    (nowNanos - anchorNanos) / 1_000_000_000f);
            float predictionTime = Math.min(
                    PROJECTILE_PREDICTION_HORIZON_SECONDS, elapsed);
            float correctionAlpha = PROJECTILE_CORRECTION_SECONDS <= 0f ? 1f
                    : Math.min(1f, elapsed / PROJECTILE_CORRECTION_SECONDS);
            float correctionWeight = 1f - correctionAlpha;
            return new Sample(
                    row,
                    anchorX + velocityX * predictionTime
                            + correctionX * correctionWeight,
                    anchorHeight + velocityHeight * predictionTime
                            + correctionHeight * correctionWeight,
                    Math.max(.35f, anchorScale
                            + correctionScale * correctionWeight));
        }

        private record Sample(int row, float x, float heightTiles, float scale) { }
    }

    private record PlacementValidation(boolean valid, String message) { }

    private enum ToolMode { NONE, SHOVEL, PLANT_FOOD }

    private void detachListeners() {
        if (couchMode || network == null) return;
        if (stateListener != null) {
            network.removeStateListener(stateListener);
            stateListener = null;
        }
        if (endedListener != null) {
            network.removeEndedListener(endedListener);
            endedListener = null;
        }
        if (reactionListener != null) {
            network.removeReactionListener(reactionListener);
            reactionListener = null;
        }
    }

    @Override
    public void render(float delta) {
        if (Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) {
            exitMatch();
            return;
        }
        if (couchMode) {
            handleCouchKeyboard();
            if (!finished) {
                couchTickAccumulator += Math.min(delta, .25f);
                boolean advanced = false;
                while (couchTickAccumulator >= NETWORK_TICK_SECONDS
                        && !couchMatch.isFinished()) {
                    couchTickAccumulator -= NETWORK_TICK_SECONDS;
                    couchMatch.advanceOneTick();
                    advanced = true;
                }
                if (advanced) applySnapshot(couchMatch.snapshot());
            }
        }
        Gdx.gl.glClearColor(0f, 0f, 0f, 1f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);

        // libPVZ loads PAM texture atlases asynchronously.  Adventure gameplay
        // pumps this queue every frame; the online I-Zombie screen did not.
        // As a result the plant PAM actors existed and advanced normally, but
        // their atlas textures never became renderable and the plants appeared
        // completely invisible.  Keep the texture bank moving before Scene2D
        // asks any PAM actor to draw.
        if (pamTextures != null) {
            pamTextures.update();
        }

        updateProjectileInterpolation();
        updatePlacementTargetHover();
        updateToolTargetHover();
        updateToolCursor();
        stage.act(delta);
        stage.draw();
    }

    @Override
    public void resize(int width, int height) {
        stage.getViewport().update(width, height, true);
    }

    @Override public void pause() { }
    @Override public void resume() { }
    @Override public void hide() { detachListeners(); }

    @Override
    public void dispose() {
        if (disposed) return;
        disposed = true;
        detachListeners();
        if (stage != null) stage.dispose();
        for (Texture texture : textures.values()) if (texture != null) texture.dispose();
        for (Texture texture : generatedTextures) texture.dispose();
        textures.clear();
        generatedTextures.clear();
        visibleProjectileImpactIds.clear();
        previousZombieIds.clear();
    }
}
