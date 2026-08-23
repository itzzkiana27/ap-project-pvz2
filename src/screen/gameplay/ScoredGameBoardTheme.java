package screen.gameplay;

/**
 * Visual calibration for the Scored Game battlefield.
 *
 * <p>Unlike {@link BattlefieldTheme}, this is not keyed to a {@link model.config.GameWorld}
 * — the daily Scored Game always uses the same board, background, and mower regardless
 * of which chapters the player has unlocked. Board coordinates use the crop's top-left
 * pixel space; {@link BattlefieldLayout} converts them into the 1280x720 Scene2D space,
 * exactly as it does for {@link BattlefieldTheme}.</p>
 */
public final class ScoredGameBoardTheme implements BoardCalibration{

    public static final ScoredGameBoardTheme INSTANCE = new ScoredGameBoardTheme(
            "ui/gameplay/backgrounds/big_wave_beach.png",
            1365f, 768f,
            259f, 205f, 991f, 682f,
            "768/FULL/MOWERS/MOWER_BEACH/MOWER_BEACH.PAM",
            0.54f
    );

    private final String backgroundAsset;
    private final float sourceWidth;
    private final float sourceHeight;
    private final float boardLeft;
    private final float boardTop;
    private final float boardRight;
    private final float boardBottom;
    private final String mowerPam;
    private final float mowerScale;

    private ScoredGameBoardTheme(
            String backgroundAsset,
            float sourceWidth,
            float sourceHeight,
            float boardLeft,
            float boardTop,
            float boardRight,
            float boardBottom,
            String mowerPam,
            float mowerScale
    ) {
        this.backgroundAsset = backgroundAsset;
        this.sourceWidth = sourceWidth;
        this.sourceHeight = sourceHeight;
        this.boardLeft = boardLeft;
        this.boardTop = boardTop;
        this.boardRight = boardRight;
        this.boardBottom = boardBottom;
        this.mowerPam = mowerPam;
        this.mowerScale = mowerScale;
    }

    public String backgroundAsset() { return backgroundAsset; }
    public float sourceWidth() { return sourceWidth; }
    public float sourceHeight() { return sourceHeight; }
    public float boardLeft() { return boardLeft; }
    public float boardTop() { return boardTop; }
    public float boardRight() { return boardRight; }
    public float boardBottom() { return boardBottom; }
    public String mowerPam() { return mowerPam; }
    public float mowerScale() { return mowerScale; }
}