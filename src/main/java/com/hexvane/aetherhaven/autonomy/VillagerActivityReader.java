package com.hexvane.aetherhaven.autonomy;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.api.VillagerActivity;
import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hexvane.aetherhaven.poi.PoiEntry;
import com.hexvane.aetherhaven.poi.PoiInteractionKind;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Reads what the villager life and autonomy systems already know, for {@link VillagerActivity#of}. Read only: it never
 * creates or writes a component. World thread only.
 */
public final class VillagerActivityReader {
    private VillagerActivityReader() {}

    @Nullable
    public static VillagerActivity.Facts read(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        TownVillagerBinding binding = store.getComponent(ref, TownVillagerBinding.getComponentType());
        if (binding == null) {
            return null;
        }
        NPCComponent npc = store.getComponent(ref, NPCComponent.getComponentType());
        boolean playerDialogue = npc != null && NpcFaceVisuals.isInInteractionDialogue(ref, npc);

        VillagerLifeState life = store.getComponent(ref, VillagerLifeState.getComponentType());
        boolean conversation = life != null && life.session != null && life.session.talkingSinceMs != 0;

        VillagerAutonomyState autonomy = store.getComponent(ref, VillagerAutonomyState.getComponentType());
        boolean using = autonomy != null && autonomy.getPhase() == VillagerAutonomyState.PHASE_USE;
        boolean travelling = autonomy != null && autonomy.getPhase() == VillagerAutonomyState.PHASE_TRAVEL;
        PoiEntry poi = null;
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (using && autonomy.getTargetPoiUuid() != null && plugin != null) {
            poi = AetherhavenWorldRegistries.getOrCreatePoiRegistry(store.getExternalData().getWorld(), plugin)
                .get(autonomy.getTargetPoiUuid());
        }
        boolean sleep = poi != null && (poi.getInteractionKind() == PoiInteractionKind.SLEEP || poi.getTags().contains("SLEEP"));
        boolean eat = poi != null && PoiScoring.isEatPoi(poi);
        boolean sit = poi != null && poi.getInteractionKind() == PoiInteractionKind.SIT;
        boolean work = poi != null && PoiScoring.isWorkPoi(poi);
        VillagerWorkActivity beat = work ? VillagerWorkActivity.resolve(poi, binding.getKind()) : null;
        // The physical jobs run outside the spot cycle, each in its own service.
        VillagerWorkActivity field = MiningWorkService.active(ref) ? VillagerWorkActivity.MINE
            : TimberWorkService.active(ref) ? VillagerWorkActivity.CHOP
            : FieldWorkService.active(ref) ? VillagerWorkActivity.WATER
            : GardenWorkService.active(ref) ? VillagerWorkActivity.TEND
            : null;
        if (beat == null) {
            beat = field;
        }

        MovementStatesComponent moves = store.getComponent(ref, MovementStatesComponent.getComponentType());
        MovementStates m = moves != null ? moves.getMovementStates() : null;
        return new VillagerActivity.Facts(
            true,
            playerDialogue,
            conversation,
            using,
            travelling,
            sleep,
            eat,
            sit,
            work,
            field != null,
            beat != null ? beat.name() : null,
            beat != null ? beat.itemAnimationId() : null,
            m != null && m.sleeping,
            m != null && m.sitting,
            m != null && (m.walking || m.running || m.sprinting)
        );
    }
}
