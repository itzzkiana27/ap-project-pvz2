package screen.gameplay;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import pvz.libpvz.pam.PamPlayer;

/**
 * Draws the stationary "waiting" mower in each lane, mirroring
 * BattlefieldEnvironmentLayer.addMowers() but decoupled from GameWorld/BattlefieldTheme
 * so it also works for Scored Game. A row's idle mower disappears the instant
 * MowerState reports it used — LawnMowerAnimationLayer takes over the sweep from there.
 */
public final class MowerIdleLayer extends Group {
    private final BoardCalibration theme;
    private final BattlefieldLayout layout;
    private final PamPlayer pamPlayer;
    private final FileHandle pamRoot;
    private final Texture whiteTexture;

    private final PamEnvironmentActor[] idleActors = new PamEnvironmentActor[BattlefieldLayout.ROWS];
    private final boolean[] previousUsed = new boolean[BattlefieldLayout.ROWS];
    private boolean primed;

    public MowerIdleLayer(
            BoardCalibration theme,
            BattlefieldLayout layout,
            PamPlayer pamPlayer,
            FileHandle pamRoot,
            Texture whiteTexture
    ) {
        this.theme = theme;
        this.layout = layout;
        this.pamPlayer = pamPlayer;
        this.pamRoot = pamRoot;
        this.whiteTexture = whiteTexture;
        setSize(1280f, 720f);
        setTouchable(com.badlogic.gdx.scenes.scene2d.Touchable.disabled);
    }

    public void sync(MowerState state, boolean preview) {
        for (int row = 0; row < BattlefieldLayout.ROWS; row++) {
            boolean used = !preview && state != null && state.isLawnMowerUsed(row);
            if (!primed || used != previousUsed[row]) {
                if (used) {
                    removeIdle(row);
                } else {
                    spawnIdle(row);
                }
                previousUsed[row] = used;
            }
        }
        primed = true;
    }

    private void spawnIdle(int row) {
        removeIdle(row);
        Rectangle bounds = layout.mowerBounds(row);
        float scale = theme.mowerScale();

        boolean exists = mowerAssetExists();
        System.out.println("[MowerIdle] row=" + row
                + " pamPlayer=" + (pamPlayer != null)
                + " mowerPam=" + theme.mowerPam()
                + " assetExists=" + exists
                + " bounds=" + bounds);

        if (pamPlayer != null && theme.mowerPam() != null && exists) {
            PamEnvironmentActor actor = new PamEnvironmentActor(
                    pamPlayer, theme.mowerPam(), "idle", scale, 0f, 0f);
            actor.setBounds(bounds.x, bounds.y, bounds.width, bounds.height);
            addActor(actor);
            idleActors[row] = actor;
            System.out.println("[MowerIdle] row=" + row + " spawned PAM actor, visible=" + actor.isVisible());
        } else {
            System.out.println("[MowerIdle] row=" + row + " falling back to plain box");
            addFallbackMower(row, bounds);
        }
    }

    private void removeIdle(int row) {
        if (idleActors[row] != null) {
            idleActors[row].remove();
            idleActors[row] = null;
        }
    }

    private void addFallbackMower(int row, Rectangle bounds) {
        if (whiteTexture == null) {
            return;
        }
        Image mower = new Image(whiteTexture);
        mower.setColor(0.92f, 0.86f, 0.47f, 0.78f);
        mower.setBounds(bounds.x + bounds.width * 0.14f,
                bounds.y + bounds.height * 0.32f,
                bounds.width * 0.72f, bounds.height * 0.36f);
        addActor(mower);
        // Fallback uses a plain Image, not PamEnvironmentActor, so it isn't
        // tracked in idleActors[]; acceptable since removeIdle only fires on a
        // used-transition and this path only runs when assets are missing anyway.
    }

    private boolean mowerAssetExists() {
        if (pamRoot == null) return true;
        try {
            FileHandle direct = pamRoot.child(theme.mowerPam());
            FileHandle images = pamRoot.child("IMAGES").child(theme.mowerPam());
            boolean result = direct.exists() || images.exists();
            System.out.println("[MowerIdle] direct=" + direct.path() + " exists=" + direct.exists()
                    + " images=" + images.path() + " exists=" + images.exists());
            return result;
        } catch (Exception e) {
            System.out.println("[MowerIdle] asset check threw: " + e);
            return false;
        }
    }
}