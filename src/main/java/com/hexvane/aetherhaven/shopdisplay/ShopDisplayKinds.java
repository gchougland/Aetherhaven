package com.hexvane.aetherhaven.shopdisplay;

import com.hexvane.aetherhaven.tenancy.ShopFixtureCatalog;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Which kind of goods an item is, for displays that take only some (a weapon rack, an armour mannequin). Read from the
 * game's own item data first: an item with armour stats is armour, with weapon stats a weapon, with tool stats a tool.
 * Then its categories, its {@code Tags.Type} and its id, matched against {@link ShopDisplayRules} (a data file other
 * packs extend). The first kind that matches wins, in the order of {@link #ORDER}; an item that is none is
 * {@link #SMALL}.
 */
public final class ShopDisplayKinds {
    public static final String ANY = "any";
    public static final String ARMOR = "armor";
    public static final String WEAPON = "weapon";
    public static final String TOOL = "tool";
    public static final String FOOD = "food";
    public static final String MATERIAL = "material";
    public static final String SMALL = "small";
    /** The order kinds are tried in; the first match is the item's kind. */
    public static final List<String> ORDER = List.of(ARMOR, WEAPON, TOOL, FOOD, MATERIAL);

    /** What the classifier reads about one item. */
    public record Facts(@Nonnull String itemId, boolean armorStats, boolean weaponStats, boolean toolStats,
                        @Nonnull List<String> categories, @Nonnull List<String> typeTags) {}

    private ShopDisplayKinds() {}

    /** The facts of a loaded item; null when the server does not know it. */
    @Nullable
    public static Facts facts(@Nullable String itemId) {
        Item item = itemId == null ? null : Item.getAssetMap().getAsset(itemId);
        if (item == null) {
            return null;
        }
        String[] cats = item.getCategories();
        Map<String, String[]> tags = item.getData() == null ? null : item.getData().getRawTags();
        String[] type = tags == null ? null : tags.get("Type");
        return new Facts(itemId, item.getArmor() != null, item.getWeapon() != null, item.getTool() != null,
            cats == null ? List.of() : List.of(cats), type == null ? List.of() : List.of(type));
    }

    /** The kind of a loaded item; {@link #SMALL} for an item the server does not know. */
    @Nonnull
    public static String kindOf(@Nullable String itemId) {
        Facts f = facts(itemId);
        return f == null ? SMALL : kindOf(f, ShopDisplayRules.get());
    }

    /** Pure: the kind these facts make under these rules. */
    @Nonnull
    public static String kindOf(@Nonnull Facts f, @Nonnull ShopDisplayRules rules) {
        for (String kind : ORDER) {
            boolean stats = switch (kind) {
                case ARMOR -> f.armorStats();
                case WEAPON -> f.weaponStats();
                case TOOL -> f.toolStats();
                default -> false;
            };
            if (stats || matches(f, rules.kind(kind))) {
                return kind;
            }
        }
        return SMALL;
    }

    private static boolean matches(@Nonnull Facts f, @Nullable ShopDisplayRules.KindRule rule) {
        if (rule == null) {
            return false;
        }
        for (String id : rule.items()) {
            if (id.equalsIgnoreCase(f.itemId())) {
                return true;
            }
        }
        for (String prefix : rule.itemPrefixes()) {
            if (f.itemId().startsWith(prefix)) {
                return true;
            }
        }
        for (String want : rule.categories()) {
            for (String have : f.categories()) {
                // "Blocks." matches every block category; "Items.Foods" matches itself.
                if (have != null && (have.equalsIgnoreCase(want) || want.endsWith(".") && have.startsWith(want))) {
                    return true;
                }
            }
        }
        for (String want : rule.typeTags()) {
            for (String have : f.typeTags()) {
                if (want.equalsIgnoreCase(have)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Pure: may a display that takes these kinds hold an item of this kind? */
    public static boolean accepts(@Nonnull List<String> takes, @Nonnull String kind) {
        for (String t : takes) {
            String k = t.toLowerCase(Locale.ROOT);
            if (ANY.equals(k) || k.equals(kind)) {
                return true;
            }
        }
        return false;
    }

    /** May this display block hold this item? A block with no layout takes anything, as the Shop Spot always has. */
    public static boolean displayAccepts(@Nullable String blockId, @Nullable String itemId) {
        ShopFixtureCatalog.Fixture fixture = ShopFixtureCatalog.get(blockId);
        return fixture == null || accepts(fixture.accepts(), kindOf(itemId));
    }
}
