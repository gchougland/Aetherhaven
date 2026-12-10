package com.hexvane.aetherhaven.tenancy;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Entry points of the shops for rent feature ({@code RentableShops}, which needs Commerce). */
public final class TenancyBootstrap {
    private TenancyBootstrap() {}

    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        core.getCodecRegistry(com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction.CODEC)
            .register("AetherhavenShopsStockChest", StockChestUseInteraction.class, StockChestUseInteraction.CODEC);
        OpenCustomUIInteraction.registerCustomPageSupplier(
            core,
            ShopsSignPage.class,
            TenancyConstants.PAGE_SIGN,
            (ref, componentAccessor, playerRef, context) -> {
                BlockPosition target = context.getTargetBlock();
                return target == null ? null : ShopsSignPage.create(ref, playerRef, target.x, target.y, target.z);
            });
        AetherhavenTestCommand.addFeatureCheck(new TenancyGuardCheck());
        AetherhavenTestCommand.addFeatureCheck(new TenancySelfCheckCommand());
        AetherhavenTestCommand.addFeatureCheck(new TenancyDisplayCheck());
        AetherhavenTestCommand.addFeatureCheck(new com.hexvane.aetherhaven.shopdisplay.ShopDisplayReachCheck());
        AetherhavenTestCommand.addFeatureCheck(new com.hexvane.aetherhaven.shopdisplay.ShopDisplayProofCheck());
        LotRecipeGate.register(core);
    }

    @Nullable
    public static GameTimeTickListener createGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return new TenancyRentListener(core);
    }

    public static void reloadCatalogs(@Nonnull ClassLoader loader) {
        ShopFixtureCatalog.reload(loader);
        com.hexvane.aetherhaven.shopdisplay.ShopDisplayRules.reload(loader);
        com.hexvane.aetherhaven.shopdisplay.NpcShopStock.reload(loader);
    }
}
