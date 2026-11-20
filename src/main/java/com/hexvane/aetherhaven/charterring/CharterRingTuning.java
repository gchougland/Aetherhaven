package com.hexvane.aetherhaven.charterring;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.asset.AetherhavenPackAssetScanner;
import com.hypixel.hytale.logger.HytaleLogger;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The ring's numbers, read from {@code Server/Aetherhaven/CharterRing/charter_ring.json}. Any field a pack leaves out,
 * or sets to something unusable, falls back to the shipped default.
 */
public final class CharterRingTuning {
    public static final String PATH = "Server/Aetherhaven/CharterRing";
    public static final String FILE = PATH + "/charter_ring.json";
    public static final String DEFAULT_ITEM_ID = "Aetherhaven_Charter_Ring";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    private static volatile CharterRingTuning current = new CharterRingTuning();

    private String itemId;
    private Integer cooldownSeconds;
    private Integer windUpSeconds;
    private Integer damageLockoutSeconds;
    private Double cancelMoveDistance;
    private Double arrivalEffectDelaySeconds;
    private Integer standSearchRadius;
    private String departureParticle;
    private String arrivalParticle;
    private String departureSound;
    private String arrivalSound;

    public CharterRingTuning() {}

    /** The tuning in use right now: the last one loaded, or the defaults. */
    @Nonnull
    public static CharterRingTuning get() {
        return current;
    }

    /** Whether a JSON file was read on the last load, rather than the built-in defaults being used. */
    private static volatile boolean loadedFromFile;

    public static boolean loadedFromFile() {
        return loadedFromFile;
    }

    /** Reads the bundled file, then lets a pack's own copy of the same file replace it. */
    public static void reload(@Nonnull ClassLoader loader) {
        CharterRingTuning found = null;
        try (InputStream in = loader.getResourceAsStream(FILE)) {
            if (in != null) {
                found = parse(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
        } catch (Exception ex) {
            LOG.atWarning().withCause(ex).log("Unable to read %s", FILE);
        }
        for (var file : AetherhavenPackAssetScanner.listJsonFilesUnderAllPacks(PATH)) {
            if (!String.valueOf(file.absolutePath()).replace('\\', '/').endsWith("/charter_ring.json")) {
                continue;
            }
            try (InputStream in = Files.newInputStream(file.absolutePath())) {
                CharterRingTuning pack = parse(new InputStreamReader(in, StandardCharsets.UTF_8));
                if (pack != null) {
                    found = pack;
                }
            } catch (Exception ex) {
                LOG.atWarning().withCause(ex).log("Unable to read %s", file.absolutePath());
            }
        }
        loadedFromFile = found != null;
        current = found != null ? found : new CharterRingTuning();
    }

    @Nullable
    static CharterRingTuning parse(@Nonnull Reader reader) {
        return new Gson().fromJson(reader, CharterRingTuning.class);
    }

    @Nonnull
    public String itemId() {
        return itemId == null || itemId.isBlank() ? DEFAULT_ITEM_ID : itemId;
    }

    public int cooldownSeconds() {
        return cooldownSeconds == null || cooldownSeconds < 0 ? 300 : cooldownSeconds;
    }

    public int windUpSeconds() {
        return windUpSeconds == null || windUpSeconds < 0 ? 3 : Math.min(windUpSeconds, 30);
    }

    public int damageLockoutSeconds() {
        return damageLockoutSeconds == null || damageLockoutSeconds < 0 ? 10 : damageLockoutSeconds;
    }

    public double cancelMoveDistance() {
        return cancelMoveDistance == null || cancelMoveDistance <= 0 ? 1.5 : cancelMoveDistance;
    }

    public double arrivalEffectDelaySeconds() {
        return arrivalEffectDelaySeconds == null || arrivalEffectDelaySeconds < 0 ? 1.0 : Math.min(arrivalEffectDelaySeconds, 5.0);
    }

    public int standSearchRadius() {
        return standSearchRadius == null || standSearchRadius < 1 ? 3 : Math.min(standSearchRadius, 6);
    }

    @Nonnull
    public String departureParticle() {
        return departureParticle == null || departureParticle.isBlank() ? "Teleport" : departureParticle;
    }

    @Nonnull
    public String arrivalParticle() {
        return arrivalParticle == null || arrivalParticle.isBlank() ? "Teleport" : arrivalParticle;
    }

    @Nonnull
    public String departureSound() {
        return departureSound == null || departureSound.isBlank() ? "SFX_Portal_Neutral_Teleport_Local" : departureSound;
    }

    @Nonnull
    public String arrivalSound() {
        return arrivalSound == null || arrivalSound.isBlank() ? "SFX_Portal_Neutral_Teleport_Local" : arrivalSound;
    }
}
