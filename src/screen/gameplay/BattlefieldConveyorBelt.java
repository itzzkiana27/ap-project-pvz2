package screen.gameplay;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.InputListener;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Stack;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Scaling;
import pvz.libpvz.textures.TextureBank;
import model.enums.PlantType;
import model.miniGame.SeedPacket;
import model.sim.adventure.AdventureRuntimeState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Phase-2 view for Adventure conveyor-belt levels.
 *
 * <p>The model stores packets as counts per plant type.  This actor mirrors
 * those counts as draggable seed packets.  Planting still goes through the
 * existing {@link controller.BoardController}; the belt never changes model
 * state directly.</p>
 */
public final class BattlefieldConveyorBelt {
    private static final float ROOT_X = 12f;
    private static final float ROOT_Y = 130f;
    private static final float ROOT_WIDTH = 94f;
    private static final float ROOT_HEIGHT = 410f;
    private static final float CARD_WIDTH = 76f;
    private static final float CARD_HEIGHT = 58f;
    private static final float DRAG_THRESHOLD = 5f;

    /*
     * Keep the whole conveyor inside the left-side HUD-safe corridor. The top
     * now ends at y=540, well below the sun counter (starts at y=654), while
     * the bottom starts at y=130, safely above the Plant Food bank. The taller
     * middle section also lets normal packet counts sit without card overlap.
     */

    private final Texture whiteTexture;
    private final Texture cardTexture;
    private final Texture selectedCardTexture;
    private final Skin skin;
    private final Function<PlantType, Texture> iconLoader;
    private final BattlefieldSeedBank.SeedDragHandler dragHandler;

    private final Group root = new Group();
    private final Group packetLayer = new Group();
    private final Label waitingLabel;
    private final List<MovingPacketCard> adventureCards = new ArrayList<>();
    private final List<InventoryCard> inventoryCards = new ArrayList<>();
    private String renderedSignature = "";
    private DisplayMode displayMode = DisplayMode.NONE;

    private enum DisplayMode {
        NONE,
        ADVENTURE,
        INVENTORY
    }

    public BattlefieldConveyorBelt(
            Texture whiteTexture,
            Texture cardTexture,
            Skin skin,
            Function<PlantType, Texture> iconLoader,
            BattlefieldSeedBank.SeedDragHandler dragHandler
    ) {
        this(whiteTexture, cardTexture, cardTexture, skin, iconLoader, dragHandler);
    }

    public BattlefieldConveyorBelt(
            Texture whiteTexture,
            Texture cardTexture,
            Texture selectedCardTexture,
            Skin skin,
            Function<PlantType, Texture> iconLoader,
            BattlefieldSeedBank.SeedDragHandler dragHandler
    ) {
        this(whiteTexture, cardTexture, selectedCardTexture, skin, iconLoader, dragHandler, null);
    }

    public BattlefieldConveyorBelt(
            Texture whiteTexture,
            Texture cardTexture,
            Texture selectedCardTexture,
            Skin skin,
            Function<PlantType, Texture> iconLoader,
            BattlefieldSeedBank.SeedDragHandler dragHandler,
            TextureBank textureBank
    ) {
        this.whiteTexture = whiteTexture;
        this.cardTexture = cardTexture;
        this.selectedCardTexture = selectedCardTexture == null
                ? cardTexture : selectedCardTexture;
        this.skin = skin;
        this.iconLoader = iconLoader;
        this.dragHandler = dragHandler;

        root.setBounds(ROOT_X, ROOT_Y, ROOT_WIDTH, ROOT_HEIGHT);
        root.setTouchable(Touchable.childrenOnly);

        Image shadow = solid(new Color(0f, 0f, 0f, 0.50f));
        shadow.setBounds(4f, -4f, ROOT_WIDTH, ROOT_HEIGHT);
        root.addActor(shadow);

        AnimatedConveyorTrackActor track = new AnimatedConveyorTrackActor(whiteTexture, textureBank);
        track.setBounds(0f, 0f, ROOT_WIDTH, ROOT_HEIGHT);
        root.addActor(track);

        Label title = new Label("CONVEYOR", skin, "medium_outline");
        title.setAlignment(Align.center);
        title.setFontScale(0.72f);
        title.setColor(1f, 0.90f, 0.48f, 1f);
        title.setBounds(7f, ROOT_HEIGHT - 35f, ROOT_WIDTH - 14f, 28f);
        title.setTouchable(Touchable.disabled);
        root.addActor(title);

        packetLayer.setBounds(8f, 20f, ROOT_WIDTH - 16f, ROOT_HEIGHT - 60f);
        packetLayer.setTouchable(Touchable.childrenOnly);
        root.addActor(packetLayer);

        waitingLabel = new Label("WAITING\nFOR PLANTS...", skin);
        waitingLabel.setAlignment(Align.center);
        waitingLabel.setColor(0.78f, 0.80f, 0.70f, 1f);
        waitingLabel.setBounds(7f, 115f, ROOT_WIDTH - 14f, 70f);
        waitingLabel.setTouchable(Touchable.disabled);
        root.addActor(waitingLabel);
    }

    public Group actor() {
        return root;
    }

    /** Mirrors the model counts as individual packets that ride down and stack on the belt. */
    public void sync(AdventureRuntimeState state) {
        switchMode(DisplayMode.ADVENTURE);
        String signature = state == null ? "none" : state.getConveyorPackets().toString();
        if (signature.equals(renderedSignature)) {
            return;
        }
        renderedSignature = signature;

        Map<PlantType, Integer> desired = state == null
                ? Map.of() : state.getConveyorPackets();
        reconcileAdventureCards(desired);
        waitingLabel.setVisible(adventureCards.isEmpty());
        layoutMovingCards(adventureCards);
    }

    /** Shows the exact Vasebreaker packets and gives them the same moving-stack presentation. */
    public void syncInventory(
            List<SeedPacket> packets,
            int selectedPacketId,
            BiConsumer<Integer, PlantType> selectionHandler
    ) {
        switchMode(DisplayMode.INVENTORY);
        List<SeedPacket> collected = packets == null ? List.of()
                : packets.stream()
                .filter(packet -> packet.getState() == SeedPacket.State.COLLECTED)
                .toList();
        String signature = "inventory:" + selectedPacketId + ':' + collected.stream()
                .map(packet -> packet.getId() + "-" + packet.getPlantType())
                .toList();
        if (signature.equals(renderedSignature)) {
            return;
        }
        renderedSignature = signature;

        inventoryCards.removeIf(card -> {
            boolean keep = collected.stream().anyMatch(packet -> packet.getId() == card.packetId);
            if (!keep) {
                card.remove();
            }
            return !keep;
        });

        for (SeedPacket packet : collected) {
            InventoryCard existing = inventoryCards.stream()
                    .filter(card -> card.packetId == packet.getId())
                    .findFirst().orElse(null);
            if (existing == null) {
                InventoryCard card = buildInventoryCard(
                        packet.getId(),
                        packet.getPlantType(),
                        packet.getId() == selectedPacketId,
                        () -> selectionHandler.accept(packet.getId(), packet.getPlantType()));
                card.setBounds(1f, packetLayer.getHeight() + 8f, CARD_WIDTH, CARD_HEIGHT);
                packetLayer.addActor(card);
                inventoryCards.add(card);
            } else {
                existing.setSelected(packet.getId() == selectedPacketId);
            }
        }

        inventoryCards.sort((left, right) -> Integer.compare(
                indexOfPacket(collected, left.packetId),
                indexOfPacket(collected, right.packetId)));
        waitingLabel.setVisible(inventoryCards.isEmpty());
        layoutMovingCards(inventoryCards);
    }

    private int indexOfPacket(List<SeedPacket> packets, int packetId) {
        for (int index = 0; index < packets.size(); index++) {
            if (packets.get(index).getId() == packetId) {
                return index;
            }
        }
        return Integer.MAX_VALUE;
    }

    private void reconcileAdventureCards(Map<PlantType, Integer> desired) {
        for (PlantType type : PlantType.values()) {
            int wanted = Math.max(0, desired.getOrDefault(type, 0));
            int current = (int) adventureCards.stream()
                    .filter(card -> card.type == type)
                    .count();
            while (current > wanted) {
                MovingPacketCard removed = adventureCards.stream()
                        .filter(card -> card.type == type)
                        .findFirst().orElse(null);
                if (removed == null) {
                    break;
                }
                adventureCards.remove(removed);
                removed.remove();
                current--;
            }
            while (current < wanted) {
                MovingPacketCard card = buildPacket(type);
                card.setBounds(1f, packetLayer.getHeight() + 8f, CARD_WIDTH, CARD_HEIGHT);
                packetLayer.addActor(card);
                adventureCards.add(card);
                current++;
            }
        }
    }

    private void layoutMovingCards(List<? extends MovingPacketCard> cards) {
        if (cards.isEmpty()) {
            return;
        }
        float available = packetLayer.getHeight();
        // Use true non-overlapping spacing whenever the belt has enough room.
        // Only compress the stack when an unusually large backlog physically
        // cannot fit; the previous CARD_HEIGHT - 8 cap forced every multi-card
        // conveyor to overlap even with plenty of empty space.
        float idealSpacing = CARD_HEIGHT + 4f;
        float spacing = cards.size() == 1 ? 0f
                : Math.min(idealSpacing,
                Math.max(28f, (available - CARD_HEIGHT) / (cards.size() - 1f)));
        float y = 1f;
        for (int index = 0; index < cards.size(); index++) {
            MovingPacketCard card = cards.get(index);
            float staggerX = index % 2 == 0 ? 1f : 2.5f;
            card.setTarget(staggerX, y);
            card.toFront();
            y += spacing;
        }
    }

    private void switchMode(DisplayMode wanted) {
        if (displayMode == wanted) {
            return;
        }
        displayMode = wanted;
        renderedSignature = "";
        adventureCards.clear();
        inventoryCards.clear();
        packetLayer.clearChildren();
    }

    private MovingPacketCard buildPacket(PlantType type) {
        MovingPacketCard card = new MovingPacketCard(type);
        decorateCard(card, false, null);
        return card;
    }

    private InventoryCard buildInventoryCard(
            int packetId,
            PlantType type,
            boolean selected,
            Runnable onClick
    ) {
        InventoryCard card = new InventoryCard(packetId, type);
        decorateCard(card, selected, onClick);
        return card;
    }

    private void decorateCard(MovingPacketCard stack, boolean selected, Runnable onClick) {
        PlantType type = stack.type;
        stack.setTouchable(Touchable.enabled);

        Image background = new Image(selected ? selectedCardTexture : cardTexture);
        background.setTouchable(Touchable.disabled);
        stack.setBackgroundImage(background);
        stack.add(background);

        Table content = new Table();
        content.setTouchable(Touchable.disabled);

        Image icon = new Image(iconLoader.apply(type));
        icon.setScaling(Scaling.fit);
        icon.setTouchable(Touchable.disabled);
        content.add(icon).size(52f, 42f).padTop(2f);
        stack.add(content);

        stack.addListener(new InputListener() {
            private int activePointer = -1;
            private float pressX;
            private float pressY;
            private boolean dragging;

            @Override
            public boolean touchDown(InputEvent event, float x, float y, int pointer, int button) {
                if (button != com.badlogic.gdx.Input.Buttons.LEFT || activePointer != -1) {
                    return false;
                }
                activePointer = pointer;
                pressX = x;
                pressY = y;
                dragging = false;
                event.stop();
                return true;
            }

            @Override
            public void touchDragged(InputEvent event, float x, float y, int pointer) {
                if (pointer != activePointer) {
                    return;
                }
                if (!dragging) {
                    float dx = x - pressX;
                    float dy = y - pressY;
                    if (Math.abs(dx) < DRAG_THRESHOLD && Math.abs(dy) < DRAG_THRESHOLD) {
                        return;
                    }
                    dragging = dragHandler != null && dragHandler.onDragStart(type);
                    if (!dragging) {
                        activePointer = -1;
                        return;
                    }
                    stack.setColor(1f, 1f, 1f, 0.52f);
                }
                dragHandler.onDragMove(type, event.getStageX(), event.getStageY());
            }

            @Override
            public void touchUp(InputEvent event, float x, float y, int pointer, int button) {
                if (pointer != activePointer) {
                    return;
                }
                activePointer = -1;
                boolean wasDragging = dragging;
                dragging = false;
                stack.setColor(Color.WHITE);
                if (wasDragging) {
                    dragHandler.onDragEnd(type, event.getStageX(), event.getStageY());
                } else if (onClick != null) {
                    onClick.run();
                }
            }
        });
    }

    private class MovingPacketCard extends Stack {
        private static final float MOVE_SPEED = 72f;
        final PlantType type;
        private float targetX;
        private float targetY;
        private Image backgroundImage;

        MovingPacketCard(PlantType type) {
            this.type = type;
        }

        void setBackgroundImage(Image backgroundImage) {
            this.backgroundImage = backgroundImage;
        }

        void setSelected(boolean selected) {
            if (backgroundImage != null) {
                backgroundImage.setDrawable(new Image(
                        selected ? selectedCardTexture : cardTexture).getDrawable());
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

    private final class InventoryCard extends MovingPacketCard {
        private final int packetId;

        InventoryCard(int packetId, PlantType type) {
            super(type);
            this.packetId = packetId;
        }
    }

    private Image solid(Color color) {
        Image image = new Image(whiteTexture);
        image.setColor(color);
        image.setTouchable(Touchable.disabled);
        return image;
    }
}