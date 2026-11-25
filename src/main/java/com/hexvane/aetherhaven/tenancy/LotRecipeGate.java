package com.hexvane.aetherhaven.tenancy;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.lots.LotsConstants;
import com.hypixel.hytale.builtin.crafting.CraftingPlugin;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

/**
 * Hides the Lot Sign's recipe (design A.9, owner's Q4). The recipe is marked knowledge-required in its item file, so the
 * Town Planning Desk does not offer it to anyone who has not learned it. With the server config
 * {@code DeededLotsCraftable} on, every player learns it when they join. The sign, its page and every lot already made
 * keep working either way.
 */
final class LotRecipeGate {
    private LotRecipeGate() {}

    static void register(@Nonnull AetherhavenPlugin core) {
        core.getEventRegistry().registerGlobal(PlayerReadyEvent.class, event -> onReady(core, event));
    }

    private static void onReady(@Nonnull AetherhavenPlugin core, @Nonnull PlayerReadyEvent event) {
        if (!core.getConfig().get().isDeededLotsCraftable()) {
            return;
        }
        Player player = event.getPlayer();
        World world = player == null ? null : player.getWorld();
        if (world == null) {
            return;
        }
        world.execute(() -> {
            Ref<EntityStore> ref = player.getReference();
            if (ref == null || !ref.isValid()) {
                return;
            }
            Player p = ref.getStore().getComponent(ref, Player.getComponentType());
            if (p != null && !p.getPlayerConfigData().getKnownRecipes().contains(LotsConstants.LOT_SIGN_ITEM_ID)) {
                CraftingPlugin.learnRecipe(ref, LotsConstants.LOT_SIGN_ITEM_ID, ref.getStore());
            }
        });
    }
}
