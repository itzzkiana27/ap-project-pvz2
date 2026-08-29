package screen.gameplay;

import com.badlogic.gdx.Gdx;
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
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Scaling;
import com.badlogic.gdx.utils.viewport.FitViewport;
import controller.App;
import model.enums.PlantType;
import model.enums.ZombieType;
import model.utility.TravelLogPage;
import network.protocol.match.MatchSnapshot;
import network.protocol.matchmaking.MatchRole;
import pvz.skin.PvzSkin;
import screen.PvzGame;
import screen.TextureQuality;
import screen.TravelLogScreen;
import server.match.MatchRuleException;
import server.match.NetworkIZombieMatch;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Same-device two-player I, Zombie: mouse plants versus keyboard zombies. */
public final class CouchIZombieScreen implements Screen {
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
    private final Map<Long, Image> plantActors = new HashMap<>();
    private final Map<Long, Image> zombieActors = new HashMap<>();
    private final Map<Long, Image> projectileActors = new HashMap<>();
    private final Map<Integer, Image> brainActors = new HashMap<>();

    private Stage stage;
    private Skin skin;
    private BattlefieldLayout layout;
    private Texture whiteTexture;
    private NetworkIZombieMatch match;
    private MatchSnapshot snapshot;
    private Group entityLayer;
    private Image zombieCursor;
    private Table plantPalette;
    private Label timeLabel;
    private Label plantSunLabel;
    private Label zombieSunLabel;
    private Label zombieSelectionLabel;
    private Label statusLabel;
    private Label actionLabel;
    private String selectedPlant;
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
        whiteTexture = makeWhiteTexture();
        match = new NetworkIZombieMatch(
                "couch-level-" + level, PLANT_PLAYER, ZOMBIE_PLAYER, level);
        match.join(PLANT_PLAYER);
        snapshot = match.join(ZOMBIE_PLAYER);
        zombieTypes = new ArrayList<>(snapshot.zombiePrices().keySet());
        zombieColumn = Math.max(snapshot.redLineColumn(), 8);
        buildScene();
        rebuildPlantPalette();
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

        Group boardInput = fullScreenGroup();
        boardInput.setTouchable(Touchable.enabled);
        boardInput.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                placePlant(x, y);
            }
        });
        stage.addActor(boardInput);
        stage.addActor(buildHud());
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
        hud.addActor(label("MOUSE: PLANTS", PLANT_GREEN,
                330f, 650f, 250f, 28f));
        hud.addActor(label("KEYBOARD: ZOMBIES", ZOMBIE_PURPLE,
                700f, 650f, 300f, 28f));
        timeLabel = label("TIME 120s", Color.WHITE, 1090f, 682f, 160f, 28f);
        plantSunLabel = label("PLANT SUN 500", GOLD, 15f, 650f, 280f, 28f);
        zombieSunLabel = label("ZOMBIE SUN 300", ZOMBIE_PURPLE,
                940f, 615f, 300f, 28f);
        statusLabel = label("BOTH PLAYERS READY", Color.WHITE,
                390f, 35f, 500f, 28f);
        actionLabel = label("MOUSE SELECTS PLANTS - KEYBOARD SELECTS ZOMBIES",
                GOLD, 300f, 5f, 700f, 28f);
        hud.addActor(timeLabel);
        hud.addActor(plantSunLabel);
        hud.addActor(zombieSunLabel);
        hud.addActor(statusLabel);
        hud.addActor(actionLabel);

        plantPalette = new Table();
        plantPalette.setBounds(8f, 130f, 300f, 500f);
        plantPalette.top().left().pad(8f);
        hud.addActor(plantPalette);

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

    private void rebuildPlantPalette() {
        plantPalette.clearChildren();
        Label heading = new Label("PLANT PLAYER - MOUSE", skin, "medium_outline");
        heading.setColor(PLANT_GREEN);
        plantPalette.add(heading).width(280f).height(38f).row();
        for (Map.Entry<String, Integer> entry : snapshot.plantPrices().entrySet()) {
            String type = entry.getKey();
            TextButton button = new TextButton(
                    readable(type) + "  " + entry.getValue(), skin, "green");
            button.addListener(new ChangeListener() {
                @Override
                public void changed(ChangeEvent event, Actor actor) {
                    if (finished) return;
                    selectedPlant = type;
                    actionLabel.setText("PLANT SELECTED: " + readable(type));
                }
            });
            plantPalette.add(button).width(280f).height(45f).padBottom(4f).row();
        }
    }

    private void placePlant(float x, float y) {
        if (finished || selectedPlant == null) return;
        int[] cell = layout.screenToCell(x, y);
        if (cell[0] < 0) return;
        try {
            String message = match.placePlant(
                    PLANT_PLAYER, selectedPlant, cell[1], cell[0]);
            actionLabel.setText(message.toUpperCase(Locale.ROOT));
            applySnapshot(match.snapshot());
        } catch (MatchRuleException exception) {
            actionLabel.setText(exception.getMessage().toUpperCase(Locale.ROOT));
        }
    }

    private void handleKeyboard() {
        if (finished || zombieTypes.isEmpty()) return;
        for (int index = 0; index < Math.min(9, zombieTypes.size()); index++) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.NUM_1 + index)) {
                zombieTypeIndex = index;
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
            try {
                String message = match.placeZombie(
                        ZOMBIE_PLAYER, type, zombieColumn, zombieRow);
                actionLabel.setText(message.toUpperCase(Locale.ROOT));
                applySnapshot(match.snapshot());
            } catch (MatchRuleException exception) {
                actionLabel.setText(exception.getMessage().toUpperCase(Locale.ROOT));
            }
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
    }

    private void applySnapshot(MatchSnapshot value) {
        snapshot = value;
        timeLabel.setText("TIME " + value.remainingSeconds() + "s");
        plantSunLabel.setText("PLANT SUN " + value.plantSun());
        zombieSunLabel.setText("ZOMBIE SUN " + value.zombieSun());
        syncBrains(value);
        syncPlants(value);
        syncZombies(value);
        syncProjectiles(value);
        updateZombieSelection();
        if ("FINISHED".equals(value.status())) {
            finished = true;
            MatchRole winner = value.winnerRole();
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
            if (!liveRows.contains(row)) brainActors.remove(row).remove();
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

    private void syncPlants(MatchSnapshot value) {
        Set<Long> live = value.plants().stream()
                .map(MatchSnapshot.PlantState::id).collect(Collectors.toSet());
        removeMissing(plantActors, live);
        for (MatchSnapshot.PlantState plant : value.plants()) {
            Image actor = plantActors.computeIfAbsent(plant.id(), ignored -> {
                Image created = image(plantAsset(plant.type()), PLANT_GREEN);
                created.setTouchable(Touchable.disabled);
                entityLayer.addActor(created);
                return created;
            });
            Rectangle cell = layout.cellBounds(plant.row(), plant.column());
            actor.setBounds(cell.x + cell.width * .08f, cell.y + cell.height * .04f,
                    cell.width * .84f, cell.height * .92f);
        }
    }

    private void syncZombies(MatchSnapshot value) {
        Set<Long> live = value.zombies().stream()
                .map(MatchSnapshot.ZombieState::id).collect(Collectors.toSet());
        removeMissing(zombieActors, live);
        Rectangle board = layout.boardBounds();
        for (MatchSnapshot.ZombieState zombie : value.zombies()) {
            Image actor = zombieActors.computeIfAbsent(zombie.id(), ignored -> {
                Image created = image(zombieAsset(zombie.type()), ZOMBIE_PURPLE);
                created.setTouchable(Touchable.disabled);
                entityLayer.addActor(created);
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
        removeMissing(projectileActors, live);
        Rectangle board = layout.boardBounds();
        for (MatchSnapshot.ProjectileState projectile : value.projectiles()) {
            Image actor = projectileActors.computeIfAbsent(projectile.id(), ignored -> {
                Image created = new Image(whiteTexture);
                created.setColor(projectile.type().contains("SNOW") ? Color.CYAN : GOLD);
                entityLayer.addActor(created);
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

    private String plantAsset(String token) {
        try {
            return PlantIconCatalog.assetPath(PlantType.valueOf(token));
        } catch (IllegalArgumentException exception) {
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
