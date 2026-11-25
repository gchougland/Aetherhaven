package com.hexvane.aetherhaven.mail;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.post.MailboxFlags;
import com.hexvane.aetherhaven.post.MailboxOwner;
import com.hexvane.aetherhaven.post.PlayerDirectory;
import com.hexvane.aetherhaven.post.PlayerPostState;
import com.hexvane.aetherhaven.post.PostBootstrap;
import com.hexvane.aetherhaven.post.PostService;
import com.hexvane.aetherhaven.post.PostStore;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownTerritoryClaims;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;

/**
 * {@code /ah test mailflag <step> [arg]}: the mailbox flag with villager letters and the Blocked list, for test servers
 * (it needs {@code hytale:WorldEditor}, like the other {@code /ah test} fixtures, and changes the world: run it on a
 * throwaway world). Results go to the server log as {@code MAILFLAG}.
 *
 * <ul>
 *   <li>{@code setup}: a town owned by the caller around them when they have none, and a Mailbox two blocks east owned
 *       by the caller.</li>
 *   <li>{@code deliver <letterId>}: puts that villager letter in the caller's box the way a delivery does (saved, then
 *       announced), so the flag follows from the delivery itself.</li>
 *   <li>{@code state}: the test mailbox's block and what waits for its owner.</li>
 *   <li>{@code penpal}: a player letter to the caller from a made-up player "PenPal", so Block can be pressed on it.</li>
 *   <li>{@code blocked}: the caller's blocked list, from their file and from the directory.</li>
 * </ul>
 */
final class MailFlagCheck extends AbstractPlayerCommand {
    static final UUID PENPAL = UUID.fromString("00000000-0000-4000-8000-00000000fa11");
    private final RequiredArg<String> stepArg = withRequiredArg("step", "setup, deliver, state, penpal or blocked", ArgTypes.STRING);
    private final OptionalArg<String> argArg = withOptionalArg("arg", "the letter id for deliver", ArgTypes.STRING);
    private static volatile int[] mailbox;

    MailFlagCheck() {
        super("mailflag", "Test servers only: the mailbox flag with villager letters, and the Blocked list");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected void execute(
        @Nonnull CommandContext context, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
        @Nonnull PlayerRef playerRef, @Nonnull World world
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        UUID me = playerRef.getUuid();
        if (plugin == null || me == null) {
            say("error not ready");
            return;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        String step = stepArg.get(context).trim().toLowerCase(Locale.ROOT);
        String arg = argArg.provided(context) ? argArg.get(context).trim() : null;
        switch (step) {
            case "setup" -> setup(plugin, tm, world, playerRef, me);
            case "deliver" -> deliver(tm, world, store, me, arg);
            case "state" -> state(world);
            case "penpal" -> penpal(playerRef, me);
            case "blocked" -> blocked(store, ref);
            default -> say("unknown step " + step);
        }
    }

    private static void setup(AetherhavenPlugin plugin, TownManager tm, World world, PlayerRef playerRef, UUID me) {
        Transform t = playerRef.getTransform();
        int x = (int) Math.floor(t.getPosition().x);
        int y = (int) Math.floor(t.getPosition().y);
        int z = (int) Math.floor(t.getPosition().z);
        TownRecord town = tm.findTownForPlayerInWorld(me);
        if (town == null) {
            town = new TownRecord(UUID.randomUUID(), me, world.getName(), x, y, z, 0,
                TownManager.defaultTerritoryRadiusChunks(plugin.getConfig().get()), System.currentTimeMillis());
            TownTerritoryClaims.migrateIfNeeded(town);
            tm.putTown(town);
        }
        boolean placed = ChunkSectionBlockUtil.setBlockByKey(world, x + 2, y, z, MailboxOwner.MAILBOX_ID, 0);
        boolean owned = MailboxOwner.set(world, x + 2, y, z, me);
        mailbox = new int[] {x + 2, y, z};
        TownRecord here = tm.findTownContainingBlock(world.getName(), x + 2, z);
        say("setup town=" + town.getTownId() + " inTown=" + (here != null && here.getTownId().equals(town.getTownId()))
            + " placed=" + placed + " owned=" + owned + " at " + (x + 2) + " " + y + " " + z);
    }

    private static void deliver(TownManager tm, World world, Store<EntityStore> store, UUID me, String letterId) {
        MailLetter letter = letterId == null ? null : MailCatalog.get().byId(letterId);
        TownRecord town = tm.findTownForPlayerInWorld(me);
        if (letter == null || town == null) {
            say("deliver none letter=" + letterId + " town=" + (town != null));
            return;
        }
        long day = VillagerReputationService.currentGameEpochDay(store);
        TownMail.Entry entry = town.getMail().box(me.toString()).deliver(new MailPolicy.Delivery(letter, null, Map.of()), day);
        tm.updateTown(town);
        CuriosityEvents.post(CuriosityEvents.MAIL_DELIVERED, town.getTownId(), me, Map.of("letterId", letter.id()));
        say("deliver " + letter.id() + " number=" + entry.number() + " claimed=" + entry.isClaimed());
    }

    private static void state(World world) {
        int[] p = mailbox;
        if (p == null) {
            say("state none");
            return;
        }
        BlockType bt = ChunkSectionBlockUtil.blockType(world, p[0], p[1], p[2]);
        MailboxOwner o = MailboxOwner.at(world, p[0], p[1], p[2]);
        UUID owner = o == null ? null : o.owner();
        MailboxFlags.Waiting w = owner == null ? MailboxFlags.Waiting.NONE
            : MailboxFlags.waitingFor(world, p[0], p[2], owner, PostService.live(), com.hexvane.aetherhaven.post.PostDesk.enabled());
        say("state block=" + (bt == null ? null : bt.getId()) + " owner=" + owner + " waiting=" + w + " wanted=" + MailboxFlags.stateFor(w));
    }

    private static void penpal(PlayerRef playerRef, UUID me) {
        PlayerDirectory dir = PostBootstrap.directory();
        PostService post = PostService.live();
        if (dir == null || post == null) {
            say("penpal post off");
            return;
        }
        dir.seen(PENPAL, "PenPal", List.of()).thenCompose(e -> post.store().put(new PostStore.Letter(UUID.randomUUID().toString(), me,
                playerRef.getUsername(), PENPAL, "PenPal", "Hello", "A letter to block.", System.currentTimeMillis(), null, false, false)))
            .whenComplete((l, error) -> say("penpal letter=" + (l == null ? null : l.id()) + " error=" + error));
    }

    private static void blocked(Store<EntityStore> store, Ref<EntityStore> ref) {
        PlayerPostState state = PlayerPostState.getOrNull(store, ref);
        PlayerDirectory dir = PostBootstrap.directory();
        UUID me = store.getComponent(ref, PlayerRef.getComponentType()).getUuid();
        say("blocked file=" + (state == null ? "[]" : state.blocked()) + " directoryBlocksPenPal="
            + (dir != null && me != null && dir.blocks(me, PENPAL)));
    }

    private static void say(String line) {
        System.out.println("MAILFLAG " + line);
        System.out.flush();
    }
}
