package com.hexvane.aetherhaven.api;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAttachment;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Hook H10: extra attachments when the base rebuilds a villager's look. */
class VillagerAttachmentContributorsTest {
    private static final ModelAttachment HAT = new ModelAttachment("Cosmetics/Head/Hat.blockymodel", "hat.png", null, null, 1.0);
    private static final ModelAttachment PURSE = new ModelAttachment("Magpies/Purse.blockymodel", "purse.png", null, null, 1.0);
    private final Ref<EntityStore> villager = new Ref<>(null, 7);

    @AfterEach
    void reset() {
        VillagerAttachmentContributors.clearForTests();
    }

    private static Model model(ModelAttachment... attachments) {
        return new Model("Aetherhaven_Test", 1f, null, attachments, null, null, null, null, null, 0f, 0f, 0f, 0f,
            null, null, null, null, null, null, null, null, null, null);
    }

    @Test
    void nothingRegisteredAppliesTheRebuiltModelUnchanged() {
        Model built = model(HAT);
        assertSame(built, VillagerAttachmentContributors.apply(villager, null, built));
    }

    @Test
    void aContributorAddsItsAttachmentOnTopOfTheLook() {
        VillagerAttachmentContributors.register((v, s, m) -> List.of(PURSE));
        Model built = model(HAT);
        Model shown = VillagerAttachmentContributors.apply(villager, null, built);
        assertNotSame(built, shown);
        assertArrayEquals(new ModelAttachment[] {HAT, PURSE}, shown.getAttachments());
        assertEquals("Aetherhaven_Test", shown.getModelAssetId());
        // Rebuilding a look that already wears it does not add a second purse.
        assertSame(shown, VillagerAttachmentContributors.apply(villager, null, shown));
    }

    @Test
    void aThrowingOrEmptyContributorAddsNothing() {
        VillagerAttachmentContributors.register((v, s, m) -> { throw new IllegalStateException("broken addon"); });
        VillagerAttachmentContributors.register((v, s, m) -> null);
        VillagerAttachmentContributors.register((v, s, m) -> List.of());
        Model built = model(HAT);
        assertSame(built, VillagerAttachmentContributors.apply(villager, null, built));
    }

    @Test
    void anInvalidVillagerIsNeverAsked() {
        VillagerAttachmentContributors.register((v, s, m) -> List.of(PURSE));
        Model built = model(HAT);
        assertSame(built, VillagerAttachmentContributors.apply(new Ref<>(null), null, built));
    }
}
