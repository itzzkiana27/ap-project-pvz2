package screen.gameplay;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import pvz.libpvz.pam.PamPlayer;

/**
 * Presentation-only ballistic animation for a real PAM zombie part.
 *
 * The actor renders one named PAM subtree with {@link PamPlayer#drawPart}, so
 * cone/bucket/helmet/newspaper pieces and the built-in particle_arm art are
 * the original PvZ2 assets rather than substitute sprites.
 */
public final class PamDetachedZombiePartActor extends Actor {
    private static final float READABILITY_SCALE = 1.12f;
    private static final float READABILITY_TIME = 1.16f;

    private final PamPlayer player;
    private final String pamPath;
    private final String clip;
    private final float clipTime;
    private final String partName;
    private final float originX;
    private final float originY;
    private final float scale;
    private final int direction;
    private final float duration;
    private final float horizontalTravel;
    private final float arcHeight;
    private final float fallDistance;
    private final float spinDegrees;

    private float age;

    public PamDetachedZombiePartActor(
            PamPlayer player,
            String pamPath,
            String clip,
            float clipTime,
            String partName,
            float originX,
            float originY,
            float scale,
            int direction,
            float duration,
            float horizontalTravel,
            float arcHeight,
            float fallDistance,
            float spinDegrees
    ) {
        this.player = player;
        this.pamPath = pamPath;
        this.clip = clip;
        this.clipTime = Math.max(0f, clipTime);
        this.partName = partName;
        this.originX = originX;
        this.originY = originY;
        // Keep the authentic PAM part, but make the brief detached effect a
        // touch easier to read during normal-speed gameplay.
        this.scale = scale * READABILITY_SCALE;
        this.direction = direction >= 0 ? 1 : -1;
        this.duration = Math.max(0.20f, duration * READABILITY_TIME);
        this.horizontalTravel = horizontalTravel * 1.10f;
        this.arcHeight = arcHeight * 1.16f;
        this.fallDistance = fallDistance * 1.08f;
        this.spinDegrees = spinDegrees;
        setTouchable(Touchable.disabled);
    }

    @Override
    public void act(float delta) {
        super.act(delta);
        age += Math.max(0f, delta);
        if (age >= duration) {
            remove();
        }
    }

    @Override
    public void draw(Batch batch, float parentAlpha) {
        if (player == null || pamPath == null || clip == null || partName == null) {
            return;
        }

        float progress = MathUtils.clamp(age / duration, 0f, 1f);
        float horizontal = -direction * horizontalTravel * progress;
        float arc = arcHeight * 4f * progress * (1f - progress);
        float fall = fallDistance * progress * progress;
        float centerX = originX + horizontal;
        float centerY = originY + arc - fall;

        float scaleX = direction < 0 ? scale : -scale;
        float angle = spinDegrees * progress;

        Matrix4 originalTransform = new Matrix4(batch.getTransformMatrix());
        Matrix4 detachedTransform = new Matrix4(originalTransform);
        detachedTransform.translate(centerX, centerY, 0f);
        detachedTransform.rotate(0f, 0f, 1f, angle);
        detachedTransform.scale(scaleX, scale, 1f);
        detachedTransform.translate(-centerX, -centerY, 0f);

        Color originalColor = new Color(batch.getColor());
        // Hold the part fully visible for most of the toss; previously it
        // started fading while the player was still trying to notice it.
        float fade = progress <= 0.86f
                ? 1f
                : 1f - (progress - 0.86f) / 0.14f;

        batch.flush();
        batch.setTransformMatrix(detachedTransform);
        batch.setColor(
                originalColor.r,
                originalColor.g,
                originalColor.b,
                originalColor.a * parentAlpha * MathUtils.clamp(fade, 0f, 1f)
        );

        player.drawPart(
                batch,
                pamPath,
                clip,
                clipTime,
                centerX,
                centerY,
                partName
        );

        batch.flush();
        batch.setColor(originalColor);
        batch.setTransformMatrix(originalTransform);
    }
}
