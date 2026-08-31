package screen.gameplay;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.actions.Actions;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Scaling;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Non-blocking graphical feedback for the Phase-2 zombie item rewards.
 *
 * <p>Coins, diamonds and greenhouse pots are granted immediately by the model;
 * unlike Sun/Plant Food, the specification does not require them to remain as
 * collectibles on the lawn.  This layer therefore turns the canonical
 * {@code RewardService} messages returned by {@code GameplayController} into
 * short HUD cards while gameplay continues normally.</p>
 */
public final class BattlefieldRewardFeedbackLayer {
    private static final float WIDTH = 1280f;
    private static final float HEIGHT = 720f;
    private static final float CARD_X = 858f;
    private static final float CARD_Y = 584f;
    private static final float CARD_WIDTH = 330f;
    private static final float CARD_HEIGHT = 62f;
    private static final float STACK_OFFSET = 66f;

    private final Texture whiteTexture;
    private final Texture coinTexture;
    private final Texture gemTexture;
    private final Texture potTexture;
    private final Skin skin;
    private final Group root = new Group();
    private final List<Group> activeCards = new ArrayList<>();

    public BattlefieldRewardFeedbackLayer(
            Texture whiteTexture,
            Texture coinTexture,
            Texture gemTexture,
            Texture potTexture,
            Skin skin
    ) {
        this.whiteTexture = whiteTexture;
        this.coinTexture = coinTexture;
        this.gemTexture = gemTexture;
        this.potTexture = potTexture;
        this.skin = skin;
        root.setSize(WIDTH, HEIGHT);
        root.setTouchable(Touchable.disabled);
    }

    public Group root() {
        return root;
    }

    /** Consumes the same gameplay event/message list used by the warning layer. */
    public void consumeEvents(List<String> events) {
        if (events == null || events.isEmpty()) {
            return;
        }
        for (String event : events) {
            RewardCue cue = rewardCue(event);
            if (cue != null) {
                show(cue);
            }
        }
    }

    private RewardCue rewardCue(String event) {
        if (event == null || event.isBlank()) {
            return null;
        }
        String normalized = event.trim().toLowerCase(Locale.ROOT);
        // Accept both the legacy "dropeed" spelling currently emitted by
        // RewardService and the corrected spelling so this UI is not coupled
        // to that typo forever.
        if (containsDrop(normalized, "coin")) {
            return new RewardCue(
                    RewardKind.COIN,
                    "COIN DROP",
                    "+50 COINS",
                    new Color(1f, 0.83f, 0.22f, 1f)
            );
        }
        if (containsDrop(normalized, "diamond")) {
            return new RewardCue(
                    RewardKind.DIAMOND,
                    "DIAMOND DROP",
                    "+1 DIAMOND",
                    new Color(0.45f, 0.93f, 1f, 1f)
            );
        }
        if (containsDrop(normalized, "pot")) {
            boolean full = normalized.contains("all greenhouse slots are unlocked");
            return new RewardCue(
                    full ? RewardKind.POT_FULL : RewardKind.POT,
                    full ? "POT DROP" : "GREENHOUSE POT",
                    full ? "GREENHOUSE ALREADY FULL" : "+1 POT UNLOCKED",
                    full
                            ? new Color(1f, 0.70f, 0.27f, 1f)
                            : new Color(0.60f, 1f, 0.52f, 1f)
            );
        }
        return null;
    }

    private boolean containsDrop(String normalized, String item) {
        return normalized.contains("zombie dropped a " + item)
                || normalized.contains("zombie dropeed a " + item);
    }

    private void show(RewardCue cue) {
        removeDetachedCards();

        // Preserve readability when several zombies die on the same tick by
        // pushing existing cards down instead of drawing them on top of each other.
        for (Group activeCard : activeCards) {
            activeCard.addAction(Actions.moveBy(0f, -STACK_OFFSET, 0.14f));
        }

        Group card = buildCard(cue);
        card.setBounds(CARD_X + 22f, CARD_Y, CARD_WIDTH, CARD_HEIGHT);
        card.setOrigin(Align.center);
        card.setScale(0.90f);
        card.getColor().a = 0f;
        root.addActor(card);
        activeCards.add(card);

        card.addAction(Actions.sequence(
                Actions.parallel(
                        Actions.fadeIn(0.13f),
                        Actions.moveBy(-22f, 0f, 0.18f),
                        Actions.scaleTo(1f, 1f, 0.18f)
                ),
                Actions.delay(1.55f),
                Actions.parallel(
                        Actions.fadeOut(0.25f),
                        Actions.moveBy(18f, 0f, 0.25f),
                        Actions.scaleTo(0.96f, 0.96f, 0.25f)
                ),
                Actions.run(() -> activeCards.remove(card)),
                Actions.removeActor()
        ));
        card.toFront();
    }

    private Group buildCard(RewardCue cue) {
        Group card = new Group();
        card.setSize(CARD_WIDTH, CARD_HEIGHT);
        card.setTouchable(Touchable.disabled);

        Image shadow = new Image(whiteTexture);
        shadow.setColor(0f, 0f, 0f, 0.34f);
        shadow.setBounds(4f, -4f, CARD_WIDTH, CARD_HEIGHT);
        card.addActor(shadow);

        Image background = new Image(whiteTexture);
        background.setColor(0.025f, 0.055f, 0.035f, 0.94f);
        background.setBounds(0f, 0f, CARD_WIDTH, CARD_HEIGHT);
        card.addActor(background);

        Image accent = new Image(whiteTexture);
        accent.setColor(cue.accent());
        accent.setBounds(0f, 0f, 5f, CARD_HEIGHT);
        card.addActor(accent);

        Image icon = new Image(iconFor(cue.kind()));
        icon.setScaling(Scaling.fit);
        icon.setBounds(12f, 7f, 48f, 48f);
        card.addActor(icon);

        Label title = new Label(cue.title(), skin, "medium_outline");
        title.setColor(cue.accent());
        title.setFontScale(0.78f);
        title.setAlignment(Align.left);
        title.setBounds(70f, 30f, 245f, 25f);
        card.addActor(title);

        Label detail = new Label(cue.detail(), skin, "medium_outline");
        detail.setColor(Color.WHITE);
        detail.setFontScale(0.63f);
        detail.setAlignment(Align.left);
        detail.setBounds(70f, 7f, 245f, 24f);
        card.addActor(detail);
        return card;
    }

    private Texture iconFor(RewardKind kind) {
        return switch (kind) {
            case COIN -> coinTexture;
            case DIAMOND -> gemTexture;
            case POT, POT_FULL -> potTexture;
        };
    }

    private void removeDetachedCards() {
        for (int i = activeCards.size() - 1; i >= 0; i--) {
            if (activeCards.get(i).getParent() == null) {
                activeCards.remove(i);
            }
        }
    }

    private enum RewardKind {
        COIN,
        DIAMOND,
        POT,
        POT_FULL
    }

    private record RewardCue(
            RewardKind kind,
            String title,
            String detail,
            Color accent
    ) {
    }
}
