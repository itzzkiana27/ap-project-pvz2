package screen;

import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.utils.Scaling;

import controller.GameMenuController;
import model.Result;
import model.Store;
import model.user.User;

import java.util.Locale;

/**
 * Shared Phase-2 wallet overlay for screens that do not already have a full
 * resource HUD.  It keeps coin/gem counts visible and exposes the graphical
 * debug cheats required by the specification when Debug Mode is enabled.
 *
 * <p>The values are refreshed from the logged-in user every frame so purchases,
 * quest rewards, greenhouse rewards, and cheats are reflected immediately.</p>
 */
public final class Phase2WalletHud extends Table {
    private static final int DEBUG_COIN_INCREMENT = 100;
    private static final int DEBUG_GEM_INCREMENT = 10;
    private static final String MAIN_MENU_ROOT = "ui/mainmenu/";

    public enum Mode {
        FULL_TOP_RIGHT,
        FULL_BOTTOM_RIGHT,
        DEBUG_ONLY_TOP_RIGHT
    }

    private static final String GEM_VALUE_ACTOR = "phase2-gems-value";
    private static final String COIN_VALUE_ACTOR = "phase2-coins-value";
    private static final String GEM_VALUE_FORMATTED_ACTOR = "phase2-gems-value-formatted";
    private static final String COIN_VALUE_FORMATTED_ACTOR = "phase2-coins-value-formatted";

    private final Stage stage;
    private final GameMenuController gameController;
    private final Mode mode;
    private final Label coinValue;
    private final Label gemValue;
    private final TextButton coinPlus;
    private final TextButton gemPlus;
    private Texture coinIcon;
    private Texture gemIcon;

    private Phase2WalletHud(Stage stage, GameMenuController gameController, Skin skin, Mode mode) {
        if (stage == null || gameController == null || skin == null || mode == null) {
            throw new IllegalArgumentException("Game controller, skin, and wallet mode are required.");
        }
        this.stage = stage;
        this.gameController = gameController;
        this.mode = mode;

        setFillParent(true);
        setTouchable(com.badlogic.gdx.scenes.scene2d.Touchable.childrenOnly);

        if (mode == Mode.FULL_BOTTOM_RIGHT) {
            bottom().right().pad(0f, 0f, 76f, 12f);
        } else if (mode == Mode.DEBUG_ONLY_TOP_RIGHT) {
            // Existing Phase-2 HUDs place gems first, coins second, then the shop
            // button.  Leave room for the shop so the debug buttons sit directly
            // under the two matching resource values instead of under the shop.
            top().right().pad(62f, 0f, 0f, 92f);
        } else {
            top().right().pad(10f, 0f, 0f, 12f);
        }

        Table panel = new Table();
        panel.defaults().padLeft(4f).padRight(4f);

        coinPlus = new TextButton("+100", skin, "purple");
        coinPlus.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                addCurrency(DEBUG_COIN_INCREMENT, "coin");
            }
        });

        gemPlus = new TextButton("+10", skin, "purple");
        gemPlus.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                addCurrency(DEBUG_GEM_INCREMENT, "diamond");
            }
        });

        if (mode == Mode.DEBUG_ONLY_TOP_RIGHT) {
            // Existing menu wallets are ordered GEMS -> COINS.  Keep the debug
            // buttons in that same order so +10 is beneath gems and +100 is
            // beneath coins.
            coinValue = null;
            gemValue = null;
            panel.add(gemPlus).size(54f, 38f).padRight(9f);
            panel.add(coinPlus).size(62f, 38f);
        } else {
            coinIcon = TextureQuality.load(MAIN_MENU_ROOT + "coin.png");
            gemIcon = TextureQuality.load(MAIN_MENU_ROOT + "gem.png");

            Image coinImage = new Image(coinIcon);
            coinImage.setScaling(Scaling.fit);
            panel.add(coinImage).size(34f, 34f).padRight(2f);
            coinValue = new Label("0", skin, "medium_outline");
            panel.add(coinValue).minWidth(54f).right();
            panel.add(coinPlus).size(62f, 38f).padLeft(5f);

            Image gemImage = new Image(gemIcon);
            gemImage.setScaling(Scaling.fit);
            panel.add(gemImage).size(34f, 34f).padLeft(8f).padRight(2f);
            gemValue = new Label("0", skin, "medium_outline");
            panel.add(gemValue).minWidth(44f).right();
            panel.add(gemPlus).size(54f, 38f).padLeft(5f);
        }

        add(panel);
        refresh();
    }

    public static Phase2WalletHud addFullTopRight(Stage stage, GameMenuController gameController, Skin skin) {
        return attach(stage, gameController, skin, Mode.FULL_TOP_RIGHT);
    }

    public static Phase2WalletHud addFullBottomRight(Stage stage, GameMenuController gameController, Skin skin) {
        return attach(stage, gameController, skin, Mode.FULL_BOTTOM_RIGHT);
    }

    public static Phase2WalletHud addDebugOnlyTopRight(Stage stage, GameMenuController gameController, Skin skin) {
        return attach(stage, gameController, skin, Mode.DEBUG_ONLY_TOP_RIGHT);
    }

    private static Phase2WalletHud attach(Stage stage, GameMenuController gameController, Skin skin, Mode mode) {
        Actor existing = stage.getRoot().findActor("phase2-wallet-hud");
        if (existing instanceof Phase2WalletHud) {
            ((Phase2WalletHud) existing).dispose();
        }
        if (existing != null) {
            existing.remove();
        }
        Phase2WalletHud wallet = new Phase2WalletHud(stage, gameController, skin, mode);
        wallet.setName("phase2-wallet-hud");
        stage.addActor(wallet);
        return wallet;
    }

    /** Marks a pre-existing menu label so this overlay can keep it live. */
    public static Label tagGemLabel(Label label) {
        label.setName(GEM_VALUE_ACTOR);
        return label;
    }

    /** Marks a pre-existing menu label so this overlay can keep it live. */
    public static Label tagCoinLabel(Label label) {
        label.setName(COIN_VALUE_ACTOR);
        return label;
    }

    /** Same as {@link #tagGemLabel(Label)}, but preserves comma formatting. */
    public static Label tagFormattedGemLabel(Label label) {
        label.setName(GEM_VALUE_FORMATTED_ACTOR);
        return label;
    }

    /** Same as {@link #tagCoinLabel(Label)}, but preserves comma formatting. */
    public static Label tagFormattedCoinLabel(Label label) {
        label.setName(COIN_VALUE_FORMATTED_ACTOR);
        return label;
    }

    @Override
    public void act(float delta) {
        super.act(delta);
        refresh();
    }

    private void refresh() {
        User user = Store.getLoggedInUser();
        if (user == null) {
            setVisible(false);
            return;
        }

        boolean debug = user.getSettings() != null && user.getSettings().isDebugMode();
        if (mode == Mode.DEBUG_ONLY_TOP_RIGHT) {
            setVisible(debug);
        } else {
            setVisible(true);
        }

        coinPlus.setVisible(debug);
        gemPlus.setVisible(debug);

        refreshExistingWalletLabels(user);

        if (coinValue != null) {
            coinValue.setText(String.valueOf(user.getCoins()));
        }
        if (gemValue != null) {
            gemValue.setText(String.valueOf(user.getGems()));
        }
    }

    private void refreshExistingWalletLabels(User user) {
        setNamedLabel(GEM_VALUE_ACTOR, String.valueOf(user.getGems()));
        setNamedLabel(COIN_VALUE_ACTOR, String.valueOf(user.getCoins()));
        setNamedLabel(GEM_VALUE_FORMATTED_ACTOR,
                String.format(Locale.US, "%,d", user.getGems()));
        setNamedLabel(COIN_VALUE_FORMATTED_ACTOR,
                String.format(Locale.US, "%,d", user.getCoins()));
    }

    private void setNamedLabel(String name, String value) {
        Actor actor = stage.getRoot().findActor(name);
        if (actor instanceof Label) {
            ((Label) actor).setText(value);
        }
    }

    private void addCurrency(int amount, String currency) {
        Result<Integer> result = gameController.cheatAdd(amount, currency);
        if (!result.getStatus()) {
            // The buttons are hidden outside Debug Mode, but refresh again in
            // case the setting/user changed between input dispatch and click.
            refresh();
            return;
        }
        refresh();
    }

    /** Releases the coin/gem icon textures. Call when this HUD is discarded. */
    public void dispose() {
        if (coinIcon != null) {
            coinIcon.dispose();
            coinIcon = null;
        }
        if (gemIcon != null) {
            gemIcon.dispose();
            gemIcon = null;
        }
    }
}