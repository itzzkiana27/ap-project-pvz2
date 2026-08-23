package screen.gameplay;

/**
 * Board-to-screen calibration contract shared by every battlefield background:
 * the four Adventure chapters ({@link BattlefieldTheme}) and the Scored Game
 * board ({@link ScoredGameBoardTheme}). {@link BattlefieldLayout} depends only
 * on this interface, so it works identically for both.
 */
public interface BoardCalibration {
    String backgroundAsset();
    float sourceWidth();
    float sourceHeight();
    float boardLeft();
    float boardTop();
    float boardRight();
    float boardBottom();
    String mowerPam();
    float mowerScale();
}