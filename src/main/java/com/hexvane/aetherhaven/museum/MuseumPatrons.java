package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentModel;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Patrons (DESIGN 5.4): still figures of townsfolk at the {@code patrons} cells of room files, two once the Count is at
 * half the collection and four at 0.65, placed on each wake in the rooms with the newest pieces. Proof P17 (a still prop
 * on a townsfolk model id arrives and survives a save and a reload) is the check {@code /ah test museumpatrons} with its
 * restart twin. OWNER: m2-extras (Wave 3).
 *
 * <p>Nothing is stored: a patron is recognised by its model (one of {@link #MODELS}) and its cell. Each wake makes the
 * world match the wanted list (removes patrons that are not wanted there, spawns the missing ones, never two on a
 * cell), so patrons never pile up. Only generic townsfolk models are used, never a named person's.
 */
public final class MuseumPatrons {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** Generic townsfolk model ids (Server/Models/Townsfolk), no named person. */
    static final List<String> MODELS = List.of(
        "Female_Human_02", "Male_Human_03", "Female_Elf_01", "Male_Human_05", "Female_Human_06", "Male_Elf_02", "Female_Goblin_01", "Male_Human_08");
    private static final Set<String> MODEL_SET = Set.copyOf(MODELS);
    static final double HALF = 0.5;
    static final double MOST = 0.65;
    private static final double NEAR = 0.6;

    private MuseumPatrons() {}

    /** One patron the town should have: where it stands, which way it looks, what it is. */
    record Wanted(String model, double x, double y, double z, float yawDegrees) {}

    /** What one placing did. */
    record Placed(int wanted, int spawned, int removed, int kept) {}

    /** How many patrons a Count fraction earns. */
    static int patronsFor(double fraction) {
        return fraction >= MOST ? 4 : fraction >= HALF ? 2 : 0;
    }

    /**
     * Home thread. The patrons this town should have now: by the Count, in the rooms with the newest pieces (one per room,
     * the room's first patron cell; rooms with no patron cell are passed over).
     */
    @Nonnull
    static List<Wanted> wanted(@Nonnull UUID townId, @Nullable TownMuseum museum, @Nonnull MuseumPlanGenerator.Plan plan) {
        MuseumCatalog catalog = MuseumCatalog.current();
        int total = catalog.totalExhibits();
        int shown = MuseumPolicy.donatedTotal(museum, catalog.wings());
        int count = total <= 0 ? 0 : patronsFor(shown / (double) total);
        if (count == 0 || museum == null || plan.isEmpty()) {
            return List.of();
        }
        // The newest day a piece arrived in each room.
        Map<String, Long> newest = new HashMap<>();
        for (MuseumSeat seat : plan.seats()) {
            TownMuseum.Donation donation = seat.itemId() == null ? null : museum.donation(seat.wingId(), seat.itemId());
            if (donation != null) {
                long day = donation.day() == null ? Long.MIN_VALUE + 1 : donation.day();
                newest.merge(seat.roomId(), day, Math::max);
            }
        }
        List<MuseumPlanGenerator.Room> rooms = new ArrayList<>();
        for (MuseumPlanGenerator.Room room : plan.rooms()) {
            if (!room.patrons().isEmpty() && newest.containsKey(room.id())) {
                rooms.add(room);
            }
        }
        rooms.sort(Comparator.<MuseumPlanGenerator.Room>comparingLong(room -> newest.get(room.id())).reversed().thenComparing(MuseumPlanGenerator.Room::id));
        List<Wanted> out = new ArrayList<>();
        for (MuseumPlanGenerator.Room room : rooms) {
            if (out.size() >= count) {
                break;
            }
            int[] cell = room.patrons().getFirst();
            String model = MODELS.get(Math.floorMod((townId.hashCode() * 31) ^ room.id().hashCode(), MODELS.size()));
            int[] box = room.box();
            double cx = (box[0] + box[3] + 1) / 2.0;
            double cz = (box[2] + box[5] + 1) / 2.0;
            double x = cell[0] + 0.5;
            double z = cell[2] + 0.5;
            // Looking into the room, as a visitor would.
            float yaw = (float) Math.toDegrees(Math.atan2(-(cx - x), -(cz - z)));
            out.add(new Wanted(model, x, cell[1], z, yaw));
        }
        return out;
    }

    /** A patron in the world: a still with one of the patron models. */
    private record Found(Ref<EntityStore> ref, String model, double x, double y, double z) {}

    /** Interior thread. Every still patron in the world. */
    @Nonnull
    private static List<Found> found(@Nonnull World world) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<Found> out = new ArrayList<>();
        store.forEachChunk(Query.and(PersistentModel.getComponentType(), TransformComponent.getComponentType()),
            (ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> buffer) -> {
                for (int index = 0; index < chunk.size(); index++) {
                    if (chunk.getComponent(index, NPCComponent.getComponentType()) != null) {
                        continue;
                    }
                    PersistentModel persistent = chunk.getComponent(index, PersistentModel.getComponentType());
                    TransformComponent transform = chunk.getComponent(index, TransformComponent.getComponentType());
                    if (persistent == null || transform == null || persistent.getModelReference() == null) {
                        continue;
                    }
                    String model = persistent.getModelReference().getModelAssetId();
                    if (model != null && MODEL_SET.contains(model)) {
                        var at = transform.getPosition();
                        out.add(new Found(chunk.getReferenceTo(index), model, at.x, at.y, at.z));
                    }
                }
            });
        return out;
    }

    /** Interior thread. How many patrons stand in the world now (for the check). */
    static int count(@Nonnull World world) {
        return found(world).size();
    }

    /** Interior thread. Makes the world's patrons exactly the wanted list. Idempotent. */
    @Nonnull
    static Placed place(@Nonnull World interior, @Nonnull List<Wanted> wanted) {
        List<Found> all = found(interior);
        List<Found> claimed = new ArrayList<>();
        List<Wanted> missing = new ArrayList<>();
        for (Wanted want : wanted) {
            Found match = null;
            for (Found found : all) {
                if (!claimed.contains(found) && found.model().equals(want.model()) && Math.abs(found.x() - want.x()) <= NEAR
                    && Math.abs(found.y() - want.y()) <= NEAR && Math.abs(found.z() - want.z()) <= NEAR) {
                    match = found;
                    break;
                }
            }
            if (match != null) {
                claimed.add(match);
            } else {
                missing.add(want);
            }
        }
        Store<EntityStore> store = interior.getEntityStore().getStore();
        int removed = 0;
        for (Found found : all) {
            if (!claimed.contains(found) && found.ref().isValid()) {
                store.removeEntity(found.ref(), RemoveReason.REMOVE);
                removed++;
            }
        }
        int spawned = 0;
        for (Wanted want : missing) {
            if (!MuseumDisplayService.entitiesAwake(interior, want.x(), want.y(), want.z())) {
                // A parked section hides what it holds from the scan and parks what is added to it at once, so a
                // patron spawned there now would be a twin of one saved there. Left for a wake that finds it awake.
                continue;
            }
            if (ModelAsset.getAssetMap().getAsset(want.model()) == null) {
                LOG.atFine().log("Museum patrons: the model %s is not in this game", want.model());
                continue;
            }
            if (com.hexvane.aetherhaven.museum.show.ShowSpecimen.spawnStill(interior, want.model(), want.x(), want.y(), want.z(), want.yawDegrees(), 1f) != null) {
                spawned++;
            }
        }
        return new Placed(wanted.size(), spawned, removed, claimed.size());
    }

    /** Any thread. Reads the record on the home thread, then places on the interior's. */
    @Nonnull
    static CompletableFuture<Placed> refresh(@Nonnull World interior, @Nonnull UUID townId) {
        World home = MuseumInteriorService.homeOf(townId);
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
        if (home == null || plan.isEmpty()) {
            return CompletableFuture.completedFuture(new Placed(0, 0, 0, 0));
        }
        return CompletableFuture.supplyAsync(() -> {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            TownRecord town = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townId);
            TownMuseum museum = town == null ? null : town.peekMuseum();
            return MuseumInteriorService.stale(museum) ? null : wanted(townId, museum, plan);
        }, home).thenCompose(list -> {
            if (list == null) {
                return CompletableFuture.completedFuture(new Placed(0, 0, 0, 0));
            }
            if (list.isEmpty()) {
                // Below half the Count (most towns, every fleet boot): nothing is woken; patrons already in memory from an
                // earlier, fuller record are still removed.
                return CompletableFuture.supplyAsync(() -> place(interior, list), interior);
            }
            // Every room that may hold a patron is woken first (a patron left in a room no longer wanted is found too).
            List<int[]> cells = new ArrayList<>();
            for (MuseumPlanGenerator.Room room : plan.rooms()) {
                cells.addAll(room.patrons());
            }
            return MuseumDisplayService.wake(interior, cells).completeOnTimeout(null, 5, TimeUnit.SECONDS).exceptionally(error -> null)
                .thenApplyAsync(ignored -> place(interior, list), interior);
        });
    }

    /** The room task's listener: places the patrons after each wake. */
    public static final class OnWake implements MuseumRoomTask.Listener {
        @Override
        public void tick(@Nonnull World interior, @Nonnull UUID townId) {}

        @Override
        public void awake(@Nonnull World interior, @Nonnull UUID townId) {
            refresh(interior, townId).exceptionally(error -> {
                LOG.atWarning().withCause(error).log("Museum patrons: could not be placed in %s", interior.getName());
                return null;
            });
        }
    }

    /** Called once from MuseumBootstrap.register: the check of proof P17. */
    static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        AetherhavenTestCommand.addFeatureCheck(new Check(false));
        AetherhavenTestCommand.addFeatureCheck(new Check(true));
    }

    static final String PREFIX = "Museum patrons check: ";

    private static java.nio.file.Path marker() {
        return AetherhavenPlugin.get().getDataDirectory().resolve("museum-patrons-fixture.txt");
    }

    /**
     * {@code /ah test museumpatrons} (console): a fixture town whose record holds two thirds of the collection, its
     * interior opened, the patrons placed, counted, placed again (nothing to do). {@code museumpatronsafter}, after a
     * restart in the same folder: the town's interior opened again, the patrons read back from disk before anything is
     * placed, then placed again (nothing to do). Proof P17.
     */
    static final class Check extends com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand {
        private final boolean after;

        Check(boolean after) {
            super(after ? "museumpatronsafter" : "museumpatrons", "Museum patrons: proof P17, townsfolk stills at the patron cells");
            setPermissionGroups("hytale:WorldEditor");
            this.after = after;
        }

        @Override
        protected CompletableFuture<Void> executeAsync(com.hypixel.hytale.server.core.command.system.CommandContext ctx) {
            java.util.function.Consumer<String> report = said -> {
                String text = MuseumInteriorService.checkLine(said);
                ctx.sendMessage(Message.raw(text));
                LOG.atInfo().log(text);
            };
            List<String> facts = new ArrayList<>();
            return (after ? afterRestart(facts) : first(facts)).orTimeout(120, TimeUnit.SECONDS).handle((done, error) -> {
                Throwable cause = error;
                while (cause != null && cause.getCause() != null) {
                    cause = cause.getCause();
                }
                report.accept(error == null ? PREFIX + (after ? "AFTER " : "") + "PASS. " + String.join(" ", facts)
                    : PREFIX + (after ? "AFTER " : "") + "FAIL at " + cause.getMessage() + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
                return null;
            });
        }
    }

    private static void require(boolean ok, String stage, String cause) {
        if (!ok) {
            throw new IllegalStateException(stage + ": " + cause);
        }
    }

    private static CompletableFuture<Void> first(List<String> facts) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World home = com.hypixel.hytale.server.core.universe.Universe.get().getDefaultWorld();
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
        UUID townId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        World[] interior = new World[1];
        int[] expected = new int[1];
        return CompletableFuture.supplyAsync(() -> {
            require(plugin != null && home != null && !plan.isEmpty(), "setup", "no plugin, default world or plan");
            for (String model : MODELS) {
                require(ModelAsset.getAssetMap().getAsset(model) != null, "models", model + " is not a model of this game");
            }
            var tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
            TownRecord town = new TownRecord(townId, owner, home.getName(), 4096, 128, 4096, 1, 1, System.currentTimeMillis());
            town.setDisplayName("Museum Patrons Fixture");
            TownMuseum museum = town.getMuseum();
            MuseumCatalog catalog = MuseumCatalog.current();
            int goal = (int) Math.ceil(catalog.totalExhibits() * MOST) + 1;
            int written = 0;
            long day = com.hexvane.aetherhaven.reputation.VillagerReputationService.currentGameEpochDay(home.getEntityStore().getStore());
            // Records written straight into the record (a test town), spread over days so the newest rooms are clear.
            for (MuseumSeat seat : plan.seats()) {
                if (written >= goal || seat.itemId() == null) {
                    continue;
                }
                MuseumWing wing = catalog.wing(seat.wingId());
                if (wing != null && MuseumPolicy.record(museum, wing, seat.itemId(), "PatronsCheck", owner.toString(), day + written, null)) {
                    written++;
                }
            }
            tm.putTown(town);
            List<Wanted> want = wanted(townId, museum, plan);
            expected[0] = want.size();
            require(want.size() == 4, "wanted", written + " of " + catalog.totalExhibits() + " pieces asked for " + want.size() + " patrons, not 4");
            List<String> where = new ArrayList<>();
            for (Wanted w : want) {
                where.add(w.model() + " at " + (int) Math.floor(w.x()) + "," + (int) w.y() + "," + (int) Math.floor(w.z()));
            }
            facts.add("Town " + townId + " with " + written + " of " + catalog.totalExhibits() + " pieces: 4 patrons wanted, " + String.join("; ", where) + ".");
            return town;
        }, home)
            .thenCompose(town -> MuseumInteriorService.open(home, townId, new com.hypixel.hytale.math.vector.Transform(0.5, 130.0, 0.5)))
            .thenCompose(world -> {
                interior[0] = world;
                return refresh(world, townId);
            })
            .thenCompose(placed -> {
                // The room task's own wake may have placed them a moment before: spawned or kept, four in all.
                require(placed.spawned() + placed.kept() == 4 && placed.removed() == 0, "first placing", placed.toString());
                return refresh(interior[0], townId);
            })
            .thenCompose(again -> {
                require(again.spawned() == 0 && again.removed() == 0 && again.kept() == 4, "placing again", again.toString());
                return CompletableFuture.supplyAsync(() -> count(interior[0]), interior[0]);
            })
            .thenAccept(count -> {
                require(count == 4, "count", count + " patrons in the world");
                facts.add("Placed: 4 standing; placed again: 0 spawned, 0 removed, 4 kept; 4 patrons in the world.");
                try {
                    java.nio.file.Files.writeString(marker(), townId.toString());
                } catch (java.io.IOException e) {
                    throw new IllegalStateException("marker: " + e.getMessage());
                }
            });
    }

    private static CompletableFuture<Void> afterRestart(List<String> facts) {
        World home = com.hypixel.hytale.server.core.universe.Universe.get().getDefaultWorld();
        UUID townId;
        try {
            townId = UUID.fromString(java.nio.file.Files.readString(marker()).trim());
        } catch (java.io.IOException | RuntimeException e) {
            return CompletableFuture.failedFuture(new IllegalStateException("setup: no marker of museumpatrons (" + e.getMessage() + ")"));
        }
        World[] interior = new World[1];
        return MuseumInteriorService.open(home, townId, new com.hypixel.hytale.math.vector.Transform(0.5, 130.0, 0.5))
            .thenCompose(world -> {
                interior[0] = world;
                // The open has woken the boxes and waited for saved entities; the patron cells are woken once more and
                // the patrons read before anything is placed.
                List<int[]> cells = new ArrayList<>();
                for (MuseumPlanGenerator.Room room : MuseumPlanGenerator.current().rooms()) {
                    cells.addAll(room.patrons());
                }
                return MuseumDisplayService.wake(world, cells).completeOnTimeout(null, 5, TimeUnit.SECONDS)
                    .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> count(world), world));
            })
            .thenCompose(read -> {
                facts.add("Read back after the restart, before any placing: " + read + " patrons.");
                require(read == 4, "read back", read + " patrons came back from disk, not 4");
                return refresh(interior[0], townId);
            })
            .thenAccept(placed -> {
                require(placed.spawned() == 0 && placed.removed() == 0 && placed.kept() == 4, "placing after the restart", placed.toString());
                facts.add("Placed again: " + placed + ".");
            });
    }
}
