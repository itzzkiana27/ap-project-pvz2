package service;

import model.scored.ScorePattern;

import java.util.ArrayList;
import java.util.List;

/**
 * Encodes/decodes "a MiowPoint award of a specific pattern just happened"
 * signals that {@link ScoredGameService} embeds into a {@code Result}'s
 * message, so screen code can trigger the matching notification/animation
 * without the service needing to know anything about UI.
 *
 * <p>Each marker is {@code MIOWPOINTS_AWARDED:<PATTERN_NAME>:<amount>}.
 * A single message can contain more than one marker (e.g. a tick that both
 * quick-kills and multi-kills a zombie), so parsing returns a list rather
 * than a single value.</p>
 */
public final class ScoredGameAward {

    public static final String MIOWPOINTS_AWARDED_MARKER = "MIOWPOINTS_AWARDED:";

    private ScoredGameAward() { }

    /** One "N points from this pattern were just awarded" event. */
    public record Award(ScorePattern pattern, int amount) { }

    /** Returns every award marker found in the message, in the order they appear. */
    public static List<Award> parseAwards(String message) {
        List<Award> awards = new ArrayList<>();
        if (message == null) {
            return awards;
        }
        int searchFrom = 0;
        while (true) {
            int markerIndex = message.indexOf(MIOWPOINTS_AWARDED_MARKER, searchFrom);
            if (markerIndex < 0) {
                break;
            }
            int nameStart = markerIndex + MIOWPOINTS_AWARDED_MARKER.length();
            int colon = message.indexOf(':', nameStart);
            if (colon < 0) {
                break;
            }
            int amountEnd = colon + 1;
            while (amountEnd < message.length() && Character.isDigit(message.charAt(amountEnd))) {
                amountEnd++;
            }
            if (amountEnd > colon + 1) {
                String patternName = message.substring(nameStart, colon);
                try {
                    ScorePattern pattern = ScorePattern.valueOf(patternName);
                    int amount = Integer.parseInt(message.substring(colon + 1, amountEnd));
                    awards.add(new Award(pattern, amount));
                } catch (IllegalArgumentException ignored) {
                    // Unrecognized pattern name in the marker — skip it, keep scanning
                    // the rest of the message for other valid markers.
                }
                searchFrom = amountEnd;
            } else {
                searchFrom = colon + 1;
            }
        }
        return awards;
    }

    /** Returns the message with every award marker (and its payload) removed, for display. */
    public static String stripAwardMarkers(String message) {
        if (message == null) {
            return null;
        }
        StringBuilder result = new StringBuilder();
        int cursor = 0;
        while (true) {
            int markerIndex = message.indexOf(MIOWPOINTS_AWARDED_MARKER, cursor);
            if (markerIndex < 0) {
                result.append(message, cursor, message.length());
                break;
            }
            result.append(message, cursor, markerIndex);
            int nameStart = markerIndex + MIOWPOINTS_AWARDED_MARKER.length();
            int colon = message.indexOf(':', nameStart);
            int end = markerIndex + MIOWPOINTS_AWARDED_MARKER.length();
            if (colon >= 0) {
                int amountEnd = colon + 1;
                while (amountEnd < message.length() && Character.isDigit(message.charAt(amountEnd))) {
                    amountEnd++;
                }
                if (amountEnd > colon + 1) {
                    end = amountEnd;
                }
            }
            cursor = end;
        }
        return result.toString().strip();
    }
}