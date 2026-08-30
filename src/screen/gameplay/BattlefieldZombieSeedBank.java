package screen.gameplay;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.InputListener;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Stack;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Scaling;
import model.enums.ZombieType;

import java.util.Map;
import java.util.function.Function;

/** Fixed, draggable I, Zombie shop using the Adventure seed-packet interaction. */
public final class BattlefieldZombieSeedBank {
    private static final float ROOT_X = 12f;
    private static final float ROOT_Y = 278f;
    private static final float ROOT_WIDTH = 106f;
    private static final float ROOT_HEIGHT = 374f;
    private static final float CARD_WIDTH = 86f;
    private static final float CARD_HEIGHT = 55f;
    private static final float GAP = 5f;
    private static final float DRAG_THRESHOLD = 5f;
    private static final Color DISABLED_SHADE = new Color(.05f, .07f, .09f, .52f);

    public interface Handler {
        void select(ZombieType type);
        boolean dragStart(ZombieType type);
        void dragMove(ZombieType type, float stageX, float stageY);
        void dragEnd(ZombieType type, float stageX, float stageY);
    }

    private final Texture whiteTexture;
    private final Texture readyTexture;
    private final Texture selectedTexture;
    private final Skin skin;
    private final Function<ZombieType, Texture> iconLoader;
    private final Handler handler;
    private final Group root = new Group();
    private final Group cardLayer = new Group();
    private String renderedSignature = "";

    public BattlefieldZombieSeedBank(
            Texture whiteTexture,
            Texture readyTexture,
            Texture selectedTexture,
            Skin skin,
            Function<ZombieType, Texture> iconLoader,
            Handler handler
    ) {
        this.whiteTexture = whiteTexture;
        this.readyTexture = readyTexture;
        this.selectedTexture = selectedTexture == null ? readyTexture : selectedTexture;
        this.skin = skin;
        this.iconLoader = iconLoader;
        this.handler = handler;

        root.setBounds(ROOT_X, ROOT_Y, ROOT_WIDTH, ROOT_HEIGHT);
        root.setTouchable(Touchable.childrenOnly);
        Image shadow = solid(new Color(0f, 0f, 0f, .55f));
        shadow.setBounds(4f, -4f, ROOT_WIDTH, ROOT_HEIGHT);
        root.addActor(shadow);
        Image body = solid(new Color(.12f, .08f, .16f, .97f));
        body.setBounds(0f, 0f, ROOT_WIDTH, ROOT_HEIGHT);
        root.addActor(body);
        Image rail = solid(new Color(.55f, .30f, .70f, 1f));
        rail.setBounds(3f, 0f, 4f, ROOT_HEIGHT);
        root.addActor(rail);
        Image rail2 = solid(new Color(.55f, .30f, .70f, 1f));
        rail2.setBounds(ROOT_WIDTH - 7f, 0f, 4f, ROOT_HEIGHT);
        root.addActor(rail2);

        Label title = new Label("ZOMBIES", skin, "medium_outline");
        title.setAlignment(Align.center);
        title.setFontScale(.68f);
        title.setColor(1f, .84f, .35f, 1f);
        title.setBounds(7f, ROOT_HEIGHT - 35f, ROOT_WIDTH - 14f, 28f);
        title.setTouchable(Touchable.disabled);
        root.addActor(title);

        cardLayer.setBounds(10f, 14f, CARD_WIDTH, ROOT_HEIGHT - 55f);
        cardLayer.setTouchable(Touchable.childrenOnly);
        root.addActor(cardLayer);
    }

    public Group actor() {
        return root;
    }

    public void sync(Map<ZombieType, Integer> prices, int sun, ZombieType selected) {
        String signature = sun + ":" + selected + ":" + prices;
        if (signature.equals(renderedSignature)) {
            return;
        }
        renderedSignature = signature;
        cardLayer.clearChildren();
        float y = cardLayer.getHeight() - CARD_HEIGHT;
        for (Map.Entry<ZombieType, Integer> entry : prices.entrySet()) {
            Stack card = buildCard(entry.getKey(), entry.getValue(),
                    sun >= entry.getValue(), entry.getKey() == selected);
            card.setBounds(0f, y, CARD_WIDTH, CARD_HEIGHT);
            cardLayer.addActor(card);
            y -= CARD_HEIGHT + GAP;
        }
    }

    private Stack buildCard(ZombieType type, int price, boolean affordable, boolean selected) {
        Stack card = new Stack();
        card.setTouchable(Touchable.enabled);
        Texture background = selected ? selectedTexture : readyTexture;
        if (background != null) {
            Image image = new Image(background);
            image.setScaling(Scaling.stretch);
            image.setColor(affordable ? Color.WHITE : new Color(.80f, .82f, .86f, 1f));
            card.add(image);
        } else {
            card.add(solid(selected
                    ? new Color(.90f, .66f, .18f, 1f)
                    : affordable ? new Color(.32f, .38f, .20f, 1f)
                    : new Color(.22f, .22f, .22f, 1f)));
        }
        Texture iconTexture = iconLoader.apply(type);
        if (iconTexture != null) {
            Image icon = new Image(iconTexture);
            icon.setScaling(Scaling.fit);
            icon.setColor(affordable ? Color.WHITE : new Color(.76f, .78f, .82f, 1f));
            icon.setTouchable(Touchable.disabled);
            card.add(icon);
        }

        if (!affordable) {
            Image shade = solid(DISABLED_SHADE);
            shade.setTouchable(Touchable.disabled);
            card.add(shade);
        }

        Label cost = new Label(Integer.toString(price), skin, "medium_outline");
        cost.setAlignment(Align.bottomRight);
        cost.setFontScale(.56f);
        cost.setColor(affordable ? new Color(1f, .92f, .25f, 1f)
                : new Color(1f, .45f, .38f, 1f));
        cost.setTouchable(Touchable.disabled);
        card.add(cost);

        card.addListener(new InputListener() {
            private float downX;
            private float downY;
            private boolean dragging;

            @Override
            public boolean touchDown(InputEvent event, float x, float y, int pointer, int button) {
                if (pointer != 0 || !affordable) return false;
                downX = x;
                downY = y;
                dragging = false;
                return true;
            }

            @Override
            public void touchDragged(InputEvent event, float x, float y, int pointer) {
                if (!dragging && Vector2.dst(downX, downY, x, y) >= DRAG_THRESHOLD) {
                    dragging = handler.dragStart(type);
                }
                if (dragging) {
                    handler.dragMove(type, event.getStageX(), event.getStageY());
                }
            }

            @Override
            public void touchUp(InputEvent event, float x, float y, int pointer, int button) {
                if (dragging) {
                    handler.dragEnd(type, event.getStageX(), event.getStageY());
                } else if (affordable) {
                    handler.select(type);
                }
                dragging = false;
            }
        });
        return card;
    }

    private Image solid(Color color) {
        Image image = new Image(whiteTexture);
        image.setColor(color);
        image.setTouchable(Touchable.disabled);
        return image;
    }
}
