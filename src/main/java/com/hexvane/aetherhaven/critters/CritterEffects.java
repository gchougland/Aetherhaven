package com.hexvane.aetherhaven.critters;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/** The little puff and sound when a critter is caught or set free. Vanilla particle and sound. */
public final class CritterEffects {
    static final String PARTICLE = "Block_Break_Leaves";
    static final String SOUND = "SFX_Player_Pickup_Item";

    private CritterEffects() {}

    public static void puff(@Nonnull Vector3d at, @Nonnull CommandBuffer<EntityStore> buffer) {
        Vector3d p = new Vector3d(at.x, at.y + 0.3, at.z);
        try {
            ParticleUtil.spawnParticleEffect(PARTICLE, p, buffer);
        } catch (RuntimeException ignored) {
            // A missing particle must never stop the catch.
        }
        int sound = SoundEvent.getAssetMap().getIndex(SOUND);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, p.x, p.y, p.z, 0.8F, 1.2F, buffer);
        }
    }
}
