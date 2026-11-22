package com.hexvane.aetherhaven.museum.show;

import com.hexvane.aetherhaven.museum.MuseumDisplayService;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * p3-rotate. {@code /ah test tilt}: stands a labelled row of the same asymmetric models at known angles in front of the
 * caller, so one screenshot shows how the client applies an entity's pitch and roll. Row 1 (far, high): the humpback
 * whale as the static model (the specimen form, bind pose). Row 2 (near): the Iron Sword in the posed form (its model on
 * the entity) and row 3 (nearest, low): the same sword as a plain item entity (the item way). Columns, left to right as
 * the caller sees them: yaw only; pitch +45; roll +45; pitch +45 and roll +45; the whale's stored numbers sent raw;
 * the whale's stored numbers through {@link SpecimenRest} (what the museum sends now; whale only).
 *
 * <p>Every column's yaw is the caller's facing (snapped to a quarter) plus 90, so each model is seen side on with its
 * nose to the caller's left. Labels give the exact numbers sent (pitch, yaw, roll in degrees). {@code /ah test tilt
 * clear} removes them; they are never saved with the world.
 */
public final class TiltTestCommand extends AbstractPlayerCommand {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    static final String WHALE = "Whale_Humpback";
    static final String SWORD = "Weapon_Sword_Iron";
    static final String LABEL = "Tilt test";
    private static final float WHALE_SCALE = 0.5f;
    private static final Map<String, List<UUID>> SPAWNED = new ConcurrentHashMap<>();

    /** One column: the angles added to the base yaw, and whether the whale is sent through the specimen fold. */
    record Column(String name, float pitch, float yaw, float roll, boolean folded) {}

    static final List<Column> COLUMNS = List.of(
        new Column("yaw only", 0, 0, 0, false),
        new Column("pitch +45", 45, 0, 0, false),
        new Column("roll +45", 0, 0, 45, false),
        new Column("pitch +45 roll +45", 45, 0, 45, false),
        new Column("whale pose raw", 15, 0, -90, false),
        new Column("whale pose as museum sends", 15, 0, -90, true));

    public TiltTestCommand() {
        super("tilt", "Stand a labelled row of tilted models in front of you to check pitch and roll in the client");
        setPermissionGroups("hytale:WorldEditor");
        addSubCommand(new Clear());
    }

    @Override
    protected void execute(@Nonnull CommandContext context, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
        @Nonnull PlayerRef playerRef, @Nonnull World world) {
        if (com.hexvane.aetherhaven.museum.MuseumInteriorService.isInterior(world)) {
            // the museum's own sweeps would take test whales and swords standing in its rooms
            context.sendMessage(Message.raw("Tilt test: run it outside the museum (in the town or any open space)."));
            return;
        }
        int removed = clear(world);
        TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
        HeadRotation head = store.getComponent(ref, HeadRotation.getComponentType());
        if (transform == null) {
            return;
        }
        Vector3d at = transform.getPosition();
        double yawRad = head != null ? head.getRotation().yaw() : transform.getRotation().yaw();
        // the caller's facing, snapped to a quarter turn; entity yaw 0 looks north (-Z), 90 west (-X)
        int quarter = (int) Math.round(Math.toDegrees(yawRad) / 90.0);
        float facing = (float) (((quarter * 90) % 360 + 360) % 360);
        double fx = -Math.sin(Math.toRadians(facing)), fz = -Math.cos(Math.toRadians(facing));
        double rx = Math.cos(Math.toRadians(facing)), rz = -Math.sin(Math.toRadians(facing));
        float base = (facing + 90f) % 360f;
        List<UUID> ids = new ArrayList<>();
        StringBuilder log = new StringBuilder();
        int n = COLUMNS.size();
        for (int i = 0; i < n; i++) {
            Column column = COLUMNS.get(i);
            double side = (i - (n - 1) / 2.0) * 4.5;
            float yaw = (base + column.yaw()) % 360f;
            // row 1: the whale, the specimen form
            Vector3d whaleAt = new Vector3d(at.x + fx * 11 + rx * side, at.y + 3.5, at.z + fz * 11 + rz * side);
            SpecimenRest.Sent sent = column.folded()
                ? SpecimenRest.convert(column.pitch(), yaw, column.roll(), whaleAt.x, whaleAt.y, whaleAt.z, WHALE_SCALE, SpecimenRest.of(WHALE))
                : new SpecimenRest.Sent(column.pitch(), yaw, column.roll(), whaleAt.x, whaleAt.y, whaleAt.z);
            Ref<EntityStore> whale = ShowSpecimen.spawnStill(world, WHALE, sent.x(), sent.y(), sent.z(), sent.pitch(), sent.yaw(), sent.roll(),
                WHALE_SCALE, true);
            String whaleLabel = String.format(Locale.ROOT, "%s %d: whale %s, sent pitch %.1f yaw %.1f roll %.1f", LABEL, i + 1, column.name(),
                sent.pitch(), sent.yaw(), sent.roll());
            mark(store, whale, whaleLabel, ids);
            log.append(whaleLabel).append(" | ");
            if (column.folded()) {
                continue;
            }
            // row 2: the sword in the posed form (its own model on the entity)
            Vector3d posedAt = new Vector3d(at.x + fx * 6.5 + rx * side, at.y + 1.6, at.z + fz * 6.5 + rz * side);
            UUID posed = MuseumDisplayService.spawnPosed(world, SWORD, posedAt, column.pitch(), yaw, column.roll(), 1f);
            String posedLabel = String.format(Locale.ROOT, "%s %d: sword posed, pitch %.0f yaw %.0f roll %.0f", LABEL, i + 1, column.pitch(), yaw, column.roll());
            mark(world, store, posed, posedLabel, ids);
            // row 3: the sword as a plain item entity (the item way)
            Item item = Item.getAssetMap().getAsset(SWORD);
            Vector3d itemAt = new Vector3d(at.x + fx * 4 + rx * side, at.y + 0.6, at.z + fz * 4 + rz * side);
            UUID plain = item == null ? null : MuseumDisplayService.spawnSized(world, SWORD, itemAt, (float) Math.toRadians(column.pitch()),
                (float) Math.toRadians(yaw), (float) Math.toRadians(column.roll()), MuseumDisplayService.sizeFor(item, 1f));
            String itemLabel = String.format(Locale.ROOT, "%s %d: sword item, pitch %.0f yaw %.0f roll %.0f", LABEL, i + 1, column.pitch(), yaw, column.roll());
            mark(world, store, plain, itemLabel, ids);
        }
        SPAWNED.put(world.getName(), ids);
        String text = String.format(Locale.ROOT, "Tilt test: %d models stood (%d old ones removed), facing %.0f, models yaw %.0f (nose to your left). "
            + "Screenshot them side on; /ah test tilt clear removes them.", ids.size(), removed, facing, base);
        context.sendMessage(Message.raw(text));
        LOG.atInfo().log("%s %s", text, log);
    }

    private static void mark(@Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> ref, @Nonnull String label, @Nonnull List<UUID> ids) {
        if (ref == null || !ref.isValid()) {
            return;
        }
        var uuid = store.getComponent(ref, com.hypixel.hytale.server.core.entity.UUIDComponent.getComponentType());
        if (uuid != null && !ids.contains(uuid.getUuid())) {
            ids.add(uuid.getUuid());
        }
        store.putComponent(ref, Nameplate.getComponentType(), new Nameplate(label));
        store.putComponent(ref, com.hypixel.hytale.server.core.modules.entity.component.DisplayNameComponent.getComponentType(),
            new com.hypixel.hytale.server.core.modules.entity.component.DisplayNameComponent(Message.raw(label)));
        store.putComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType(), com.hypixel.hytale.component.NonSerialized.get());
    }

    /** A display spawned by id: remembered by its id at once (cleared even if it cannot be labelled), then labelled. */
    private static void mark(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nullable UUID id, @Nonnull String label, @Nonnull List<UUID> ids) {
        if (id == null) {
            return;
        }
        ids.add(id);
        mark(store, world.getEntityStore().getRefFromUUID(id), label, ids);
    }

    /** Removes this command's models in the world: the ones it remembers and any entity whose name plate starts with the label. */
    static int clear(@Nonnull World world) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<Ref<EntityStore>> gone = new ArrayList<>();
        List<UUID> ids = SPAWNED.remove(world.getName());
        if (ids != null) {
            for (UUID id : ids) {
                Ref<EntityStore> ref = world.getEntityStore().getRefFromUUID(id);
                if (ref != null && ref.isValid()) {
                    gone.add(ref);
                }
            }
        }
        store.forEachChunk(com.hypixel.hytale.component.query.Query.and(Nameplate.getComponentType(), TransformComponent.getComponentType()),
            (com.hypixel.hytale.component.ArchetypeChunk<EntityStore> chunk, com.hypixel.hytale.component.CommandBuffer<EntityStore> buffer) -> {
            for (int index = 0; index < chunk.size(); index++) {
                Nameplate plate = chunk.getComponent(index, Nameplate.getComponentType());
                if (plate != null && plate.getText() != null && plate.getText().startsWith(LABEL + " ")) {
                    Ref<EntityStore> ref = chunk.getReferenceTo(index);
                    if (!gone.contains(ref)) {
                        gone.add(ref);
                    }
                }
            }
        });
        int removed = 0;
        for (Ref<EntityStore> ref : gone) {
            if (ref.isValid()) {
                store.removeEntity(ref, RemoveReason.REMOVE);
                removed++;
            }
        }
        return removed;
    }

    /** {@code /ah test tilt clear}. */
    static final class Clear extends AbstractPlayerCommand {
        Clear() {
            super("clear", "Remove the tilt test models");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected void execute(@Nonnull CommandContext context, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world) {
            int removed = clear(world);
            context.sendMessage(Message.raw("Tilt test: removed " + removed + " models."));
        }
    }
}
