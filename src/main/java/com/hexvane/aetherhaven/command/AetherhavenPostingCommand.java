package com.hexvane.aetherhaven.command;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.entity.EntityChunkUtil;
import com.hexvane.aetherhaven.entity.EntityPresenceUtil;
import com.hexvane.aetherhaven.posting.NpcPosting;
import com.hexvane.aetherhaven.posting.PostingDuty;
import com.hexvane.aetherhaven.posting.PostingEngine;
import com.hexvane.aetherhaven.posting.PostingPlace;
import com.hexvane.aetherhaven.posting.PostingPlaceResolver;
import com.hexvane.aetherhaven.posting.PostingReconciler;
import com.hexvane.aetherhaven.posting.Postings;
import com.hexvane.aetherhaven.town.HiredGuardRecord;
import com.hexvane.aetherhaven.town.TownCommandResolution;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownTerritoryChunkUtil;
import com.hexvane.aetherhaven.townsfolk.TownsfolkPoolCheckoutRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkPoolPersistence;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.FlagArg;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/**
 * {@code /ah posting list|set|clear}: admin view and control of where NPCs are posted.
 *
 * <p>{@code set} and {@code clear} work on the town's saved data, so they can be run from anywhere, with the town
 * and the NPC unloaded. A place is {@code town}, {@code outpost:<id>}, {@code landmark:<id>}, {@code away:<reason>}
 * or {@code point:<x>/<y>/<z>} (raw coordinates, for testing).
 */
public final class AetherhavenPostingCommand extends AbstractCommandCollection {
    private static final com.hypixel.hytale.logger.HytaleLogger LOGGER =
        com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass();

    /** To the sender, and to the server log so an admin can read a long listing afterwards. */
    private static void say(@Nonnull CommandContext ctx, @Nonnull String text) {
        ctx.sendMessage(Message.raw(text));
        LOGGER.atInfo().log("[posting] %s", text);
    }

    public AetherhavenPostingCommand() {
        super("posting", "aetherhaven_commands_help.commands.aetherhaven.posting.desc");
        this.setPermissionGroups("hytale:WorldEditor");
        this.addSubCommand(new ListSubCommand());
        this.addSubCommand(new SetSubCommand());
        this.addSubCommand(new ClearSubCommand());
    }

    private static final class ListSubCommand extends AbstractPlayerCommand {
        private final FlagArg allFlag =
            this.withFlagArg("all", "aetherhaven_commands_help.commands.aetherhaven.posting.all.desc");
        @Nonnull
        private final DebugTownTargetArgs townTarget;

        ListSubCommand() {
            super("list", "aetherhaven_commands_help.commands.aetherhaven.posting.list.desc");
            townTarget = DebugTownTargetArgs.registerOn(this);
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx,
            @Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef,
            @Nonnull World world
        ) {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            if (!AetherhavenDebugUtil.requireDebug(plugin, playerRef)) {
                return;
            }
            TownCommandResolution res = townTarget.resolve(ctx, world, store, ref, playerRef, false);
            if (!res.isOk()) {
                ctx.sendMessage(res.error());
                return;
            }
            TownRecord town = res.townOrThrow();
            Map<String, NpcPosting> postings = town.getPostingsOrNull();
            int count = postings == null ? 0 : postings.size();
            say(ctx, (
                "Postings of " + town.getDisplayName() + " (" + town.getTownId() + "): " + count
                    + "; charter chunk loaded=" + TownTerritoryChunkUtil.isCharterChunkLoaded(world, town)));
            if (postings != null) {
                for (NpcPosting p : postings.values()) {
                    if (p != null) {
                        describe(ctx, world, store, town, p);
                    }
                }
            }
            if (allFlag.provided(ctx)) {
                listPostable(ctx, world, plugin, store, town);
            }
        }

        private static void describe(
            @Nonnull CommandContext ctx,
            @Nonnull World world,
            @Nonnull Store<EntityStore> store,
            @Nonnull TownRecord town,
            @Nonnull NpcPosting p
        ) {
            PostingPlace place = p.getPlace();
            NpcPosting.Transit transit = p.getTransit();
            UUID canonical = p.getEntityUuid();
            StringBuilder line = new StringBuilder();
            line.append("- ").append(p.getNpcKey())
                .append(" place=").append(place != null ? place.encode() : "?" + p.getPlaceRaw())
                .append(" duty=").append(p.getDuty())
                .append(" step=").append(transit != null ? transit.getStep() : "none")
                .append(" saved=").append(p.isArmed())
                .append(" canonical=").append(canonical != null ? canonical + "/" + presence(store, canonical) : "none")
                .append(" tombstones=").append(p.tombstoneCount());
            int liveTombstones = 0;
            for (UUID t : p.getTombstones()) {
                if (EntityPresenceUtil.isLoadedLive(EntityPresenceUtil.resolve(store, t))) {
                    liveTombstones++;
                }
            }
            line.append(" (").append(liveTombstones).append(" loaded)");
            say(ctx, (line.toString()));

            PostingPlaceResolver resolver = place == null ? null : PostingPlaceResolver.forKind(place.kind());
            Vector3d at = resolver == null ? null : resolver.position(world, town, place);
            if (at == null) {
                say(ctx, ("    place: not resolvable yet (nothing is made or removed there)"));
            } else {
                say(ctx, (String.format(
                    Locale.ROOT,
                    "    place at %.1f, %.1f, %.1f loaded=%s playerWithin%.0f=%s",
                    at.x, at.y, at.z,
                    EntityChunkUtil.isPositionChunkInMemory(world, at),
                    PostingReconciler.MAKE_RADIUS,
                    PostingPlaceResolver.anyPlayerWithin(world, at, PostingReconciler.MAKE_RADIUS))));
            }
            List<PostingReconciler.LiveCopy> copies = PostingEngine.liveCopies(store, town.getTownId(), p.getNpcKey());
            say(ctx, ("    loaded copies: " + copies.size()));
            for (PostingReconciler.LiveCopy copy : copies) {
                String role = copy.uuid().equals(canonical) ? "canonical" : p.isTombstoned(copy.uuid()) ? "tombstoned" : "other";
                say(ctx, (String.format(
                    Locale.ROOT, "      %s at %.1f, %.1f, %.1f (%s)", copy.uuid(), copy.x(), copy.y(), copy.z(), role)));
            }
        }

        /** Every NPC of the town that could be posted, with where its entity is. */
        private static void listPostable(
            @Nonnull CommandContext ctx,
            @Nonnull World world,
            @Nonnull AetherhavenPlugin plugin,
            @Nonnull Store<EntityStore> store,
            @Nonnull TownRecord town
        ) {
            say(ctx, ("NPCs that can be posted:"));
            String townId = town.getTownId().toString();
            for (TownsfolkPoolCheckoutRecord rec : TownsfolkPoolPersistence.getOrLoad(world, plugin).getCheckouts().values()) {
                if (!townId.equalsIgnoreCase(rec.getTownId().trim())) {
                    continue;
                }
                if (com.hexvane.aetherhaven.townsfolk.TownsfolkAssignmentKinds.isGuildHallAdventurer(rec.getAssignmentKind())) {
                    continue;
                }
                boolean guard = false;
                for (HiredGuardRecord g : town.getHiredGuardRecords()) {
                    if (rec.getCharacterId().equalsIgnoreCase(g.getCharacterId())) {
                        guard = true;
                        break;
                    }
                }
                String key = guard ? Postings.guardKey(rec.getCharacterId()) : Postings.townsfolkKey(rec.getCharacterId());
                List<PostingReconciler.LiveCopy> copies = PostingEngine.liveCopies(store, town.getTownId(), key);
                StringBuilder line = new StringBuilder("  ").append(key)
                    .append(" (").append(rec.getAssignmentKind()).append(") uuid=").append(rec.getEntityUuid())
                    .append(" loaded copies=").append(copies.size());
                for (PostingReconciler.LiveCopy copy : copies) {
                    line.append(String.format(Locale.ROOT, " [%.0f, %.0f, %.0f]", copy.x(), copy.y(), copy.z()));
                }
                say(ctx, (line.toString()));
            }
        }

        @Nonnull
        private static String presence(@Nonnull Store<EntityStore> store, @Nonnull UUID uuid) {
            return EntityPresenceUtil.resolve(store, uuid).name();
        }
    }

    private static final class SetSubCommand extends AbstractPlayerCommand {
        private final RequiredArg<String> keyArg =
            this.withRequiredArg("npcKey", "aetherhaven_commands_help.commands.aetherhaven.posting.npcKey.desc", ArgTypes.STRING);
        private final RequiredArg<String> placeArg =
            this.withRequiredArg("place", "aetherhaven_commands_help.commands.aetherhaven.posting.place.desc", ArgTypes.STRING);
        private final OptionalArg<String> dutyArg =
            this.withOptionalArg("duty", "aetherhaven_commands_help.commands.aetherhaven.posting.duty.desc", ArgTypes.STRING);
        @Nonnull
        private final DebugTownTargetArgs townTarget;

        SetSubCommand() {
            super("set", "aetherhaven_commands_help.commands.aetherhaven.posting.set.desc");
            townTarget = DebugTownTargetArgs.registerOn(this);
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx,
            @Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef,
            @Nonnull World world
        ) {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            if (!AetherhavenDebugUtil.requireDebug(plugin, playerRef)) {
                return;
            }
            TownCommandResolution res = townTarget.resolve(ctx, world, store, ref, playerRef, false);
            if (!res.isOk()) {
                ctx.sendMessage(res.error());
                return;
            }
            PostingPlace place = PostingPlace.parse(placeArg.get(ctx));
            if (place == null) {
                say(ctx, (
                    "Unknown place. Use town, outpost:<id>, landmark:<id>, away:<reason> or point:<x>/<y>/<z>."));
                return;
            }
            PostingDuty duty = dutyArg.provided(ctx) ? PostingDuty.parse(dutyArg.get(ctx)) : PostingDuty.RESIDENT;
            post(ctx, world, plugin, res.townOrThrow(), keyArg.get(ctx), place, duty);
        }
    }

    /** Sends the NPC home: the same move as {@code set <npcKey> town}. */
    private static final class ClearSubCommand extends AbstractPlayerCommand {
        private final RequiredArg<String> keyArg =
            this.withRequiredArg("npcKey", "aetherhaven_commands_help.commands.aetherhaven.posting.npcKey.desc", ArgTypes.STRING);
        @Nonnull
        private final DebugTownTargetArgs townTarget;

        ClearSubCommand() {
            super("clear", "aetherhaven_commands_help.commands.aetherhaven.posting.clear.desc");
            townTarget = DebugTownTargetArgs.registerOn(this);
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx,
            @Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef,
            @Nonnull World world
        ) {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            if (!AetherhavenDebugUtil.requireDebug(plugin, playerRef)) {
                return;
            }
            TownCommandResolution res = townTarget.resolve(ctx, world, store, ref, playerRef, false);
            if (!res.isOk()) {
                ctx.sendMessage(res.error());
                return;
            }
            post(ctx, world, plugin, res.townOrThrow(), keyArg.get(ctx), PostingPlace.TOWN, PostingDuty.RESIDENT);
        }
    }

    private static void post(
        @Nonnull CommandContext ctx,
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull String npcKey,
        @Nonnull PostingPlace place,
        @Nonnull PostingDuty duty
    ) {
        PostingReconciler.AssignResult result = PostingEngine.assign(world, plugin, town, npcKey.trim(), place, duty);
        String text = switch (result) {
            case OK -> "Posted " + npcKey + " of " + town.getDisplayName() + " to " + place
                + ". The old copy goes once the town is saved; the new one appears when a player is within "
                + (int) PostingReconciler.MAKE_RADIUS + " blocks of the place.";
            case UNCHANGED -> npcKey + " is already posted to " + place + ".";
            case UNKNOWN_NPC -> "This town has no NPC " + npcKey + " that can be posted. Try /ah posting list --all.";
            case UNSUPPORTED -> "Cannot post " + npcKey
                + ". Keys are townsfolk:<characterId> or guard:<characterId>; core villagers are not posted.";
        };
        say(ctx, (text));
    }
}
