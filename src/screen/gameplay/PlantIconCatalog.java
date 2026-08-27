package screen.gameplay;

import model.enums.PlantType;

import java.util.Locale;

/** One canonical mapping for the supplied collection/seed-bank plant icons. */
public final class PlantIconCatalog {
    private static final String ROOT = "ui/collection/plants/";

    private PlantIconCatalog() {
    }

    public static String assetPath(PlantType type) {
        if (type == null) {
            return null;
        }
        // The supplied repository asset is capitalized exactly this way.
        String file = type == PlantType.MELON_PULT
                ? "Melon_pult"
                : type.name().toLowerCase(Locale.ROOT);
        return ROOT + file + ".png";
    }
}
