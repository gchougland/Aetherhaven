package com.hexvane.aetherhaven.stables.mount;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Every look a mount of one kind can have, found in the loaded model assets rather than listed by hand, so a pack that
 * adds coats, manes or tack for the same model shows up in the designer by itself.
 *
 * <ul>
 *   <li><b>Coats</b>: every model asset drawing the same {@code .blockymodel} as the mount's appearance, one per texture
 *       and gradient. Assets that differ only in their default attachments (Horse and Horse_Tamed) are one coat.</li>
 *   <li><b>Sets</b>: each {@code RandomAttachmentSets} entry of any of those assets ({@code Hair}), its entries the
 *       options.</li>
 *   <li><b>Extras</b>: each default attachment of any of those assets ({@code Saddle}), worn or left off.</li>
 *   <li><b>Colours</b>: a chosen coat or attachment with a {@code GradientSet} offers that set's gradients.</li>
 * </ul>
 *
 * <p>A design is saved as picks, group id to option id ({@code coat}, {@code set:Hair}, {@code add:Saddle},
 * {@code tint:set:Hair}). {@link #resolve} turns picks into the model to spawn; a pick a removed pack no longer offers
 * falls back for that part alone. Pure data, so it is tested without the engine.
 */
public final class MountDesignPlan {
    public static final String COAT = "coat";
    public static final String SET = "set:";
    public static final String ADD = "add:";
    public static final String TINT = "tint:";
    public static final String ON = "on";
    public static final String OFF = "off";

    public enum Kind { COAT, SET, EXTRA, COLOUR }

    /** One attachment as a model asset names it. */
    public record Attachment(@Nullable String model, @Nullable String texture, @Nullable String gradientSet, @Nullable String gradientId) {
        /** The file name of its model without the extension: {@code Saddle}. */
        @Nonnull
        public String name() {
            String path = model == null ? "" : model.replace('\\', '/');
            String file = path.substring(path.lastIndexOf('/') + 1);
            int dot = file.indexOf('.');
            return dot > 0 ? file.substring(0, dot) : file;
        }

        boolean drawn() {
            return model != null && !model.isBlank() && texture != null && !texture.isBlank();
        }

        @Nonnull
        Attachment tinted(@Nullable String id) {
            return id == null || gradientSet == null ? this : new Attachment(model, texture, gradientSet, id);
        }

        @Nonnull
        String key() {
            return lower(model) + "|" + lower(texture) + "|" + lower(gradientSet) + "|" + lower(gradientId);
        }
    }

    /** One model asset, as much of it as the designer needs. */
    public record Asset(
        @Nonnull String id,
        @Nullable String model,
        @Nullable String texture,
        @Nullable String gradientSet,
        @Nullable String gradientId,
        @Nonnull List<Attachment> defaults,
        @Nonnull Map<String, Map<String, Attachment>> sets
    ) {
        @Nonnull
        String coatKey() {
            return lower(texture) + "|" + lower(gradientSet) + "|" + lower(gradientId);
        }
    }

    /**
     * One tile. {@code name} is the raw name to label it by (an asset id, a set entry, an attachment name, a gradient
     * id); the page translates it. A swatch comes from {@code texture}, or from the gradient when one is named.
     */
    public record Option(
        @Nonnull String id,
        @Nonnull String name,
        @Nullable String texture,
        @Nullable String gradientSet,
        @Nullable String gradientId,
        boolean none
    ) {}

    /** One row of tiles. {@code name} is the raw name to label it by ({@code Coat}, {@code Hair}, {@code Saddle}). */
    public record Group(@Nonnull String id, @Nonnull String name, @Nonnull Kind kind, @Nonnull List<Option> options) {}

    /** What to spawn for a design. */
    public record Resolved(
        @Nonnull String assetId,
        @Nonnull Map<String, String> randomIds,
        @Nonnull List<Attachment> attachments,
        @Nullable String coatGradientId,
        @Nonnull Map<String, String> picks
    ) {}

    private final String baseId;
    /** Coat id (the first asset of that coat) to its assets, the first one first. */
    private final Map<String, List<Asset>> coats;
    private final Map<String, Map<String, Attachment>> sets;
    private final Map<String, Attachment> extras;
    private final Function<String, List<String>> gradientIds;

    private MountDesignPlan(
        String baseId,
        Map<String, List<Asset>> coats,
        Map<String, Map<String, Attachment>> sets,
        Map<String, Attachment> extras,
        Function<String, List<String>> gradientIds
    ) {
        this.baseId = baseId;
        this.coats = coats;
        this.sets = sets;
        this.extras = extras;
        this.gradientIds = gradientIds;
    }

    /**
     * Finds every design for the mount whose appearance is {@code baseId}. Null when that asset is not loaded or draws
     * no model. {@code gradientIds} lists a gradient set's gradients (empty when unknown).
     */
    @Nullable
    public static MountDesignPlan detect(
        @Nonnull String baseId,
        @Nonnull Collection<Asset> assets,
        @Nonnull Function<String, List<String>> gradientIds
    ) {
        Asset base = null;
        for (Asset asset : assets) {
            if (asset.id().equals(baseId)) {
                base = asset;
                break;
            }
        }
        if (base == null || base.model() == null || base.model().isBlank()) {
            return null;
        }
        String model = lower(base.model());
        List<Asset> candidates = new ArrayList<>();
        for (Asset asset : assets) {
            if (asset != base && model.equals(lower(asset.model()))) {
                candidates.add(asset);
            }
        }
        candidates.sort(Comparator.comparing(Asset::id, String.CASE_INSENSITIVE_ORDER));
        candidates.addFirst(base);

        Map<String, List<Asset>> byCoat = new LinkedHashMap<>();
        for (Asset asset : candidates) {
            byCoat.computeIfAbsent(asset.coatKey(), k -> new ArrayList<>()).add(asset);
        }
        Map<String, List<Asset>> coats = new LinkedHashMap<>();
        for (List<Asset> members : byCoat.values()) {
            coats.put(members.getFirst().id(), List.copyOf(members));
        }

        Map<String, Map<String, Attachment>> sets = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<String, Attachment> extras = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Asset asset : candidates) {
            for (Map.Entry<String, Map<String, Attachment>> set : asset.sets().entrySet()) {
                if (set.getValue() == null || set.getValue().isEmpty()) {
                    continue;
                }
                Map<String, Attachment> options = sets.computeIfAbsent(set.getKey(), k -> new TreeMap<>(String.CASE_INSENSITIVE_ORDER));
                set.getValue().forEach(options::putIfAbsent);
            }
            for (Attachment attachment : asset.defaults()) {
                if (attachment != null && attachment.drawn()) {
                    extras.putIfAbsent(attachment.name(), attachment);
                }
            }
        }
        return new MountDesignPlan(base.id(), coats, sets, extras, gradientIds);
    }

    @Nonnull
    public String baseId() {
        return baseId;
    }

    /** The rows of tiles for a design, its colour rows following what they colour. */
    @Nonnull
    public List<Group> groups(@Nonnull Map<String, String> picks) {
        Map<String, String> chosen = resolve(picks).picks();
        List<Group> groups = new ArrayList<>();

        List<Option> coatOptions = new ArrayList<>();
        for (List<Asset> members : coats.values()) {
            Asset coat = members.getFirst();
            coatOptions.add(new Option(coat.id(), coat.id(), coat.texture(), coat.gradientSet(), coat.gradientId(), false));
        }
        groups.add(new Group(COAT, "Coat", Kind.COAT, coatOptions));
        Asset coat = coats.get(chosen.get(COAT)).getFirst();
        addColours(groups, COAT, "Coat", coat.texture(), coat.gradientSet());

        for (Map.Entry<String, Map<String, Attachment>> set : sets.entrySet()) {
            String id = SET + set.getKey();
            List<Option> options = new ArrayList<>();
            set.getValue().forEach((name, a) -> options.add(new Option(name, name, a.texture(), a.gradientSet(), a.gradientId(), !a.drawn())));
            groups.add(new Group(id, set.getKey(), Kind.SET, options));
            Attachment picked = set.getValue().get(chosen.get(id));
            if (picked != null && picked.drawn()) {
                addColours(groups, id, set.getKey(), picked.texture(), picked.gradientSet());
            }
        }

        for (Map.Entry<String, Attachment> extra : extras.entrySet()) {
            String id = ADD + extra.getKey();
            Attachment a = extra.getValue();
            groups.add(new Group(id, extra.getKey(), Kind.EXTRA, List.of(
                new Option(ON, extra.getKey(), a.texture(), a.gradientSet(), a.gradientId(), false),
                new Option(OFF, "None", null, null, null, true))));
            if (ON.equals(chosen.get(id))) {
                addColours(groups, id, extra.getKey(), a.texture(), a.gradientSet());
            }
        }
        return groups;
    }

    private void addColours(List<Group> groups, String parent, String name, @Nullable String texture, @Nullable String gradientSet) {
        List<String> ids = gradientIds(gradientSet);
        if (ids.size() < 2) {
            return;
        }
        List<Option> options = new ArrayList<>();
        for (String id : ids) {
            options.add(new Option(id, id, texture, gradientSet, id, false));
        }
        groups.add(new Group(TINT + parent, name, Kind.COLOUR, options));
    }

    @Nonnull
    private List<String> gradientIds(@Nullable String gradientSet) {
        if (gradientSet == null || gradientSet.isBlank()) {
            return List.of();
        }
        List<String> ids = gradientIds.apply(gradientSet);
        return ids == null ? List.of() : ids;
    }

    /** Turns picks into the model to spawn. Picks that name nothing loaded fall back, each part on its own. */
    @Nonnull
    public Resolved resolve(@Nonnull Map<String, String> picks) {
        Map<String, String> chosen = new LinkedHashMap<>();

        String coatId = picks.get(COAT);
        if (coatId == null || !coats.containsKey(coatId)) {
            coatId = coats.keySet().iterator().next();
        }
        chosen.put(COAT, coatId);
        List<Asset> members = coats.get(coatId);
        Asset coat = members.getFirst();
        String coatGradient = pickColour(picks, chosen, COAT, coat.gradientSet(), coat.gradientId());

        Set<String> wanted = new HashSet<>();
        List<Attachment> extrasOn = new ArrayList<>();
        for (Map.Entry<String, Attachment> extra : extras.entrySet()) {
            String id = ADD + extra.getKey();
            boolean on = !OFF.equals(picks.get(id));
            chosen.put(id, on ? ON : OFF);
            if (on) {
                Attachment a = extra.getValue();
                wanted.add(lower(extra.getKey()));
                extrasOn.add(a.tinted(pickColour(picks, chosen, id, a.gradientSet(), a.gradientId())));
            }
        }

        // The asset of this coat whose own extras are closest to the wanted ones, so the engine's saved reference
        // reproduces the design by itself wherever it can.
        Asset asset = coat;
        int best = Integer.MAX_VALUE;
        for (Asset member : members) {
            Set<String> own = new HashSet<>();
            for (Attachment a : member.defaults()) {
                if (a != null && a.drawn()) {
                    own.add(lower(a.name()));
                }
            }
            Set<String> diff = new HashSet<>(own);
            diff.addAll(wanted);
            Set<String> both = new HashSet<>(own);
            both.retainAll(wanted);
            diff.removeAll(both);
            if (diff.size() < best) {
                best = diff.size();
                asset = member;
            }
        }

        Map<String, String> randomIds = new LinkedHashMap<>();
        List<Attachment> attachments = new ArrayList<>(extrasOn);
        for (Map.Entry<String, Map<String, Attachment>> set : sets.entrySet()) {
            String id = SET + set.getKey();
            String option = picks.get(id);
            if (option == null || !set.getValue().containsKey(option)) {
                option = set.getValue().keySet().iterator().next();
            }
            chosen.put(id, option);
            Map<String, Attachment> own = asset.sets().get(set.getKey());
            Attachment ownAttachment = own == null ? null : own.get(option);
            if (ownAttachment != null) {
                randomIds.put(set.getKey(), option);
            }
            Attachment a = ownAttachment != null ? ownAttachment : set.getValue().get(option);
            if (a.drawn()) {
                attachments.add(a.tinted(pickColour(picks, chosen, id, a.gradientSet(), a.gradientId())));
            }
        }
        return new Resolved(asset.id(), randomIds, List.copyOf(attachments), coatGradient, chosen);
    }

    @Nullable
    private String pickColour(Map<String, String> picks, Map<String, String> chosen, String parent, @Nullable String gradientSet, @Nullable String own) {
        List<String> ids = gradientIds(gradientSet);
        if (ids.size() < 2) {
            return own;
        }
        String id = picks.get(TINT + parent);
        if (id == null || !ids.contains(id)) {
            id = own != null && ids.contains(own) ? own : ids.getFirst();
        }
        chosen.put(TINT + parent, id);
        return id;
    }

    /** A design with every row picked at random. */
    @Nonnull
    public Map<String, String> random(@Nonnull Random random) {
        Map<String, String> picks = new LinkedHashMap<>();
        // Twice: picking a coat or a mane can bring a colour row, which the second pass then picks too.
        for (int pass = 0; pass < 2; pass++) {
            for (Group group : groups(picks)) {
                if (pass == 1 && picks.containsKey(group.id())) {
                    continue;
                }
                List<Option> options = group.options();
                picks.put(group.id(), options.get(random.nextInt(options.size())).id());
            }
        }
        return resolve(picks).picks();
    }

    /** True when {@code worn} is exactly the attachments a design wants, in any order. */
    public static boolean sameAttachments(@Nonnull List<Attachment> worn, @Nonnull List<Attachment> wanted) {
        if (worn.size() != wanted.size()) {
            return false;
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Attachment a : worn) {
            counts.merge(a.key(), 1, Integer::sum);
        }
        for (Attachment a : wanted) {
            Integer n = counts.get(a.key());
            if (n == null || n == 0) {
                return false;
            }
            counts.put(a.key(), n - 1);
        }
        return true;
    }

    @Nonnull
    private static String lower(@Nullable String s) {
        return s == null ? "" : s.replace('\\', '/').toLowerCase(Locale.ROOT);
    }
}
