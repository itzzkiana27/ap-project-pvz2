package screen;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.scenes.scene2d.Actor;
import pvz.libpvz.pam.PamPlayer;

/** Scene2D wrapper for authentic PvZ2 world-map node PAMs. */
final class PamWorldMapNodeActor extends Actor {
    private static final float FIT_PADDING = 0.96f;

    private final PamPlayer player;
    private final String pamPath;
    private final String clip;
    private float stateTime;
    private Rectangle clipBounds;
    private float clipDuration;
    private boolean boundsResolved;

    PamWorldMapNodeActor(PamPlayer player, String pamPath, String clip) {
        this.player = player;
        this.pamPath = pamPath;
        this.clip = clip;
    }

    @Override
    public void act(float delta) {
        super.act(delta);
        stateTime += delta;
    }

    @Override
    public void draw(Batch batch, float parentAlpha) {
        super.draw(batch, parentAlpha);
        if (player == null || pamPath == null || clip == null
                || getWidth() <= 0f || getHeight() <= 0f) {
            return;
        }

        resolveBounds();
        if (clipBounds == null || clipBounds.width <= 0f || clipBounds.height <= 0f) {
            return;
        }

        float scale = Math.min(
                getWidth() / clipBounds.width,
                getHeight() / clipBounds.height
        ) * FIT_PADDING;

        float boundsCenterX = clipBounds.x + clipBounds.width * 0.5f;
        float boundsCenterY = clipBounds.y + clipBounds.height * 0.5f;
        float drawX = getX() + getWidth() * 0.5f - boundsCenterX * scale;
        // PAM coordinates are Y-down; PamPlayer flips Y while drawing.
        float drawY = getY() + getHeight() * 0.5f + boundsCenterY * scale;

        Color batchColor = batch.getColor();
        float oldR = batchColor.r;
        float oldG = batchColor.g;
        float oldB = batchColor.b;
        float oldA = batchColor.a;
        Color actorColor = getColor();
        batch.setColor(
                oldR * actorColor.r,
                oldG * actorColor.g,
                oldB * actorColor.b,
                oldA * actorColor.a * parentAlpha
        );
        boolean completedState = "finished".equals(clip);
        float drawTime = completedState
                ? Math.max(0f, clipDuration - 0.0001f)
                : stateTime;
        player.draw(batch, pamPath, clip, drawTime,
                drawX, drawY, scale, scale, !completedState);
        batch.setColor(oldR, oldG, oldB, oldA);
    }

    private void resolveBounds() {
        if (boundsResolved) {
            return;
        }
        boundsResolved = true;
        try {
            clipBounds = player.bounds(pamPath, clip);
            clipDuration = player.clipDurationSeconds(pamPath, clip);
        } catch (RuntimeException ex) {
            clipBounds = null;
        }
    }
}
