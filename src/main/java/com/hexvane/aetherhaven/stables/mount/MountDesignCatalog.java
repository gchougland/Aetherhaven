package com.hexvane.aetherhaven.stables.mount;

import com.hypixel.hytale.server.core.asset.common.CommonAsset;
import com.hypixel.hytale.server.core.asset.common.CommonAssetRegistry;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAttachment;
import com.hypixel.hytale.server.core.cosmetics.CosmeticsModule;
import com.hypixel.hytale.server.core.cosmetics.PlayerSkinGradientSet;
import com.hypixel.hytale.server.core.cosmetics.PlayerSkinPartTexture;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.imageio.ImageIO;

/**
 * The engine side of {@link MountDesignPlan}: reads the loaded model assets into a plan for each mount type, builds the
 * {@link Model} a design asks for, and finds a colour for each tile.
 */
public final class MountDesignCatalog {
    private static final Map<String, Cached> PLANS = new ConcurrentHashMap<>();
    private static final Map<String, String> SWATCHES = new ConcurrentHashMap<>();
    private static final String NO_COLOUR = "";

    private record Cached(Object assets, int size, MountDesignPlan plan) {}

    private MountDesignCatalog() {}

    /** The plan for this mount type, or null when it names no appearance or that model asset is not loaded. */
    @Nullable
    public static MountDesignPlan plan(@Nonnull MountType type) {
        String appearance = type.appearance();
        if (appearance.isEmpty()) {
            return null;
        }
        var map = ModelAsset.getAssetMap();
        Map<String, ModelAsset> assets = map.getAssetMap();
        Cached cached = PLANS.get(type.id());
        if (cached != null && cached.assets() == assets && cached.size() == assets.size()) {
            return cached.plan();
        }
        List<MountDesignPlan.Asset> views = new ArrayList<>(assets.size());
        for (ModelAsset asset : assets.values()) {
            if (asset != null && asset.getId() != null) {
                views.add(view(asset));
            }
        }
        MountDesignPlan plan = MountDesignPlan.detect(appearance, views, MountDesignCatalog::gradientIds);
        PLANS.put(type.id(), new Cached(assets, assets.size(), plan));
        return plan;
    }

    @Nonnull
    private static MountDesignPlan.Asset view(@Nonnull ModelAsset asset) {
        List<MountDesignPlan.Attachment> defaults = new ArrayList<>();
        ModelAttachment[] own = asset.getDefaultAttachments();
        if (own != null) {
            for (ModelAttachment a : own) {
                if (a != null) {
                    defaults.add(view(a));
                }
            }
        }
        Map<String, Map<String, MountDesignPlan.Attachment>> sets = new LinkedHashMap<>();
        Map<String, Map<String, ModelAttachment>> random = asset.getRandomAttachmentSets();
        if (random != null) {
            random.forEach((set, options) -> {
                if (set == null || options == null) {
                    return;
                }
                Map<String, MountDesignPlan.Attachment> mapped = new LinkedHashMap<>();
                options.forEach((name, a) -> {
                    if (name != null && a != null) {
                        mapped.put(name, view(a));
                    }
                });
                sets.put(set, mapped);
            });
        }
        return new MountDesignPlan.Asset(
            asset.getId(), asset.getModel(), asset.getTexture(), asset.getGradientSet(), asset.getGradientId(), defaults, sets);
    }

    @Nonnull
    private static MountDesignPlan.Attachment view(@Nonnull ModelAttachment a) {
        return new MountDesignPlan.Attachment(a.getModel(), a.getTexture(), a.getGradientSet(), a.getGradientId());
    }

    @Nonnull
    private static List<String> gradientIds(@Nonnull String set) {
        PlayerSkinGradientSet gradients = gradientSet(set);
        if (gradients == null || gradients.getGradients() == null) {
            return List.of();
        }
        List<String> ids = new ArrayList<>(gradients.getGradients().keySet());
        ids.sort(String.CASE_INSENSITIVE_ORDER);
        return ids;
    }

    @Nullable
    private static PlayerSkinGradientSet gradientSet(@Nullable String set) {
        if (set == null) {
            return null;
        }
        CosmeticsModule cosmetics = CosmeticsModule.get();
        if (cosmetics == null || cosmetics.getRegistry() == null || cosmetics.getRegistry().getGradientSets() == null) {
            return null;
        }
        return cosmetics.getRegistry().getGradientSets().get(set);
    }

    /**
     * The model for a design at {@code scale}: the chosen coat's asset with the design's picks as its random
     * attachments (what the engine saves), wearing exactly the design's attachments. Null when the asset is gone.
     */
    @Nullable
    public static Model build(@Nonnull MountDesignPlan.Resolved design, float scale) {
        ModelAsset asset = ModelAsset.getAssetMap().getAsset(design.assetId());
        if (asset == null) {
            return null;
        }
        Map<String, String> randomIds = design.randomIds().isEmpty() ? null : new LinkedHashMap<>(design.randomIds());
        Model model = Model.createScaledModel(asset, scale > 0f ? scale : 1f, randomIds, null, null, false);
        ModelAttachment[] attachments = design.attachments().stream()
            .map(a -> new ModelAttachment(a.model(), a.texture(), a.gradientSet(), a.gradientId(), 1.0))
            .toArray(ModelAttachment[]::new);
        model = model.withAttachments(attachments, model.getConditionalAttachmentIds());
        String gradient = design.coatGradientId();
        if (gradient != null && model.getGradientSet() != null && !gradient.equals(model.getGradientId())) {
            model = new Model(model.getModelAssetId(), model.getScale(), model.getRandomAttachmentIds(), model.getConditionalAttachmentIds(),
                model.getAttachments(), model.getBoundingBox(), model.getModel(), model.getTexture(), model.getGradientSet(), gradient,
                model.getEyeHeight(), model.getCrouchOffset(), model.getSittingOffset(), model.getSleepingOffset(), model.getAnimationSetMap(),
                model.getCamera(), model.getLight(), model.getParticles(), model.getTrails(), model.getBlockCollisionEffects(),
                model.getPhysicsValues(), model.getDetailBoxes(), model.getPhobia(), model.getPhobiaModelAssetId());
        }
        return model;
    }

    /** True when {@code model} already looks the way the design asks. */
    public static boolean matches(@Nullable Model model, @Nonnull MountDesignPlan.Resolved design) {
        if (model == null || !design.assetId().equals(model.getModelAssetId())) {
            return false;
        }
        if (design.coatGradientId() != null && model.getGradientSet() != null && !design.coatGradientId().equals(model.getGradientId())) {
            return false;
        }
        ModelAttachment[] worn = model.getAttachments();
        List<MountDesignPlan.Attachment> wornViews = worn == null
            ? List.of()
            : Arrays.stream(worn).filter(a -> a != null).map(MountDesignCatalog::view).toList();
        return MountDesignPlan.sameAttachments(wornViews, design.attachments());
    }

    /** All mount types that can be designed. */
    @Nonnull
    public static List<MountType> designable() {
        Collection<MountType> all = MountTypeCatalog.all();
        List<MountType> out = new ArrayList<>();
        for (MountType type : all) {
            if (type.isComplete() && plan(type) != null) {
                out.add(type);
            }
        }
        return out;
    }

    /**
     * A colour for a tile ({@code #rrggbb}), or null when there is none to show: a gradient's own base colour, otherwise
     * the average of the brighter half of the texture's opaque pixels (the shaded half would read muddy).
     */
    @Nullable
    public static String swatch(@Nonnull MountDesignPlan.Option option) {
        if (option.none()) {
            return null;
        }
        if (option.gradientSet() != null && option.gradientId() != null) {
            PlayerSkinGradientSet set = gradientSet(option.gradientSet());
            PlayerSkinPartTexture gradient = set == null || set.getGradients() == null ? null : set.getGradients().get(option.gradientId());
            String[] base = gradient == null ? null : gradient.getBaseColor();
            if (base != null && base.length > 0 && base[0] != null) {
                String c = base[0].trim();
                return c.startsWith("#") ? c : "#" + c;
            }
        }
        String texture = option.texture();
        if (texture == null || texture.isBlank()) {
            return null;
        }
        String colour = SWATCHES.computeIfAbsent(texture, MountDesignCatalog::readSwatch);
        return colour.isEmpty() ? null : colour;
    }

    @Nonnull
    private static String readSwatch(@Nonnull String texture) {
        try {
            CommonAsset asset = CommonAssetRegistry.getByName(texture);
            if (asset == null) {
                asset = CommonAssetRegistry.getByName("Common/" + texture);
            }
            if (asset == null) {
                return NO_COLOUR;
            }
            byte[] bytes = asset.getBlob().get(5, TimeUnit.SECONDS);
            BufferedImage image = bytes == null ? null : ImageIO.read(new ByteArrayInputStream(bytes));
            return image == null ? NO_COLOUR : averageOfBrighterHalf(image);
        } catch (Exception e) {
            return NO_COLOUR;
        }
    }

    @Nonnull
    static String averageOfBrighterHalf(@Nonnull BufferedImage image) {
        List<int[]> pixels = new ArrayList<>();
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int argb = image.getRGB(x, y);
                if ((argb >>> 24) < 128) {
                    continue;
                }
                int r = (argb >> 16) & 0xff;
                int g = (argb >> 8) & 0xff;
                int b = argb & 0xff;
                pixels.add(new int[] {r, g, b, r * 299 + g * 587 + b * 114});
            }
        }
        if (pixels.isEmpty()) {
            return NO_COLOUR;
        }
        pixels.sort((a, b) -> Integer.compare(b[3], a[3]));
        int n = Math.max(1, pixels.size() / 2);
        long r = 0, g = 0, b = 0;
        for (int i = 0; i < n; i++) {
            r += pixels.get(i)[0];
            g += pixels.get(i)[1];
            b += pixels.get(i)[2];
        }
        return String.format("#%02x%02x%02x", r / n, g / n, b / n);
    }
}
