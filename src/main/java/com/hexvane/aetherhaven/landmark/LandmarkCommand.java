package com.hexvane.aetherhaven.landmark;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.StringJoiner;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * {@code /ah landmark list|info|clear|forget|reveal|register|roster}: admin view and control of the world's
 * landmarks. {@code roster} is {@code LandmarkRosterCommand}: the guardians and the clearing setting.
 *
 * <p>{@code info}, {@code clear}, {@code forget} and {@code reveal} take {@code --id=<id or its start>}; without it
 * they use the landmark the player stands in, else the nearest within {@link #NEAR_RADIUS} blocks.
 * {@code register <type> [--rotation=0|90|180|270]} registers a landmark with its origin at the player's feet, so the
 * core can be tried without any world generation route.
 */
public final class LandmarkCommand extends AbstractCommandCollection {
    static final String LANG = "aetherhaven_landmarks.";
    private static final String HELP = "aetherhaven_commands_help.commands.aetherhaven.landmark.";
    static final int NEAR_RADIUS = 64;

    public LandmarkCommand() {
        super("landmark", HELP + "desc");
        this.setPermissionGroups("hytale:WorldEditor");
        this.addSubCommand(new ListSub());
        this.addSubCommand(new TargetSub("info", Action.INFO));
        this.addSubCommand(new TargetSub("clear", Action.CLEAR));
        this.addSubCommand(new TargetSub("forget", Action.FORGET));
        this.addSubCommand(new TargetSub("reveal", Action.REVEAL));
        this.addSubCommand(new RegisterSub());
        this.addSubCommand(new com.hexvane.aetherhaven.landmark.roster.LandmarkRosterCommand());
    }

    private enum Action {
        INFO,
        CLEAR,
        FORGET,
        REVEAL
    }

    @Nonnull
    static Message text(@Nonnull String key) {
        return Message.translation(LANG + key);
    }

    /** The landmark's display name, or its type id when the type is gone. */
    @Nonnull
    static Message name(@Nonnull LandmarkRecord r) {
        LandmarkType type = Landmarks.typeOf(r);
        return type != null ? Message.translation(type.nameKey()) : Message.raw(r.type());
    }

    @Nonnull
    static Message state(@Nonnull LandmarkState s) {
        return text("state." + s.name().toLowerCase(Locale.ROOT));
    }

    private static boolean featureOn(@Nonnull CommandContext ctx) {
        if (LandmarksFeature.enabled()) {
            return true;
        }
        ctx.sendMessage(text("cmd.off"));
        return false;
    }

    @Nullable
    private static Vector3d position(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        return t == null ? null : new Vector3d(t.getPosition());
    }

    private static final class ListSub extends AbstractPlayerCommand {
        ListSub() {
            super("list", HELP + "list.desc");
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            if (!featureOn(ctx)) {
                return;
            }
            List<LandmarkRecord> all = LandmarkRegistry.all(world);
            if (all.isEmpty()) {
                ctx.sendMessage(text("cmd.none"));
                return;
            }
            ctx.sendMessage(text("cmd.listHeader").param("count", Integer.toString(all.size())));
            for (LandmarkRecord r : all) {
                ctx.sendMessage(text("cmd.listRow")
                    .param("id", shortId(r))
                    .param("name", name(r))
                    .param("x", Integer.toString(r.originX()))
                    .param("y", Integer.toString(r.originY()))
                    .param("z", Integer.toString(r.originZ()))
                    .param("rotation", Integer.toString(LandmarkRotation.toDegrees(r.rotation())))
                    .param("state", state(r.state()))
                    .param("note", note(r)));
            }
        }
    }

    @Nonnull
    private static Message note(@Nonnull LandmarkRecord r) {
        if (Landmarks.typeOf(r) == null) {
            return text("cmd.noteTypeMissing");
        }
        if (r.insideTown()) {
            return text("cmd.noteInsideTown");
        }
        return Message.raw("");
    }

    @Nonnull
    static String shortId(@Nonnull LandmarkRecord r) {
        return r.id().toString().substring(0, 8);
    }

    private static final class TargetSub extends AbstractPlayerCommand {
        private final Action action;
        private final OptionalArg<String> idArg;

        TargetSub(@Nonnull String name, @Nonnull Action action) {
            super(name, HELP + name + ".desc");
            this.action = action;
            this.idArg = this.withOptionalArg("id", HELP + "id.desc", ArgTypes.STRING);
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            if (!featureOn(ctx)) {
                return;
            }
            LandmarkRecord r = idArg.provided(ctx) ? byId(ctx, world, idArg.get(ctx)) : here(ctx, world, store, ref);
            if (r == null) {
                return;
            }
            switch (action) {
                case INFO -> info(ctx, world, store, ref, r);
                case CLEAR -> {
                    if (LandmarkRegistry.markCleared(world, r.id(), playerRef.getUuid())) {
                        ctx.sendMessage(text("cmd.cleared").param("name", name(r)));
                    } else {
                        ctx.sendMessage(text("cmd.notWild").param("name", name(r)).param("state", state(r.state())));
                    }
                }
                case FORGET -> {
                    LandmarkRecord gone = LandmarkRegistry.forget(world, r.id());
                    if (gone != null) {
                        ctx.sendMessage(text("cmd.forgotten").param("name", name(gone)).param("id", shortId(gone)));
                    }
                }
                case REVEAL -> {
                    if (LandmarkDiscovery.discover(world, ref, playerRef.getUuid(), r)) {
                        ctx.sendMessage(text("cmd.revealed").param("name", name(r)));
                    } else {
                        ctx.sendMessage(text("cmd.alreadyKnown").param("name", name(r)));
                    }
                }
            }
        }

        @Nullable
        private static LandmarkRecord byId(@Nonnull CommandContext ctx, @Nonnull World world, @Nonnull String raw) {
            String want = raw.trim().toLowerCase(Locale.ROOT);
            List<LandmarkRecord> hits = new ArrayList<>();
            for (LandmarkRecord r : LandmarkRegistry.all(world)) {
                if (!want.isEmpty() && r.id().toString().startsWith(want)) {
                    hits.add(r);
                }
            }
            if (hits.size() == 1) {
                return hits.get(0);
            }
            ctx.sendMessage(text(hits.isEmpty() ? "cmd.notFound" : "cmd.ambiguous").param("id", raw));
            return null;
        }

        @Nullable
        private static LandmarkRecord here(
            @Nonnull CommandContext ctx, @Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref
        ) {
            Vector3d at = position(store, ref);
            if (at != null) {
                int bx = (int) Math.floor(at.x);
                int by = (int) Math.floor(at.y);
                int bz = (int) Math.floor(at.z);
                List<LandmarkRecord> inside = LandmarkRegistry.at(world, bx, by, bz);
                if (!inside.isEmpty()) {
                    return inside.get(0);
                }
                LandmarkRecord best = null;
                double bestSq = (double) NEAR_RADIUS * NEAR_RADIUS;
                for (LandmarkRecord r : LandmarkRegistry.all(world)) {
                    double d = LandmarkQuery.distanceSq(r, at.x, at.z);
                    if (d <= bestSq) {
                        best = r;
                        bestSq = d;
                    }
                }
                if (best != null) {
                    return best;
                }
            }
            ctx.sendMessage(text("cmd.nothingHere").param("radius", Integer.toString(NEAR_RADIUS)));
            return null;
        }

        private static void info(
            @Nonnull CommandContext ctx, @Nonnull World world, @Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> ref, @Nonnull LandmarkRecord r
        ) {
            LandmarkBox b = r.bounds();
            ctx.sendMessage(text("cmd.infoName").param("name", name(r)).param("type", r.type()));
            ctx.sendMessage(text("cmd.infoId").param("id", r.id().toString()));
            ctx.sendMessage(text("cmd.infoAt")
                .param("x", Integer.toString(r.originX())).param("y", Integer.toString(r.originY()))
                .param("z", Integer.toString(r.originZ()))
                .param("rotation", Integer.toString(LandmarkRotation.toDegrees(r.rotation()))));
            ctx.sendMessage(text("cmd.infoBounds")
                .param("minX", Integer.toString(b.minX())).param("minY", Integer.toString(b.minY()))
                .param("minZ", Integer.toString(b.minZ())).param("maxX", Integer.toString(b.maxX()))
                .param("maxY", Integer.toString(b.maxY())).param("maxZ", Integer.toString(b.maxZ())));
            ctx.sendMessage(text("cmd.infoState").param("state", state(r.state())));
            if (r.clearedAt() != null) {
                ctx.sendMessage(text("cmd.infoCleared").param("time", Long.toString(r.clearedAt())));
            }
            if (r.claimedBy() != null) {
                ctx.sendMessage(text("cmd.infoClaimed").param("town", r.claimedBy().toString()));
            }
            if (r.insideTown()) {
                ctx.sendMessage(text("cmd.infoInsideTown"));
            }
            if (Landmarks.typeOf(r) == null) {
                ctx.sendMessage(text("cmd.infoTypeMissing"));
            }
            ctx.sendMessage(text("cmd.infoSource").param("source", r.source()));
            boolean known = LandmarkDiscovery.knows(store, ref, world, r.id());
            ctx.sendMessage(text(known ? "cmd.infoKnown" : "cmd.infoNotKnown"));
        }
    }

    private static final class RegisterSub extends AbstractPlayerCommand {
        private final RequiredArg<String> typeArg = this.withRequiredArg("type", HELP + "type.desc", ArgTypes.STRING);
        private final OptionalArg<Integer> rotationArg =
            this.withOptionalArg("rotation", HELP + "rotation.desc", ArgTypes.INTEGER);

        RegisterSub() {
            super("register", HELP + "register.desc");
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            if (!featureOn(ctx)) {
                return;
            }
            String typeId = typeArg.get(ctx).trim().toLowerCase(Locale.ROOT);
            if (!typeId.contains(":")) {
                typeId = "aetherhaven:" + typeId;
            }
            int degrees = rotationArg.provided(ctx) ? rotationArg.get(ctx) : 0;
            int rotation = LandmarkRotation.fromDegrees(degrees);
            if (rotation < 0) {
                ctx.sendMessage(text("cmd.badRotation"));
                return;
            }
            Vector3d at = position(store, ref);
            if (at == null) {
                return;
            }
            int x = (int) Math.floor(at.x);
            int y = (int) Math.floor(at.y);
            int z = (int) Math.floor(at.z);
            LandmarkRegistry.Result result = LandmarkRegistry.registerDetailed(world, typeId, x, y, z, rotation, "command");
            switch (result.status()) {
                case CREATED, EXISTING -> {
                    LandmarkRecord r = Optional.ofNullable(result.record()).orElseThrow();
                    ctx.sendMessage(text(result.status() == LandmarkRegistry.Status.CREATED ? "cmd.registered" : "cmd.existing")
                        .param("name", name(r)).param("id", shortId(r))
                        .param("x", Integer.toString(r.originX())).param("y", Integer.toString(r.originY()))
                        .param("z", Integer.toString(r.originZ()))
                        .param("rotation", Integer.toString(LandmarkRotation.toDegrees(r.rotation()))));
                    if (r.insideTown()) {
                        ctx.sendMessage(text("cmd.infoInsideTown"));
                    }
                }
                case FEATURE_OFF -> ctx.sendMessage(text("cmd.off"));
                case WRONG_WORLD -> ctx.sendMessage(text("cmd.wrongWorld"));
                default -> {
                    StringJoiner known = new StringJoiner(", ");
                    for (LandmarkType t : LandmarkTypeCatalog.get().all()) {
                        known.add(t.id());
                    }
                    ctx.sendMessage(text("cmd.unknownType").param("type", typeId).param("types", known.toString()));
                }
            }
        }
    }
}
