package com.hexvane.aetherhaven.lockpick;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hexvane.aetherhaven.asset.ClasspathResourceScanner;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Every strongbox tier and the skill curve, from the mod and from any pack that adds its own. */
public final class LockpickCatalog {
    public static final String STRONGBOXES_PATH = "Server/Aetherhaven/Lockpicking/Strongboxes";
    public static final String SKILL_PATH = "Server/Aetherhaven/Lockpicking/Skill/skill.json";
    public static final String LOCKPICK_ITEM = "Aetherhaven_Lockpick";
    /** The barter shop the Merchant opens. */
    public static final String SHOP_ID = "Aetherhaven_Strongboxes";
    public static final String GOLD_ITEM = "Aetherhaven_Gold_Coin";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static volatile LockpickCatalog current = new LockpickCatalog(List.of(), LockpickSkill.defaults());

    private final List<StrongboxTier> tiers;
    private final Map<String, StrongboxTier> byItem = new LinkedHashMap<>();
    private final Map<String, StrongboxTier> byId = new LinkedHashMap<>();
    private final LockpickSkill skill;

    public LockpickCatalog(@Nonnull Collection<StrongboxTier> entries, @Nonnull LockpickSkill skill) {
        Map<String, StrongboxTier> unique = new LinkedHashMap<>();
        for (StrongboxTier tier : entries) {
            if (tier != null && tier.valid()) {
                unique.put(tier.id(), tier);
            }
        }
        List<StrongboxTier> sorted = new ArrayList<>(unique.values());
        sorted.sort(Comparator.comparingInt(StrongboxTier::order).thenComparing(StrongboxTier::id));
        this.tiers = List.copyOf(sorted);
        for (StrongboxTier tier : tiers) {
            byId.put(tier.id(), tier);
            byItem.put(tier.itemId(), tier);
        }
        this.skill = skill;
    }

    /** The catalog loaded at the last reload; empty before the first. */
    @Nonnull
    public static LockpickCatalog get() {
        return current;
    }

    public static void reload(@Nonnull ClassLoader loader) {
        current = load(loader);
    }

    @Nonnull
    public List<StrongboxTier> tiers() {
        return tiers;
    }

    @Nullable
    public StrongboxTier byItem(@Nullable String itemId) {
        return itemId == null ? null : byItem.get(itemId);
    }

    @Nullable
    public StrongboxTier byId(@Nullable String id) {
        return id == null ? null : byId.get(id);
    }

    @Nonnull
    public LockpickSkill skill() {
        return skill;
    }

    @Nonnull
    public static LockpickCatalog load(@Nonnull ClassLoader loader) {
        Gson gson = new Gson();
        List<StrongboxTier> entries = new ArrayList<>();
        for (String path : ClasspathResourceScanner.listJsonFiles(loader, STRONGBOXES_PATH + "/")) {
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in != null) {
                    read(gson, in, entries, path);
                }
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read strongbox %s", path);
            }
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(STRONGBOXES_PATH)) {
            try (InputStream in = Files.newInputStream(file.absolutePath())) {
                read(gson, in, entries, String.valueOf(file.absolutePath()));
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read strongbox %s", file.absolutePath());
            }
        }
        LockpickSkill skill = LockpickSkill.defaults();
        try (InputStream in = loader.getResourceAsStream(SKILL_PATH)) {
            if (in != null) {
                LockpickSkill read = gson.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), LockpickSkill.class);
                if (read != null) skill = read;
            }
        } catch (Exception ex) {
            LOG.atWarning().withCause(ex).log("Unable to read %s", SKILL_PATH);
        }
        return new LockpickCatalog(entries, skill);
    }

    static void read(@Nonnull Gson gson, @Nonnull InputStream in, @Nonnull List<StrongboxTier> entries, @Nonnull String source) {
        StrongboxTier tier = gson.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), StrongboxTier.class);
        if (tier != null && tier.valid()) {
            entries.add(tier);
        } else {
            LOG.atWarning().log("Ignoring invalid strongbox %s", source);
        }
    }
}
