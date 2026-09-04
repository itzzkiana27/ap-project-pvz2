package screen.gameplay;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Touchable;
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
import model.enums.PlantType;
import model.enums.ZombieType;
import model.inGame.plant.PlantDefinition;
import model.inGame.plant.PlantRegistry;
import model.utility.TravelLogPage;
import network.protocol.match.MatchSnapshot;
import network.protocol.matchmaking.MatchRole;
import pvz.skin.PvzSkin;
import pvz.libpvz.pam.PamPlayer;
import pvz.libpvz.textures.TextureBank;
import screen.PamAssetQuality;
import screen.PvzGame;
import screen.Phase2WalletHud;
import screen.TextureQuality;
import screen.TravelLogScreen;
import server.match.MatchRuleException;
import server.match.NetworkIZombieMatch;
import service.audio.AudioCue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Same-device two-player I, Zombie using the Adventure battlefield presentation. */
public final class CouchIZombieScreen implements Screen,
        BattlefieldSeedBank.SeedDragHandler, BattlefieldZombieSeedBank.Handler {
    private static final float WIDTH = 1280f;
    private static final float HEIGHT = 720f;
    private static final float TICK_SECONDS = 1f / NetworkIZombieMatch.TICKS_PER_SECOND;
    private static final String PLANT_PLAYER = "COUCH_MOUSE_PLANTS";
    private static final String ZOMBIE_PLAYER = "COUCH_KEYBOARD_ZOMBIES";
    private static final Color GOLD = new Color(1f, .80f, .10f, 1f);
    private static final Color PLANT_GREEN = new Color(.35f, 1f, .42f, 1f);
    private static final Color ZOMBIE_PURPLE = new Color(.82f, .43f, 1f, 1f);

    private final PvzGame game;
    private final App app;
    private final int level;
    private final Map<String, Texture> textures = new LinkedHashMap<>();
    private final List<Texture> generatedTextures = new ArrayList<>();
    private final Map<Long, Image> fallbackZombieActors = new HashMap<>();
    private final Map<Long, Image> fallbackProjectileActors = new HashMap<>();
    private final Map<Long, ProjectileVisualActor> projectileActors = new HashMap<>();
    private final Map<Integer, Image> brainActors = new HashMap<>();

    private Stage stage;
    private Skin skin;
    private BattlefieldLayout layout;
    private Texture whiteTexture;
    private FileHandle pamRoot;
    private TextureBank pamTextures;
    private PamPlayer pamPlayer;
    private NetworkMatchRenderWorld renderWorld;
    private SimulationPlantActorManager adventurePlantActors;
    private SimulationZombieActorManager adventureZombieActors;
    private NetworkIZombieMatch match;
    private MatchSnapshot snapshot;
    private Group entityLayer;
    private Group plantLayer;
    private Group zombieLayer;
    private Group projectileLayer;
    private Group effectLayer;
    private BattlefieldSeedBank plantSeedBank;
    private BattlefieldZombieSeedBank zombieSeedBank;
    private Image dragGhost;
    private Image zombieCursor;
    private Label timeLabel;
    private Label plantSunLabel;
    private Label zombieSunLabel;
    private Label zombieSelectionLabel;
    private Label statusLabel;
    private Label actionLabel;
    private String selectedPlant;
    private String selectedZombie;
    private ToolMode toolMode = ToolMode.NONE;
    private List<String> zombieTypes = List.of();
    private int zombieTypeIndex;
    private int zombieRow = 2;
    private int zombieColumn = 8;
    private float tickAccumulator;
    private boolean finished;
    private boolean disposed;

    public CouchIZombieScreen(PvzGame game, App app, int level) {
        if (game == null || app == null || level < 1 || level > 3) {
            throw new IllegalArgumentException("Couch I, Zombie requires a level from 1 to 3.");
        }
        this.game = game;
        this.app = app;
        this.level = level;
    }

    @Override
    public void show() {
        stage = new Stage(new FitViewport(WIDTH, HEIGHT));
        skin = PvzSkin.get();
        layout = new BattlefieldLayout(BattlefieldTheme.DARK_AGES, WIDTH, HEIGHT);
        initializePam();
        renderWorld = new NetworkMatchRenderWorld();
        whiteTexture = makeWhiteTexture();
        match = new NetworkIZombieMatch(
                "couch-level-" + level, PLANT_PLAYER, ZOMBIE_PLAYER, level);
        match.join(PLANT_PLAYER);
        snapshot = match.join(ZOMBIE_PLAYER);
        zombieTypes = new ArrayList<>(snapshot.zombiePrices().keySet());
        zombieColumn = Math.max(snapshot.redLineColumn(), 8);
        buildScene();
        buildAdventureSeedBanks();
        applySnapshot(snapshot);
        Gdx.input.setInputProcessor(stage);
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
        zombieLayer = fullScreenGroup();
        projectileLayer = fullScreenGroup();
        effectLayer = fullScreenGroup();
        plantLayer.setTouchable(Touchable.disabled);
        zombieLayer.setTouchable(Touchable.disabled);
        projectileLayer.setTouchable(Touchable.disabled);
        effectLayer.setTouchable(Touchable.disabled);
        stage.addActor(plantLayer);
        stage.addActor(zombieLayer);
        stage.addActor(projectileLayer);
        stage.addActor(effectLayer);
        if (pamPlayer != null) {
            adventurePlantActors = new SimulationPlantActorManager(
                    plantLayer, effectLayer, layout, pamPlayer, pamTextures, pamRoot,
                    ignored -> null, false);
            adventureZombieActors = new SimulationZombieActorManager(
                    zombieLayer, layout, pamPlayer);
        }

        Group boardInput = fullScreenGroup();
        boardInput.setTouchable(Touchable.enabled);
        boardInput.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                handleBoardClick(x, y);
            }
        });
        stage.addActor(boardInput);
        stage.addActor(buildHud());
        Phase2WalletHud.addFullBottomRight(stage, app.getGameController(), skin);
    }

    private Group buildGrid() {
        Group grid = fullScreenGroup();
        grid.setTouchable(Touchable.disabled);
        int redLine = snapshot.redLineColumn();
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

        zombieCursor = new Image(whiteTexture);
        zombieCursor.setColor(1f, .25f, 1f, .30f);
        zombieCursor.setTouchable(Touchable.disabled);
        grid.addActor(zombieCursor);
        return grid;
    }

    private Group buildHud() {
        Group hud = fullScreenGroup();
        hud.setTouchable(Touchable.childrenOnly);
        hud.addActor(label("I, ZOMBIE - COUCH PLAY - LEVEL " + level,
                Color.WHITE, 350f, 682f, 580f, 28f));
        hud.addActor(label("LEFT BANK: PLANTS", PLANT_GREEN,
                330f, 650f, 250f, 28f));
        hud.addActor(label("RIGHT BANK / KEYBOARD: ZOMBIES", ZOMBIE_PURPLE,
                700f, 650f, 300f, 28f));
        timeLabel = label("TIME 120s", Color.WHITE, 1090f, 682f, 160f, 28f);
        plantSunLabel = label("PLANT SUN 500", GOLD, 15f, 650f, 280f, 28f);
        zombieSunLabel = label("ZOMBIE SUN 300", ZOMBIE_PURPLE,
                940f, 615f, 300f, 28f);
        statusLabel = label("BOTH PLAYERS READY", Color.WHITE,
                390f, 35f, 500f, 28f);
        actionLabel = label("DRAG PLANTS OR ZOMBIES ONTO THE ADVENTURE BOARD",
                GOLD, 300f, 5f, 700f, 28f);
        hud.addActor(timeLabel);
        hud.addActor(plantSunLabel);
        hud.addActor(zombieSunLabel);
        hud.addActor(statusLabel);
        hud.addActor(actionLabel);

        Table keyboard = new Table();
        keyboard.setBackground(skin.getDrawable("image_ui_dialog_asset_inner_bkgd_10"));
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
        zombieSelectionLabel = new Label("", skin, "medium_outline");
        zombieSelectionLabel.setColor(GOLD);
        zombieSelectionLabel.setAlignment(Align.center);
        zombieSelectionLabel.setWrap(true);
        keyboard.add(zombieSelectionLabel).width(300f).height(62f);
        hud.addActor(keyboard);

        ImageButton shovel = new ImageButton(new TextureRegionDrawable(
                loadTexture("ui/gameplay/hud/shovel_button.png")));
        shovel.setBounds(1035f, 592f, 58f, 58f);
        shovel.addListener(toolListener(ToolMode.SHOVEL));
        hud.addActor(shovel);
        ImageButton food = new ImageButton(new TextureRegionDrawable(
                loadTexture("ui/gameplay/hud/plantfood_filled.png")));
        food.setBounds(1100f, 592f, 58f, 58f);
        food.addListener(toolListener(ToolMode.PLANT_FOOD));
        hud.addActor(food);

        TextButton leave = new TextButton("LEAVE", skin, "purple");
        leave.setBounds(1110f, 14f, 145f, 44f);
        leave.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                exitCouchPlay();
            }
        });
        hud.addActor(leave);
        return hud;
    }

    private void handleBoardClick(float x, float y) {
        if (finished) return;
        int[] cell = layout.screenToCell(x, y);
        if (cell[0] < 0) return;
        if (toolMode != ToolMode.NONE) {
            applyPlantTool(cell[1], cell[0]);
            return;
        }
        if (selectedZombie != null) {
            placeZombie(selectedZombie, cell[1], cell[0]);
            return;
        }
        if (selectedPlant == null) {
            actionLabel.setText("DRAG A SEED PACKET OR SELECT A ZOMBIE FIRST");
            return;
        }
        try {
            String message = match.placePlant(
                    PLANT_PLAYER, selectedPlant, cell[1], cell[0]);
            actionLabel.setText(message.toUpperCase(Locale.ROOT));
            game.getAudioManager().play(AudioCue.PLANT_PLACE);
            applySnapshot(match.snapshot());
        } catch (MatchRuleException exception) {
            actionLabel.setText(exception.getMessage().toUpperCase(Locale.ROOT));
        }
    }

    private void placeZombie(String type, int column, int row) {
        try {
            String message = match.placeZombie(
                    ZOMBIE_PLAYER, type, column, row);
            actionLabel.setText(message.toUpperCase(Locale.ROOT));
            game.getAudioManager().play(AudioCue.PLANT_PLACE);
            applySnapshot(match.snapshot());
        } catch (MatchRuleException exception) {
            actionLabel.setText(exception.getMessage().toUpperCase(Locale.ROOT));
        }
    }

    private ChangeListener toolListener(ToolMode mode) {
        return new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                toolMode = toolMode == mode ? ToolMode.NONE : mode;
                selectedPlant = null;
                selectedZombie = null;
                actionLabel.setText(toolMode == ToolMode.NONE ? "TOOL CANCELLED"
                        : mode == ToolMode.SHOVEL
                        ? "SHOVEL SELECTED - CHOOSE A PLANT"
                        : "PLANT FOOD SELECTED (" + snapshot.plantFood()
                        + ") - CHOOSE A PLANT");
            }
        };
    }

    private void applyPlantTool(int column, int row) {
        try {
            ToolMode appliedTool = toolMode;
            String message = toolMode == ToolMode.SHOVEL
                    ? match.shovelPlant(PLANT_PLAYER, column, row)
                    : match.usePlantFood(PLANT_PLAYER, column, row);
            toolMode = ToolMode.NONE;
            actionLabel.setText(message.toUpperCase(Locale.ROOT));
            game.getAudioManager().play(appliedTool == ToolMode.SHOVEL
                    ? AudioCue.SHOVEL : AudioCue.PLANT_FOOD_USE);
            applySnapshot(match.snapshot());
        } catch (MatchRuleException exception) {
            actionLabel.setText(exception.getMessage().toUpperCase(Locale.ROOT));
        }
    }

    private void buildAdventureSeedBanks() {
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

        zombieSeedBank = new BattlefieldZombieSeedBank(
                whiteTexture, loadTexture("ui/collection/ready.png"),
                loadTexture("ui/collection/selected.png"), skin,
                type -> loadTexture(zombieAsset(type.name())), this);
        // BattlefieldZombieSeedBank defaults to Adventure's left-side bank.
        // Couch Play shows both rosters, so the zombie bank belongs at right.
        zombieSeedBank.actor().setPosition(1162f, 278f);
        stage.addActor(zombieSeedBank.actor());
        syncSeedBanks();
    }

    private void syncSeedBanks() {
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
            zombieSeedBank.sync(prices, snapshot.zombieSun(),
                    selectedZombie == null ? null : ZombieType.fromToken(selectedZombie));
        }
    }

    @Override
    public boolean onDragStart(PlantType type) {
        if (finished) return false;
        toolMode = ToolMode.NONE;
        selectedZombie = null;
        selectedPlant = type.name();
        createDragGhost(PlantIconCatalog.assetPath(type), PLANT_GREEN);
        return true;
    }

    @Override
    public void onDragMove(PlantType type, float stageX, float stageY) {
        moveDragGhost(stageX, stageY);
    }

    @Override
    public void onDragEnd(PlantType type, float stageX, float stageY) {
        finishDrag(type.name(), true, stageX, stageY);
    }

    @Override
    public void select(ZombieType type) {
        if (finished) return;
        toolMode = ToolMode.NONE;
        selectedPlant = null;
        selectedZombie = type.name();
        actionLabel.setText("SELECTED " + readable(type.name())
                + " - CHOOSE A TILE OR DRAG");
        syncSeedBanks();
    }

    @Override
    public boolean dragStart(ZombieType type) {
        if (finished) return false;
        select(type);
        createDragGhost(zombieAsset(type.name()), ZOMBIE_PURPLE);
        return true;
    }

    @Override
    public void dragMove(ZombieType type, float stageX, float stageY) {
        moveDragGhost(stageX, stageY);
    }

    @Override
    public void dragEnd(ZombieType type, float stageX, float stageY) {
        finishDrag(type.name(), false, stageX, stageY);
    }

    private void createDragGhost(String asset, Color fallback) {
        removeDragGhost();
        dragGhost = image(asset, fallback);
        dragGhost.setTouchable(Touchable.disabled);
        dragGhost.getColor().a = .75f;
        dragGhost.setSize(100f, 100f);
        stage.addActor(dragGhost);
    }

    private void moveDragGhost(float stageX, float stageY) {
        if (dragGhost != null) dragGhost.setPosition(stageX - 50f, stageY - 50f);
    }

    private void finishDrag(
            String type, boolean plant, float stageX, float stageY
    ) {
        removeDragGhost();
        int[] cell = layout.screenToCell(stageX, stageY);
        if (cell[0] < 0) return;
        if (plant) {
            selectedPlant = type;
            selectedZombie = null;
            handleBoardClick(stageX, stageY);
        } else {
            selectedPlant = null;
            selectedZombie = type;
            placeZombie(type, cell[1], cell[0]);
        }
    }

    private void removeDragGhost() {
        if (dragGhost != null) dragGhost.remove();
        dragGhost = null;
    }

    private PlantType parsePlant(String token) {
        try {
            return PlantType.fromCanonicalName(token);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private void handleKeyboard() {
        if (finished || zombieTypes.isEmpty()) return;
        for (int index = 0; index < Math.min(9, zombieTypes.size()); index++) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.NUM_1 + index)) {
                zombieTypeIndex = index;
                selectedZombie = zombieTypes.get(index);
                selectedPlant = null;
                toolMode = ToolMode.NONE;
            }
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.UP)) {
            zombieRow = Math.max(0, zombieRow - 1);
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.DOWN)) {
            zombieRow = Math.min(BattlefieldLayout.ROWS - 1, zombieRow + 1);
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.LEFT)) {
            zombieColumn = Math.max(snapshot.redLineColumn(), zombieColumn - 1);
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.RIGHT)) {
            zombieColumn = Math.min(BattlefieldLayout.COLUMNS - 1, zombieColumn + 1);
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.SPACE)) {
            String type = zombieTypes.get(zombieTypeIndex);
            selectedZombie = type;
            placeZombie(type, zombieColumn, zombieRow);
        }
        updateZombieSelection();
    }

    private void updateZombieSelection() {
        if (zombieTypes.isEmpty()) return;
        String type = zombieTypes.get(zombieTypeIndex);
        int price = snapshot.zombiePrices().getOrDefault(type, 0);
        zombieSelectionLabel.setText((zombieTypeIndex + 1) + ": "
                + readable(type) + "  " + price
                + "\nROW " + (zombieRow + 1)
                + "  COLUMN " + (zombieColumn + 1));
        Rectangle cell = layout.cellBounds(zombieRow, zombieColumn);
        zombieCursor.setBounds(cell.x + 3f, cell.y + 3f,
                cell.width - 6f, cell.height - 6f);
        syncSeedBanks();
    }

    private void applySnapshot(MatchSnapshot value) {
        snapshot = value;
        timeLabel.setText("TIME " + value.remainingSeconds() + "s");
        plantSunLabel.setText("PLANT SUN " + value.plantSun());
        zombieSunLabel.setText("ZOMBIE SUN " + value.zombieSun());
        syncBrains(value);
        var visualWorld = renderWorld.apply(value);
        if (adventurePlantActors != null) {
            adventurePlantActors.sync(visualWorld);
        }
        if (adventureZombieActors != null) {
            clearImages(fallbackZombieActors);
            adventureZombieActors.sync(visualWorld);
        } else {
            syncFallbackZombies(value);
        }
        syncProjectiles(value);
        syncSeedBanks();
        updateZombieSelection();
        if ("FINISHED".equals(value.status())) {
            boolean firstOutcome = !finished;
            finished = true;
            MatchRole winner = value.winnerRole();
            if (firstOutcome) {
                game.getAudioManager().play(AudioCue.WIN);
            }
            statusLabel.setText(winner == null
                    ? "MATCH FINISHED" : winner + " PLAYER WINS");
            actionLabel.setText("PRESS LEAVE TO RETURN");
        } else {
            statusLabel.setText("COUCH MATCH RUNNING - TICK " + value.tick());
        }
    }

    private void syncBrains(MatchSnapshot value) {
        Set<Integer> liveRows = value.brains().stream()
                .filter(brain -> !brain.eaten())
                .map(MatchSnapshot.BrainState::row)
                .collect(Collectors.toSet());
        for (Integer row : new ArrayList<>(brainActors.keySet())) {
            if (!liveRows.contains(row)) {
                brainActors.remove(row).remove();
                game.getAudioManager().play(AudioCue.ZOMBIE_BITE);
            }
        }
        for (Integer row : liveRows) {
            if (brainActors.containsKey(row)) continue;
            Rectangle cell = layout.cellBounds(row, 0);
            Image brain = new Image(whiteTexture);
            brain.setColor(1f, .16f, .34f, 1f);
            brain.setBounds(cell.x - 22f, cell.y + cell.height * .30f, 30f, 30f);
            brainActors.put(row, brain);
            entityLayer.addActor(brain);
        }
    }

    private void syncFallbackZombies(MatchSnapshot value) {
        Set<Long> live = value.zombies().stream()
                .map(MatchSnapshot.ZombieState::id).collect(Collectors.toSet());
        removeMissing(fallbackZombieActors, live);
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

    private void syncProjectiles(MatchSnapshot value) {
        Set<Long> live = value.projectiles().stream()
                .map(MatchSnapshot.ProjectileState::id).collect(Collectors.toSet());
        if (pamPlayer == null || pamTextures == null) {
            clearProjectilePams();
            syncFallbackProjectiles(value);
            return;
        }
        clearImages(fallbackProjectileActors);
        for (Long id : new ArrayList<>(projectileActors.keySet())) {
            if (!live.contains(id)) projectileActors.remove(id).remove();
        }
        Rectangle board = layout.boardBounds();
        for (MatchSnapshot.ProjectileState projectile : value.projectiles()) {
            ProjectileVisualActor actor = projectileActors.computeIfAbsent(
                    projectile.id(), ignored -> {
                ProjectileVisualActor created = new ProjectileVisualActor(
                        pamPlayer, pamTextures);
                created.updateStyle(ProjectileAssetCatalog.forPlantType(
                        parsePlant(projectile.type())));
                created.setExternallyDriven(true);
                projectileLayer.addActor(created);
                return created;
            });
            Rectangle rowCell = layout.cellBounds(projectile.row(), 0);
            float x = board.x + (float) projectile.x() * layout.cellWidth();
            float size = layout.cellWidth() * actor.getProjectileSizeTiles();
            actor.setTarget(x, rowCell.y + rowCell.height * .52f, size);
        }
    }

    private void syncFallbackProjectiles(MatchSnapshot value) {
        Set<Long> live = value.projectiles().stream()
                .map(MatchSnapshot.ProjectileState::id).collect(Collectors.toSet());
        removeMissing(fallbackProjectileActors, live);
        Rectangle board = layout.boardBounds();
        for (MatchSnapshot.ProjectileState projectile : value.projectiles()) {
            Image actor = fallbackProjectileActors.computeIfAbsent(
                    projectile.id(), ignored -> {
                Image created = new Image(whiteTexture);
                created.setColor(projectile.type().contains("SNOW")
                        ? Color.CYAN : GOLD);
                created.setTouchable(Touchable.disabled);
                projectileLayer.addActor(created);
                return created;
            });
            Rectangle rowCell = layout.cellBounds(projectile.row(), 0);
            float x = board.x + (float) projectile.x() * layout.cellWidth();
            actor.setBounds(x - 7f, rowCell.y + rowCell.height * .48f, 14f, 14f);
        }
    }

    private static <K> void removeMissing(Map<K, Image> actors, Set<K> live) {
        for (K id : new ArrayList<>(actors.keySet())) {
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
            Gdx.app.error("CouchIZombieScreen",
                    "Could not initialize Adventure PAM assets", exception);
        }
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

    private static String readable(String token) {
        return token == null ? "" : token.replace('_', ' ');
    }

    private enum ToolMode { NONE, SHOVEL, PLANT_FOOD }

    private void exitCouchPlay() {
        game.setScreen(new TravelLogScreen(game, app, TravelLogPage.MINIGAME));
        dispose();
    }

    @Override
    public void render(float delta) {
        if (Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) {
            exitCouchPlay();
            return;
        }
        handleKeyboard();
        if (!finished) {
            tickAccumulator += Math.min(delta, .25f);
            while (tickAccumulator >= TICK_SECONDS && !match.isFinished()) {
                tickAccumulator -= TICK_SECONDS;
                match.advanceOneTick();
            }
            applySnapshot(match.snapshot());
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
        if (disposed) return;
        disposed = true;
        if (stage != null) stage.dispose();
        for (Texture texture : textures.values()) if (texture != null) texture.dispose();
        for (Texture texture : generatedTextures) texture.dispose();
        textures.clear();
        generatedTextures.clear();
    }
}
