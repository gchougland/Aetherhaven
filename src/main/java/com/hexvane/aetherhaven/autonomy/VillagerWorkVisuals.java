package com.hexvane.aetherhaven.autonomy;

import com.hexvane.aetherhaven.npc.NpcAnimationPlayback;
import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hexvane.aetherhaven.poi.PoiEntry;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.itemanimation.config.ItemPlayerAnimations;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Repeating tool swings / leisure emotes while a villager occupies a work or fun POI.
 * All packet / Store side effects go through {@link CommandBuffer#run}.
 */
public final class VillagerWorkVisuals {
    private static final long WORK_HIT_INTERVAL_MS = 1300L;
    private static final long LEISURE_EMOTE_INTERVAL_MS = 7000L;
    private static final String[] LEISURE_EMOTES = {"Aetherhaven_Life_LookAround", "Aetherhaven_Life_Fidget", "Aetherhaven_Life_Stretch"};
    private static final String READ_EMOTE = "Aetherhaven_Life_Read";

    private VillagerWorkVisuals() {}

    /**
     * Play one work hit or leisure flavor beat when the pacing timer elapses.
     *
     * @return true if autonomy state's last-hit timestamp should be updated
     */
    public static boolean tickHit(
        @Nonnull Ref<EntityStore> npcRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull NPCComponent npc,
        @Nonnull PoiEntry poi,
        @Nullable String bindingKind,
        long nowMs,
        long lastHitEpochMs
    ) {
        var life = store.getComponent(npcRef, VillagerLifeState.getComponentType());
        if (life != null && System.currentTimeMillis() < life.visualUntilMs) return false;
        // Never overlay tool swings or fidget emotes on sleep / meal consume.
        if (poi.getInteractionKind() == com.hexvane.aetherhaven.poi.PoiInteractionKind.SLEEP
            || PoiScoring.isEatPoi(poi)) {
            return false;
        }
        VillagerWorkActivity activity = VillagerWorkActivity.resolve(poi, bindingKind);
        long interval = activity.isLeisure() ? LEISURE_EMOTE_INTERVAL_MS : WORK_HIT_INTERVAL_MS;
        if (lastHitEpochMs > 0L && nowMs - lastHitEpochMs < interval) {
            return false;
        }
        if (activity.isLeisure()) {
            activity = VillagerWorkActivity.chooseBeat(poi, bindingKind,
                store.getComponent(npcRef, com.hypixel.hytale.builtin.mounts.MountedComponent.getComponentType()) != null,
                ThreadLocalRandom.current().nextDouble());
            // A quiet beat replaces a finished reading/sweeping activity too;
            // leaving the previous loop playing would make reading permanent.
            playLeisureBeat(npcRef, store, commandBuffer, npc, activity, PoiScoring.isWorkPoi(poi));
            return true;
        }

        if (!PoiScoring.isWorkPoi(poi)) {
            return false;
        }
        if (activity.playsToolAction()) {
            commandBuffer.run(s -> { if (npcRef.isValid()) VillagerLifeVisuals.workMurmur(npcRef, s); });
            playToolSwing(npcRef, store, commandBuffer, npc, activity);
            spawnHitFx(store, commandBuffer, poi, activity,
                com.hexvane.aetherhaven.plotcreator.PlotCreatorSpotPreview.isPreview(npcRef, store));
            // The murmur owns Face until its exact lip track finishes; restoring
            // the mood here would erase it on the same tick as the tool swing.
        }
        return true;
    }

    private static void playLeisureBeat(
        @Nonnull Ref<EntityStore> npcRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull NPCComponent npc,
        @Nonnull VillagerWorkActivity activity,
        boolean working
    ) {
        // Keep Sit/Sleep Status; sprinkle Emote only.
        String emote = switch (activity) {
            case READ -> READ_EMOTE;
            case CRAFT -> "Aetherhaven_Life_Craft";
            case SWEEP -> "Aetherhaven_Life_Sweep";
            case MIX -> "Aetherhaven_Life_Mix";
            case TEND -> "Aetherhaven_Life_Tend";
            default -> LEISURE_EMOTES[ThreadLocalRandom.current().nextInt(LEISURE_EMOTES.length)];
        };
        String gesture = emote.substring("Aetherhaven_Life_".length());
        commandBuffer.run(s -> {
            if (!npcRef.isValid()) return;
            long duration = VillagerLifeVisuals.ambient(npcRef, gesture, working, s);
            var life = s.getComponent(npcRef, VillagerLifeState.getComponentType());
            if (life == null) { life = new VillagerLifeState(); s.putComponent(npcRef, VillagerLifeState.getComponentType(), life); }
            life.visualUntilMs = System.currentTimeMillis() + duration + 300;
        });
        commandBuffer.putComponent(npcRef, NPCComponent.getComponentType(), npc);
    }

    private static void playToolSwing(
        @Nonnull Ref<EntityStore> npcRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull NPCComponent npc,
        @Nonnull VillagerWorkActivity activity
    ) {
        String animId = activity.itemAnimationId();
        if (animId == null) {
            return;
        }
        ItemPlayerAnimations ipa = resolveItemAnimations(store, npcRef, activity);
        if (ipa != null) {
            NpcAnimationPlayback.playItem(npcRef, AnimationSlot.Action, ipa, animId, commandBuffer);
        } else if (activity.fallbackItemAnimationsId() != null) {
            NpcAnimationPlayback.playItem(
                npcRef,
                AnimationSlot.Action,
                activity.fallbackItemAnimationsId(),
                animId,
                commandBuffer
            );
        } else {
            NpcAnimationPlayback.play(npcRef, npc, AnimationSlot.Action, animId, commandBuffer);
        }
        commandBuffer.putComponent(npcRef, NPCComponent.getComponentType(), npc);
    }

    @Nullable
    private static ItemPlayerAnimations resolveItemAnimations(
        @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> npcRef,
        @Nonnull VillagerWorkActivity activity
    ) {
        InventoryComponent.Hotbar hb = store.getComponent(npcRef, InventoryComponent.Hotbar.getComponentType());
        if (hb != null) {
            ItemStack held = hb.getActiveItem();
            if (held != null && held.getItemId() != null) {
                Item item = Item.getAssetMap().getAsset(held.getItemId());
                if (item != null) {
                    String pid = item.getPlayerAnimationsId();
                    if (pid != null && !pid.isBlank()) {
                        ItemPlayerAnimations fromHeld = ItemPlayerAnimations.getAssetMap().getAsset(pid);
                        if (fromHeld != null) {
                            return fromHeld;
                        }
                    }
                }
            }
        }
        String fallback = activity.fallbackItemAnimationsId();
        if (fallback == null || fallback.isBlank()) {
            return null;
        }
        return ItemPlayerAnimations.getAssetMap().getAsset(fallback);
    }

    private static void spawnHitFx(
        @Nonnull Store<EntityStore> store,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull PoiEntry poi,
        @Nonnull VillagerWorkActivity activity,
        boolean silent
    ) {
        Vector3d pos = new Vector3d(poi.getX() + 0.5, poi.getY() + 0.55, poi.getZ() + 0.5);
        String swingId = activity.swingSoundEventId();
        String hitId = activity.hitSoundEventId();
        String particleId = activity.hitParticleSystemId();
        float volume = activity.soundVolume();
        commandBuffer.run(s -> {
            if (!silent && swingId != null) {
                playSound3d(swingId, pos, volume, s);
            }
            if (!silent && hitId != null) {
                playSound3d(hitId, pos, volume, s);
            }
            if (particleId != null && !particleId.isBlank()) {
                try {
                    ParticleUtil.spawnParticleEffect(particleId, pos, s);
                } catch (RuntimeException ignored) {
                    // Particle asset may be absent on some packs; skip quietly.
                }
            }
        });
    }

    /** The Logger's growth song at a Rootstone tree: a soft ring of light and a rustle of new growth. */
    public static void groveSong(@Nonnull Store<EntityStore> store, @Nonnull Vector3d at) {
        playSound3d(com.hexvane.aetherhaven.production.Rootstone.SONG_SOUND, at, 0.8F, store);
        try {
            ParticleUtil.spawnParticleEffect(com.hexvane.aetherhaven.production.Rootstone.SONG_PARTICLE, at, store);
        } catch (RuntimeException ignored) {
            // Particle asset may be absent on some packs; skip quietly.
        }
    }

    /** The Druid's growing rite at a Spirit Planter: green and gold motes climbing around the plant, and a low chime. */
    public static void gardenRite(@Nonnull Store<EntityStore> store, @Nonnull Vector3d at) {
        gardenEffect(store, at, com.hexvane.aetherhaven.production.SpiritGarden.RITE_SOUND, com.hexvane.aetherhaven.production.SpiritGarden.RITE_PARTICLE);
    }

    /** The moment a rite or a harvest takes: a short burst of light and leaves as the plant changes. */
    public static void gardenBloom(@Nonnull Store<EntityStore> store, @Nonnull Vector3d at) {
        gardenEffect(store, at, com.hexvane.aetherhaven.production.SpiritGarden.BLOOM_SOUND, com.hexvane.aetherhaven.production.SpiritGarden.BLOOM_PARTICLE);
    }

    private static void gardenEffect(Store<EntityStore> store, Vector3d at, String sound, String particle) {
        playSound3d(sound, at, 0.8F, store);
        try {
            ParticleUtil.spawnParticleEffect(particle, at, store);
        } catch (RuntimeException ignored) {
            // Particle asset may be absent on some packs; skip quietly.
        }
    }

    private static void playSound3d(
        @Nonnull String soundEventId,
        @Nonnull Vector3d pos,
        float volume,
        @Nonnull Store<EntityStore> store
    ) {
        int idx = SoundEvent.getAssetMap().getIndex(soundEventId);
        if (idx < 0) {
            return;
        }
        try {
            SoundUtil.playSoundEvent3d(idx, SoundCategory.SFX, pos.x, pos.y, pos.z, volume, 1.0F, store);
        } catch (RuntimeException ignored) {
            // Sound missing or store busy; skip.
        }
    }
}
