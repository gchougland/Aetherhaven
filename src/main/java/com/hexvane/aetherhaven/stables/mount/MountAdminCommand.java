package com.hexvane.aetherhaven.stables.mount;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Locale;

/**
 * {@code /ah horse <action>}, for testing an owned horse without the Stables: {@code info}, {@code give} (own one and
 * get its whistle), {@code call}, {@code rest} (as if it had just died), {@code wake}, and {@code speed:N},
 * {@code jump:N}, {@code health:N} to set a level.
 */
public final class MountAdminCommand extends AbstractPlayerCommand {
    private final RequiredArg<String> action =
        withRequiredArg("action", "info, give, buy, design, look, call, kill, rest, wake, speed:N, jump:N, health:N, book:STAT, track:STAT:LEVEL, lessonpass, lessonfail, wallangle:N|off, ride, rideother, dismount, speedcheck, onfoot, route", ArgTypes.STRING);

    public MountAdminCommand() {
        super("horse", "Inspect or adjust your owned horse for testing");
        setPermissionGroups("hytale:WorldEditor");
    }

    /** Any owned horse loaded here that is not this player's. */
    private static Ref<EntityStore> otherHorse(Store<EntityStore> store, java.util.UUID me) {
        java.util.List<Ref<EntityStore>> found = new java.util.ArrayList<>();
        store.forEachChunk(OwnedMountComponent.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var mark = chunk.getComponent(i, OwnedMountComponent.getComponentType());
                if (mark != null && !me.equals(mark.owner())) {
                    found.add(chunk.getReferenceTo(i));
                }
            }
        });
        return found.isEmpty() ? null : found.get(0);
    }

    /** The Stablemaster in this world (the first found), as the dialogue would pass her. */
    private static Ref<EntityStore> nearestStablemaster(Store<EntityStore> store) {
        java.util.List<Ref<EntityStore>> found = new java.util.ArrayList<>();
        store.forEachChunk(com.hypixel.hytale.component.query.Query.and(
                com.hexvane.aetherhaven.villager.TownVillagerBinding.getComponentType(),
                com.hypixel.hytale.server.npc.components.NPCComponent.getComponentType()), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var npc = chunk.getComponent(i, com.hypixel.hytale.server.npc.components.NPCComponent.getComponentType());
                if (npc != null && "Aetherhaven_Stablemaster".equals(npc.getRoleName())) {
                    found.add(chunk.getReferenceTo(i));
                }
            }
        });
        return found.isEmpty() ? null : found.get(0);
    }

    @Override
    protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> player, PlayerRef pr, World world) {
        MountType type = MountTypeCatalog.get("horse");
        if (type == null) {
            ctx.sendMessage(Message.raw("The horse mount type is not loaded."));
            return;
        }
        String raw = ctx.get(action).trim().toLowerCase(Locale.ROOT);
        OwnedMountRecord record = OwnedMountRegistry.get(pr.getUuid(), type.id());
        switch (raw) {
            case "give" -> {
                OwnedMountRecord[] previous = new OwnedMountRecord[1];
                record = OwnedMountRegistry.create(pr.getUuid(), type.id(), previous);
                if (previous[0] != null) {
                    OwnedMountService.sendToStables(previous[0]);
                }
                // A random design, as if it had been designed at the Stables.
                MountDesignPlan givePlan = MountDesignCatalog.plan(type);
                if (givePlan != null) {
                    record.setDesign(givePlan.random(java.util.concurrent.ThreadLocalRandom.current()));
                    OwnedMountRegistry.save();
                }
                boolean gave = OwnedMountService.giveWhistle(player, store, type);
                ctx.sendMessage(Message.raw("You own another horse, now your riding horse (" + OwnedMountRegistry.list(pr.getUuid(), type.id()).size() + " in all)"
                    + (gave ? "; whistle given." : "; the whistle did not fit.")));
                return;
            }
            case "call" -> {
                ctx.sendMessage(Message.raw("Call: " + OwnedMountService.call(player, store, type)));
                return;
            }
            case "buy" -> {
                Ref<EntityStore> wren = nearestStablemaster(store);
                if (wren == null) {
                    ctx.sendMessage(Message.raw("No Stablemaster loaded here."));
                    return;
                }
                com.hexvane.aetherhaven.stables.StablesService.buyHorse(com.hexvane.aetherhaven.AetherhavenPlugin.get(), player, store, wren);
                return;
            }
            case "design" -> {
                com.hexvane.aetherhaven.stables.MountDesignerPage.open(
                    com.hexvane.aetherhaven.AetherhavenPlugin.get(), player, store, nearestStablemaster(store));
                return;
            }
            case "lessonpass", "lessonfail" -> {
                boolean ok = com.hexvane.aetherhaven.stables.track.HorseTrainingService.testFinish(pr.getUuid(), raw.equals("lessonpass"));
                ctx.sendMessage(Message.raw(ok ? "Lesson ended (" + raw + ")." : "You are not in a lesson."));
                return;
            }
            default -> { }
        }
        if (record == null) {
            ctx.sendMessage(Message.raw("You own no horse. Use /ah horse give."));
            return;
        }
        long now = OwnedMountSystems.nowMinute(store);
        if (raw.equals("look")) {
            // Test only: the chosen design and what the loaded horse is wearing.
            Ref<EntityStore> horse = OwnedMountService.loadedCurrent(store, record);
            var modelComponent = horse == null ? null : store.getComponent(horse,
                com.hypixel.hytale.server.core.modules.entity.component.ModelComponent.getComponentType());
            var model = modelComponent == null ? null : modelComponent.getModel();
            StringBuilder worn = new StringBuilder();
            if (model != null && model.getAttachments() != null) {
                for (var a : model.getAttachments()) {
                    worn.append(' ').append(a.getTexture());
                }
            }
            MountDesignPlan lookPlan = MountDesignCatalog.plan(type);
            boolean matches = lookPlan != null && record.design() != null && MountDesignCatalog.matches(model, lookPlan.resolve(record.design()));
            ctx.sendMessage(Message.raw("Design " + record.design() + " | asset " + (model == null ? "none" : model.getModelAssetId())
                + " | wearing" + worn + " | matches " + matches));
            return;
        }
        if (raw.equals("ride") || raw.equals("rideother")) {
            // Test only: mounts you on your horse (or, with rideother, someone else's) exactly as the game's Mount
            // action does, for a client-less test.
            Ref<EntityStore> horse = raw.equals("ride") ? OwnedMountService.loadedCurrent(store, record) : otherHorse(store, pr.getUuid());
            var npc = horse == null ? null : store.getComponent(horse, com.hypixel.hytale.server.npc.components.NPCComponent.getComponentType());
            if (npc == null || store.getComponent(horse, com.hypixel.hytale.builtin.mounts.NPCMountComponent.getComponentType()) != null) {
                ctx.sendMessage(Message.raw("Your horse is not loaded here, or someone is on it."));
                return;
            }
            var mount = store.ensureAndGetComponent(horse, com.hypixel.hytale.builtin.mounts.NPCMountComponent.getComponentType());
            mount.setOriginalRoleName(npc.getRoleName());
            mount.setOwnerPlayerRef(pr);
            mount.setAnchorNodeName("Mount-Attachment");
            com.hypixel.hytale.server.npc.systems.RoleChangeSystem.requestRoleChange(horse, npc.getRole(),
                com.hypixel.hytale.server.npc.NPCPlugin.get().getIndex(com.hypixel.hytale.builtin.mounts.npc.ActionMount.EMPTY_ROLE_ID), false, store);
            var config = com.hypixel.hytale.server.core.entity.entities.player.movement.MovementConfig.getAssetMap().getAsset("Mount");
            var movement = store.getComponent(player, com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager.getComponentType());
            var physics = store.getComponent(player, com.hypixel.hytale.server.core.modules.physics.component.PhysicsValues.getComponentType());
            var playerComponent = store.getComponent(player, com.hypixel.hytale.server.core.entity.entities.Player.getComponentType());
            if (config != null && movement != null && physics != null && playerComponent != null) {
                movement.setDefaultSettings(config, physics, playerComponent.getGameMode());
                movement.applyDefaultSettings();
                movement.update(pr.getPacketHandler());
            }
            ctx.sendMessage(Message.raw("Mounted (test)."));
            return;
        }
        if (raw.equals("dismount")) {
            var p = store.getComponent(player, com.hypixel.hytale.server.core.entity.entities.Player.getComponentType());
            if (p != null && p.getMountEntityId() != 0) {
                com.hypixel.hytale.builtin.mounts.MountPlugin.checkDismountNpc(store, player, p);
            }
            ctx.sendMessage(Message.raw("Dismounted (test)."));
            return;
        }
        if (raw.equals("onfoot")) {
            boolean on = com.hexvane.aetherhaven.stables.track.HorseTrackSystem.ON_FOOT_TEST.add(pr.getUuid());
            if (!on) {
                com.hexvane.aetherhaven.stables.track.HorseTrackSystem.ON_FOOT_TEST.remove(pr.getUuid());
            }
            ctx.sendMessage(Message.raw("Training flags count on foot for you (test): " + on));
            return;
        }
        if (raw.equals("route")) {
            var session = com.hexvane.aetherhaven.stables.track.TrainingSession.of(pr.getUuid());
            ctx.sendMessage(Message.raw(session == null ? "No lesson." : com.hexvane.aetherhaven.stables.track.HorseTrackSystem.describe(session)));
            return;
        }
        if (raw.equals("speedcheck")) {
            var movement = store.getComponent(player, com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager.getComponentType());
            var p = store.getComponent(player, com.hypixel.hytale.server.core.entity.entities.Player.getComponentType());
            ctx.sendMessage(Message.raw("Mounted " + (p != null && p.getMountEntityId() != 0) + "; movement baseSpeed "
                + (movement == null ? "?" : movement.getSettings().baseSpeed + " (default " + movement.getDefaultSettings().baseSpeed + ")")
                + ", jumpForce " + (movement == null ? "?" : movement.getSettings().jumpForce)
                + ", wall angle " + (movement == null ? "?" : movement.getSettings().maxWallAngleDegrees)));
            return;
        }
        if (raw.startsWith("wallangle:")) {
            // The step-height experiment: does a wider MaxWallAngleDegrees let a ridden horse climb higher steps?
            String v = raw.substring("wallangle:".length());
            if (v.equals("off")) {
                OwnedMountSystems.WALL_ANGLE_TEST.remove(pr.getUuid());
                ctx.sendMessage(Message.raw("Wall angle back to the mount's own. Dismount and mount again to be sure."));
            } else {
                float angle = Float.parseFloat(v);
                OwnedMountSystems.WALL_ANGLE_TEST.put(pr.getUuid(), angle);
                ctx.sendMessage(Message.raw("While riding your horse its wall angle is " + angle + " degrees (the Mount profile has 15). Try ledges of one and two blocks."));
            }
            return;
        }
        if (raw.startsWith("book:")) {
            MountStat stat = MountStat.parse(raw.substring(5));
            Ref<EntityStore> wren = nearestStablemaster(store);
            if (stat == null || wren == null) {
                ctx.sendMessage(Message.raw(stat == null ? "Use book:speed, book:jump or book:health." : "No Stablemaster loaded here."));
                return;
            }
            com.hexvane.aetherhaven.stables.track.HorseTrainingService.book(com.hexvane.aetherhaven.AetherhavenPlugin.get(), player, store, wren, stat);
            return;
        }
        if (raw.startsWith("track:")) {
            String[] parts = raw.split(":");
            MountStat stat = parts.length == 3 ? MountStat.parse(parts[1]) : null;
            int level = parts.length == 3 ? Integer.parseInt(parts[2]) : -1;
            var track = stat == null ? null : com.hexvane.aetherhaven.stables.track.HorseTrackCatalog.get(stat, level);
            var prefab = track == null ? null : com.hexvane.aetherhaven.prefab.PrefabResolveUtil.resolvePrefabBuffer(track.prefab());
            var transform = store.getComponent(player, com.hypixel.hytale.server.core.modules.entity.component.TransformComponent.getComponentType());
            if (track == null || prefab == null || transform == null) {
                ctx.sendMessage(Message.raw("No such track. Use track:speed:1 .. track:health:5."));
                return;
            }
            boolean started = com.hexvane.aetherhaven.stables.track.HorseTrainingService.start(player, store, pr, pr.getUuid(), transform, stat, level, track, prefab);
            ctx.sendMessage(Message.raw(started ? "Starting " + stat.id() + " lesson " + level + " (free, test)." : "Could not start the lesson."));
            return;
        }
        if (raw.equals("kill")) {
            // Real damage, so the death runs through the same systems as a horse killed in play.
            Ref<EntityStore> horse = OwnedMountService.loadedCurrent(store, record);
            if (horse == null) {
                ctx.sendMessage(Message.raw("Your horse is not loaded here."));
                return;
            }
            var damage = new com.hypixel.hytale.server.core.modules.entity.damage.Damage(
                new com.hypixel.hytale.server.core.modules.entity.damage.Damage.EnvironmentSource("aetherhaven_horse_test"),
                com.hypixel.hytale.server.core.modules.entity.damage.DamageCause.getAssetMap().getIndex("Physical"), 100000f);
            com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems.executeDamage(horse, store, damage);
            ctx.sendMessage(Message.raw("Dealt lethal damage to your horse."));
            return;
        }
        if (raw.equals("rest")) {
            record.setRestUntilMinute(OwnedMountRules.nextMorningMinute(now, 6));
            OwnedMountRegistry.save();
        } else if (raw.equals("wake")) {
            record.clearRest();
            OwnedMountRegistry.save();
        } else if (raw.contains(":")) {
            MountStat stat = MountStat.parse(raw.substring(0, raw.indexOf(':')));
            MountType.StatTrack track = stat == null ? null : type.stat(stat);
            int level;
            try {
                level = Integer.parseInt(raw.substring(raw.indexOf(':') + 1));
            } catch (NumberFormatException e) {
                level = -1;
            }
            if (track == null || level < 0 || level > track.maxLevel()) {
                ctx.sendMessage(Message.raw("Use speed:N, jump:N or health:N with N from 0 to the stat's top level."));
                return;
            }
            record.setLevel(stat, level);
            OwnedMountRegistry.save();
            Ref<EntityStore> horse = OwnedMountService.loadedCurrent(store, record);
            if (horse != null) {
                OwnedMountSystems.applyHealth(horse, store, type, record);
            }
        } else if (!raw.equals("info")) {
            ctx.sendMessage(Message.raw("Unknown action " + raw + "."));
            return;
        }
        // Every copy loaded in this world, so a test can see that only one exists.
        StringBuilder copies = new StringBuilder();
        int[] count = {0};
        store.forEachChunk(OwnedMountComponent.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                OwnedMountComponent mark = chunk.getComponent(i, OwnedMountComponent.getComponentType());
                if (mark == null || !pr.getUuid().equals(mark.owner())) {
                    continue;
                }
                count[0]++;
                var stats = chunk.getComponent(i, com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap.getComponentType());
                var health = stats == null ? null
                    : stats.get(com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes.getHealth());
                copies.append(" [gen ").append(mark.generation())
                    .append(health == null ? "" : ", max health " + health.getMax()).append("]");
            }
        });
        ctx.sendMessage(Message.raw("Loaded copies here: " + count[0] + copies));
        ctx.sendMessage(Message.raw("Horse: generation " + record.generation()
            + ", entity " + record.entityUuid() + " in " + record.world()
            + ", speed " + record.level(MountStat.SPEED) + ", jump " + record.level(MountStat.JUMP)
            + ", health " + record.level(MountStat.HEALTH)
            + (record.isResting(now) ? ", resting until minute " + record.restUntilMinute() + " (now " + now + ")" : ", ready")));
    }
}
