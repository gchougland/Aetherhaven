package com.hexvane.aetherhaven.townsfolk.data;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.annotation.Nullable;

/** Reconstructs an individual settlement resident from the character key kept by the pool and town saves. */
public record SettlementResidentIdentity(String model, UUID landmark, UUID original) {
    private static final List<String> FERAN_MODELS = List.of("Feran", "Feran_Civilian", "Feran_Cub", "Feran_Burrower",
        "Feran_Longtooth", "Feran_Sharptooth", "Feran_Windwalker");
    private static final List<String> FERAN_NAMES = List.of("Asha", "Kesh", "Sura", "Tavi", "Vesha", "Daro",
        "Yara", "Ravi", "Ziri", "Kiva", "Sahir", "Nara", "Miri", "Tarek", "Viri", "Kora");
    private static final List<String> FERAN_CLANS = List.of("Sandwhisker", "Dawnstep", "Sunreed", "Breezetail",
        "Emberpaw", "Dunesong", "Dustbloom", "Windrunner", "Goldleaf", "Redclay", "Brightsand", "Moonthorn");

    private static final List<String> KWEEBEC_MODELS = List.of("Kweebec_Rootling", "Kweebec_Sapling",
        "Kweebec_Sapling_Brown", "Kweebec_Sapling_Green", "Kweebec_Sapling_HardHat", "Kweebec_Sapling_Orange",
        "Kweebec_Sapling_Pink", "Kweebec_Sapling_Razorleaf", "Kweebec_Sapling_Red", "Kweebec_Sapling_Treesinger",
        "Kweebec_Sapling_Yellow", "Kweebec_Seedling", "Kweebec_Sproutling", "Kweebec_Sproutling_Blue", "Kweebec_Sproutling_Lime");
    private static final List<String> KWEEBEC_NAMES = List.of("Alder", "Aspen", "Burr", "Fern", "Hazel", "Juniper",
        "Linden", "Moss", "Pip", "Rowan", "Sorrel", "Willow");
    private static final List<String> KWEEBEC_CLANS = List.of("Acorncap", "Birchbark", "Dewleaf", "Fernwhistle",
        "Hazelroot", "Mossbank", "Reedstem", "Thistledown", "Willowbough");

    public static boolean supportsModel(String species, String model) {
        if (model == null) return false;
        return "feran".equals(species) && FERAN_MODELS.contains(model)
            || "kweebec".equals(species) && KWEEBEC_MODELS.contains(model);
    }

    public String species() {
        if (KWEEBEC_MODELS.contains(model)) return "kweebec";
        if (FERAN_MODELS.contains(model)) return "feran";
        throw new IllegalArgumentException("Unknown settlement resident model " + model);
    }

    public String characterId() {
        return species() + "_settler_" + model.toLowerCase(Locale.ROOT) + "_" + landmark + "_" + original;
    }

    public static boolean isKweebec(@Nullable String id) {
        if (id == null || id.isEmpty()) return false;
        if (id.startsWith("kweebec_settler_")) return parse(id) != null;
        var plugin = AetherhavenPlugin.get();
        if (plugin == null) return false;
        var character = plugin.getTownsfolkCharacterCatalog().byId(id);
        return character != null && "kweebec".equalsIgnoreCase(character.getRace());
    }

    @Nullable
    public static SettlementResidentIdentity parse(String id) {
        if (id == null) return null;
        boolean kweebec = id.startsWith("kweebec_settler_");
        if (!kweebec && !id.startsWith("feran_settler_")) return null;
        int start = kweebec ? "kweebec_settler_".length() : "feran_settler_".length();
        int split = id.length() - 74;
        if (split <= start || id.charAt(split) != '_' || id.charAt(split + 37) != '_') return null;
        String model = id.substring(start, split);
        for (String candidate : kweebec ? KWEEBEC_MODELS : FERAN_MODELS) {
            if (!candidate.equalsIgnoreCase(model)) continue;
            try {
                return new SettlementResidentIdentity(candidate, UUID.fromString(id.substring(split + 1, split + 37)),
                    UUID.fromString(id.substring(split + 38)));
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        return null;
    }

    @Nullable
    static TownsfolkCharacterDefinition definition(String id) {
        var settler = parse(id);
        if (settler == null) return null;
        int hash = settler.original().hashCode();
        boolean kweebec = settler.species().equals("kweebec");
        var names = kweebec ? KWEEBEC_NAMES : FERAN_NAMES;
        var clans = kweebec ? KWEEBEC_CLANS : FERAN_CLANS;
        String name = names.get(Math.floorMod(hash, names.size())) + " "
            + clans.get(Math.floorMod(Math.floorDiv(hash, names.size()), clans.size()));
        return TownsfolkCharacterDefinition.settledResident(id, name, settler.model(), settler.species());
    }
}
