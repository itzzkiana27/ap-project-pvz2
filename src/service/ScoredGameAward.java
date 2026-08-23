package service;

/**
 * Encodes/decodes the "a new MiowPoint record was just set" signal that
 * {@link ScoredGameService} embeds into a {@code Result}'s message so screen
 * code can trigger a notification/animation without the service needing to
 * know anything about UI.
 *
 * <p>The marker is embedded as plain text inside the existing message rather
 * than as a separate field, since {@code Result} only exposes a single
 * message string. Parsing is separator-agnostic (it doesn't assume messages
 * are newline-joined) so it keeps working regardless of how
 * {@code appendToMessage} joins entries.</p>
 */
public final class ScoredGameAward {

    public static final String MIOWPOINTS_AWARDED_MARKER = "MIOWPOINTS_AWARDED:";

    private ScoredGameAward() { }

    /** Returns the awarded amount if the message contains the marker, else null. */
    public static Integer parseAwardedAmount(String message) {
        if (message == null) {
            return null;
        }
        int markerIndex = message.indexOf(MIOWPOINTS_AWARDED_MARKER);
        if (markerIndex < 0) {
            return null;
        }
        int start = markerIndex + MIOWPOINTS_AWARDED_MARKER.length();
        int end = start;
        while (end < message.length() && Character.isDigit(message.charAt(end))) {
            end++;
        }
        if (end == start) {
            return null;
        }
        try {
            return Integer.parseInt(message.substring(start, end));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /** Returns the message with the marker (and its digits) removed, for display. */
    public static String stripAwardMarker(String message) {
        if (message == null) {
            return null;
        }
        int markerIndex = message.indexOf(MIOWPOINTS_AWARDED_MARKER);
        if (markerIndex < 0) {
            return message;
        }
        int end = markerIndex + MIOWPOINTS_AWARDED_MARKER.length();
        while (end < message.length() && Character.isDigit(message.charAt(end))) {
            end++;
        }
        String result = message.substring(0, markerIndex) + message.substring(end);
        return result.strip();
    }
}