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
import model.utility.TravelLogPage;
import network.client.NetworkEventListener;
import network.client.NetworkMatchClient;
import network.protocol.match.MatchReaction;
import network.protocol.match.MatchSnapshot;
import network.protocol.match.ReactionType;
import network.protocol.matchmaking.MatchAssignment;
import network.protocol.matchmaking.MatchRole;
import pvz.skin.PvzSkin;
import screen.PvzGame;
import screen.TextureQuality;
import screen.TravelLogScreen;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.stream.Collectors;

/** Shared-state battlefield for the server-authoritative two-player duel. */
public final class NetworkIZombieScreen implements Screen {
    private static final float WIDTH = 1280f;
    private static final float HEIGHT = 720f;
    private static final Color GOLD = new Color(1f, .80f, .10f, 1f);
    private static final Color PLANT_GREEN = new Color(.35f, 1f, .42f, 1f);
    private static final Color ZOMBIE_PURPLE = new Color(.82f, .43f, 1f, 1f);

    private final PvzGame game;
    private final App app;
    private final MatchAssignment assignment;
    private final NetworkMatchClient network;
    private final Map<String, Texture> textures = new LinkedHashMap<>();
    private final Map<Long, Image> plantActors = new HashMap<>();
    private final Map<Long, Image> zombieActors = new HashMap<>();
    private final Map<Long, Image> projectileActors = new HashMap<>();
    private final Map<Integer, Image> brainActors = new HashMap<>();
    private final Map<ReactionType, Texture> reactionTextures = new HashMap<>();
    private final List<Texture> generatedTextures = new ArrayList<>();

    private Stage stage;
    private Skin skin;
    private BattlefieldLayout layout;
    private Texture whiteTexture;
    private Group entityLayer;
    private Group boardInput;
    private Table palette;
    private Label roleLabel;
    private Label timeLabel;
    private Label sunLabel;
    private Label brainLabel;
    private Label statusLabel;
    private Label actionLabel;
    private Group reactionPopup;
    private Table reactionMenu;
    private String selectedUnit;
    private MatchSnapshot snapshot;
    private boolean paletteBuilt;
    private boolean finished;
    private boolean disposed;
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
    }

    @Override
    public void show() {
        stage = new Stage(new FitViewport(WIDTH, HEIGHT));
        skin = PvzSkin.get();
        layout = new BattlefieldLayout(BattlefieldTheme.DARK_AGES, WIDTH, HEIGHT);
        whiteTexture = makeWhiteTexture();
        buildScene();
        attachListeners();
        Gdx.input.setInputProcessor(stage);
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

    private void buildScene() {
        Image background = image(BattlefieldTheme.DARK_AGES.backgroundAsset(), Color.WHITE);
        background.setScaling(Scaling.fill);
        background.setFillParent(true);
        stage.addActor(background);
        stage.addActor(buildGrid());

        entityLayer = fullScreenGroup();
        entityLayer.setTouchable(Touchable.disabled);
        stage.addActor(entityLayer);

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
        return grid;
    }

    private Group buildHud() {
        Group hud = fullScreenGroup();
        hud.setTouchable(Touchable.childrenOnly);

        Label title = label("I, ZOMBIE - ONLINE - LEVEL "
                + assignment.levelNumber(), Color.WHITE, 365f, 681f, 530f, 30f);
        hud.addActor(title);
        roleLabel = label("ROLE: " + assignment.role().name(), roleColor(),
                360f, 650f, 350f, 28f);
        hud.addActor(roleLabel);
        Label opponent = label("VS  " + assignment.opponentUsername(), GOLD,
                705f, 650f, 300f, 28f);
        hud.addActor(opponent);
        timeLabel = label("TIME  120s", Color.WHITE, 1080f, 681f, 160f, 28f);
        hud.addActor(timeLabel);
        sunLabel = label("SUN  --", GOLD, 20f, 650f, 270f, 30f);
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

        palette = new Table();
        palette.setBounds(8f, 145f, 300f, 485f);
        palette.top().left().pad(8f);
        hud.addActor(palette);
        hud.addActor(buildCommunicationControl());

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

    private Group buildCommunicationControl() {
        Group controls = fullScreenGroup();
        controls.setTouchable(Touchable.childrenOnly);

        reactionMenu = new Table();
        reactionMenu.setBackground(
                skin.getDrawable("image_ui_dialog_asset_inner_bkgd_10"));
        reactionMenu.setBounds(82f, 68f, 620f, 208f);
        reactionMenu.pad(8f);
        addReactionRow("TEXT", ReactionType.GOOD_GAME,
                ReactionType.WELL_PLAYED, ReactionType.WATCH_OUT);
        addReactionRow("EMOJI", ReactionType.SMILE,
                ReactionType.ANGRY, ReactionType.BRAIN);
        addReactionRow("STICKER", ReactionType.SUNFLOWER_WAVE,
                ReactionType.ZOMBIE_DANCE, ReactionType.BRAIN_PARTY);
        reactionMenu.setVisible(false);
        controls.addActor(reactionMenu);

        Texture iconTexture = communicationTexture();
        ImageButton toggle = new ImageButton(
                new TextureRegionDrawable(iconTexture));
        toggle.setBounds(16f, 68f, 58f, 58f);
        toggle.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                reactionMenu.setVisible(!reactionMenu.isVisible());
            }
        });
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
        String caption = "TEXT".equals(reaction.getCategory())
                ? reaction.getDisplayText() : reaction.name().replace('_', ' ');
        TextButton button = new TextButton(caption, skin, "purple");
        button.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                sendReaction(reaction);
            }
        });
        reactionMenu.add(button).width(164f).height(52f).pad(2f);
    }

    private Texture communicationTexture() {
        Pixmap pixmap = new Pixmap(64, 64, Pixmap.Format.RGBA8888);
        pixmap.setColor(.05f, .12f, .24f, 1f);
        pixmap.fillCircle(32, 32, 31);
        pixmap.setColor(1f, .84f, .12f, 1f);
        pixmap.fillRectangle(13, 15, 38, 29);
        pixmap.fillCircle(18, 20, 5);
        pixmap.fillCircle(46, 20, 5);
        pixmap.fillCircle(18, 39, 5);
        pixmap.fillCircle(46, 39, 5);
        pixmap.fillTriangle(19, 44, 29, 44, 19, 54);
        pixmap.setColor(.05f, .12f, .24f, 1f);
        pixmap.fillCircle(23, 29, 3);
        pixmap.fillCircle(32, 29, 3);
        pixmap.fillCircle(41, 29, 3);
        Texture texture = new Texture(pixmap);
        pixmap.dispose();
        generatedTextures.add(texture);
        return texture;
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

    private void rebuildPalette() {
        palette.clearChildren();
        Map<String, Integer> prices = assignment.role() == MatchRole.PLANTS
                ? snapshot.plantPrices() : snapshot.zombiePrices();
        Label heading = new Label(
                assignment.role() == MatchRole.PLANTS ? "PLANT DEFENSES" : "ZOMBIE ATTACKERS",
                skin, "medium_outline");
        heading.setColor(roleColor());
        palette.add(heading).width(280f).height(38f).row();
        for (Map.Entry<String, Integer> entry : prices.entrySet()) {
            String type = entry.getKey();
            TextButton button = new TextButton(
                    readable(type) + "  " + entry.getValue(), skin, "green");
            button.addListener(new ChangeListener() {
                @Override
                public void changed(ChangeEvent event, Actor actor) {
                    if (finished) return;
                    selectedUnit = type;
                    actionLabel.setText("SELECTED " + readable(type)
                            + " - CHOOSE A LEGAL TILE");
                }
            });
            palette.add(button).width(280f).height(46f).padBottom(5f).row();
        }
        paletteBuilt = true;
    }

    private void handleBoardClick(float x, float y) {
        if (finished || snapshot == null || !"RUNNING".equals(snapshot.status())) {
            return;
        }
        if (selectedUnit == null) {
            actionLabel.setText("SELECT A UNIT FIRST");
            return;
        }
        int[] cell = layout.screenToCell(x, y);
        if (cell[0] < 0) return;
        int row = cell[0];
        int column = cell[1];
        var request = assignment.role() == MatchRole.PLANTS
                ? network.placePlant(assignment.matchId(), selectedUnit, column, row)
                : network.placeZombie(assignment.matchId(), selectedUnit, column, row);
        request.whenComplete((updated, failure) -> post(() -> {
            if (failure != null) {
                actionLabel.setText(message(failure).toUpperCase(Locale.ROOT));
                actionLabel.setColor(new Color(1f, .35f, .24f, 1f));
            } else {
                actionLabel.setColor(GOLD);
                actionLabel.setText(readable(selectedUnit) + " DEPLOYED");
                applySnapshot(updated);
            }
        }));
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
        reactionPopup.setBounds(930f, 470f, 320f, 160f);
        reactionPopup.setTouchable(Touchable.disabled);

        Image background = new Image(whiteTexture);
        background.setColor(.03f, .08f, .14f, .94f);
        background.setBounds(0f, 0f, 320f, 160f);
        reactionPopup.addActor(background);

        Label sender = new Label(value.senderUsername(), skin, "medium_outline");
        sender.setColor(GOLD);
        sender.setAlignment(Align.center);
        sender.setBounds(12f, 124f, 296f, 28f);
        reactionPopup.addActor(sender);

        if (!"TEXT".equals(value.reaction().getCategory())) {
            Image graphic = new Image(reactionTexture(value.reaction()));
            graphic.setScaling(Scaling.fit);
            graphic.setBounds(115f, 18f, 90f, 100f);
            graphic.setOrigin(45f, 50f);
            if ("STICKER".equals(value.reaction().getCategory())) {
                animateSticker(graphic, value.reaction());
            }
            reactionPopup.addActor(graphic);
        } else {
            Label text = new Label(value.reaction().getDisplayText(), skin,
                    "medium_outline");
            text.setColor(Color.WHITE);
            text.setAlignment(Align.center);
            text.setWrap(true);
            text.setBounds(20f, 32f, 280f, 80f);
            reactionPopup.addActor(text);
        }
        reactionPopup.getColor().a = 0f;
        reactionPopup.addAction(Actions.sequence(
                Actions.fadeIn(.15f),
                Actions.delay(3f),
                Actions.fadeOut(.35f),
                Actions.removeActor()));
        stage.addActor(reactionPopup);
    }

    private void animateSticker(Image graphic, ReactionType reaction) {
        if (reaction == ReactionType.SUNFLOWER_WAVE) {
            graphic.addAction(Actions.forever(Actions.sequence(
                    Actions.rotateBy(14f, .18f),
                    Actions.rotateBy(-28f, .36f),
                    Actions.rotateBy(14f, .18f))));
        } else if (reaction == ReactionType.ZOMBIE_DANCE) {
            graphic.addAction(Actions.forever(Actions.sequence(
                    Actions.moveBy(12f, 0f, .16f),
                    Actions.moveBy(-24f, 0f, .32f),
                    Actions.moveBy(12f, 0f, .16f))));
        } else {
            graphic.addAction(Actions.forever(Actions.sequence(
                    Actions.scaleTo(1.18f, 1.18f, .22f),
                    Actions.scaleTo(.90f, .90f, .22f),
                    Actions.scaleTo(1f, 1f, .12f))));
        }
    }

    private Texture reactionTexture(ReactionType reaction) {
        Texture existing = reactionTextures.get(reaction);
        if (existing != null) return existing;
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
        if (!paletteBuilt) rebuildPalette();
        timeLabel.setText("TIME  " + value.remainingSeconds() + "s");
        int sun = assignment.role() == MatchRole.PLANTS
                ? value.plantSun() : value.zombieSun();
        sunLabel.setText("SUN  " + sun);
        long eaten = value.brains().stream().filter(MatchSnapshot.BrainState::eaten).count();
        brainLabel.setText("BRAINS  " + eaten + "/" + value.brains().size());
        statusLabel.setText(switch (value.status()) {
            case "WAITING" -> "WAITING FOR THE OTHER PLAYER";
            case "RUNNING" -> "MATCH RUNNING - SERVER TICK " + value.tick();
            case "FINISHED" -> outcomeText(value);
            default -> value.status();
        });
        syncBrains(value);
        syncPlants(value);
        syncZombies(value);
        syncProjectiles(value);
        if ("FINISHED".equals(value.status())) {
            finished = true;
            selectedUnit = null;
            actionLabel.setColor(value.winnerRole() == assignment.role()
                    ? PLANT_GREEN : new Color(1f, .35f, .24f, 1f));
            actionLabel.setText(value.winnerRole() == assignment.role()
                    ? "YOU WON" : "YOU LOST");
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
            }
        }
        for (Integer row : liveRows) {
            if (brainActors.containsKey(row)) continue;
            Rectangle cell = layout.cellBounds(row, 0);
            Image brain = new Image(whiteTexture);
            brain.setColor(1f, .16f, .34f, 1f);
            brain.setBounds(cell.x - 22f, cell.y + cell.height * .30f, 30f, 30f);
            brain.setTouchable(Touchable.disabled);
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
                created.setColor(projectile.type().contains("SNOW")
                        ? Color.CYAN : GOLD);
                created.setTouchable(Touchable.disabled);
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

    private String outcomeText(MatchSnapshot value) {
        if (value.winnerRole() == null) return "MATCH FINISHED";
        return value.winnerRole() == assignment.role()
                ? "VICTORY - " + value.winnerRole() + " WON"
                : "DEFEAT - " + value.winnerRole() + " WON";
    }

    private void exitMatch() {
        if (!finished) {
            network.leave(assignment.matchId()).exceptionally(ignored -> null);
        }
        Store.setActiveNetworkMatch(null);
        detachListeners();
        game.setScreen(new TravelLogScreen(game, app, TravelLogPage.MINIGAME));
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

    private Color roleColor() {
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

    private void detachListeners() {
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
        if (Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) exitMatch();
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
    }
}
