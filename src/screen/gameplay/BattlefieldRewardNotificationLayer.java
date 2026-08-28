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

import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;
import java.util.Queue;

/**
 * Non-blocking Phase-2 feedback for the coin / diamond / greenhouse-pot rewards
 * that can be granted when a zombie dies.
 *
 * <p>The reward itself remains owned by {@code RewardService}.  Gameplay already
 * receives the canonical reward messages from {@code GameplayController}; this
 * layer converts only those messages into a short PvZ-style visual pickup card.
 * Keeping the presentation here means the reward cannot accidentally be granted
 * twice merely because an animation is replayed.</p>
 */
public final class BattlefieldRewardNotificationLayer {
    private static final float WIDTH = 1280f;
    private static final float HEIGHT = 720f;
    private static final float CARD_X = 902f;
    private static final float CARD_Y = 574f;
    private static final float CARD_WIDTH = 344f;
    private static final float CARD_HEIGHT = 68f;

    private final Texture whiteTexture;
    private final Texture coinTexture;
    private final Texture gemTexture;
    private final Texture potTexture;
    private final Skin skin;
    private final Group root = new Group();
    private final Queue<Notice> queued = new ArrayDeque<>();

    private Group activeCard;

    public BattlefieldRewardNotificationLayer(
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

    /**
     * Consumes only zombie item-drop messages. Wave/dialogue/Plant Food events
     * deliberately remain the responsibility of their existing presentation
     * layers.
     */
    public void consumeEvents(List<String> events) {
        if (events == null || events.isEmpty()) {
            return;
        }
        for (String event : events) {
            Notice notice = noticeFor(event);
            if (notice != null) {
                queued.add(notice);
            }
        }
        showNextIfIdle();
    }

    static Notice noticeFor(String event) {
        if (event == null || event.isBlank()) {
            return null;
        }
        String normalized = event.trim().toLowerCase(Locale.ROOT);
        // Phase-1's exact public strings contain the historical "dropeed" typo.
        // Match the stable semantic fragments rather than changing those strings
        // and breaking the command/test contract.
        if (!normalized.startsWith("a zombie")
                || !(normalized.contains("dropped") || normalized.contains("dropeed"))) {
            return null;
        }
        if (normalized.contains("diamond")) {
            return new Notice(Kind.DIAMOND, "+1 DIAMOND", "Zombie reward collected");
        }
        if (normalized.contains("coin")) {
            return new Notice(Kind.COIN, "+50 COINS", "Zombie reward collected");
        }
        if (normalized.contains("pot")) {
            boolean full = normalized.contains("all greenhouse slots are unlocked");
            return new Notice(
                    Kind.POT,
                    full ? "POT DROP" : "+1 GREENHOUSE POT",
                    full ? "All greenhouse slots are already unlocked" : "New greenhouse slot unlocked"
            );
        }
        return null;
    }

    private void showNextIfIdle() {
        if (activeCard != null) {
            return;
        }
        Notice notice = queued.poll();
        if (notice == null) {
            return;
        }

        activeCard = buildCard(notice);
        root.addActor(activeCard);
        activeCard.setPosition(WIDTH + 18f, CARD_Y);
        activeCard.getColor().a = 0f;
        activeCard.setScale(0.92f);
        activeCard.setOrigin(Align.center);
        activeCard.addAction(Actions.sequence(
                Actions.parallel(
                        Actions.moveTo(CARD_X, CARD_Y, 0.22f),
                        Actions.fadeIn(0.18f),
                        Actions.scaleTo(1f, 1f, 0.22f)
                ),
                Actions.delay(1.55f),
                Actions.parallel(
                        Actions.moveBy(34f, 18f, 0.24f),
                        Actions.fadeOut(0.22f),
                        Actions.scaleTo(0.96f, 0.96f, 0.22f)
                ),
                Actions.run(() -> {
                    if (activeCard != null) {
                        activeCard.remove();
                    }
                    activeCard = null;
                    showNextIfIdle();
                })
        ));
    }

    private Group buildCard(Notice notice) {
        Group card = new Group();
        card.setSize(CARD_WIDTH, CARD_HEIGHT);
        card.setTouchable(Touchable.disabled);
        addCardBackground(card, notice.kind());
        addCardIcon(card, notice.kind());
        addCardLabels(card, notice);
        return card;
    }

    private void addCardBackground(Group card, Kind kind) {
        Image shadow = new Image(whiteTexture);
        shadow.setColor(0f, 0f, 0f, 0.38f);
        shadow.setBounds(4f, -4f, CARD_WIDTH - 4f, CARD_HEIGHT);
        card.addActor(shadow);

        Image back = new Image(whiteTexture);
        back.setColor(0.055f, 0.075f, 0.055f, 0.94f);
        back.setBounds(0f, 0f, CARD_WIDTH - 4f, CARD_HEIGHT);
        card.addActor(back);

        Image topEdge = new Image(whiteTexture);
        topEdge.setColor(accent(kind));
        topEdge.setBounds(0f, CARD_HEIGHT - 5f, CARD_WIDTH - 4f, 5f);
        card.addActor(topEdge);
    }

    private void addCardIcon(Group card, Kind kind) {
        Image iconGlow = new Image(whiteTexture);
        Color glow = accent(kind);
        iconGlow.setColor(glow.r, glow.g, glow.b, 0.22f);
        iconGlow.setBounds(10f, 8f, 52f, 52f);
        iconGlow.setOrigin(Align.center);
        iconGlow.addAction(Actions.forever(Actions.sequence(
                Actions.scaleTo(1.10f, 1.10f, 0.42f),
                Actions.scaleTo(0.96f, 0.96f, 0.42f)
        )));
        card.addActor(iconGlow);

        Image icon = new Image(textureFor(kind));
        icon.setScaling(Scaling.fit);
        icon.setBounds(14f, 11f, 44f, 44f);
        icon.setOrigin(Align.center);
        icon.addAction(Actions.sequence(
                Actions.scaleTo(1.20f, 1.20f, 0.13f),
                Actions.scaleTo(1f, 1f, 0.15f)
        ));
        card.addActor(icon);
    }

    private void addCardLabels(Group card, Notice notice) {
        Label title = new Label(notice.title(), skin, "medium_outline");
        title.setColor(1f, 0.96f, 0.76f, 1f);
        title.setAlignment(Align.left);
        title.setBounds(72f, 30f, 256f, 30f);
        title.setFontScale(0.90f);
        card.addActor(title);

        Label detail = new Label(notice.detail(), skin);
        detail.setColor(0.90f, 0.94f, 0.86f, 1f);
        detail.setAlignment(Align.left);
        detail.setBounds(73f, 8f, 256f, 24f);
        detail.setFontScale(0.82f);
        card.addActor(detail);
    }

    private Texture textureFor(Kind kind) {
        return switch (kind) {
            case COIN -> coinTexture;
            case DIAMOND -> gemTexture;
            case POT -> potTexture;
        };
    }

    private static Color accent(Kind kind) {
        return switch (kind) {
            case COIN -> new Color(1f, 0.76f, 0.12f, 0.96f);
            case DIAMOND -> new Color(0.28f, 0.88f, 1f, 0.96f);
            case POT -> new Color(0.50f, 0.96f, 0.36f, 0.96f);
        };
    }

    enum Kind {
        COIN,
        DIAMOND,
        POT
    }

    record Notice(Kind kind, String title, String detail) {
    }
}
