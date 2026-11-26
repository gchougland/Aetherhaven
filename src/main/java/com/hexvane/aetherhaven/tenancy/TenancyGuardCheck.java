package com.hexvane.aetherhaven.tenancy;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownTerritoryBypassAccess;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * {@code /ah test tenancyguard <player>}, from the console. Puts a labelled fixture town (owned by a made-up player)
 * around the named player, with an ordinary town shop plot and a rented shop plot, and raises through the store, as
 * the engine's {@code UseBlockInteraction} does before it runs a block's own interaction, a Use on each shop block the
 * player is a stranger to. Says which ones the territory guard cancelled. Nothing is carried out and the fixture town
 * is removed again. The player must be a plain visitor (no Creative, no admin group) or the guard is bypassed.
 */
public final class TenancyGuardCheck extends AbstractAsyncCommand {
    static final String PREFIX = "Tenancy guard check: ";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private final RequiredArg<String> playerName = withRequiredArg("player", "The visitor to test as", ArgTypes.STRING);

    public TenancyGuardCheck() {
        super("tenancyguard", "Shops for rent: which shop blocks may a visitor from another town use (fixture town)");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        String name = playerName.get(ctx);
        PlayerRef target = null;
        for (PlayerRef pr : Universe.get().getPlayers()) {
            if (pr.getUsername() != null && pr.getUsername().equalsIgnoreCase(name)) {
                target = pr;
            }
        }
        if (target == null || target.getReference() == null) {
            say(ctx, PREFIX + "FAIL at setup: no player named " + name + " is online.");
            return CompletableFuture.completedFuture(null);
        }
        World world = Universe.get().getWorld(target.getWorldUuid());
        if (world == null) {
            say(ctx, PREFIX + "FAIL at setup: the player's world is not loaded.");
            return CompletableFuture.completedFuture(null);
        }
        Ref<EntityStore> ref = target.getReference();
        PlayerRef visitor = target;
        return CompletableFuture.runAsync(() -> run(ctx, world, ref, visitor), world);
    }

    private static void run(CommandContext ctx, World world, Ref<EntityStore> ref, PlayerRef visitor) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        Store<EntityStore> store = world.getEntityStore().getStore();
        Player player = store.getComponent(ref, Player.getComponentType());
        TransformComponent where = store.getComponent(ref, TransformComponent.getComponentType());
        if (plugin == null || player == null || where == null) {
            say(ctx, PREFIX + "FAIL at setup: no player entity.");
            return;
        }
        Vector3d feet = where.getPosition();
        Vector3i at = new Vector3i((int) Math.floor(feet.x), (int) Math.floor(feet.y), (int) Math.floor(feet.z));
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        if (tm.findTownContainingBlock(world.getName(), at.x, at.z) != null) {
            say(ctx, PREFIX + "FAIL at setup: the player stands in a real town; move out of every claim first.");
            return;
        }
        List<String> facts = new ArrayList<>();
        facts.add("gameMode=" + player.getGameMode() + " bypass=" + TownTerritoryBypassAccess.canModifyAnyTownClaim(store, ref));
        TownRecord town = new TownRecord(UUID.randomUUID(), UUID.randomUUID(), world.getName(), at.x, at.y, at.z, 1, 2, 0);
        town.setDisplayName("Tenancy Guard Fixture");
        PlotInstance townShop = new PlotInstance(UUID.randomUUID(), "plot_player_shop", PlotInstanceState.COMPLETE,
            new PlotFootprintRecord(at.x - 6, at.y - 2, at.z + 2, at.x - 1, at.y + 6, at.z + 8), at.x - 3, at.y, at.z + 2, 0);
        PlotInstance rented = new PlotInstance(UUID.randomUUID(), TenancyConstants.CORNER_SHOP_ID, PlotInstanceState.COMPLETE,
            new PlotFootprintRecord(at.x + 1, at.y - 2, at.z + 2, at.x + 7, at.y + 6, at.z + 10), at.x + 4, at.y, at.z + 2, 0);
        town.getPlotInstances().add(townShop);
        town.getPlotInstances().add(rented);
        UUID tenant = UUID.randomUUID();
        TenancyFixtures.leaseForCheck(town, rented, tenant, world);
        tm.putTown(town);
        Map<String, Boolean> refused = new LinkedHashMap<>();
        try {
            facts.add("useProtection=" + town.isTerritoryUseProtectionEnabled()
                + " daylight=" + com.hexvane.aetherhaven.shopspot.ShopSpotOpenService.isGameDay(store));
            Vector3i inTownShop = new Vector3i(at.x - 3, at.y, at.z + 5);
            Vector3i inRented = new Vector3i(at.x + 4, at.y, at.z + 5);
            String[][] probes = {
                {"town shop spot", "Aetherhaven_Shop_Spot", "T"},
                {"town shop door", "Furniture_Village_Door", "T"},
                {"town shop safe", "Aetherhaven_Shop_Safe", "T"},
                {"town shop chest", "Furniture_Tavern_Chest_Large", "T"},
                {"rented shop spot", "Aetherhaven_Shop_Spot", "R"},
                {"rented shop door", "Furniture_Village_Door", "R"},
                {"rented shop sign", TenancyConstants.SIGN_ID, "R"},
                {"rented shop safe", "Aetherhaven_Shop_Safe", "R"},
                {"rented stock chest", TenancyConstants.STOCK_CHEST_ID, "R"},
                {"rented strongroom door", TenancyConstants.STRONGROOM_DOOR_ID, "R"},
            };
            for (String[] probe : probes) {
                BlockType block = BlockType.getAssetMap().getAsset(probe[1]);
                if (block == null) {
                    facts.add(probe[0] + "=not in this game");
                    continue;
                }
                Vector3i pos = "T".equals(probe[2]) ? inTownShop : inRented;
                if (tm.findTownContainingBlock(world.getName(), pos.x, pos.z) != town) {
                    facts.add(probe[0] + "=outside the fixture claim");
                    continue;
                }
                UseBlockEvent.Pre use = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, null, new Vector3i(pos), block);
                store.invoke(ref, use);
                refused.put(probe[0], use.isCancelled());
                if (!use.isCancelled() && "Aetherhaven_Shop_Safe".equals(probe[1])) {
                    var kind = com.hexvane.aetherhaven.territory.TownTerritoryGuard.classifyUseBlock(block);
                    facts.add(probe[0] + " kind=" + kind + " townAnswer="
                        + com.hexvane.aetherhaven.territory.TownTerritoryGuard.playerMayUse(town, visitor.getUuid(), kind));
                }
            }
        } finally {
            tm.removeTown(town.getTownId());
        }
        // Q4: the Lot Sign's recipe is hidden (knowledge-required, unlearned) unless DeededLotsCraftable is on.
        var recipes = com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe.getAssetStore();
        boolean lotHidden = true;
        int lotRecipes = 0;
        if (recipes != null) {
            for (var r : recipes.getAssetMap().getAssetMap().values()) {
                if (r.getPrimaryOutput() != null && com.hexvane.aetherhaven.lots.LotsConstants.LOT_SIGN_ITEM_ID.equals(r.getPrimaryOutput().getItemId())) {
                    lotRecipes++;
                    lotHidden &= r.isKnowledgeRequired();
                }
            }
        }
        boolean known = player.getPlayerConfigData().getKnownRecipes().contains(com.hexvane.aetherhaven.lots.LotsConstants.LOT_SIGN_ITEM_ID);
        facts.add("lotSignRecipes=" + lotRecipes + " knowledgeRequired=" + lotHidden + " visitorKnowsIt=" + known
            + " DeededLotsCraftable=" + plugin.getConfig().get().isDeededLotsCraftable());
        StringBuilder seen = new StringBuilder();
        refused.forEach((k, v) -> seen.append(k).append(v ? " REFUSED; " : " allowed; "));
        String verdict = TenancyGuardExpectations.judge(refused, com.hexvane.aetherhaven.shopspot.ShopSpotOpenService.isGameDay(store));
        String line = PREFIX + (verdict == null ? "PASS. " : "FAIL at expectations: " + verdict + ". ")
            + seen + String.join("; ", facts);
        say(ctx, line);
    }

    private static void say(CommandContext ctx, String line) {
        ctx.sendMessage(Message.raw(line));
        LOG.atInfo().log(line);
    }
}
