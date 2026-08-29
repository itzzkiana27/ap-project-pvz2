package network.protocol.match;

/** The exact prepared messages, emojis and bonus animated stickers. */
public enum ReactionType {
    GOOD_GAME("TEXT", "Good game!"),
    WELL_PLAYED("TEXT", "Well played!"),
    WATCH_OUT("TEXT", "Watch out!"),
    SMILE("EMOJI", "😊"),
    ANGRY("EMOJI", "😠"),
    BRAIN("EMOJI", "🧠"),
    SUNFLOWER_WAVE("STICKER", "Sunflower wave"),
    ZOMBIE_DANCE("STICKER", "Zombie dance"),
    BRAIN_PARTY("STICKER", "Brain party");

    private final String category;
    private final String displayText;

    ReactionType(String category, String displayText) {
        this.category = category;
        this.displayText = displayText;
    }

    public String getCategory() {
        return category;
    }

    public String getDisplayText() {
        return displayText;
    }

    public static ReactionType fromId(String id) {
        if (id == null || id.isBlank()) return null;
        try {
            return valueOf(id.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
