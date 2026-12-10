package com.hexvane.aetherhaven.jewelry;

import com.hexvane.aetherhaven.input.AetherhavenInputActions;
import com.hexvane.aetherhaven.input.ToolActionRouter;
import com.hexvane.aetherhaven.input.ToolKeyLabels;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.ui.HandMirrorPage;
import javax.annotation.Nonnull;

/**
 * The accessories key ({@link AetherhavenInputActions#ACCESSORIES}, default L) opens the jewelry page where rings and
 * the necklace are worn, from anywhere. It replaced the Hand Mirror item and keeps the checks its interaction had: the
 * Jewelry feature must be loaded and no other page may be open.
 */
public final class AccessoriesKey {
    /** Router owner name, shown in the key trace. */
    public static final String OWNER = "accessories";

    private AccessoriesKey() {}

    /** Called once when the Jewelry feature loads. */
    public static void register() {
        ToolActionRouter.register(AetherhavenInputActions.ACCESSORIES, ToolActionRouter.GLOBAL, OWNER, AccessoriesKey::open);
    }

    /** Whether a press should open the page. Only the start of a press counts, as for the journal key. */
    static boolean shouldOpen(boolean started, boolean jewelryLoaded, boolean pageOpen) {
        return started && jewelryLoaded && !pageOpen;
    }

    static boolean open(@Nonnull ToolActionRouter.Press press) {
        boolean pageOpen = press.player().getPageManager().getCustomPage() != null;
        if (!shouldOpen(press.started(), AetherhavenFeatures.isLoaded(AetherhavenPluginIds.JEWELRY), pageOpen)) {
            return false;
        }
        press.player().getPageManager().openCustomPage(press.ref(), press.store(), new HandMirrorPage(press.playerRef()));
        return true;
    }

    /** The default key in {@code Server/InputActions/Aetherhaven_Accessories.json}. */
    static final String DEFAULT_KEY = "L";

    /**
     * The key cap text for the accessories key, for text that tells the player which key to press. The server never
     * learns a rebound key, so this is the action's default from its asset.
     */
    @Nonnull
    public static String keyLabel() {
        String label;
        try {
            label = ToolKeyLabels.of(AetherhavenInputActions.ACCESSORIES);
        } catch (RuntimeException assetsNotLoaded) {
            // No asset store outside a running server (unit tests building tooltips).
            label = "";
        }
        return label.isEmpty() ? DEFAULT_KEY : label;
    }
}
