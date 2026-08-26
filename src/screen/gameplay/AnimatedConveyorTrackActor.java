package screen.gameplay;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import pvz.libpvz.textures.TextureBank;

/**
 * Draws the authentic PvZ2 conveyor artwork and scrolls the belt texture.
 * Falls back to the previous simple dark panel when atlas assets are missing.
 */
final class AnimatedConveyorTrackActor extends Actor {
    private static final String BELT_IMAGE = "IMAGE_UI_CONVEYOR_CONVEYOR_BELT";
    private static final String SIDE_IMAGE = "IMAGE_UI_CONVEYOR_CONVEYOR_SIDE";
    private static final String TOP_IMAGE = "IMAGE_UI_CONVEYOR_CONVEYOR_TOP";
    private static final float BELT_SPEED = 26f;

    private final Texture fallbackWhite;
    private final TextureRegion belt;
    private final TextureRegion side;
    private final TextureRegion top;
    private float scroll;

    AnimatedConveyorTrackActor(Texture fallbackWhite, TextureBank textureBank) {
        this.fallbackWhite = fallbackWhite;
        belt = region(textureBank, BELT_IMAGE);
        side = region(textureBank, SIDE_IMAGE);
        top = region(textureBank, TOP_IMAGE);
        setTouchable(Touchable.disabled);
    }

    @Override
    public void act(float delta) {
        super.act(delta);
        if (belt == null || belt.getRegionWidth() <= 0 || belt.getRegionHeight() <= 0) {
            return;
        }
        float beltWidth = Math.max(1f, getWidth() - 12f);
        float tileHeight = belt.getRegionHeight() * beltWidth / belt.getRegionWidth();
        scroll = (scroll + Math.max(0f, delta) * BELT_SPEED) % Math.max(1f, tileHeight);
    }

    @Override
    public void draw(Batch batch, float parentAlpha) {
        Color previous = batch.getColor();
        float oldR = previous.r;
        float oldG = previous.g;
        float oldB = previous.b;
        float oldA = previous.a;
        Color tint = getColor();
        batch.setColor(tint.r, tint.g, tint.b, tint.a * parentAlpha);

        if (belt == null || side == null || top == null) {
            drawFallback(batch, tint.a * parentAlpha);
        } else {
            drawAuthenticTrack(batch);
        }
        batch.setColor(oldR, oldG, oldB, oldA);
    }

    private void drawAuthenticTrack(Batch batch) {
        float sideWidth = 6f;
        float beltX = getX() + sideWidth;
        float beltWidth = Math.max(1f, getWidth() - sideWidth * 2f);
        float tileHeight = belt.getRegionHeight() * beltWidth / belt.getRegionWidth();
        float firstY = getY() - scroll;
        for (float y = firstY; y < getY() + getHeight(); y += tileHeight) {
            batch.draw(belt, beltX, y, beltWidth, tileHeight + 0.5f);
        }

        batch.draw(side, getX(), getY(), sideWidth, getHeight());
        batch.draw(side, getX() + getWidth() - sideWidth, getY(), sideWidth, getHeight());

        float topHeight = top.getRegionHeight() * getWidth() / top.getRegionWidth();
        batch.draw(top, getX(), getY() + getHeight() - topHeight,
                getWidth(), topHeight);
    }

    private void drawFallback(Batch batch, float alpha) {
        if (fallbackWhite == null) {
            return;
        }
        float x = getX();
        float y = getY();
        batch.setColor(0.10f, 0.12f, 0.08f, alpha);
        batch.draw(fallbackWhite, x, y, getWidth(), getHeight());
        batch.setColor(0.67f, 0.55f, 0.24f, alpha);
        batch.draw(fallbackWhite, x + 3f, y, 4f, getHeight());
        batch.draw(fallbackWhite, x + getWidth() - 7f, y, 4f, getHeight());
    }

    private static TextureRegion region(TextureBank textureBank, String id) {
        if (textureBank == null) {
            return null;
        }
        try {
            return textureBank.region(id);
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
