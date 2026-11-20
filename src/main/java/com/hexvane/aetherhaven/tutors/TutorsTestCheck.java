package com.hexvane.aetherhaven.tutors;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.guide.GuideTopicRepository;
import com.hexvane.aetherhaven.villager.data.VillagerDefinition;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;

/** {@code /ah test tutors}: every core villager kind teaches a topic and every taught topic is in the guide. Read-only. */
final class TutorsTestCheck extends AbstractAsyncCommand {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    TutorsTestCheck() {
        super("tutors", "Check that every core villager can open the guide at a topic that exists");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Nonnull
    @Override
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        String result;
        try {
            result = run();
        } catch (RuntimeException e) {
            result = "Tutors check: FAIL at run: " + e;
        }
        ctx.sendMessage(Message.raw(result));
        LOGGER.atInfo().log(result);
        return CompletableFuture.completedFuture(null);
    }

    @Nonnull
    static String run() {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return "Tutors check: FAIL at plugin: Aetherhaven is not loaded";
        }
        if (TutorTopics.all().isEmpty()) {
            return "Tutors check: FAIL at catalog: no tutor topics loaded from " + TutorTopics.PATH;
        }
        GuideTopicRepository repo = GuideTopicRepository.get(plugin.getClass().getClassLoader(), "en-US");
        Set<String> navIds = new HashSet<>();
        for (GuideTopicRepository.GuideNavEntry e : repo.navEntries()) {
            navIds.add(e.topicId());
        }
        int villagers = 0;
        for (VillagerDefinition def : plugin.getVillagerDefinitionCatalog().allByNpcRoleId().values()) {
            String work = def.getWorkConstructionId();
            String kind = def.getDialogueVillagerKind();
            if (work == null || work.isBlank() || kind == null || kind.isBlank()) {
                continue;
            }
            villagers++;
            if (TutorTopics.topicFor(kind) == null) {
                return "Tutors check: FAIL at mapping: villager kind " + kind + " has no topic";
            }
        }
        if (villagers == 0) {
            return "Tutors check: FAIL at villagers: no core villagers loaded";
        }
        for (var e : TutorTopics.all().entrySet()) {
            if (!navIds.contains(e.getValue()) || repo.byId(e.getValue()) == null) {
                return "Tutors check: FAIL at guide: topic " + e.getValue() + " for " + e.getKey() + " is not in the guide";
            }
        }
        return "Tutors check: PASS. " + villagers + " core villagers each open one of "
            + new HashSet<>(TutorTopics.all().values()).size() + " guide topics, all present in the journal.";
    }
}
