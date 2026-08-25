package screen.gameplay;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.math.Interpolation;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.actions.Actions;
import model.sim.SimulationWorld;
import pvz.libpvz.pam.PamPlayer;

/** Adventure-style idle and activation mower visuals backed by a SimulationWorld. */
public final class MiniGameMowerLayer extends Group {
    private static final float ACTIVATION_SECONDS = .28f;
    private static final float RUN_SECONDS = 4.60f;

    private final BattlefieldTheme theme;
    private final BattlefieldLayout layout;
    private final PamPlayer pamPlayer;
    private final FileHandle pamRoot;
    private final PamEnvironmentActor[] idleMowers =
            new PamEnvironmentActor[BattlefieldLayout.ROWS];
    private final boolean[] previousUsed = new boolean[BattlefieldLayout.ROWS];

    public MiniGameMowerLayer(
            BattlefieldTheme theme,
            BattlefieldLayout layout,
            PamPlayer pamPlayer,
            FileHandle pamRoot,
            SimulationWorld world
    ) {
        this.theme = theme;
        this.layout = layout;
        this.pamPlayer = pamPlayer;
        this.pamRoot = pamRoot;
        setSize(1280f, 720f);
        setTouchable(Touchable.disabled);

        for (int row = 0; row < BattlefieldLayout.ROWS; row++) {
            previousUsed[row] = world != null && world.isLawnMowerUsed(row);
            if (!previousUsed[row]) {
                idleMowers[row] = createMower(row, "idle");
                if (idleMowers[row] != null) {
                    addActor(idleMowers[row]);
                }
            }
        }
    }

    public void sync(SimulationWorld world) {
        if (world == null) {
            return;
        }
        for (int row = 0; row < BattlefieldLayout.ROWS; row++) {
            boolean used = world.isLawnMowerUsed(row);
            if (used && !previousUsed[row]) {
                if (idleMowers[row] != null) {
                    idleMowers[row].remove();
                    idleMowers[row] = null;
                }
                launch(row);
            }
            previousUsed[row] = used;
        }
    }

    private PamEnvironmentActor createMower(int row, String clip) {
        if (pamPlayer == null || theme.mowerPam() == null || !assetExists()) {
            return null;
        }
        Rectangle bounds = layout.mowerBounds(row);
        PamEnvironmentActor mower = new PamEnvironmentActor(
                pamPlayer, theme.mowerPam(), clip,
                theme.mowerScale(), 0f, 0f);
        mower.setTouchable(Touchable.disabled);
        mower.setBounds(bounds.x, bounds.y, bounds.width, bounds.height);
        return mower;
    }

    private void launch(int row) {
        PamEnvironmentActor mower = createMower(row, "transition");
        if (mower == null) {
            return;
        }
        addActor(mower);
        mower.addAction(Actions.sequence(
                Actions.delay(ACTIVATION_SECONDS),
                Actions.run(() -> mower.setClip("attack"))
        ));
        Rectangle board = layout.boardBounds();
        float finishX = board.x + board.width + mower.getWidth() * .45f;
        mower.addAction(Actions.sequence(
                Actions.delay(ACTIVATION_SECONDS * .75f),
                Actions.moveTo(finishX, mower.getY(), RUN_SECONDS, Interpolation.linear),
                Actions.fadeOut(.16f),
                Actions.removeActor()
        ));
    }

    private boolean assetExists() {
        if (pamRoot == null) {
            return true;
        }
        return pamRoot.child(theme.mowerPam()).exists()
                || pamRoot.child("IMAGES").child(theme.mowerPam()).exists();
    }
}