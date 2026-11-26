package com.hexvane.aetherhaven.museum;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.Color;
import com.hypixel.hytale.server.core.asset.util.ColorParseUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.IWorldGenProvider;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.VoidWorldGenProvider;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;

/**
 * p3-rotate (Gibson: "Grass in the museum is pitch black"). Grass and other tinted foliage take their colour from the
 * chunk column's tint. The interior is a Void world, and {@code VoidWorldGenProvider} writes its {@code Tint} into every
 * column it makes, 0 (black) when the template names none, which the museum template did not. Every base-game Void
 * instance names one ({@code #00aa00} for the gyms and test worlds, {@code #5b9e28} for The Deepworks and the
 * CubicTest world, the Zone 1 grass green); the template now names {@code #5b9e28}.
 *
 * <p>An interior built before that has tint 0 saved in its columns and a world config copied from the old template.
 * On every reconcile (each open and wake, the built boxes awake) this repaints every column of the built boxes whose
 * tint is not the museum's (BlockChunk.setTint clears the cached tint packet and marks the chunk for saving) and, once
 * per world per run, puts the tinted Void generator into the interior's config so any column made later is green too.
 */
public final class MuseumTint {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** Zone 1 grass, as The Deepworks instance (base game) gives its Void world. */
    public static final String TINT = "#5b9e28";
    private static final Set<String> CONFIGURED = ConcurrentHashMap.newKeySet();

    private MuseumTint() {}

    /** 0xAARRGGBB as the chunk stores it (ColorParseUtil.colorToARGBInt of the template's colour). */
    public static int argb() {
        return ColorParseUtil.colorToARGBInt(color());
    }

    @Nonnull
    static Color color() {
        int rgb = Integer.parseInt(TINT.substring(1), 16);
        return new Color((byte) (rgb >> 16 & 0xff), (byte) (rgb >> 8 & 0xff), (byte) (rgb & 0xff));
    }

    /**
     * Interior thread. Repaints the tint of every awake column under the built boxes; returns how many columns changed.
     * Never loads a chunk.
     */
    public static int ensure(@Nonnull World interior, @Nonnull List<int[]> boxes) {
        configure(interior);
        int wanted = argb();
        int changed = 0;
        Set<Long> seen = new java.util.HashSet<>();
        for (int[] box : boxes) {
            for (int cx = Math.floorDiv(box[0], ChunkUtil.SIZE); cx <= Math.floorDiv(box[3], ChunkUtil.SIZE); cx++) {
                for (int cz = Math.floorDiv(box[2], ChunkUtil.SIZE); cz <= Math.floorDiv(box[5], ChunkUtil.SIZE); cz++) {
                    long index = ChunkUtil.indexChunk(cx, cz);
                    if (!seen.add(index)) {
                        continue;
                    }
                    Ref<ChunkStore> ref = interior.getChunkStore().getChunkReference(index);
                    if (ref == null || !ref.isValid()) {
                        continue;
                    }
                    BlockChunk chunk = interior.getChunkStore().getStore().getComponent(ref, BlockChunk.getComponentType());
                    WorldChunk column = interior.getChunkStore().getStore().getComponent(ref, WorldChunk.getComponentType());
                    if (chunk == null || column == null) {
                        continue;
                    }
                    for (int x = 0; x < ChunkUtil.SIZE; x++) {
                        for (int z = 0; z < ChunkUtil.SIZE; z++) {
                            if (chunk.getTint(x, z) != wanted) {
                                chunk.setTint(column, x, z, wanted);
                                changed++;
                            }
                        }
                    }
                }
            }
        }
        if (changed > 0) {
            LOG.atInfo().log("Museum interior %s: %d columns given the grass tint %s (they were made black by the old template)", interior.getName(), changed, TINT);
        }
        return changed;
    }

    /** For the checks: how many awake columns under the boxes have the museum's tint, and how many were looked at. */
    @Nonnull
    public static int[] count(@Nonnull World interior, @Nonnull List<int[]> boxes) {
        int wanted = argb();
        int good = 0;
        int all = 0;
        Set<Long> seen = new java.util.HashSet<>();
        for (int[] box : boxes) {
            for (int cx = Math.floorDiv(box[0], ChunkUtil.SIZE); cx <= Math.floorDiv(box[3], ChunkUtil.SIZE); cx++) {
                for (int cz = Math.floorDiv(box[2], ChunkUtil.SIZE); cz <= Math.floorDiv(box[5], ChunkUtil.SIZE); cz++) {
                    long index = ChunkUtil.indexChunk(cx, cz);
                    if (!seen.add(index)) {
                        continue;
                    }
                    Ref<ChunkStore> ref = interior.getChunkStore().getChunkReference(index);
                    BlockChunk chunk = ref == null || !ref.isValid() ? null : interior.getChunkStore().getStore().getComponent(ref, BlockChunk.getComponentType());
                    if (chunk == null) {
                        continue;
                    }
                    for (int x = 0; x < ChunkUtil.SIZE; x++) {
                        for (int z = 0; z < ChunkUtil.SIZE; z++) {
                            all++;
                            good += chunk.getTint(x, z) == wanted ? 1 : 0;
                        }
                    }
                }
            }
        }
        return new int[] {good, all};
    }

    /**
     * {@code /ah test museumtint}: for every loaded museum interior, the columns under its built boxes (woken by the
     * reconcile's own context) that hold the museum's grass tint, and how many hold none (black). PASS when every
     * interior has columns and all of them are tinted.
     */
    public static final class Check extends com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand {
        public Check() {
            super("museumtint", "Walk-in Museum: every column under the built rooms has the grass tint");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected java.util.concurrent.CompletableFuture<Void> executeAsync(com.hypixel.hytale.server.core.command.system.CommandContext ctx) {
            World home = com.hypixel.hytale.server.core.universe.Universe.get().getDefaultWorld();
            List<java.util.concurrent.CompletableFuture<String>> lines = new java.util.ArrayList<>();
            for (World world : new java.util.ArrayList<>(com.hypixel.hytale.server.core.universe.Universe.get().getWorlds().values())) {
                java.util.UUID town = MuseumInteriorService.townIdOf(world);
                if (town == null || !MuseumInteriorService.isInterior(world) || home == null) {
                    continue;
                }
                lines.add(MuseumInteriorService.checkContext(home, world, town).thenApplyAsync(context -> {
                    int[] counted = count(world, context.boxes());
                    int black = counted[1] - counted[0];
                    return world.getName() + " " + counted[0] + " of " + counted[1] + " columns tinted " + TINT + " (" + black + " not), "
                        + context.boxes().size() + " built boxes, generator " + world.getWorldConfig().getWorldGenProvider();
                }, world));
            }
            return java.util.concurrent.CompletableFuture.allOf(lines.toArray(new java.util.concurrent.CompletableFuture[0])).handle((ignored, error) -> {
                StringBuilder out = new StringBuilder();
                boolean ok = error == null && !lines.isEmpty();
                for (var line : lines) {
                    String text = line.isCompletedExceptionally() ? "FAILED " + line.handle((v, e) -> String.valueOf(e)).join() : line.join();
                    ok &= !text.startsWith("FAILED") && text.contains(" (0 not)") && !text.contains(" 0 of 0 ");
                    out.append(' ').append(text).append(';');
                }
                String said = "Museum tint check: " + (ok ? "PASS" : "FAIL") + ". " + lines.size() + " interiors:" + out;
                ctx.sendMessage(com.hypixel.hytale.server.core.Message.raw(said));
                LOG.atInfo().log("%s", said);
                return null;
            });
        }
    }

    /**
     * {@code /ah test museumtintblack}: for the repair proof only, puts every loaded interior back as the old template
     * made it (tint 0 under its built boxes, the untinted Void generator in its config), so the next open or wake must
     * repaint it. Changes nothing else.
     */
    public static final class Blacken extends com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand {
        public Blacken() {
            super("museumtintblack", "Walk-in Museum test: make every loaded interior's grass columns black as the old template did");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected java.util.concurrent.CompletableFuture<Void> executeAsync(com.hypixel.hytale.server.core.command.system.CommandContext ctx) {
            World home = com.hypixel.hytale.server.core.universe.Universe.get().getDefaultWorld();
            List<java.util.concurrent.CompletableFuture<Integer>> done = new java.util.ArrayList<>();
            for (World world : new java.util.ArrayList<>(com.hypixel.hytale.server.core.universe.Universe.get().getWorlds().values())) {
                java.util.UUID town = MuseumInteriorService.townIdOf(world);
                if (town == null || !MuseumInteriorService.isInterior(world) || home == null) {
                    continue;
                }
                done.add(MuseumInteriorService.checkContext(home, world, town).thenApplyAsync(context -> {
                    int changed = 0;
                    Set<Long> seen = new java.util.HashSet<>();
                    for (int[] box : context.boxes()) {
                        for (int cx = Math.floorDiv(box[0], ChunkUtil.SIZE); cx <= Math.floorDiv(box[3], ChunkUtil.SIZE); cx++) {
                            for (int cz = Math.floorDiv(box[2], ChunkUtil.SIZE); cz <= Math.floorDiv(box[5], ChunkUtil.SIZE); cz++) {
                                long index = ChunkUtil.indexChunk(cx, cz);
                                Ref<ChunkStore> ref = seen.add(index) ? world.getChunkStore().getChunkReference(index) : null;
                                BlockChunk chunk = ref == null || !ref.isValid() ? null : world.getChunkStore().getStore().getComponent(ref, BlockChunk.getComponentType());
                                WorldChunk column = chunk == null ? null : world.getChunkStore().getStore().getComponent(ref, WorldChunk.getComponentType());
                                if (chunk == null || column == null) {
                                    continue;
                                }
                                for (int x = 0; x < ChunkUtil.SIZE; x++) {
                                    for (int z = 0; z < ChunkUtil.SIZE; z++) {
                                        chunk.setTint(column, x, z, 0);
                                        changed++;
                                    }
                                }
                            }
                        }
                    }
                    world.getWorldConfig().setWorldGenProvider(new VoidWorldGenProvider(null, "Default"));
                    world.getWorldConfig().markChanged();
                    CONFIGURED.remove(world.getName());
                    return changed;
                }, world));
            }
            return java.util.concurrent.CompletableFuture.allOf(done.toArray(new java.util.concurrent.CompletableFuture[0])).handle((ignored, error) -> {
                int columns = 0;
                for (var one : done) {
                    columns += one.isCompletedExceptionally() ? 0 : one.join();
                }
                String said = "Museum tint black: " + (error == null ? "DONE" : "FAILED " + error) + ". " + columns + " columns in " + done.size() + " interiors set to tint 0.";
                ctx.sendMessage(com.hypixel.hytale.server.core.Message.raw(said));
                LOG.atInfo().log("%s", said);
                return null;
            });
        }
    }

    private static void configure(@Nonnull World interior) {
        if (!CONFIGURED.add(interior.getName())) {
            return;
        }
        IWorldGenProvider provider = interior.getWorldConfig().getWorldGenProvider();
        if (provider instanceof VoidWorldGenProvider) {
            interior.getWorldConfig().setWorldGenProvider(new VoidWorldGenProvider(color(), "Default"));
            interior.getWorldConfig().markChanged();
        }
    }
}
