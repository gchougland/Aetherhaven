package com.hexvane.aetherhaven.shopdisplay;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.shopspot.ShopSpotRecord;
import com.hexvane.aetherhaven.shopspot.ShopSpotRegistry;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/**
 * {@code /ah test displayreach <player>}: lists the displays of the shop the player stands in that no customer can
 * reach (no free cell in front or at a side). Reads only.
 */
public final class ShopDisplayReachCheck extends AbstractAsyncCommand {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private final RequiredArg<String> playerName = withRequiredArg("player", "A player standing in a shop", ArgTypes.STRING);

    public ShopDisplayReachCheck() {
        super("displayreach", "Shop displays: list the displays in this shop no customer can reach");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Nonnull
    @Override
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        PlayerRef target = null;
        for (PlayerRef pr : Universe.get().getPlayers()) {
            if (pr.getUsername() != null && pr.getUsername().equalsIgnoreCase(playerName.get(ctx))) {
                target = pr;
            }
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World world = target == null ? null : Universe.get().getWorld(target.getWorldUuid());
        if (world == null || plugin == null || target.getReference() == null) {
            say(ctx, "Display reach: that player is not online.");
            return CompletableFuture.completedFuture(null);
        }
        PlayerRef who = target;
        CompletableFuture<Void> done = new CompletableFuture<>();
        world.execute(() -> {
            try {
                var store = world.getEntityStore().getStore();
                TransformComponent tc = store.getComponent(who.getReference(), TransformComponent.getComponentType());
                if (tc == null) {
                    say(ctx, "Display reach: the player has no position.");
                    return;
                }
                Vector3i at = new Vector3i((int) Math.floor(tc.getPosition().x), (int) Math.floor(tc.getPosition().y), (int) Math.floor(tc.getPosition().z));
                TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).findTownContainingBlock(world.getName(), at.x, at.z);
                PlotInstance plot = town == null ? null : ShopDisplays.shopPlotAt(town, at);
                if (plot == null || ShopDisplays.kindOf(plugin, town, plot) == ShopDisplayAccess.ShopKind.NONE) {
                    say(ctx, "Display reach: " + who.getUsername() + " is not standing in a shop.");
                    return;
                }
                ShopSpotRegistry registry = AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(world, plugin);
                List<String> lines = new ArrayList<>();
                for (ShopSpotRecord r : ShopDisplays.unreachable(world, registry, plot.getPlotId())) {
                    var bt = ChunkSectionBlockUtil.blockType(world, r.getBlockX(), r.getBlockY(), r.getBlockZ());
                    lines.add((bt == null ? "?" : bt.getId()) + " at " + r.getBlockX() + "," + r.getBlockY() + "," + r.getBlockZ());
                }
                int total = ShopDisplays.displayCount(world, registry, plot.getPlotId(), null);
                say(ctx, "Display reach: " + plot.getConstructionId() + " has " + total + " displays, "
                    + (lines.isEmpty() ? "all reachable." : lines.size() + " unreachable: " + String.join("; ", lines)));
            } finally {
                done.complete(null);
            }
        });
        return done;
    }

    private static void say(@Nonnull CommandContext ctx, @Nonnull String line) {
        ctx.sendMessage(Message.raw(line));
        LOG.atInfo().log(line);
    }
}
