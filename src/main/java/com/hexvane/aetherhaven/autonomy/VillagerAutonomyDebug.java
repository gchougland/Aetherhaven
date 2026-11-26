package com.hexvane.aetherhaven.autonomy;

import com.hexvane.aetherhaven.npc.NpcSupportUtil;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.server.npc.role.support.DebugSupport;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.RoleDebugFlags;
import java.util.EnumSet;
import javax.annotation.Nonnull;

/** Autonomy debug overlay: {@link VillagerAutonomyDebugTag} on the entity is the source of truth. */
public final class VillagerAutonomyDebug {
    private VillagerAutonomyDebug() {}

    /** True when this entity has the debug tag (command turned overlay on). */
    public static boolean isEnabled(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        return store.getComponent(ref, VillagerAutonomyDebugTag.getComponentType()) != null;
    }

    /** True when town villager and debug tag present. */
    public static boolean isTownVillagerDebug(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        if (store.getComponent(ref, TownVillagerBinding.getComponentType()) == null) {
            return false;
        }
        return isEnabled(store, ref);
    }

    /**
     * Same pattern as {@code NPCDebugCommand.safeSetRoleDebugFlags}: remove {@link Nameplate} first, then update role
     * debug flags and {@link com.hypixel.hytale.server.npc.role.support.DebugSupport}. {@link com.hypixel.hytale.server.npc.role.RoleDebugDisplay}
     * only writes nameplate text when the assembled debug line is non-empty; otherwise the previous text would stay on the
     * component forever.
     */
    public static void clearAutonomyDebugForNpc(
        @Nonnull Ref<EntityStore> ref,
        @Nonnull Store<EntityStore> store,
        @Nonnull NPCComponent npc
    ) {
        store.tryRemoveComponent(ref, Nameplate.getComponentType());
        stripAutonomyDebugFlagsAndBuffers(ref, store, npc);
    }

    /** Tick path: remove nameplate via command buffer, then strip flags and custom/path buffers. */
    public static void clearAutonomyDebugForNpc(
        @Nonnull Ref<EntityStore> ref,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull NPCComponent npc
    ) {
        commandBuffer.tryRemoveComponent(ref, Nameplate.getComponentType());
        Store<EntityStore> store = commandBuffer.getStore();
        stripAutonomyDebugFlagsAndBuffers(ref, store, npc);
    }

    private static void stripAutonomyDebugFlagsAndBuffers(
        @Nonnull Ref<EntityStore> ref,
        @Nonnull Store<EntityStore> store,
        @Nonnull NPCComponent npc
    ) {
        if (npc.getRole() == null) {
            return;
        }
        if (store.getComponent(ref, DebugSupport.getComponentType()) == null) {
            return;
        }
        EnumSet<RoleDebugFlags> flags = npc.getRoleDebugFlags(ref, store).clone();
        boolean changed = false;
        if (flags.remove(RoleDebugFlags.DisplayCustom)) {
            changed = true;
        }
        if (flags.remove(RoleDebugFlags.VisPath)) {
            changed = true;
        }
        if (changed) {
            npc.setRoleDebugFlags(ref, flags, store);
        }
        DebugSupport debug = NpcSupportUtil.debugSupport(store, ref);
        if (debug != null) {
            debug.setDisplayCustomString(null);
            debug.clearPathVisualization();
        }
    }

    /**
     * Ensures vanilla role debug flags needed for custom string + path vis are set. Idempotent; call each tick while the
     * debug tag is present.
     */
    public static void ensureAutonomyDebugRoleFlags(
        @Nonnull Ref<EntityStore> ref,
        @Nonnull ComponentAccessor<EntityStore> accessor,
        @Nonnull NPCComponent npc
    ) {
        if (npc.getRole() == null) {
            return;
        }
        // 0.8 keeps role debug flags on the DebugSupport component, which getRoleDebugFlags asserts is present.
        if (accessor.getComponent(ref, DebugSupport.getComponentType()) == null) {
            return;
        }
        EnumSet<RoleDebugFlags> flags = npc.getRoleDebugFlags(ref, accessor).clone();
        boolean changed = false;
        if (flags.add(RoleDebugFlags.DisplayCustom)) {
            changed = true;
        }
        if (flags.add(RoleDebugFlags.VisPath)) {
            changed = true;
        }
        if (changed) {
            npc.setRoleDebugFlags(ref, flags, accessor);
        }
    }
}
