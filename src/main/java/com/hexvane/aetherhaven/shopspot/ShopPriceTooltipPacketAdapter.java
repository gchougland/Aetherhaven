package com.hexvane.aetherhaven.shopspot;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.InventorySection;
import com.hypixel.hytale.protocol.ItemWithAllMetadata;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.inventory.UpdatePlayerInventory;
import com.hypixel.hytale.protocol.packets.window.OpenWindow;
import com.hypixel.hytale.protocol.packets.window.UpdateWindow;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketFilter;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Outbound packet filter: appends shop catalog prices to item tooltips via {@code ItemDisplay.Description} with markup
 * enabled on nested vanilla description text (display-only; server stacks are not modified).
 */
public final class ShopPriceTooltipPacketAdapter {

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private final ThreadLocal<Boolean> isProcessing = ThreadLocal.withInitial(() -> false);

    @Nullable
    private PacketFilter outboundFilter;

    public void register() {
        outboundFilter = PacketAdapters.registerOutbound((PlayerPacketFilter) this::onOutboundPacket);
        MuseumExhibitTooltip.start();
        LOGGER.atInfo().log("Shop price tooltips: outbound packet adapter registered");
    }

    public void deregister() {
        MuseumExhibitTooltip.stop();
        if (outboundFilter != null) {
            try {
                PacketAdapters.deregisterOutbound(outboundFilter);
            } catch (Exception e) {
                LOGGER.atWarning().log("Failed to deregister shop price outbound packet filter: %s", e.getMessage());
            }
            outboundFilter = null;
        }
    }

    private boolean onOutboundPacket(@Nonnull PlayerRef playerRef, @Nonnull Packet packet) {
        if (isProcessing.get()) {
            return false;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return false;
        }
        ShopPriceCatalog catalog = plugin.getShopPriceCatalog();
        isProcessing.set(true);
        try {
            if (packet instanceof UpdatePlayerInventory inv) {
                processPlayerInventory(inv, catalog, MuseumExhibitTooltip.wantedFor(playerRef.getUuid()));
            } else if (packet instanceof OpenWindow open) {
                processWindowInventory(open.inventory, catalog, MuseumExhibitTooltip.wantedFor(playerRef.getUuid()));
            } else if (packet instanceof UpdateWindow update) {
                processWindowInventory(update.inventory, catalog, MuseumExhibitTooltip.wantedFor(playerRef.getUuid()));
            }
            // Custom UI ItemGrid slots require ClientItemMetadata-shaped metadata only; price footers are inventory-only.
        } catch (Exception e) {
            LOGGER.atWarning().log("Shop price tooltip packet filter error for %s: %s", playerRef.getUuid(), e.getMessage());
        } finally {
            isProcessing.set(false);
        }
        return false;
    }

    private void processPlayerInventory(
        @Nonnull UpdatePlayerInventory packet, @Nonnull ShopPriceCatalog catalog, @Nullable Set<String> museumWants
    ) {
        processSection(packet.hotbar, catalog, museumWants);
        processSection(packet.utility, catalog, museumWants);
        processSection(packet.tools, catalog, museumWants);
        processSection(packet.armor, catalog, museumWants);
        processSection(packet.storage, catalog, museumWants);
        processSection(packet.backpack, catalog, museumWants);
    }

    private void processWindowInventory(
        @Nullable InventorySection section, @Nonnull ShopPriceCatalog catalog, @Nullable Set<String> museumWants
    ) {
        processSection(section, catalog, museumWants);
    }

    private void processSection(
        @Nullable InventorySection section, @Nonnull ShopPriceCatalog catalog, @Nullable Set<String> museumWants
    ) {
        if (section == null || section.items == null || section.items.isEmpty()) {
            return;
        }
        for (Map.Entry<Integer, ItemWithAllMetadata> entry : section.items.entrySet()) {
            ItemWithAllMetadata item = entry.getValue();
            if (item == null) {
                continue;
            }
            ItemWithAllMetadata copy = ShopPriceTooltipWire.copyWithFooter(item, catalog);
            if (museumWants != null) {
                ItemWithAllMetadata withLine = ShopPriceTooltipWire.copyWithLine(copy != null ? copy : item, museumWants);
                if (withLine != null) {
                    copy = withLine;
                }
            }
            if (copy != null) {
                entry.setValue(copy);
            }
        }
    }

}
