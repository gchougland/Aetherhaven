package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.critters.CritterCatalog;
import com.hexvane.aetherhaven.critters.CritterCatchPolicy;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DropItemEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * {@code /ah test museumprotect}, typed by a player standing in a town's galleries. Raises, for that player and
 * through the store as the engine does, every event a visitor's hands raise on a thing on show, and says which of
 * them the galleries cancelled: breaking and digging a mount, a tank glass and a pen glass; building; picking a
 * planted flower by Use; dropping a stack; a hit on a real creature spawned for the check (the net swing and every
 * weapon land as a damage); and the Critter Net's own rule asked about every museum role. Nothing in the world
 * changes: an event that is not cancelled is only reported, never carried out, and the creature is removed again.
 * Trampling is not raised: the 0.7.7 server has no trampling (its only soil change is tilled soil decaying in time,
 * and a Planter Bed is our own block, not tilled soil).
 */
final class MuseumProtectionCheck extends AbstractAsyncCommand {
    static final String PREFIX = "Museum protection check: ";
    private static final String[] GUARDED_BLOCKS = {
        "Aetherhaven_Museum_Figure_Dais", "Aetherhaven_Museum_Sword_Hanger", "Aetherhaven_Museum_Tank_Glass",
        "Aetherhaven_Museum_Pen_Glass", "Aetherhaven_Museum_Planter_Bed", "Aetherhaven_Museum_Keepers_Hatch"
    };
    private static final String[] MUSEUM_ROLE_WORDS = {"Caged_", "Swim_", "Habitat_", "Leashed_"};
    private static final String TEST_CREATURE = "Frog_Green";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    MuseumProtectionCheck() {
        super("museumprotect", "Walk-in Museum: is every way a visitor could take or harm a thing on show cancelled in the galleries");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        Ref<EntityStore> player = ctx.isPlayer() ? ctx.senderAsPlayerRef() : null;
        if (player == null || !player.isValid()) {
            say(ctx, PREFIX + "FAIL at setup: type this as a player inside the galleries.");
            return CompletableFuture.completedFuture(null);
        }
        World world = player.getStore().getExternalData().getWorld();
        return CompletableFuture.runAsync(() -> run(ctx, world, player), world);
    }

    /** The galleries' own thread, outside any ticking system. */
    private static void run(CommandContext ctx, World world, Ref<EntityStore> player) {
        if (!player.isValid() || !MuseumInteriorService.isInterior(world)) {
            say(ctx, PREFIX + "FAIL at setup: the caller is not inside a town's galleries.");
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        Player entity = store.getComponent(player, Player.getComponentType());
        TransformComponent where = store.getComponent(player, TransformComponent.getComponentType());
        if (entity == null || where == null) {
            say(ctx, PREFIX + "FAIL at setup: no player entity.");
            return;
        }
        Vector3d feet = where.getPosition();
        Vector3i at = new Vector3i((int) Math.floor(feet.x), (int) Math.floor(feet.y), (int) Math.floor(feet.z));
        boolean ruleBlocks = MuseumInteriorProtection.blocked(store, player);
        List<String> wrong = new ArrayList<>();
        List<String> facts = new ArrayList<>();

        // 1. Hands on the furniture: break and dig each guarded block, build in the air above.
        int guarded = 0;
        for (String id : GUARDED_BLOCKS) {
            BlockType block = BlockType.getAssetMap().getAsset(id);
            if (block == null) {
                continue;
            }
            guarded++;
            BreakBlockEvent breaking = new BreakBlockEvent(world.getChunkStore(), ItemStack.EMPTY, new Vector3i(at), block);
            store.invoke(player, breaking);
            DamageBlockEvent digging = new DamageBlockEvent(world.getChunkStore(), ItemStack.EMPTY, new Vector3i(at), block, 0f, 1f);
            store.invoke(player, digging);
            if (breaking.isCancelled() != ruleBlocks || digging.isCancelled() != ruleBlocks) {
                wrong.add(id + " break cancelled=" + breaking.isCancelled() + " dig cancelled=" + digging.isCancelled());
            }
        }
        PlaceBlockEvent building = new PlaceBlockEvent(world.getChunkStore(), new ItemStack("Rock_Stone", 1), new Vector3i(at.x, at.y + 3, at.z), RotationTuple.NONE);
        store.invoke(player, building);
        if (building.isCancelled() != ruleBlocks) {
            wrong.add("build cancelled=" + building.isCancelled());
        }
        facts.add("break and dig raised on " + guarded + " museum blocks, build once");

        // 2. Picking a planted flower with Use.
        BlockType flower = firstPickable();
        if (flower == null) {
            wrong.add("no pickable plant block in this game to raise a Use on");
        } else {
            UseBlockEvent.Pre picking = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, null, new Vector3i(at), flower);
            store.invoke(player, picking);
            if (picking.isCancelled() != ruleBlocks) {
                wrong.add("pick " + flower.getId() + " cancelled=" + picking.isCancelled());
            }
            BlockType fixture = BlockType.getAssetMap().getAsset("Aetherhaven_Museum_Keepers_Hatch");
            if (fixture != null) {
                UseBlockEvent.Pre using = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, null, new Vector3i(at), fixture);
                store.invoke(player, using);
                if (using.isCancelled()) {
                    wrong.add("Use on the Keeper's Hatch was cancelled: museum fixtures must stay usable");
                }
            }
            facts.add("Use raised on " + flower.getId() + " (a pick) and on the Keeper's Hatch (must stay usable)");
        }

        // 3. Dropping a stack on the gallery floor: the request the drop key sends, the exact event class the engine
        // raises before it takes the stack out of the pack (systems are found by exact class; a plain DropItemEvent is
        // never raised by the game). Only the event is raised here; no stack is taken.
        DropItemEvent.PlayerRequest dropping = new DropItemEvent.PlayerRequest(0, (short) 0);
        store.invoke(player, dropping);
        if (dropping.isCancelled() != ruleBlocks) {
            wrong.add("drop request cancelled=" + dropping.isCancelled());
        }
        facts.add("a drop request raised (cancelled=" + dropping.isCancelled() + ")");

        // 4. A hit on a real creature: spawned two cells away, struck by the player, counted, removed.
        String creatureLine = hitCreature(store, player, feet, wrong);
        facts.add(creatureLine);

        // 5. The Critter Net's own rule on every museum role id there can be.
        facts.add(netRule(wrong));

        boolean pass = wrong.isEmpty();
        say(ctx, PREFIX + (pass ? "PASS" : "FAIL") + ". Game mode " + entity.getGameMode() + "; the rule says this player "
            + (ruleBlocks ? "may NOT" : "may") + " change the galleries. " + String.join("; ", facts)
            + (pass ? "." : ". Wrong: " + String.join(" | ", wrong)) + " Nothing was broken, placed, picked or dropped by this check.");
    }

    private static BlockType firstPickable() {
        for (BlockType block : BlockType.getAssetMap().getAssetMap().values()) {
            String id = block.getId();
            if (id != null && id.startsWith("Plant_Flower") && MuseumInteriorProtection.isPick(block)) {
                return block;
            }
        }
        for (BlockType block : BlockType.getAssetMap().getAssetMap().values()) {
            if (MuseumInteriorProtection.isPick(block)) {
                return block;
            }
        }
        return null;
    }

    /** Spawns a real creature, has the player strike it hard, reads it back, removes it. Galleries' thread. */
    private static String hitCreature(Store<EntityStore> store, Ref<EntityStore> player, Vector3d feet, List<String> wrong) {
        int roleIndex = NPCPlugin.get().getIndex(TEST_CREATURE);
        ModelAsset asset = ModelAsset.getAssetMap().getAsset(TEST_CREATURE);
        if (roleIndex < 0 || asset == null) {
            wrong.add("no " + TEST_CREATURE + " role or model to strike");
            return "no creature struck";
        }
        Ref<EntityStore> creature = null;
        try {
            var spawned = NPCPlugin.get().spawnEntity(store, roleIndex, new Vector3d(feet.x + 2, feet.y, feet.z), new Rotation3f(0f, 0f, 0f),
                Model.createScaledModel(asset, 1f), (npc, npcRef, npcStore) -> {});
            creature = spawned == null ? null : spawned.first();
            if (creature == null || !creature.isValid()) {
                wrong.add("the test creature could not be spawned");
                return "no creature struck";
            }
            int cause = DamageCause.getAssetMap().getIndex("Physical");
            Damage hit = new Damage(new Damage.EntitySource(player), cause, 1000f);
            DamageSystems.executeDamage(creature, store, hit);
            boolean alive = creature.isValid();
            if (!hit.isCancelled() || !alive) {
                wrong.add("a 1000 hit on a " + TEST_CREATURE + " in the galleries: cancelled=" + hit.isCancelled() + ", still there=" + alive);
            }
            return "a real " + TEST_CREATURE + " struck by the player for 1000: damage cancelled=" + hit.isCancelled() + ", creature still in the world=" + alive;
        } catch (RuntimeException e) {
            wrong.add("striking the test creature threw " + e);
            return "the strike threw";
        } finally {
            if (creature != null && creature.isValid()) {
                store.removeEntity(creature, RemoveReason.REMOVE);
            }
        }
    }

    /** Asks the net's rule, twenty swings each, about every museum role id that any critter could have. */
    private static String netRule(List<String> wrong) {
        CritterCatalog catalog = CritterCatalog.get();
        Random random = new Random(7);
        int asked = 0;
        int caught = 0;
        for (CritterCatalog.Entry entry : catalog.all()) {
            for (String word : MUSEUM_ROLE_WORDS) {
                String role = MuseumInteriorProtection.MUSEUM_BLOCK_PREFIX + word + entry.roleId();
                CritterCatchPolicy.Target target = new CritterCatchPolicy.Target(role, false, false, false, false, false, false, false);
                for (int swing = 0; swing < 20; swing++) {
                    asked++;
                    if (CritterCatchPolicy.swing(catalog, target, random) == CritterCatchPolicy.Outcome.CAUGHT) {
                        caught++;
                    }
                }
            }
        }
        if (asked == 0) {
            wrong.add("the critter catalogue is empty, so the net rule was not asked");
        } else if (caught > 0) {
            wrong.add("the Critter Net caught a museum role " + caught + " times in " + asked + " swings");
        }
        return "Critter Net rule asked " + asked + " swings on museum role ids: caught " + caught;
    }

    private static void say(CommandContext ctx, String text) {
        ctx.sendMessage(Message.raw(text));
        LOG.atInfo().log(text);
    }
}
