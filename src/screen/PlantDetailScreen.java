package screen;

import com.badlogic.gdx.files.FileHandle;
import model.enums.PlantType;
import pvz.libpvz.pam.PamPlayer;
import pvz.libpvz.textures.TextureBank;
import screen.gameplay.PamEnvironmentActor;
import screen.gameplay.PlantAnimationCatalog;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.*;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.utils.Scaling;
import com.badlogic.gdx.utils.viewport.ScreenViewport;
import controller.App;
import controller.CollectionMenuController;
import model.Store;
import model.enums.PlantCategory;
import model.user.PlantCard;
import model.inGame.plant.PlantCollectionView;
import model.inGame.plant.PlantDefinition;
import model.inGame.plant.PlantStats;
import pvz.skin.PvzSkin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;


public final class PlantDetailScreen implements Screen {

    private static final String ASSET_ROOT = "ui/collection/";
    private static final String PLANT_ICON_ROOT = "ui/collection/plants/";
    private static final String ADVENTURE_ROOT = "ui/adventure/";

    private final PvzGame game;
    private final App app;
    private final CollectionMenuController controller;
    private final List<PlantCollectionView> views;
    private final List<Texture> textures = new ArrayList<>();
    private PamPlayer pamPlayer;
    private FileHandle pamRoot;
    private TextureBank pamTextures;
    private static final String MAIN_MENU_ROOT = "ui/mainmenu/";

    private int index;
    private boolean showPreview = true;

    private Stage stage;
    private Skin skin;
    private ToastManager toast;
    private Table root;
    private Image background;

    public PlantDetailScreen(PvzGame game, App app, List<PlantCollectionView> views, int index) {
        this.game = game;
        this.app = app;
        this.controller = app.getCollectionController();
        this.views = views;
        this.index = index;
    }

    @Override
    public void show() {
        stage = new Stage(new ScreenViewport());
        skin = PvzSkin.get();
        PvzSkinExtras.ensureDialogStyle(skin);
        toast = new ToastManager(stage, skin);
        Gdx.input.setInputProcessor(stage);
        background = new Image(loadTexture(ASSET_ROOT + "plantDetailBg.png"));
        background.setScaling(Scaling.fill);
        background.setFillParent(true);
        stage.addActor(background);
        initializePam();
        buildScreen();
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
            pamTextures = new TextureBank(screen.PamAssetQuality.bestResolution(assets), assets);
            pamPlayer = new PamPlayer(pamTextures, assets);
        } catch (RuntimeException exception) {
            pamRoot = null;
            pamPlayer = null;
            Gdx.app.error("PlantDetailScreen", "Could not initialize PAM assets", exception);
        }
    }

    private PlantCollectionView current() {
        return views.get(index);
    }

    // ---------------------------------------------------------------- layout

    private void buildScreen() {
        if (root != null) {
            root.remove();
        }
        root = new Table();
        root.setFillParent(true);
        root.top();
        stage.addActor(root);

        root.add(buildTopBar()).growX().colspan(2).row();

        Table body = new Table();
        body.top();
        body.add(buildLeftColumn()).width(660f).top().padRight(24f);
        body.add(buildRightColumn()).width(760f).top().padTop(-80f);;

        Stack withArrows = new Stack();
        withArrows.add(body);
        withArrows.add(buildArrowOverlay());

        root.add(withArrows).expand().center().pad(10f, 24f, 20f, 24f);
        Phase2WalletHud.addDebugOnlyTopRight(stage, app.getGameController(), skin);
    }

    private Table buildTopBar() {
        Table topBar = new Table();
        topBar.pad(16f, 20f, 0f, 20f);

        ImageButton backButton = navArrowButton(ADVENTURE_ROOT + "back_normal.png", ADVENTURE_ROOT + "back_selected.png");
        backButton.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                game.setScreen(new CollectionScreen(game, app));
            }
        });
        topBar.add(backButton).size(72f, 66f).left();

        topBar.add().expandX();

        Table resources = new Table();
        model.user.User user = Store.getLoggedInUser();
        int gems = user == null ? 0 : user.getGems();
        int coins = user == null ? 0 : user.getCoins();
        resources.add(icon(loadTexture(MAIN_MENU_ROOT + "gem.png"), 30f, 39f)).padRight(5f);
        resources.add(Phase2WalletHud.tagGemLabel(
                new Label(String.valueOf(gems), skin, "medium_outline"))).padRight(18f);
        resources.add(icon(loadTexture(MAIN_MENU_ROOT + "coin.png"), 30f, 30f)).padRight(5f);
        resources.add(Phase2WalletHud.tagCoinLabel(
                new Label(String.valueOf(coins), skin, "medium_outline")));
        topBar.add(resources).right();
        return topBar;
    }

    private Image icon(Texture texture, float width, float height) {
        Image image = new Image(texture);
        image.setScaling(Scaling.fit);
        image.setSize(width, height);
        return image;
    }

    // ---------------------------------------------------------------- left column

    private Table buildLeftColumn() {
        PlantCollectionView view = current();
        PlantCard card = view.getCard();

        Table column = new Table();
        column.top();

        Table portrait = new Table();
        portrait.setBackground(
                new TextureRegionDrawable(
                        new TextureRegion(
                                loadTexture(ASSET_ROOT + "card_plant_bg_pirate.png")
                        )
                )
        );

        portrait.add(buildPlantIdleActor(view.getDefinition().getType())).size(120f).pad(20f);

        Stack portraitStack = new Stack();
        portraitStack.add(portrait);

        Table levelOverlay = new Table();
        levelOverlay.bottom().left().pad(0f, 130f, 10f, 0f);
        levelOverlay.add(new Label("Level " + card.getLevel(), skin, "medium_outline"));
        portraitStack.add(levelOverlay);

        column.add(portraitStack).width(320f).height(320f).row();

        column.add(buildSeedPacketBar(card)).width(320f).padTop(10f).row();

        column.add(buildUpgradeButton(view, card)).width(320f).height(60f).padTop(10f).row();

        TextButton findMoreButton = new TextButton("FIND MORE", skin, "purple");
        findMoreButton.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                game.setScreen(new ShopScreen(game, app));
            }
        });
        column.add(findMoreButton).width(320f).height(75f).padTop(14f);

        return column;
    }

    private TextButton buildUpgradeButton(PlantCollectionView view, PlantCard card) {
        if (!card.canUpgrade()) {
            TextButton maxButton = new TextButton("MAX LEVEL", skin, "brown");
            maxButton.setDisabled(true);
            return maxButton;
        }

        model.user.User user = Store.getLoggedInUser();
        int seedPackets = card.getSeedPackets();
        int seedCost = card.getUpgradeSeedPacketCost();
        int coinCost = card.getUpgradeCoinCost();
        int coins = user == null ? 0 : user.getCoins();
        boolean enoughSeeds = seedPackets >= seedCost;
        boolean enoughCoins = coins >= coinCost;
        boolean upgradeReady = enoughSeeds && enoughCoins;

        String text;
        if (!enoughSeeds) {
            text = "NEED " + (seedCost - seedPackets) + " SEEDS";
        } else if (!enoughCoins) {
            text = "NEED " + (coinCost - coins) + " COINS";
        } else {
            text = "UPGRADE";
        }

        TextButton upgradeButton = new TextButton(text, skin, upgradeReady ? "green_small" : "brown");
        upgradeButton.setDisabled(!upgradeReady);
        if (upgradeReady) {
            upgradeButton.addListener(new ChangeListener() {
                @Override
                public void changed(ChangeEvent event, Actor actor) {
                    model.Result<PlantCollectionView> result = controller.upgradePlant(
                            Store.getLoggedInUser(), view.getDefinition().getName());
                    if (result.getStatus()) {
                        toast.showInfo(result.getMessage());
                        buildScreen();
                    } else {
                        toast.showError(result.getMessage());
                    }
                }
            });
        }
        return upgradeButton;
    }

    private Actor buildPlantIdleActor(PlantType type) {
        Texture fallback = loadTexture(PLANT_ICON_ROOT
                + type.name().toLowerCase(Locale.ROOT) + ".png");

        if (pamPlayer == null || pamRoot == null) {
            Image image = new Image(fallback);
            image.setScaling(Scaling.fit);
            return image;
        }

        String pamPath = PlantAnimationCatalog.resolveExistingPamPath(type, pamRoot);
        if (pamPath == null) {
            PamEnvironmentActor actor = new PamEnvironmentActor(
                    null, null, "idle", 1f, 0f, 0f);
            actor.setFallbackTexture(fallback);
            String fallbackIdle = PlantAnimationCatalog.fallbackIdleAssetPath(type);
            if (fallbackIdle != null) actor.setFallbackAnimation(loadTexture(fallbackIdle), 4);
            String fallbackAction = PlantAnimationCatalog.fallbackActionAssetPath(type);
            if (fallbackAction != null) actor.setFallbackActionAnimation(loadTexture(fallbackAction), 4);
            return actor;
        }

        String idleClip = PlantAnimationCatalog.clipName(type, screen.gameplay.PlantAnimationState.IDLE);
        PamEnvironmentActor actor = new PamEnvironmentActor(
                pamPlayer, pamPath, idleClip, 0.62f, 0f, 0f);
        actor.setFallbackTexture(fallback);
        actor.setIdleClips(PlantAnimationCatalog.idleClipSequence(type));
        actor.resumeIdleCycle();
        return actor;
    }

    private Table buildSeedPacketBar(PlantCard card) {
        Table bar = new Table();

        Image levelIcon = new Image(loadTexture(ASSET_ROOT + "level_tab_gold.png"));
        levelIcon.setScaling(Scaling.fit);
        bar.add(levelIcon).size(48f).padRight(8f);

        ProgressBar progressBar = new ProgressBar(0f, Math.max(1, card.getUpgradeSeedPacketCost()), 4f, false, skin, "xp_yellow");
        progressBar.setValue(card.canUpgrade() ? Math.min(card.getSeedPackets(), card.getUpgradeSeedPacketCost()) : 1f);

        Stack stack = new Stack();
        stack.add(progressBar);

        String text = card.canUpgrade()
                ? card.getSeedPackets() + "/" + card.getUpgradeSeedPacketCost()
                : "MAX LEVEL";
        Label label = new Label(text, skin, "medium_outline");
        Table labelHolder = new Table();
        labelHolder.add(label);
        stack.add(labelHolder);

        bar.add(stack).growX().height(30f);
        return bar;
    }

    // ---------------------------------------------------------------- right column

    private Table buildRightColumn() {
        PlantCollectionView view = current();
        PlantDefinition definition = view.getDefinition();
        PlantCard card = view.getCard();

        Table column = new Table();
        column.top().left();
        column.pad(0f, 10f, 0f, 10f);

        column.add(new Label(definition.getName(), skin, "big_outline")).left().padBottom(18f).row();

        PlantStats currentStats = definition.statsAtLevel(card.getLevel());
        PlantStats nextStats = card.canUpgrade()
                ? definition.statsAtLevel(card.getLevel() + 1)
                : null;

        Table statGrid = new Table();
        statGrid.defaults().left().pad(12f, 0f, 12f, 60f);

        statGrid.add(buildStatRow(ASSET_ROOT + "suncost.png", "SUN COST",
                String.valueOf(currentStats.getCost()),
                nextStats == null ? null : String.valueOf(nextStats.getCost())));
        statGrid.add(buildStatRow(ASSET_ROOT + "recharge.png", "RECHARGE",
                String.valueOf(currentStats.getRecharge()), null));
        statGrid.row();

        statGrid.add(buildStatRow(ASSET_ROOT + "toughness.png", "TOUGHNESS",
                String.valueOf(currentStats.getHp()),
                nextStats == null ? null : String.valueOf(nextStats.getHp())));
        statGrid.add(buildStatRow(ASSET_ROOT + "damage.png", "DAMAGE",
                String.valueOf(currentStats.getDamage()),
                nextStats == null ? null : String.valueOf(nextStats.getDamage())));
        statGrid.row();

        statGrid.add(buildStatRow(ASSET_ROOT + "range.png", "RANGE",
                trajectoryLabel(definition.getCategory()), null));
        statGrid.add(buildStatRow(ASSET_ROOT + "special.png", "SPECIAL", "--", null));

        column.add(statGrid).left().padBottom(16f).row();

        column.add(buildMintStatsRow()).left().padBottom(16f).row();

        column.add(buildPlantFoodRow(definition)).left().width(520f).padBottom(16f).row();

        String ability = definition.getBaseAbility();
        if (ability != null && !ability.isBlank()) {
            Label abilityLabel = new Label(ability, skin);
            abilityLabel.setWrap(true);
            abilityLabel.setColor(1f, 0.92f, 0.55f, 1f); // yellow flavor-text tone from the mockup
            column.add(abilityLabel).left().width(520f).padBottom(8f).row();
        }

        return column;
    }

    private String trajectoryLabel(PlantCategory category) {
        if (category == null) {
            return "--";
        }
        return switch (category) {
            case LOBBER -> "Lobbed";
            case SHOOTER, STRIKE_THROUGH -> "Straight";
            case HOMING -> "Homing";
            default -> "N/A";
        };
    }


    private Table buildStatRow(String iconPath, String label, String currentValue, String nextValue) {
        Table row = new Table();

        if (iconPath != null) {
            Image icon = new Image(loadTexture(iconPath));
            icon.setScaling(Scaling.fit);
            row.add(icon).size(60f).padRight(10f);
        } else {
            Table spacer = new Table();
            row.add(spacer).size(60f).padRight(10f);
        }

        Table textColumn = new Table();
        textColumn.left();

        textColumn.add(new Label(label, skin, "medium_outline"))
                .left()
                .row();

        if (showPreview && nextValue != null) {

            Table valueRow = new Table();

            // مقدار فعلی
            valueRow.add(new Label(currentValue, skin, "medium_outline"));

            // فلش
            valueRow.add(new Label(" > ", skin, "medium_outline"));

            // مقدار جدید - سبز
            Label nextLabel = new Label(nextValue, skin, "medium_outline");
            nextLabel.setColor(0f, 1f, 0f, 1f);

            valueRow.add(nextLabel);

            textColumn.add(valueRow).left();

        } else {

            textColumn.add(new Label(currentValue, skin, "medium_outline"))
                    .left();
        }

        row.add(textColumn).left();

        return row;
    }

    /**
     * No family badge / tag icons here: there are no image assets for plant
     * families or tags, and no field on the model maps a regular plant to a
     * specific mint family. This row is just the level-preview toggle.
     */
    private Table buildMintStatsRow() {
        Table row = new Table();

        CheckBox mintStatsBox = new CheckBox(" Show Mint Stats", skin);
        mintStatsBox.setChecked(showPreview);
        mintStatsBox.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                showPreview = mintStatsBox.isChecked();
                buildScreen();
            }
        });
        row.add(mintStatsBox);
        return row;
    }

    private Table buildPlantFoodRow(PlantDefinition definition) {
        Table row = new Table();
        row.left().top();

        Image icon = new Image(loadTexture(ASSET_ROOT + "plantfood.png"));
        icon.setScaling(Scaling.fit);
        row.add(icon).size(58f).padRight(10f).top();

        String effect = definition.getPlantFoodEffect() == null ? "" : definition.getPlantFoodEffect();
        Label label = new Label("Plant Food: " + effect, skin, "medium_outline");
        label.setWrap(true);
        row.add(label).width(480f);
        return row;
    }

    // ---------------------------------------------------------------- nav arrows

    private Table buildArrowOverlay() {
        Table overlay = new Table();
        overlay.setFillParent(true);

        ImageButton previousButton = navArrowButton(
                ASSET_ROOT + "stats_screen_nav_arrow_previous.png",
                ASSET_ROOT + "stats_screen_nav_arrow_previous_down.png");

        previousButton.setVisible(views.size() > 1);
        previousButton.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                index = (index - 1 + views.size()) % views.size();
                buildScreen();
            }
        });

        ImageButton nextButton = navArrowButton(
                ASSET_ROOT + "stats_screen_nav_arrow_next.png",
                ASSET_ROOT + "stats_screen_nav_arrow_next_down.png");

        nextButton.setVisible(views.size() > 1);
        nextButton.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                index = (index + 1) % views.size();
                buildScreen();
            }
        });

        overlay.top().padTop(365f);

        overlay.add(previousButton)
                .size(54f, 64f)
                .left()
                .expandX()
                .padLeft(-40f);

        overlay.add(nextButton)
                .size(54f, 64f)
                .right()
                .expandX()
                .padRight(-40f);

        return overlay;
    }
    private ImageButton navArrowButton(String upPath, String downPath) {
        Texture up = loadTexture(upPath);
        Texture down = loadTexture(downPath);
        ImageButton.ImageButtonStyle style = new ImageButton.ImageButtonStyle();
        style.imageUp = new com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable(up);
        style.imageDown = new com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable(down);
        style.imageOver = new com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable(down);
        return new ImageButton(style);
    }

    // ---------------------------------------------------------------- assets

    private Texture loadTexture(String path) {
        Texture texture = TextureQuality.load(path);
        textures.add(texture);
        return texture;
    }

    // ---------------------------------------------------------------- Screen

    @Override
    public void render(float delta) {
        Gdx.gl.glClearColor(0.02f, 0.04f, 0.09f, 1f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
        if (pamTextures != null) {
            pamTextures.update();
        }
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
        if (stage != null) {
            stage.dispose();
        }
        for (Texture texture : textures) {
            texture.dispose();
        }
        if (pamTextures != null) {
            pamTextures.dispose();
        }
    }
}
