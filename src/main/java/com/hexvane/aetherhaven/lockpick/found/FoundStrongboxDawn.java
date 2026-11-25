package com.hexvane.aetherhaven.lockpick.found;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownTerritoryClaims;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.builtin.weather.WeatherPlugin;
import com.hypixel.hytale.builtin.weather.components.WeatherTracker;
import com.hypixel.hytale.builtin.weather.resources.WeatherResource;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.weather.config.Weather;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * The daily round of found strongboxes: through the day, whether it rains over each town (seen where its members
 * stand); at dawn, open boxes crumble and a town that had rain the day before may find a box washed up on its shore.
 * Runs on the world thread from the game minute.
 */
public final class FoundStrongboxDawn {
    /** Weather is looked at every this many game minutes. */
    static final int SAMPLE_MINUTES = 15;
    /** Columns tried for a shore spot in one dawn. */
    static final int SHORE_ATTEMPTS = 160;
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private FoundStrongboxDawn() {}

    public static void minute(@Nonnull World world, long epochMinute) {
        if (!FoundStrongboxService.enabled()) {
            return;
        }
        FoundStrongboxStore store = FoundStrongboxService.store(world);
        if (store == null) {
            return;
        }
        long today = FoundStrongboxService.today(world);
        if (epochMinute % SAMPLE_MINUTES == 0) {
            sampleRain(world, store, today);
        }
        if (store.lastDawnDay() != today) {
            long previous = store.lastDawnDay();
            store.setLastDawnDay(today);
            FoundStrongboxService.save(store);
            if (previous != Long.MIN_VALUE) {
                dawn(world, store, today, ThreadLocalRandom.current());
            }
        } else {
            // Boxes whose chunk was away at dawn crumble when it is back.
            FoundStrongboxService.crumble(world, today);
        }
    }

    /** Marks every town where one of its members stands in the rain. */
    static void sampleRain(@Nonnull World world, @Nonnull FoundStrongboxStore store, long today) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        boolean changed = false;
        for (PlayerRef playerRef : world.getPlayerRefs()) {
            Ref<EntityStore> ref = playerRef.getReference();
            if (ref == null || !ref.isValid()) {
                continue;
            }
            TransformComponent tc = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (tc == null) {
                continue;
            }
            Vector3d at = tc.getPosition();
            TownRecord town = tm.findTownContainingBlock(world.getName(), (int) Math.floor(at.x), (int) Math.floor(at.z));
            if (town == null || !town.hasMemberOrOwner(playerRef.getUuid())) {
                continue;
            }
            FoundStrongboxStore.TownWeather weather = store.town(town.getTownId().toString());
            if (weather.rainDay != today && rainy(ref, ref.getStore())) {
                weather.rainDay = today;
                changed = true;
            }
        }
        if (changed) {
            FoundStrongboxService.save(store);
        }
    }

    /** The weather where this entity stands is rain or a thunderstorm. */
    static boolean rainy(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        TransformComponent tc = store.getComponent(ref, TransformComponent.getComponentType());
        if (tc == null || WeatherPlugin.get() == null) {
            return false;
        }
        WeatherResource weather = store.getResource(WeatherResource.getResourceType());
        if (weather == null) {
            return false;
        }
        int index = weather.getForcedWeatherIndex();
        if (index == Weather.UNKNOWN_ID) {
            WeatherTracker tracker = new WeatherTracker();
            tracker.updateEnvironment(tc, store);
            index = weather.getWeatherIndexForEnvironment(tracker.getEnvironmentId());
        }
        Weather asset = Weather.getAssetMap().getAsset(index);
        return asset != null && rainWeatherId(asset.getId());
    }

    static boolean rainWeatherId(@Nullable String id) {
        if (id == null) {
            return false;
        }
        String name = id.toLowerCase(Locale.ROOT);
        return name.contains("rain") || name.contains("thunder") || (name.contains("storm") && !name.contains("snow") && !name.contains("sand"));
    }

    /** Dawn: open boxes crumble, then each town that had rain yesterday rolls once for a washed up box. */
    static void dawn(@Nonnull World world, @Nonnull FoundStrongboxStore store, long today, @Nonnull Random random) {
        int crumbled = FoundStrongboxService.crumble(world, today);
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        StrongboxSources.Source washed = FoundStrongboxSources.source(StrongboxSources.WASHED);
        int washedUp = 0;
        if (plugin != null && washed != null) {
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
            for (TownRecord town : new ArrayList<>(tm.allTowns())) {
                if (!world.getName().equals(town.getWorldName())) {
                    continue;
                }
                FoundStrongboxStore.TownWeather weather = store.town(town.getTownId().toString());
                if (!washedUpToday(weather, today)) {
                    continue;
                }
                weather.washDay = today;
                String tier = FoundStrongboxRules.roll(washed, "*", random, FoundStrongboxService::placeable);
                int[] spot = tier == null ? null : shoreSpot(world, town, random);
                if (spot != null && FoundStrongboxService.place(world, spot[0], spot[1], spot[2], tier, FoundStrongboxRules.LOOK_WASHED,
                        StrongboxSources.WASHED, List.of(), 0L, random) != null) {
                    washedUp++;
                    FoundStrongboxService.playAt(world, FoundStrongboxService.WASH_UP_SOUND, spot[0] + 0.5, spot[1] + 0.3, spot[2] + 0.5);
                }
            }
            FoundStrongboxService.save(store);
        }
        if (crumbled > 0 || washedUp > 0) {
            LOGGER.atInfo().log("Found strongboxes at dawn in %s: %d crumbled, %d washed up", world.getName(), crumbled, washedUp);
        }
    }

    /** One roll per town per dawn, and only after a day it rained. */
    static boolean washedUpToday(@Nonnull FoundStrongboxStore.TownWeather weather, long today) {
        return weather.washDay != today && weather.rainDay == today - 1;
    }

    /** A cell at the waterline inside the town: on sand or gravel, open above, with water beside it. Loaded chunks only. */
    @Nullable
    static int[] shoreSpot(@Nonnull World world, @Nonnull TownRecord town, @Nonnull Random random) {
        int reach = Math.max(8, TownTerritoryClaims.maxCharterToClaimEdgeBlocks(town));
        for (int attempt = 0; attempt < SHORE_ATTEMPTS; attempt++) {
            int x = town.getCharterX() + random.nextInt(reach * 2 + 1) - reach;
            int z = town.getCharterZ() + random.nextInt(reach * 2 + 1) - reach;
            if (!TownTerritoryClaims.containsBlock(town, x, z) || !ChunkSectionBlockUtil.isChunkInMemory(world, x, z)) {
                continue;
            }
            int surface = ChunkSectionBlockUtil.surfaceHeightIfInMemory(world, x, z);
            if (surface == ChunkSectionBlockUtil.NO_SURFACE || surface >= 318) {
                continue;
            }
            BlockType ground = ChunkSectionBlockUtil.blockType(world, x, surface, z);
            String id = ground == null ? null : ground.getId();
            if (id == null || !(id.contains("Sand") || id.contains("Gravel"))
                || ChunkSectionBlockUtil.blockId(world, x, surface + 1, z) != BlockType.EMPTY_ID
                || hasFluid(world, x, surface + 1, z)) {
                continue;
            }
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int nx = x + d[0];
                int nz = z + d[1];
                if (ChunkSectionBlockUtil.isChunkInMemory(world, nx, nz)
                    && (hasFluid(world, nx, surface, nz) || hasFluid(world, nx, surface + 1, nz))) {
                    return new int[] {x, surface + 1, z};
                }
            }
        }
        return null;
    }

    static boolean hasFluid(@Nonnull World world, int x, int y, int z) {
        Ref<ChunkStore> section = ChunkSectionBlockUtil.sectionRefAt(world, x, y, z);
        if (section == null || !section.isValid()) {
            return false;
        }
        FluidSection fluids = world.getChunkStore().getStore().getComponent(section, FluidSection.getComponentType());
        return fluids != null && fluids.getFluidId(x, y, z) != 0;
    }
}
