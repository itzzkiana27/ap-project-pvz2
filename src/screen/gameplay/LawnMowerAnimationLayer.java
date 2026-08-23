package screen.gameplay;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.math.Interpolation;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.actions.Actions;
import model.config.GameWorld;
import pvz.libpvz.pam.PamPlayer;

public final class LawnMowerAnimationLayer extends Group {
    private static final float RUN_SECONDS = 4.60f;
    private static final float ACTIVATION_SECONDS = 0.28f;

    private final BoardCalibration theme;          // was: BattlefieldTheme
    private final BattlefieldLayout layout;
    private final PamPlayer pamPlayer;
    private final FileHandle pamRoot;
    private final boolean[] previousUsed = new boolean[BattlefieldLayout.ROWS];
    private boolean primed;

    public LawnMowerAnimationLayer(
            BoardCalibration theme,                 // was: BattlefieldTheme
            BattlefieldLayout layout,
            PamPlayer pamPlayer,
            FileHandle pamRoot
    ) {
        this.theme = theme;
        this.layout = layout;
        this.pamPlayer = pamPlayer;
        this.pamRoot = pamRoot;
        setSize(1280f, 720f);
        setTouchable(com.badlogic.gdx.scenes.scene2d.Touchable.disabled);
    }

    public void prime(MowerState state, boolean preview) {     // was: GameEngine engine
        for (int row = 0; row < previousUsed.length; row++) {
            previousUsed[row] = !preview && state != null && state.isLawnMowerUsed(row);
        }
        primed = true;
    }

    public void sync(MowerState state, boolean preview) {      // was: GameEngine engine
        if (!primed) {
            prime(state, preview);
            return;
        }
        if (preview || state == null) {
            return;
        }
        for (int row = 0; row < previousUsed.length; row++) {
            boolean used = state.isLawnMowerUsed(row);
            if (used && !previousUsed[row]) {
                launch(row);
            }
            previousUsed[row] = used;
        }
    }

    private void launch(int row) {
        if (pamPlayer == null || theme.mowerPam() == null || !mowerAssetExists()) {
            return;
        }

        Rectangle start = layout.mowerBounds(row);
        Rectangle board = layout.boardBounds();
        float scale = adjustedScale();

        PamEnvironmentActor mower = new PamEnvironmentActor(
                pamPlayer, theme.mowerPam(), "transition", scale, 0f, 0f);
        mower.setBounds(start.x, start.y, start.width, start.height);
        addActor(mower);

        mower.addAction(Actions.sequence(
                Actions.delay(ACTIVATION_SECONDS),
                Actions.run(() -> mower.setClip("attack"))
        ));

        float finishX = board.x + board.width + start.width * 0.45f;
        mower.addAction(Actions.sequence(
                Actions.delay(ACTIVATION_SECONDS * 0.75f),
                Actions.moveTo(finishX, start.y, RUN_SECONDS, Interpolation.linear),
                Actions.fadeOut(0.16f),
                Actions.removeActor()
        ));
    }

    private boolean mowerAssetExists() {
        if (pamRoot == null) {
            return true;
        }
        FileHandle direct = pamRoot.child(theme.mowerPam());
        FileHandle images = pamRoot.child("IMAGES").child(theme.mowerPam());
        return direct.exists() || images.exists();
    }

    private float adjustedScale() {
        float scale = theme.mowerScale();
        // The chapter-specific bump only applies to Adventure's per-world calibration;
        // Scored Game's fixed beach mower already has its own tuned mowerScale.
        if (theme instanceof BattlefieldTheme battlefieldTheme) {
            if (battlefieldTheme.world() == GameWorld.FROSTBITE_CAVES) {
                return scale * 1.24f;
            }
            if (battlefieldTheme.world() == GameWorld.BIG_WAVE_BEACH) {
                return scale * 1.18f;
            }
        }
        return scale;
    }
}