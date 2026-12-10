package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.protocol.packets.interface_.Page;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Entry points of the Museum feature. The plugin calls these three methods; keep their signatures. */
public final class MuseumBootstrap {
    /** Dialogue action that opens the Museum page. The Curator uses it. */
    public static final String DIALOGUE_OPEN = "open_museum";

    private MuseumBootstrap() {}

    /**
     * Runs once during plugin setup, when the catalogs are still empty. Register components, systems, interaction
     * codecs, pages, commands and dialogue actions here.
     */
    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        MuseumPage.register(core); // m-ledger: page id AetherhavenMuseumLedger for the Ledger block
        core.getDialogueActionRegistry().register(DIALOGUE_OPEN, (action, playerRef, store, out, npcRef) -> {
            // The Curator's own town, so a member of two towns sees the Museum they are standing in.
            var binding = npcRef == null || !npcRef.isValid() ? null : store.getComponent(npcRef, TownVillagerBinding.getComponentType());
            UUID townId = binding == null ? null : binding.getTownId();
            out.setCloseDialogue(true);
            out.setAfterClose(() -> {
                if (!playerRef.isValid()) {
                    return;
                }
                PlayerRef player = store.getComponent(playerRef, PlayerRef.getComponentType());
                if (player != null && MuseumService.open(playerRef, store, player, true, townId)) {
                    return;
                }
                // Nothing opened to replace the dialogue, which was told to close: close it here.
                Player entity = store.getComponent(playerRef, Player.getComponentType());
                if (entity != null) {
                    entity.getPageManager().setPage(playerRef, store, Page.None);
                }
            });
        });
        core.registerAetherhavenSubcommand(new MuseumCommand());
        AetherhavenTestCommand.addFeatureCheck(new MuseumCheckCommand());
        AetherhavenTestCommand.addFeatureCheck(new MuseumCheckCommand.Open());
        // p3-rotate: one screenshot of a labelled row settles how the client turns an entity's pitch and roll.
        AetherhavenTestCommand.addFeatureCheck(new com.hexvane.aetherhaven.museum.show.TiltTestCommand());
        AetherhavenTestCommand.addFeatureCheck(new MuseumTint.Check());
        AetherhavenTestCommand.addFeatureCheck(new MuseumTint.Blacken());
        // The walk-in Museum: the three block interactions and the in-server checks that count real displays.
        var interactions = core.getCodecRegistry(com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction.CODEC);
        interactions.register(MuseumBlockUse.DISPLAY_TYPE, MuseumBlockUse.Display.class, MuseumBlockUse.Display.CODEC);
        interactions.register(MuseumBlockUse.DOOR_TYPE, MuseumBlockUse.Door.class, MuseumBlockUse.Door.CODEC);
        interactions.register(MuseumBlockUse.CRATE_TYPE, MuseumBlockUse.Crate.class, MuseumBlockUse.Crate.CODEC);
        AetherhavenTestCommand.addFeatureCheck(new MuseumSliceCheck());
        AetherhavenTestCommand.addFeatureCheck(new MuseumSliceCheck.After());
        AetherhavenTestCommand.addFeatureCheck(new MuseumSliceCheck.Walk());
        // Nobody digs up or builds in the galleries (Creative excepted).
        host.getEntityStoreRegistry().registerSystem(new MuseumInteriorProtection.Breaking());
        host.getEntityStoreRegistry().registerSystem(new MuseumInteriorProtection.Damaging());
        host.getEntityStoreRegistry().registerSystem(new MuseumInteriorProtection.Placing());
        // The Chapter 1 room's statue: towns whose members helped defeat a boss a set piece asks for.
        host.getEntityStoreRegistry().registerSystem(new MuseumBossDefeats.Deaths());
        // m2-play-code: the lore notes each player has read, heard in every world (the Reading Room fills from them).
        MuseumNotesRead.register(host.getEntityStoreRegistry());
        MuseumNotesCheck.register(); // /ah test museumnotes
        AetherhavenTestCommand.addFeatureCheck(new MuseumProtectionCheck());
        // Each of these registers its own systems and checks, so this method need not change again.
        MuseumFixtures.register(core, host);
        MuseumInteriorLifecycle.register(core, host);
        registerMuseum2(core, host);
    }

    /**
     * The B0 seams of Museum 2 (DESIGN 7.1). Every line hands over to a class one role owns; that role fills its own
     * file and this method does not change again. The coordinator is the only writer of this file.
     */
    private static void registerMuseum2(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        var interactions = core.getCodecRegistry(com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction.CODEC);
        // m2-screens: the Directory Stand block and the pocket Collector's Ledger item.
        interactions.register(MuseumScreenUse.DIRECTORY_TYPE, MuseumScreenUse.Directory.class, MuseumScreenUse.Directory.CODEC);
        interactions.register(MuseumScreenUse.LEDGER_ITEM_TYPE, MuseumScreenUse.LedgerItem.class, MuseumScreenUse.LedgerItem.CODEC);
        // The engine roles' own setup hooks (systems, components, codecs), one per role that has no other.
        MuseumPlanGenerator.register(core, host); // m2-plan
        MuseumFixtureKinds.register(core, host); // m2-mounts
        com.hexvane.aetherhaven.museum.show.ShowFigure.register(core, host); // m2-figures
        com.hexvane.aetherhaven.museum.show.ShowHabitat.register(core, host); // m2-habitats
        // m2-screens: the pages and the HUD line.
        MuseumPlacardPage.register(core);
        MuseumDirectoryPage.register(core);
        MuseumPrepReportPage.register(core);
        MuseumHud.register(core, host);
        // m2-life: the awake-only two-second room task. Its listeners are added here and nowhere else.
        MuseumRoomTask.register(core, host);
        MuseumRoomTask.addListener(new MuseumHud.RoomLine()); // m2-screens
        MuseumRoomTask.addListener(new MuseumGlint.Emitter()); // m2-extras
        MuseumRoomTask.addListener(new MuseumPatrons.OnWake()); // m2-extras
        MuseumRoomTask.addListener(new MuseumInteriorService.KeepShown()); // m2-glue: the reconcile again while somebody is inside
        // m2-extras: the late things (Wave 3).
        MuseumTakeBack.register(core, host);
        MuseumGlint.register(core, host);
        MuseumPatrons.register(core, host);
        MuseumWanted.register(core, host);
        // m2-words (Wave 3): the town dialogue "What is this?" registers its dialogue action here.
        MuseumWhatIsThis.register(core);
        // The checks and commands; each owner adds its other test commands inside its own register().
        MuseumModularCheck.register(); // m2-plan: /ah test museumplan (and museumspine)
        MuseumFigureCheck.register(); // m2-figures: /ah test museumfigure (and figure)
        MuseumHabitatCheck.register(); // m2-habitats: /ah test museumhabitat
        MuseumFleetCheck.register(); // m2-life: /ah test museumfleet
        MuseumEightWaysCheck.register(); // m2-glue: /ah test museumeight (and museumeightafter)
        MuseumFillCommand.register(); // m2-life: /ah test museumfill
        // The fixer wave: each owner adds its new checks inside its own class.
        MuseumGiveCheck.register(); // m2-fix-give
        MuseumGuardCheck.register(); // m2-fix-guard
        MuseumSleepCheck.register(); // m2-fix-sleep
        MuseumPackRulesCheck.register(); // m2-fix-packs
        MuseumLettersCheck.register(); // m2-fix-letters
        MuseumPosesCheck.register(); // m2-poses: /ah test museumseats, museumposes, museumposesreload (the exhibit editor)
        MuseumScaleCheck.register(); // m2-scale: /ah test museumscale, museumscaleafter (live creatures at a Poses scale)
        // m2-box6: the Patrons' Box (its Use interaction, its room task listener and /ah test museumbox).
        MuseumPatronsBox.register(core);
    }

    /** This feature's game-time listener: the Patrons' Box fills at each home world's dawn (m2-box6). */
    @Nullable
    public static GameTimeTickListener createGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return new MuseumPatronsBox.Dawn();
    }

    /** Runs on every asset catalog reload: server start, /ah reload and a pack registering. Load this feature's JSON here. */
    public static void reloadCatalogs(@Nonnull ClassLoader loader) {
        MuseumCatalog.reload(loader);
        MuseumInteriorLayout.reload(loader);
        // Museum 2 (B0 seams): fixture kinds first, then the plan that is generated from everything above.
        MuseumFixtureKinds.reload(loader); // m2-mounts
        MuseumFixtures.reload(loader); // m2-setpieces: SetPieces/*.json, read before the plan that holds them
        MuseumPoses.reload(loader); // m2-poses: Poses/*.json (exhibit editor Level 2), after the kinds it checks, before the plan's seat loop
        MuseumPlanGenerator.reload(loader); // m2-plan
        MuseumPatronsBoxTuning.reload(loader); // m2-box6: Patrons/*.json
    }
}
