package com.hexvane.aetherhaven.lockpick;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * What the lock sounds like and what the world sees. Every press plays exactly one answer for the player who holds the
 * box (a tick, a pin setting, a pick breaking with its pin slipping, the lock opening); the lid and the burst of the
 * open are heard and seen by everyone near, a moment later, where the box is held. Never touches the rules.
 */
final class LockpickEffects {
    static final String TICK = "Aetherhaven_Lockpick_Tick";
    static final String PIN_SET = "Aetherhaven_Lockpick_Pin_Set";
    static final String PIN_SLIP = "Aetherhaven_Lockpick_Pin_Slip";
    static final String PICK_BREAK = "Aetherhaven_Lockpick_Break";
    static final String LOCK_OPEN = "Aetherhaven_Lockpick_Open";
    static final String LID = "Aetherhaven_Strongbox_Lid";
    static final String OPEN_BURST = "Aetherhaven_Strongbox_Open";
    /** The game's own small spark of metal on metal. */
    static final String SNAP_SPARKS = "Block_Hit_Metal";

    private LockpickEffects() {}

    /** The answer of one press, for the player alone. Call on the world thread, once per beat that did something. */
    static void beat(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull LockPuzzle.Beat beat) {
        beat(ref, store, beat, null);
    }

    /** The same, with the box standing in the world at {@code boxAt} instead of in the hand. */
    static void beat(
        @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull LockPuzzle.Beat beat, @Nullable Vector3d boxAt
    ) {
        if (beat.answer() == LockPuzzle.Answer.IGNORED) {
            return;
        }
        if (beat.opened()) {
            toPlayer(ref, store, LOCK_OPEN, 1.0F);
            return;
        }
        if (beat.pickBroke()) {
            toPlayer(ref, store, PICK_BREAK, 1.0F);
            if (beat.slippedPin() >= 0) {
                toPlayer(ref, store, PIN_SLIP, 0.85F);
            }
            Vector3d at = boxAt != null ? boxAt : boxSpot(ref, store);
            if (at != null) {
                ParticleUtil.spawnParticleEffect(SNAP_SPARKS, at, store);
            }
            return;
        }
        if (beat.answer() == LockPuzzle.Answer.SET) {
            toPlayer(ref, store, PIN_SET, 1.1F);
        } else {
            // Too low answers a little higher than too high, so the ear learns the direction too.
            toPlayer(ref, store, TICK, beat.answer() == LockPuzzle.Answer.TOO_LOW ? 1.15F : 0.9F);
        }
    }

    /** The lid lifts and the loot shows: heard and seen by everyone near the box. */
    static void lid(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        lid(ref, store, null);
    }

    /** The same, at a box standing in the world when {@code boxAt} is given. */
    static void lid(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nullable Vector3d boxAt) {
        Vector3d at = boxAt != null ? boxAt : boxSpot(ref, store);
        if (at == null) {
            return;
        }
        ParticleUtil.spawnParticleEffect(OPEN_BURST, at, store);
        int index = SoundEvent.getAssetMap().getIndex(LID);
        if (index != Integer.MIN_VALUE && index >= 0) {
            SoundUtil.playSoundEvent3d(index, SoundCategory.SFX, at.x, at.y, at.z, store);
        }
    }

    private static void toPlayer(Ref<EntityStore> ref, Store<EntityStore> store, String id, float pitch) {
        int index = SoundEvent.getAssetMap().getIndex(id);
        if (index == Integer.MIN_VALUE || index < 0) {
            return;
        }
        SoundUtil.playSoundEvent2d(ref, index, SoundCategory.UI, 1.0F, pitch, store);
    }

    /** Where the box is held: a little in front of the eyes and below them. */
    @Nullable
    private static Vector3d boxSpot(Ref<EntityStore> ref, Store<EntityStore> store) {
        if (!ref.isValid()) {
            return null;
        }
        Transform look = TargetUtil.getLook(ref, store);
        Vector3d eye = look.getPosition();
        Vector3d dir = look.getDirection();
        double len = Math.sqrt(dir.x() * dir.x() + dir.z() * dir.z());
        double fx = len < 1.0e-6 ? 0 : dir.x() / len;
        double fz = len < 1.0e-6 ? 0 : dir.z() / len;
        return new Vector3d(eye.x() + fx * 0.8, eye.y() - 0.55, eye.z() + fz * 0.8);
    }
}
