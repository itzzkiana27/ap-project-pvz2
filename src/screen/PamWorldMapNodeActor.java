package screen;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.scenes.scene2d.Actor;
import pvz.libpvz.pam.PamPlayer;

/** Scene2D wrapper for authentic PvZ2 world-map node PAMs. */
final class PamWorldMapNodeActor extends Actor {
    private static final float AUTHORED_WIDTH = 118f;
    private static final float AUTHORED_HEIGHT = 72f;

    private final PamPlayer player;
    private final String pamPath;
    private final String clip;
    private float stateTime;
    private float clipDuration;
    private boolean durationResolved;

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

        // Glow and ray bounds vary by clip, but the authored node body is
        // consistently about 118x72. Size by the body so every state matches.
        float scale = Math.min(getWidth() / AUTHORED_WIDTH,
                getHeight() / AUTHORED_HEIGHT);
        float drawX = getX() + getWidth() * 0.5f;
        float drawY = getY() + getHeight() * 0.5f;
        resolveDuration();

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
                ? Math.max(0f, clipDuration - 0.0001f) : stateTime;
        player.draw(batch, pamPath, clip, drawTime,
                drawX, drawY, scale, scale, !completedState);
        batch.setColor(oldR, oldG, oldB, oldA);
    }

    private void resolveDuration() {
        if (durationResolved) return;
        durationResolved = true;
        try {
            clipDuration = player.clipDurationSeconds(pamPath, clip);
        } catch (RuntimeException ignored) {
            clipDuration = 0f;
        }
    }
}
