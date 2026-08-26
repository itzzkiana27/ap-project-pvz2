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
import pvz.libpvz.textures.TextureBank;
import model.miniGame.BowlingPlantType;
import model.miniGame.ConveyorPacket;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Adventure-style draggable conveyor for the three Wall-nut Bowling packets. */
public final class BattlefieldBowlingConveyorBelt {
    private static final float ROOT_X = 12f;
    private static final float ROOT_Y = 300f;
    private static final float ROOT_WIDTH = 100f;
    private static final float ROOT_HEIGHT = 350f;
    private static final float CARD_WIDTH = 80f;
    private static final float CARD_HEIGHT = 58f;
    private static final float CARD_GAP = 7f;
    private static final float DRAG_THRESHOLD = 5f;

    public interface Handler {
        void select(int packetId, BowlingPlantType type);

        boolean dragStart(int packetId, BowlingPlantType type);

        void dragMove(BowlingPlantType type, float stageX, float stageY);

        void dragEnd(int packetId, BowlingPlantType type, float stageX, float stageY);
    }

    private final Texture whiteTexture;
    private final Texture readyTexture;
    private final Texture selectedTexture;
    private final Skin skin;
    private final Function<BowlingPlantType, Texture> iconLoader;
    private final Handler handler;
    private final Group root = new Group();
    private final Group packetLayer = new Group();
    private final Label waitingLabel;
    private final List<MovingBowlingCard> visualCards = new ArrayList<>();
    private String renderedSignature = "";

    public BattlefieldBowlingConveyorBelt(
            Texture whiteTexture,
            Texture readyTexture,
            Texture selectedTexture,
            Skin skin,
            Function<BowlingPlantType, Texture> iconLoader,
            Handler handler
    ) {
        this(whiteTexture, readyTexture, selectedTexture, skin, iconLoader, handler, null);
    }

    public BattlefieldBowlingConveyorBelt(
            Texture whiteTexture,
            Texture readyTexture,
            Texture selectedTexture,
            Skin skin,
            Function<BowlingPlantType, Texture> iconLoader,
            Handler handler,
            TextureBank textureBank
    ) {
        this.whiteTexture = whiteTexture;
        this.readyTexture = readyTexture;
        this.selectedTexture = selectedTexture == null ? readyTexture : selectedTexture;
        this.skin = skin;
        this.iconLoader = iconLoader;
        this.handler = handler;

        root.setBounds(ROOT_X, ROOT_Y, ROOT_WIDTH, ROOT_HEIGHT);
        root.setTouchable(Touchable.childrenOnly);

        Image shadow = solid(new Color(0f, 0f, 0f, .52f));
        shadow.setBounds(4f, -4f, ROOT_WIDTH, ROOT_HEIGHT);
        root.addActor(shadow);

        AnimatedConveyorTrackActor track = new AnimatedConveyorTrackActor(whiteTexture, textureBank);
        track.setBounds(0f, 0f, ROOT_WIDTH, ROOT_HEIGHT);
        root.addActor(track);

        Label title = new Label("BOWLING", skin, "medium_outline");
        title.setAlignment(Align.center);
        title.setFontScale(.70f);
        title.setColor(1f, .90f, .48f, 1f);
        title.setBounds(7f, ROOT_HEIGHT - 35f, ROOT_WIDTH - 14f, 28f);
        title.setTouchable(Touchable.disabled);
        root.addActor(title);

        packetLayer.setBounds(10f, 17f, ROOT_WIDTH - 20f, ROOT_HEIGHT - 58f);
        packetLayer.setTouchable(Touchable.childrenOnly);
        root.addActor(packetLayer);

        waitingLabel = new Label("WAITING\nFOR NUTS...", skin);
        waitingLabel.setAlignment(Align.center);
        waitingLabel.setColor(.78f, .80f, .70f, 1f);
        waitingLabel.setBounds(7f, 118f, ROOT_WIDTH - 14f, 65f);
        waitingLabel.setTouchable(Touchable.disabled);
        root.addActor(waitingLabel);
    }

    public Group actor() {
        return root;
    }

    public void sync(List<ConveyorPacket> packets, int selectedPacketId) {
        List<ConveyorPacket> available = packets == null ? List.of()
                : packets.stream().filter(ConveyorPacket::isAvailable).toList();
        String signature = selectedPacketId + ":" + available.stream()
                .map(packet -> packet.getId() + "-" + packet.getPlantType())
                .toList();
        if (signature.equals(renderedSignature)) {
            return;
        }
        renderedSignature = signature;

        visualCards.removeIf(card -> {
            boolean keep = available.stream().anyMatch(packet -> packet.getId() == card.packetId);
            if (!keep) {
                card.remove();
            }
            return !keep;
        });

        for (ConveyorPacket packet : available) {
            MovingBowlingCard card = visualCards.stream()
                    .filter(existing -> existing.packetId == packet.getId())
                    .findFirst().orElse(null);
            if (card == null) {
                card = buildCard(packet, packet.getId() == selectedPacketId);
                card.setBounds(0f, packetLayer.getHeight() + 8f, CARD_WIDTH, CARD_HEIGHT);
                packetLayer.addActor(card);
                visualCards.add(card);
            } else {
                card.setSelected(packet.getId() == selectedPacketId);
            }
        }

        visualCards.sort((left, right) -> Integer.compare(
                indexOfPacket(available, left.packetId),
                indexOfPacket(available, right.packetId)));
        waitingLabel.setVisible(visualCards.isEmpty());
        layoutCards();
    }

    private int indexOfPacket(List<ConveyorPacket> packets, int packetId) {
        for (int index = 0; index < packets.size(); index++) {
            if (packets.get(index).getId() == packetId) {
                return index;
            }
        }
        return Integer.MAX_VALUE;
    }

    private void layoutCards() {
        if (visualCards.isEmpty()) {
            return;
        }
        float available = packetLayer.getHeight();
        float spacing = visualCards.size() == 1 ? 0f
                : Math.min(CARD_HEIGHT - 8f,
                Math.max(24f, (available - CARD_HEIGHT) / (visualCards.size() - 1f)));
        float y = 1f;
        for (int index = 0; index < visualCards.size(); index++) {
            MovingBowlingCard card = visualCards.get(index);
            card.setTarget(index % 2 == 0 ? 0f : 1.5f, y);
            card.toFront();
            y += spacing;
        }
    }

    private MovingBowlingCard buildCard(ConveyorPacket packet, boolean selected) {
        MovingBowlingCard card = new MovingBowlingCard(packet.getId());
        card.setTouchable(Touchable.enabled);

        Texture backgroundTexture = selected ? selectedTexture : readyTexture;
        if (backgroundTexture != null) {
            Image background = new Image(backgroundTexture);
            background.setScaling(Scaling.stretch);
            card.setBackgroundImage(background);
            card.add(background);
        } else {
            Image background = solid(selected
                    ? new Color(.95f, .74f, .15f, 1f)
                    : new Color(.32f, .46f, .18f, 1f));
            card.setBackgroundImage(background);
            card.add(background);
        }

        Texture iconTexture = iconLoader.apply(packet.getPlantType());
        if (iconTexture != null) {
            Image icon = new Image(iconTexture);
            icon.setScaling(Scaling.fit);
            icon.setTouchable(Touchable.disabled);
            card.add(icon);
        }

        Label marker = new Label(shortName(packet.getPlantType()), skin, "medium_outline");
        marker.setAlignment(Align.bottomRight);
        marker.setFontScale(.55f);
        marker.setColor(packet.getPlantType() == BowlingPlantType.EXPLODE_O_NUT
                ? new Color(1f, .34f, .18f, 1f)
                : new Color(1f, .94f, .62f, 1f));
        marker.setTouchable(Touchable.disabled);
        card.add(marker);

        card.addListener(new InputListener() {
            private float downX;
            private float downY;
            private boolean dragging;

            @Override
            public boolean touchDown(InputEvent event, float x, float y, int pointer, int button) {
                if (pointer != 0) {
                    return false;
                }
                downX = x;
                downY = y;
                dragging = false;
                return true;
            }

            @Override
            public void touchDragged(InputEvent event, float x, float y, int pointer) {
                if (!dragging && Vector2.dst(downX, downY, x, y) >= DRAG_THRESHOLD) {
                    dragging = handler.dragStart(packet.getId(), packet.getPlantType());
                }
                if (dragging) {
                    handler.dragMove(packet.getPlantType(), event.getStageX(), event.getStageY());
                }
            }

            @Override
            public void touchUp(InputEvent event, float x, float y, int pointer, int button) {
                if (dragging) {
                    handler.dragEnd(packet.getId(), packet.getPlantType(),
                            event.getStageX(), event.getStageY());
                } else {
                    handler.select(packet.getId(), packet.getPlantType());
                }
                dragging = false;
            }
        });
        return card;
    }

    private final class MovingBowlingCard extends Stack {
        private static final float MOVE_SPEED = 72f;
        private final int packetId;
        private float targetX;
        private float targetY;
        private Image backgroundImage;

        MovingBowlingCard(int packetId) {
            this.packetId = packetId;
        }

        void setBackgroundImage(Image image) {
            backgroundImage = image;
        }

        void setSelected(boolean selected) {
            if (backgroundImage != null && readyTexture != null) {
                backgroundImage.setColor(Color.WHITE);
                backgroundImage.setDrawable(new Image(
                        selected ? selectedTexture : readyTexture).getDrawable());
            }
        }

        void setTarget(float x, float y) {
            targetX = x;
            targetY = y;
        }

        @Override
        public void act(float delta) {
            super.act(delta);
            float step = MOVE_SPEED * Math.max(0f, delta);
            setPosition(approach(getX(), targetX, step), approach(getY(), targetY, step));
        }

        private float approach(float value, float target, float step) {
            if (value < target) {
                return Math.min(target, value + step);
            }
            return Math.max(target, value - step);
        }
    }

    private String shortName(BowlingPlantType type) {
        return switch (type) {
            case BOWLING_WALL_NUT -> "ROLL";
            case EXPLODE_O_NUT -> "BOOM";
            case GIANT_WALL_NUT -> "GIANT";
        };
    }

    private Image solid(Color color) {
        Image image = new Image(whiteTexture);
        image.setColor(color);
        image.setTouchable(Touchable.disabled);
        return image;
    }
}
