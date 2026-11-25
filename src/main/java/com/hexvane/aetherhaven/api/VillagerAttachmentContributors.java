package com.hexvane.aetherhaven.api;

import com.hexvane.aetherhaven.villagercosmetic.VillagerCosmeticAppearanceService;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAttachment;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Hook H10: extra model attachments on Aetherhaven villagers (a purse on a belt, a badge). Whenever the base rebuilds
 * a villager's model (saved wardrobe looks, a reset to the base look, a Halloween costume), it asks every contributor
 * for attachments and adds them on top of the look it built. Because the base rebuilds from the model asset each
 * time, an attachment stops appearing at the next rebuild after its contributor stops returning it (for example
 * when the addon is removed), and survives outfit changes while it keeps returning it.
 *
 * <p><b>An addon may</b> read the villager's components and town data and return attachments (existing model and
 * texture paths). <b>It must not</b> write the entity store or change the model passed in: the base may be inside a
 * store write when it asks. To make a change appear now, ask the base to rebuild the look (for example through the
 * wardrobe service) from {@code world.execute}. An attachment identical to one already on the model (same model and
 * texture) is not added twice. A contributor that throws is logged once and contributes nothing. Safe to call from
 * any plugin's classloader.
 */
public final class VillagerAttachmentContributors {
    private static final ProviderList<Contributor> CONTRIBUTORS = new ProviderList<>();

    private VillagerAttachmentContributors() {}

    @FunctionalInterface
    public interface Contributor {
        /** Attachments to add to this villager's freshly built model; empty or null for none. Read only. */
        @Nullable
        List<ModelAttachment> attachments(
            @Nonnull Ref<EntityStore> villager, @Nonnull Store<EntityStore> store, @Nonnull Model builtModel
        );
    }

    @Nonnull
    public static AddonRegistration register(@Nonnull Contributor contributor) {
        return CONTRIBUTORS.add(contributor);
    }

    /**
     * The model with every contributor's attachments added. Returns {@code model} itself (the same instance) when
     * nothing is registered or nobody adds anything. Base use: called where the base applies a rebuilt model.
     */
    @Nonnull
    public static Model apply(@Nonnull Ref<EntityStore> villager, @Nonnull Store<EntityStore> store, @Nonnull Model model) {
        if (CONTRIBUTORS.isEmpty() || !villager.isValid()) {
            return model;
        }
        List<ModelAttachment> extra = new ArrayList<>();
        for (Contributor contributor : CONTRIBUTORS.snapshot()) {
            try {
                List<ModelAttachment> given = contributor.attachments(villager, store, model);
                if (given != null) {
                    for (ModelAttachment a : given) {
                        if (a != null) {
                            extra.add(a);
                        }
                    }
                }
            } catch (RuntimeException | LinkageError e) {
                AddonSafety.failed("villager attachment contributor", contributor, e);
            }
        }
        ModelAttachment[] merged = merge(model.getAttachments(), extra);
        return merged == null ? model : VillagerCosmeticAppearanceService.copyWithAttachments(model, merged);
    }

    /** The current attachments plus the new ones that are not already there, or null when nothing is new. */
    @Nullable
    static ModelAttachment[] merge(@Nullable ModelAttachment[] current, @Nonnull List<ModelAttachment> extra) {
        List<ModelAttachment> out = new ArrayList<>();
        if (current != null) {
            for (ModelAttachment a : current) {
                if (a != null) {
                    out.add(a);
                }
            }
        }
        int before = out.size();
        for (ModelAttachment a : extra) {
            boolean present = false;
            for (ModelAttachment b : out) {
                if (Objects.equals(a.getModel(), b.getModel()) && Objects.equals(a.getTexture(), b.getTexture())) {
                    present = true;
                    break;
                }
            }
            if (!present) {
                out.add(a);
            }
        }
        return out.size() == before ? null : out.toArray(ModelAttachment[]::new);
    }

    static void clearForTests() {
        CONTRIBUTORS.clear();
    }
}
