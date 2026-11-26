package com.hexvane.aetherhaven.landmark.roster;

import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import com.hexvane.aetherhaven.landmark.Landmarks;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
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
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * {@code /ah landmarkroster show|kill|policy|advance}: admin view of a landmark's guardians and the clearing setting.
 *
 * <p>Meant to sit under {@code /ah landmark roster}; the core command tree gives no way to add to
 * {@code /ah landmark} from outside its class, so it is registered beside it until the coordinator moves it (one
 * {@code addSubCommand} line in {@code LandmarkCommand}, with this class renamed to {@code roster}).
 *
 * <ul>
 *   <li>{@code show [--id=]}: every slot with its marker, counts and state; the landmark the player stands in, else
 *       the nearest within 64 blocks.</li>
 *   <li>{@code kill [--id=] [--count=]}: deals lethal damage to the landmark's loaded guardians, as a test.</li>
 *   <li>{@code policy <Never|AfterGameDays|Always|server> [--days=]}: a runtime override of the server setting.</li>
 *   <li>{@code advance --days=}: moves the world clock forward, to test a refill.</li>
 * </ul>
 */
public final class LandmarkRosterCommand extends AbstractCommandCollection {
    static final String LANG = "aetherhaven_landmarkroster.";
    static final int NEAR_RADIUS = 64;

    public LandmarkRosterCommand() {
        this("landmarkroster");
    }

    /** {@code name} lets the coordinator mount the same tree as {@code roster} under {@code /ah landmark}. */
    public LandmarkRosterCommand(@Nonnull String name) {
        super(name, LANG + "cmd.desc");
        this.setPermissionGroups("hytale:WorldEditor");
        this.addSubCommand(new ShowSub());
        this.addSubCommand(new KillSub());
        this.addSubCommand(new PolicySub());
        this.addSubCommand(new AdvanceSub());
    }

    @Nonnull
    static Message text(@Nonnull String key) {
        return Message.translation(LANG + key);
    }

    private static boolean featureOn(@Nonnull CommandContext ctx) {
        if (LandmarksFeature.enabled()) {
            return true;
        }
        ctx.sendMessage(text("cmd.off"));
        return false;
    }

    @Nullable
    static LandmarkRecord target(
        @Nonnull CommandContext ctx, @Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
        @Nullable String idPrefix
    ) {
        if (idPrefix != null) {
            String want = idPrefix.trim().toLowerCase(Locale.ROOT);
            List<LandmarkRecord> hits = new ArrayList<>();
            for (LandmarkRecord r : LandmarkRegistry.all(world)) {
                if (!want.isEmpty() && r.id().toString().startsWith(want)) {
                    hits.add(r);
                }
            }
            if (hits.size() == 1) {
                return hits.get(0);
            }
            ctx.sendMessage(text(hits.isEmpty() ? "cmd.notFound" : "cmd.ambiguous").param("id", idPrefix));
            return null;
        }
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        if (t != null) {
            Vector3d at = t.getPosition();
            List<LandmarkRecord> inside = LandmarkRegistry.at(world, (int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z));
            if (!inside.isEmpty()) {
                return inside.get(0);
            }
            LandmarkRecord best = null;
            double bestSq = (double) NEAR_RADIUS * NEAR_RADIUS;
            for (LandmarkRecord r : LandmarkRegistry.all(world)) {
                double dx = r.originX() + 0.5 - at.x;
                double dz = r.originZ() + 0.5 - at.z;
                double d = dx * dx + dz * dz;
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

    @Nonnull
    static Message name(@Nonnull LandmarkRecord r) {
        LandmarkType type = Landmarks.typeOf(r);
        return type != null ? Message.translation(type.nameKey()) : Message.raw(r.type());
    }

    @Nonnull
    static String shortId(@Nonnull UUID id) {
        return id.toString().substring(0, 8);
    }

    private static final class ShowSub extends AbstractPlayerCommand {
        private final OptionalArg<String> idArg = this.withOptionalArg("id", LANG + "cmd.id.desc", ArgTypes.STRING);

        ShowSub() {
            super("show", LANG + "cmd.show.desc");
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            if (!featureOn(ctx)) {
                return;
            }
            LandmarkRecord r = target(ctx, world, store, ref, idArg.provided(ctx) ? idArg.get(ctx) : null);
            if (r == null) {
                return;
            }
            LandmarkType type = Landmarks.typeOf(r);
            if (type == null || !type.clearable()) {
                ctx.sendMessage(text("cmd.notClearable").param("name", name(r)));
                return;
            }
            LandmarkRoster roster = LandmarkRosterService.rosterFor(world, r);
            LandmarkRespawnPolicy policy = LandmarkRosterSettings.policyFor(type);
            ctx.sendMessage(text("cmd.header")
                .param("name", name(r)).param("id", shortId(r.id()))
                .param("state", r.state().name().toLowerCase(Locale.ROOT))
                .param("slots", Integer.toString(roster.slots().size()))
                .param("kills", Integer.toString(roster.totalKills())));
            boolean complete = roster.complete(r.bounds());
            ctx.sendMessage(text(complete ? "cmd.complete" : "cmd.incomplete")
                .param("seen", Integer.toString(roster.scannedColumnCount()))
                .param("all", Integer.toString(LandmarkRoster.columns(r.bounds()).size())));
            ctx.sendMessage(text("cmd.policy").param("policy", policy.configName())
                .param("days", Integer.toString(LandmarkRosterSettings.respawnDays()))
                .param("cycle", Integer.toString(roster.cycle())));
            if (policy == LandmarkRespawnPolicy.AFTER_GAME_DAYS && r.state() == com.hexvane.aetherhaven.landmark.LandmarkState.CLEARED) {
                Long due = RosterRules.respawnDueAt(roster, r.clearedAt(), LandmarkRosterSettings.respawnDays());
                Long now = LandmarkRosterService.gameSeconds(store);
                if (due != null && now != null) {
                    double days = Math.max(0, due - now) / (double) RosterRules.SECONDS_PER_GAME_DAY;
                    ctx.sendMessage(text("cmd.refillIn").param("days", String.format(Locale.ROOT, "%.2f", days)));
                }
            }
            int i = 1;
            for (RosterSlot s : roster.slots()) {
                String status = s.removed() ? "removed" : s.isClear() ? "clear" : s.holding() ? "holding" : s.spawnedOnce() ? "guarded" : "waiting";
                ctx.sendMessage(text("cmd.slot")
                    .param("n", Integer.toString(i++))
                    .param("marker", s.markerId())
                    .param("uuid", shortId(s.key()))
                    .param("x", String.format(Locale.ROOT, "%.1f", s.x()))
                    .param("y", String.format(Locale.ROOT, "%.1f", s.y()))
                    .param("z", String.format(Locale.ROOT, "%.1f", s.z()))
                    .param("status", status)
                    .param("loaded", s.loaded() ? "loaded" : "not loaded")
                    .param("spawned", Integer.toString(s.spawned().size()))
                    .param("killed", Integer.toString(s.killed().size()))
                    .param("gone", Integer.toString(s.gone().size()))
                    .param("count", Integer.toString(s.lastSpawnCount())));
            }
            if (roster.slots().isEmpty()) {
                ctx.sendMessage(text("cmd.noSlots"));
            }
            int[] census = census(store, r.bounds());
            ctx.sendMessage(text("cmd.census").param("markers", Integer.toString(census[0]))
                .param("npcs", Integer.toString(census[1])).param("linked", Integer.toString(census[2])));
        }

        /** Loaded spawn markers, NPCs, and NPCs with a marker link inside the footprint right now. */
        private static int[] census(@Nonnull Store<EntityStore> store, @Nonnull com.hexvane.aetherhaven.landmark.LandmarkBox b) {
            int[] out = new int[3];
            store.forEachChunk(com.hypixel.hytale.component.query.Query.and(
                com.hypixel.hytale.server.spawning.spawnmarkers.SpawnMarkerEntity.getComponentType(), TransformComponent.getComponentType()),
                (chunk, buffer) -> {
                    for (int i = 0; i < chunk.size(); i++) {
                        if (inside(b, chunk.getComponent(i, TransformComponent.getComponentType()).getPosition())) {
                            out[0]++;
                        }
                    }
                });
            store.forEachChunk(com.hypixel.hytale.component.query.Query.and(
                com.hypixel.hytale.server.npc.components.NPCComponent.getComponentType(), TransformComponent.getComponentType()),
                (chunk, buffer) -> {
                    for (int i = 0; i < chunk.size(); i++) {
                        if (inside(b, chunk.getComponent(i, TransformComponent.getComponentType()).getPosition())) {
                            out[1]++;
                            if (chunk.getComponent(i, com.hypixel.hytale.server.npc.components.SpawnMarkerReference.getComponentType()) != null) {
                                out[2]++;
                            }
                        }
                    }
                });
            return out;
        }

        private static boolean inside(@Nonnull com.hexvane.aetherhaven.landmark.LandmarkBox b, @Nonnull Vector3d p) {
            return b.contains((int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z));
        }
    }

    private static final class KillSub extends AbstractPlayerCommand {
        private final OptionalArg<String> idArg = this.withOptionalArg("id", LANG + "cmd.id.desc", ArgTypes.STRING);
        private final OptionalArg<Integer> countArg = this.withOptionalArg("count", LANG + "cmd.count.desc", ArgTypes.INTEGER);

        KillSub() {
            super("kill", LANG + "cmd.kill.desc");
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            if (!featureOn(ctx)) {
                return;
            }
            LandmarkRecord r = target(ctx, world, store, ref, idArg.provided(ctx) ? idArg.get(ctx) : null);
            if (r == null) {
                return;
            }
            int limit = countArg.provided(ctx) ? Math.max(1, countArg.get(ctx)) : Integer.MAX_VALUE;
            List<Ref<EntityStore>> guardians = LandmarkRosterService.liveGuardians(world, LandmarkRosterService.rosterFor(world, r));
            int cause = DamageCause.getAssetMap().getIndex("Physical");
            int dealt = 0;
            for (Ref<EntityStore> g : guardians) {
                if (dealt >= limit) {
                    break;
                }
                if (!g.isValid()) {
                    continue;
                }
                // A blow from the player, so the kill and the cleared event name them; a real death follows.
                Damage hit = new Damage(new Damage.EntitySource(ref), cause, 1_000_000f);
                DamageSystems.executeDamage(g, store, hit);
                dealt++;
            }
            ctx.sendMessage(text("cmd.killed").param("count", Integer.toString(dealt)).param("name", name(r)));
        }
    }

    private static final class PolicySub extends AbstractPlayerCommand {
        private final RequiredArg<String> policyArg = this.withRequiredArg("policy", LANG + "cmd.policyArg.desc", ArgTypes.STRING);
        private final OptionalArg<Integer> daysArg = this.withOptionalArg("days", LANG + "cmd.days.desc", ArgTypes.INTEGER);

        PolicySub() {
            super("policy", LANG + "cmd.policySet.desc");
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            String raw = policyArg.get(ctx);
            int days = daysArg.provided(ctx) ? daysArg.get(ctx) : 0;
            if ("server".equalsIgnoreCase(raw.trim())) {
                LandmarkRosterSettings.setOverride(null, 0);
            } else {
                LandmarkRespawnPolicy p = LandmarkRespawnPolicy.parse(raw);
                if (p == null) {
                    ctx.sendMessage(text("cmd.badPolicy").param("policy", raw));
                    return;
                }
                LandmarkRosterSettings.setOverride(p, days);
            }
            ctx.sendMessage(text("cmd.policyNow")
                .param("policy", LandmarkRosterSettings.serverPolicy().configName())
                .param("days", Integer.toString(LandmarkRosterSettings.respawnDays())));
        }
    }

    private static final class AdvanceSub extends AbstractPlayerCommand {
        private final RequiredArg<Integer> daysArg = this.withRequiredArg("days", LANG + "cmd.days.desc", ArgTypes.INTEGER);

        AdvanceSub() {
            super("advance", LANG + "cmd.advance.desc");
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            int days = Math.max(1, Math.min(daysArg.get(ctx), 3650));
            WorldTimeResource time = store.getResource(WorldTimeResource.getResourceType());
            if (time == null) {
                return;
            }
            Instant next = time.getGameTime().plusSeconds(days * RosterRules.SECONDS_PER_GAME_DAY);
            time.setGameTime(next, world, store);
            ctx.sendMessage(text("cmd.advanced").param("days", Integer.toString(days)));
        }
    }
}
