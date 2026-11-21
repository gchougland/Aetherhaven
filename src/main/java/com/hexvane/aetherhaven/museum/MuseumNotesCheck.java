package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * m2-play-code. {@code /ah test museumnotes} (console): the Reading Room filled from notes READ. On the real museum: a
 * member who has read a note lodges it at its Series Shelf with an empty hand (one per Use, the Curator's copy, the pack
 * untouched); the same press again lodges nothing more; a stranger who read another note lodges nothing; a second member
 * lodges the other one; the Placard row and the take-back say it is the Curator's copy and nothing moves; a copy is
 * never owed; the census and a second reconcile are right. The reading itself (the event) is proved by a player.
 */
final class MuseumNotesCheck extends AbstractAsyncCommand {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    static final String PREFIX = "Museum notes check: ";

    MuseumNotesCheck() {
        super("museumnotes", "Museum notes: lodge read notes in the Reading Room; nothing leaves a pack");
        setPermissionGroups("hytale:WorldEditor");
    }

    static void register() {
        AetherhavenTestCommand.addFeatureCheck(new MuseumNotesCheck());
        AetherhavenTestCommand.addFeatureCheck(new NoteHere());
        AetherhavenTestCommand.addFeatureCheck(new NotesRead());
        AetherhavenTestCommand.addFeatureCheck(new BlockHere());
    }

    /**
     * {@code /ah test museumnotehere [note]} (player): writes a lore note block (the base game's own) two cells east of
     * the player, for a headless player to READ with a real Use (the event that remembers it).
     */
    static final class NoteHere extends com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand {
        NoteHere() {
            super("museumnotehere", "Walk-in Museum: write a lore note two cells east of you (to read it by a real Use)");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull com.hypixel.hytale.component.Store<com.hypixel.hytale.server.core.universe.world.storage.EntityStore> store,
            @Nonnull com.hypixel.hytale.component.Ref<com.hypixel.hytale.server.core.universe.world.storage.EntityStore> ref,
            @Nonnull com.hypixel.hytale.server.core.universe.PlayerRef playerRef, @Nonnull World world) {
            var at = playerRef.getTransform().getPosition();
            // The hammer control: a block of a hammer group (FullBlocks_Darkwood) two cells west, outside the museum only.
            if (!MuseumInteriorService.isInterior(world)) {
                boolean wood = com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.setBlockByKey(world, (int) Math.floor(at.x) - 2,
                    (int) Math.floor(at.y), (int) Math.floor(at.z), "Wood_Darkwood_Decorative", 0);
                ctx.sendMessage(Message.raw("Museum note here: Wood_Darkwood_Decorative written=" + wood + " at " + ((int) Math.floor(at.x) - 2) + ","
                    + (int) Math.floor(at.y) + "," + (int) Math.floor(at.z)));
            }
            String note = "Lore_Note_Goblin_Why_Purple";
            int x = (int) Math.floor(at.x) + 2;
            int y = (int) Math.floor(at.y);
            int z = (int) Math.floor(at.z);
            boolean written = com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.setBlockByKey(world, x, y, z, note, 0);
            String text = "Museum note here: " + note + " written=" + written + " at " + x + "," + y + "," + z + " in " + world.getName()
                + "; read so far " + MuseumNotesRead.of(ref);
            ctx.sendMessage(Message.raw(text));
            LOG.atInfo().log(text);
        }
    }

    /** {@code /ah test museumnotesread} (player): prints the notes this player has read. */
    static final class NotesRead extends com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand {
        NotesRead() {
            super("museumnotesread", "Walk-in Museum: the lore notes you have read");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull com.hypixel.hytale.component.Store<com.hypixel.hytale.server.core.universe.world.storage.EntityStore> store,
            @Nonnull com.hypixel.hytale.component.Ref<com.hypixel.hytale.server.core.universe.world.storage.EntityStore> ref,
            @Nonnull com.hypixel.hytale.server.core.universe.PlayerRef playerRef, @Nonnull World world) {
            String text = "Museum notes read: " + playerRef.getUsername() + " has read " + MuseumNotesRead.of(ref) + " (in " + world.getName() + ")";
            ctx.sendMessage(Message.raw(text));
            LOG.atInfo().log(text);
        }
    }

    /**
     * {@code /ah test museumblockhere} (player): names the block two cells east of the player and one below (for the
     * hammer, hoe and pickaxe presses: what stands there before and after).
     */
    static final class BlockHere extends com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand {
        BlockHere() {
            super("museumblockhere", "Walk-in Museum: name the blocks around you (for the no-change presses)");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull com.hypixel.hytale.component.Store<com.hypixel.hytale.server.core.universe.world.storage.EntityStore> store,
            @Nonnull com.hypixel.hytale.component.Ref<com.hypixel.hytale.server.core.universe.world.storage.EntityStore> ref,
            @Nonnull com.hypixel.hytale.server.core.universe.PlayerRef playerRef, @Nonnull World world) {
            var at = playerRef.getTransform().getPosition();
            int x = (int) Math.floor(at.x);
            int y = (int) Math.floor(at.y);
            int z = (int) Math.floor(at.z);
            StringBuilder text = new StringBuilder("Museum blocks here (" + world.getName() + ", config " + world.getWorldConfig().getGameplayConfig()
                + ", breaking " + world.getGameplayConfig().getWorldConfig().isBlockBreakingAllowed(null) + "):");
            for (int dy = -1; dy <= 0; dy++) {
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        var type = com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.blockType(world, x + dx, y + dy, z + dz);
                        if (type != null && !"Empty".equals(type.getId())) {
                            text.append(' ').append(x + dx).append(',').append(y + dy).append(',').append(z + dz).append('=').append(type.getId());
                        }
                    }
                }
            }
            ctx.sendMessage(Message.raw(text.toString()));
            LOG.atInfo().log(text.toString());
        }
    }

    /** A pack donor with an empty hand who has read these notes. */
    private static final class Reader implements MuseumDonations.Donor {
        final MuseumDonations.PackDonor inner;
        final Set<String> read;

        Reader(MuseumDonations.PackDonor inner, Set<String> read) {
            this.inner = inner;
            this.read = read;
        }

        @Nonnull @Override public UUID uuid() { return inner.uuid(); }
        @Nonnull @Override public String name() { return inner.name(); }
        @Override public boolean present() { return true; }
        @Override public int count(@Nonnull String itemId) { return inner.count(itemId); }
        @Override public boolean takeOne(@Nonnull String itemId) { return inner.takeOne(itemId); }
        @Override public int held(@Nonnull String itemId) { return inner.held(itemId); }
        @Nullable @Override public String heldItemId() { return inner.heldItemId(); }
        @Nullable @Override public ItemStack takeHeldStack(@Nonnull String itemId) { return inner.takeHeldStack(itemId); }
        @Override public boolean fits(@Nonnull List<ItemStack> stacks) { return inner.fits(stacks); }
        @Override public void give(@Nonnull List<ItemStack> stacks, @Nonnull World room, @Nonnull Vector3d fallback) { inner.give(stacks, room, fallback); }
        @Nonnull @Override public List<ItemStack> giveFitting(@Nonnull List<ItemStack> stacks) { return inner.giveFitting(stacks); }
        @Override public void tell(@Nonnull Message message) { inner.tell(message); }
        @Nonnull @Override public Set<String> notesRead() { return read; }
    }

    private static void require(boolean ok, String stage, String cause) {
        if (!ok) {
            throw new IllegalStateException(stage + ": " + cause);
        }
    }

    private static String lastLine(MuseumDonations.PackDonor donor) {
        synchronized (donor) {
            return donor.told.isEmpty() ? "(nothing said)" : String.valueOf(donor.told.getLast().getMessageId());
        }
    }

    /** How many lore notes a pack holds (the rewards of a placing are coins, never a note). */
    private static int notesIn(SimpleItemContainer pack) {
        int notes = 0;
        for (short slot = 0; slot < pack.getCapacity(); slot++) {
            ItemStack stack = pack.getItemStack(slot);
            if (!ItemStack.isEmpty(stack) && MuseumNotesRead.isNote(stack.getItem())) {
                notes += stack.getQuantity();
            }
        }
        return notes;
    }

    private static int[] cellOf(MuseumPlanGenerator.Plan plan, MuseumSeat seat) {
        MuseumMount mount = seat.mountId() == null ? null : plan.mount(seat.roomId(), seat.mountId());
        return mount == null ? null : new int[] {mount.x(), mount.y(), mount.z()};
    }

    private static CompletableFuture<MuseumDonations.Result> press(World interior, MuseumDonations.Donor donor, int[] cell) {
        return CompletableFuture.supplyAsync(() -> MuseumDonations.useDisplay(interior, donor, cell[0], cell[1], cell[2]), interior).thenCompose(f -> f);
    }

    private static CompletableFuture<TownMuseum.Donation> donation(World home, UUID townId, MuseumSeat seat) {
        return CompletableFuture.supplyAsync(() -> {
            TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, AetherhavenPlugin.get()).getTown(townId);
            require(town != null, "record", "the fixture town is gone");
            return town.getMuseum().donation(seat.wingId(), seat.itemId());
        }, home);
    }

    @Override
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        java.util.function.Consumer<String> report = said -> {
            String text = MuseumInteriorService.checkLine(said);
            ctx.sendMessage(Message.raw(text));
            LOG.atInfo().log(text);
        };
        if (ctx.isPlayer()) {
            report.accept(PREFIX + "FAIL at setup: run it from the server console.");
            return CompletableFuture.completedFuture(null);
        }
        List<String> facts = new ArrayList<>();
        return run(facts).orTimeout(120, TimeUnit.SECONDS).handle((done, error) -> {
            Throwable cause = error;
            while (cause != null && cause.getCause() != null) {
                cause = cause.getCause();
            }
            report.accept(error == null ? PREFIX + "PASS. " + String.join(" ", facts)
                : PREFIX + "FAIL at " + (cause == null ? error : cause.getMessage()) + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
            return null;
        });
    }

    private static CompletableFuture<Void> run(List<String> facts) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World home = Universe.get().getDefaultWorld();
        if (plugin == null || home == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("setup: no plugin or no default world"));
        }
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
        UUID owner = UUID.randomUUID();
        UUID townId = UUID.randomUUID();
        SimpleItemContainer packA = new SimpleItemContainer((short) 9);
        SimpleItemContainer packB = new SimpleItemContainer((short) 9);
        SimpleItemContainer packS = new SimpleItemContainer((short) 9);
        MuseumDonations.PackDonor a = new MuseumDonations.PackDonor(owner, "NotesMemberA", packA);
        MuseumDonations.PackDonor b = new MuseumDonations.PackDonor(owner, "NotesMemberB", packB);
        MuseumDonations.PackDonor s = new MuseumDonations.PackDonor(UUID.randomUUID(), "NotesStranger", packS);
        MuseumSeat[] notes = new MuseumSeat[2];
        World[] interior = new World[1];
        return CompletableFuture.supplyAsync(() -> {
            require(MuseumService.available(), "setup", "the Museum pack is not loaded");
            require(!plan.isEmpty(), "setup", "this server has no generated plan");
            MuseumWing library = MuseumCatalog.current().wing("library");
            require(library != null, "setup", "no library wing");
            List<MuseumSeat> seated = new ArrayList<>();
            for (MuseumWing.Exhibit exhibit : library.exhibits()) {
                MuseumSeat seat = plan.seatFor("library", exhibit.itemId());
                var item = com.hypixel.hytale.server.core.asset.type.item.config.Item.getAssetMap().getAsset(exhibit.itemId());
                if (seat != null && cellOf(plan, seat) != null && MuseumNotesRead.isNote(item)) {
                    seated.add(seat);
                }
            }
            require(seated.size() >= 2, "setup", "fewer than two seated lore notes in the library: " + seated.size());
            notes[0] = seated.get(0);
            notes[1] = seated.get(1);
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
            TownRecord record = new TownRecord(townId, owner, home.getName(), 4096, 128, 4096, 1, 1, System.currentTimeMillis());
            record.setDisplayName("Museum Notes Fixture");
            tm.putTown(record);
            facts.add("Fixture town " + townId + "; notes " + notes[0].key() + " on " + notes[0].mountId() + " and " + notes[1].key() + " on " + notes[1].mountId()
                + " (the Series Shelves of " + notes[0].roomId() + ").");
            return record;
        }, home)
            .thenCompose(record -> MuseumInteriorService.open(home, townId, new com.hypixel.hytale.math.vector.Transform(0.5, 130.0, 0.5)))
            .thenCompose(room -> {
                interior[0] = room;
                // 1. A member who read note 0 presses its shelf with an empty hand.
                return press(room, new Reader(a, Set.of(notes[0].itemId())), cellOf(plan, notes[0]));
            })
            .thenCompose(result -> {
                require(result.kind() == MuseumDonations.Kind.DONATED && result.donated().contains(notes[0].itemId()), "lodge",
                    "a member who read " + notes[0].itemId() + " pressed its shelf: " + result.kind() + " " + result.detail() + ", said " + lastLine(a));
                require(lastLine(a).equals("aetherhaven_museum.display.copied") || lastLine(a).startsWith("aetherhaven_museum.display.copied"), "lodge",
                    "the line said was " + lastLine(a));
                require(notesIn(packA) == 0, "lodge", "a note reached the member's pack after lodging a read note");
                return donation(home, townId, notes[0]);
            })
            .thenCompose(given -> {
                require(given != null && MuseumStacks.isCuratorCopy(given.stack()), "record", "the record of " + notes[0].key() + " is not the Curator's copy: "
                    + (given == null ? "none" : given.stack()));
                facts.add("1. LODGED: a member who had read " + notes[0].itemId() + " pressed its shelf with an empty hand: DONATED, line "
                    + lastLine(a) + ", no note in the pack (its reward coins are), the record holds the Curator's copy.");
                // 2. The same press again: nothing more to lodge.
                return press(interior[0], new Reader(a, Set.of(notes[0].itemId())), cellOf(plan, notes[0]));
            })
            .thenCompose(again -> {
                require(again.kind() != MuseumDonations.Kind.DONATED, "again", "a second press lodged again: " + again.detail());
                // 3. A stranger who read note 1.
                return press(interior[0], new Reader(s, Set.of(notes[1].itemId())), cellOf(plan, notes[1])).thenApply(r -> new Object[] {again, r});
            })
            .thenCompose(pair -> {
                MuseumDonations.Result again = (MuseumDonations.Result) pair[0];
                MuseumDonations.Result stranger = (MuseumDonations.Result) pair[1];
                require(stranger.kind() != MuseumDonations.Kind.DONATED, "stranger", "a stranger lodged a note: " + stranger.detail());
                return MuseumInteriorService.shownKeys(home, townId).thenApply(shown -> {
                    require(!shown.contains(notes[1].key()), "stranger", notes[1].key() + " is on show after a stranger's press");
                    facts.add("2. The same press again: " + again.kind() + " (" + again.detail() + "). 3. A stranger who read " + notes[1].itemId()
                        + ": " + stranger.kind() + " (" + stranger.detail() + "), not on show.");
                    return shown;
                });
            })
            .thenCompose(ignored -> press(interior[0], new Reader(b, Set.of(notes[0].itemId(), notes[1].itemId())), cellOf(plan, notes[1])))
            .thenCompose(second -> {
                require(second.kind() == MuseumDonations.Kind.DONATED && second.donated().equals(List.of(notes[1].itemId())), "second member",
                    "a member who read both pressed: " + second.kind() + " " + second.donated() + " " + second.detail());
                require(notesIn(packB) == 0, "second member", "a note reached the pack");
                facts.add("4. A second member who had read both lodged only " + notes[1].itemId() + " (one per Use; the other was on show).");
                // 5. Take-back refuses the copy and says so; nothing moves.
                require(!MuseumTakeBack.possible(peek(home, townId), notes[0].wingId(), notes[0].itemId()), "take-back", "the Placard would offer Take back on a copy");
                return CompletableFuture.supplyAsync(() -> MuseumTakeBack.run(interior[0], a, townId, notes[0].wingId(), notes[0].itemId()), interior[0]).thenCompose(f -> f);
            })
            .thenCompose(outcome -> {
                require(!outcome.ok() && outcome.stack() == null, "take-back", "a take-back of the copy answered " + outcome.ok() + " " + outcome.detail());
                require(lastLine(a).equals("aetherhaven_museum_extras.takeBack.copied"), "take-back", "the line said was " + lastLine(a));
                require(notesIn(packA) == 0, "take-back", "a note reached the pack");
                return MuseumInteriorService.shownKeys(home, townId).thenApply(shown -> {
                    require(shown.contains(notes[0].key()) && shown.contains(notes[1].key()), "take-back", "the record lost a note: " + shown);
                    facts.add("5. TAKE-BACK of the copy refused with " + lastLine(a) + " (" + outcome.detail() + "); the Placard offers no Take back; both still on show.");
                    return null;
                });
            })
            .thenCompose(ignored -> MuseumDonations.owe(home, townId, owner, List.of(MuseumStacks.curatorCopy(notes[0].itemId()))))
            .thenCompose(owedCount -> CompletableFuture.supplyAsync(() -> {
                TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townId);
                int owed = town == null ? -1 : town.getMuseum().takeOwed(owner.toString()).size();
                require(owedCount == 0 && owed == 0, "owe", "a Curator's copy was owed: " + owedCount + " written, " + owed + " in the record");
                facts.add("6. A copy handed to owe() is dropped: 0 owed.");
                return null;
            }, home))
            .thenCompose(ignored -> MuseumInteriorService.census(home, interior[0], townId))
            .thenCompose(census -> {
                require(census.records() == 2 && census.seated() == 2, "census", census.line());
                facts.add("Census: " + census.line() + ".");
                return MuseumInteriorService.reconcile(home, interior[0], townId);
            })
            .thenCompose(first -> MuseumInteriorService.reconcile(home, interior[0], townId).thenAccept(second -> {
                require(second.spawned() == 0 && second.removed() == 0, "reconcile", "a second reconcile still did " + second);
                facts.add("A full reconcile " + first + ", a second " + second + ".");
            }))
            .thenRun(() -> MuseumInteriorService.requireNoShowError(townId));
    }

    @Nullable
    private static TownMuseum peek(World home, UUID townId) {
        var town = AetherhavenWorldRegistries.getTownAcrossWorlds(townId, null);
        return town == null ? null : town.peekMuseum();
    }
}
