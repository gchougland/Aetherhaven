package com.hexvane.aetherhaven.shopspot;

import com.hexvane.aetherhaven.museum.show.ShowFigure;
import com.hexvane.aetherhaven.plot.PlotBlockRotationUtil;
import com.hexvane.aetherhaven.shopdisplay.ShopDisplayKinds;
import com.hexvane.aetherhaven.tenancy.ShopFixtureCatalog;
import com.hexvane.aetherhaven.tenancy.TenancyDisplays;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import java.util.UUID;
import javax.annotation.Nullable;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import org.joml.Vector3d;

public final class ShopFixtureSlots {
    // Head, chest, hands, legs. Aim at the figure or its extended arm to select a piece.
    private static final double[][] ARMOR_TARGETS = {{0, 1.72, 0}, {0, 1.22, 0}, {0.38, 1.02, 0}, {0, .6, 0}};

    private ShopFixtureSlots() {}

    public static ShopFixtureCatalog.Fixture fixture(World world, ShopSpotRecord record) {
        var block = ChunkSectionBlockUtil.blockType(world, record.getBlockX(), record.getBlockY(), record.getBlockZ());
        var fixture = block == null ? null : ShopFixtureCatalog.get(block.getId());
        return fixture != null ? fixture : ShopFixtureCatalog.get(record.fixtureOwner().getPlacedItemId());
    }

    public static void prepare(ShopSpotRegistry registry, ShopSpotRecord record, ShopFixtureCatalog.Fixture fixture) {
        // Villager-run displays get their listings when their stock is rolled; a player's shop gets them on first use.
        if (record.isPlayerControlled() && record.slots().size() < fixture.listingSlots()) {
            record.ensureSlots(fixture.listingSlots());
            registry.put(record);
        }
    }

    /**
     * Every rack hook, shelf tier and equipped armour slot is an independently priced listing. Shelves and racks take
     * the same item on several tiers or hooks, each its own stack; a mannequin wears one piece per body slot.
     */
    public static boolean accepts(ShopFixtureCatalog.Fixture fixture, ShopSpotRecord record, String item) {
        if (!ShopDisplayKinds.accepts(fixture.accepts(), ShopDisplayKinds.kindOf(item))) return false;
        return fits(fixture, record, item, ShowFigure::slotOf);
    }

    /** Pure: may this slot of the fixture take the item, given what its other slots hold. The kind is checked apart. */
    static boolean fits(ShopFixtureCatalog.Fixture fixture, ShopSpotRecord record, String item,
                        java.util.function.ToIntFunction<String> bodySlotOf) {
        if (fixture.listingSlots() == 1 || !ShopFixtureCatalog.SHOW_WORN.equals(fixture.show())) return true;
        int bodySlot = bodySlotOf.applyAsInt(item);
        if (bodySlot < 0) return false;
        for (var other : record.slots()) {
            if (other == record || !other.hasStock()) continue;
            if (bodySlotOf.applyAsInt(other.getItemId()) == bodySlot) return false;
        }
        return true;
    }

    /**
     * Fills one empty slot of a fixture from a stock chest. Goods the fixture does not show yet come first; an item
     * already on another tier is repeated only when the chest has nothing else the slot takes.
     */
    public static boolean restock(ShopPriceCatalog prices, ShopFixtureCatalog.Fixture fixture, ShopSpotRecord record,
                                  ItemContainer chest, UUID seller, @Nullable String sellerName) {
        java.util.function.Predicate<String> takes = id -> accepts(fixture, record, id);
        return ShopSpotPurchaseService.listFirstMatchingSlot(prices, record, chest, seller, sellerName,
                takes.and(id -> !showsElsewhere(record, id)))
            || ShopSpotPurchaseService.listFirstMatchingSlot(prices, record, chest, seller, sellerName, takes);
    }

    /** True when another slot of the same fixture already shows this item. */
    static boolean showsElsewhere(ShopSpotRecord record, String item) {
        for (var other : record.slots()) {
            if (other != record && other.hasStock() && item.equals(other.getItemId())) return true;
        }
        return false;
    }

    public static ShopSpotRecord aimed(World world, Store<EntityStore> store, Ref<EntityStore> player,
                                        ShopSpotRegistry registry, ShopSpotRecord root, ItemStack held) {
        var fixture = fixture(world, root);
        if (fixture == null || fixture.listingSlots() == 1) return root;
        prepare(registry, root, fixture);
        if (root.slots().size() == 1) return root;
        var slots = root.slots();
        boolean armor = ShopFixtureCatalog.SHOW_WORN.equals(fixture.show());
        if (armor && !ItemStack.isEmpty(held)) {
            int bodySlot = ShowFigure.slotOf(held.getItemId());
            if (bodySlot >= 0) {
                for (var slot : slots) {
                    if (slot.hasStock() && ShowFigure.slotOf(slot.getItemId()) == bodySlot) return slot;
                }
                // Existing single-piece mannequin saves may have any piece in slot zero.
                var preferred = slots.get(bodySlot);
                if (!preferred.hasStock()) return preferred;
                for (var slot : slots) if (!slot.hasStock()) return slot;
            }
        }
        var at = root.getBlockPosition();
        var yaw = PlotBlockRotationUtil.readBlockYaw(world, at);
        var look = TargetUtil.getLook(player, store);
        var direction = look.getDirection().normalize();
        ShopSpotRecord nearest = root;
        double best = Double.POSITIVE_INFINITY;
        boolean dressed = armor && slots.stream().anyMatch(ShopSpotRecord::hasStock);
        for (int i = 0; i < Math.min(fixture.listingSlots(), slots.size()); i++) {
            var slot = slots.get(i);
            if (dressed && !slot.hasStock()) continue;
            int body = armor && slot.hasStock() ? ShowFigure.slotOf(slot.getItemId()) : i;
            var offset = armor ? ARMOR_TARGETS[Math.clamp(body, 0, 3)]
                : fixture.copies().get(fixture.copyIndices(i).getFirst());
            Vector3d delta = TenancyDisplays.place(at, yaw, offset).sub(look.getPosition());
            if (!armor && ShopFixtureCatalog.SHOW_UPRIGHT.equals(fixture.show())) delta.y += 0.36;
            var distance = delta.fma(-delta.dot(direction), direction).lengthSquared();
            if (distance < best) {
                best = distance;
                nearest = slot;
            }
        }
        return nearest;
    }
}
