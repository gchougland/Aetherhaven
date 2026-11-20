package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hypixel.hytale.assetstore.AssetPack;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.AssetModule;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * {@code /ah test museumpackrules} (m2-fix-packs): what a stranger's pack may and may not do, read from what this
 * server's loader did at boot.
 *
 * <ul>
 *   <li>For each of the deliberately wrong packs ({@code AetherhavenTest:Bad*}, folders under
 *       {@code _runs\v5\m2-fix-packs\badpacks\}) that is installed, its one named line is among the refusals.</li>
 *   <li>With none installed, the loader logged no refusal at all: no plan line, no set piece left out and no
 *       catalogue line naming a pack.</li>
 *   <li>The core museum is whole: every room of this mod is placed, each core room stands where the plan of the core's
 *       own room files puts it, and every seat of a core exhibit is the same seat (a refused room leaves no hole and
 *       moves no core seat).</li>
 * </ul>
 * The line starts {@code Museum pack rules check: } then PASS or FAIL.
 */
public final class MuseumPackRulesCheck extends AbstractAsyncCommand {
    static final String LINE = "Museum pack rules check: ";
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String GROUP = "AetherhavenTest:";

    /**
     * Each wrong pack and the line the server logs for it (the pack checker prints the same words). A {@code |} splits
     * two parts that must both be in one line.
     */
    static final Map<String, String> EXPECTED = new LinkedHashMap<>();

    static {
        EXPECTED.put("BadHabitatBox", "Museum: room badhabitatbox_room refused: habitat pool box [0, 1, 3] to [2, 2, 4] is not inside the room's walls");
        EXPECTED.put("BadFixtureOutside", "Museum: room badfixtureoutside_room refused: mount tray reaches outside the room at 13,1,3");
        EXPECTED.put("BadFixtureBlocked", "Museum: room badfixtureblocked_room refused: mount tray needs 12,1,3 free for its fixture, it holds Wood_Darkwood_Decorative");
        EXPECTED.put("BadExhibitCell", "Museum: room badexhibitcell_room refused: mount bed shows a real block at 5,2,3, which must be air; it holds Rock_Stone");
        EXPECTED.put("BadSeatCount", "Museum: room badseatcount_room refused: mount trug has 2 seats, kind harvest_trug holds 1");
        EXPECTED.put("BadSeatTwice", "Museum: room badseattwice_room refused: mount tray uses seat 0 twice");
        EXPECTED.put("BadSeatGap", "Museum: room badseatgap_room refused: mount tray has seats [0, 2]; seat numbers go 0, 1, 2 with no gap");
        EXPECTED.put("BadClaim", "Museum: exhibit badclaim_wing:Deco_Trophy_Harvest of badclaim_wing.json of pack AetherhavenTest:BadClaim is left out, wing trophies already shows or takes that item");
        EXPECTED.put("BadName", "Museum: Server/Aetherhaven/Museum/Wings/arms.json of pack AetherhavenTest:BadName|has the same path as a file of Aetherhaven and would replace it; rename it");
        EXPECTED.put("BadPieceRoom", "Museum: set piece badpieceroom_on_dig of pack AetherhavenTest:BadPieceRoom is left out: room core_dig is not a room of that pack (a pack's set piece stands in its own rooms or the spine)");
        EXPECTED.put("BadPieceEvery", "Museum: set piece badpieceevery_all of pack AetherhavenTest:BadPieceEvery is left out: a pack's set piece stands in that pack's own rooms or the spine (rotunda, hall, end), never in every room");
        EXPECTED.put("BadPieceWrite", "Museum: set piece badpiecewrite_hall of pack AetherhavenTest:BadPieceWrite: the write of Rock_Stone at 2,1,40 lies outside room hall and is dropped");
        EXPECTED.put("BadFluid", "Museum: room badfluid_room refused: it holds 1 fluid cells; water is written by code from a habitat's boxes, never by the prefab");
        EXPECTED.put("BadShell", "Museum: room badshell_room refused: 1 holes in the shell, first 0,3,4");
        EXPECTED.put("BadDoorway", "Museum: room baddoorway_room refused: doorway cell 11,2,6 holds Rock_Stone, it must be open (3 wide, 3 high from y 1, centred on offset 6 of the east wall)");
    }

    MuseumPackRulesCheck() {
        super("museumpackrules", "Walk-in Museum: every wrong test pack is refused with its named line, a clean server logs none, the core museum is whole");
        setPermissionGroups("hytale:WorldEditor");
    }

    /** Called once from MuseumBootstrap.register. */
    static void register() {
        AetherhavenTestCommand.addFeatureCheck(new MuseumPackRulesCheck());
    }

    private static void say(CommandContext ctx, String text) {
        ctx.sendMessage(Message.raw(text));
        LOGGER.atInfo().log(text);
    }

    /** The names of the installed packs, as the server names them. */
    private static Set<String> packs() {
        Set<String> names = new HashSet<>();
        AssetModule module = AssetModule.get();
        if (module != null) {
            for (AssetPack pack : module.getAssetPacks()) {
                names.add(pack.getName());
            }
        }
        return names;
    }

    private static boolean has(List<String> lines, String expected) {
        String[] parts = expected.split("\\|");
        for (String line : lines) {
            boolean all = true;
            for (String part : parts) {
                all &= line.contains(part);
            }
            if (all) {
                return true;
            }
        }
        return false;
    }

    /** Where a seat stands and what it holds, for the comparison of two plans. */
    private static String seat(MuseumSeat seat) {
        return seat.roomId() + "/" + seat.mountId() + "/" + seat.habitatId() + "#" + seat.seat() + "=" + seat.wingId() + ":" + seat.itemId() + "@"
            + seat.x() + "," + seat.y() + "," + seat.z();
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        World home = Universe.get().getDefaultWorld();
        List<String> facts = new ArrayList<>();
        int[] failures = new int[1];
        return CompletableFuture.supplyAsync(() -> {
            MuseumPlanGenerator.Generated made = MuseumPlanGenerator.generated();
            if (made == null || !made.checked()) {
                throw new IllegalStateException("no checked plan: " + (made == null ? "no room file in any pack" : "the game's items or packs are not loaded"));
            }
            MuseumPlanGenerator.Plan plan = made.plan();
            List<String> all = new ArrayList<>(plan.refusals());
            all.addAll(MuseumCatalog.refusals());
            all.addAll(MuseumFixtures.refusals());
            // 1. Every wrong pack that is installed is refused with its line.
            Set<String> installed = packs();
            List<String> found = new ArrayList<>();
            List<String> missing = new ArrayList<>();
            for (var rule : EXPECTED.entrySet()) {
                if (!installed.contains(GROUP + rule.getKey())) {
                    continue;
                }
                if (has(all, rule.getValue())) {
                    found.add(rule.getKey());
                } else {
                    missing.add(rule.getKey());
                }
            }
            // 2. Lines the loader logged that refuse or drop something, beyond the named ones.
            List<String> refusalLines = new ArrayList<>();
            for (String line : plan.refusals()) {
                refusalLines.add(line);
            }
            refusalLines.addAll(MuseumFixtures.refusals());
            for (String line : MuseumCatalog.refusals()) {
                if (line.contains(" of pack ") && (line.contains("left out") || line.contains("does not take") || line.contains("same path"))) {
                    refusalLines.add(line);
                }
            }
            List<String> other = new ArrayList<>();
            for (String line : refusalLines) {
                boolean named = false;
                for (var rule : EXPECTED.entrySet()) {
                    named |= installed.contains(GROUP + rule.getKey()) && has(List.of(line), rule.getValue());
                }
                // Anything else a wrong test pack caused (its rooms are all named "bad...") is a consequence, not a rule.
                if (!named && !line.contains(GROUP) && !line.contains("room bad")) {
                    other.add(line);
                }
            }
            boolean testPacks = !found.isEmpty() || !missing.isEmpty();
            facts.add((testPacks ? (found.size() + " of " + (found.size() + missing.size()) + " wrong packs refused with their named line " + found
                + (missing.isEmpty() ? "" : "; MISSING " + missing)) : "no wrong test pack installed") + "; " + refusalLines.size() + " refusal lines in all, "
                + other.size() + " not from a wrong test pack" + (other.isEmpty() ? "" : " " + other.subList(0, Math.min(4, other.size()))));
            failures[0] += missing.size() + other.size();
            // 3. The core museum is whole: the plan of the core's own room files, room by room and seat by seat.
            MuseumPlanGenerator.Generated core = MuseumPlanGenerator.coreOnly();
            int coreRooms = 0;
            int coreMounts = 0;
            List<String> moved = new ArrayList<>();
            for (MuseumPlanGenerator.Room room : core.plan().rooms()) {
                MuseumPlanGenerator.Room now = plan.room(room.id());
                if (now == null || now.originX() != room.originX() || now.originY() != room.originY() || now.originZ() != room.originZ()
                    || now.rotation() != room.rotation()) {
                    moved.add("room " + room.id());
                } else {
                    coreRooms++;
                }
            }
            for (MuseumMount mount : plan.mounts()) {
                MuseumPlanGenerator.Room room = plan.room(mount.roomId());
                coreMounts += room != null && room.pack() == null ? 1 : 0;
            }
            Set<String> coreWings = MuseumCatalog.coreWingIds();
            Set<String> before = new HashSet<>();
            for (MuseumSeat seat : core.plan().seats()) {
                if (seat.itemId() != null && coreWings.contains(seat.wingId())) {
                    before.add(seat(seat));
                }
            }
            int coreSeated = 0;
            Set<String> after = new HashSet<>();
            for (MuseumSeat seat : plan.seats()) {
                if (seat.itemId() != null && coreWings.contains(seat.wingId())) {
                    after.add(seat(seat));
                    coreSeated++;
                }
            }
            for (String seat : before) {
                if (!after.contains(seat)) {
                    moved.add(seat);
                }
            }
            int coreStored = 0;
            for (String key : plan.inStorage()) {
                coreStored += coreWings.contains(key.substring(0, key.indexOf(':'))) ? 1 : 0;
            }
            int seated = 0;
            for (MuseumSeat seat : plan.seats()) {
                seated += seat.itemId() != null ? 1 : 0;
            }
            facts.add("CORE " + coreRooms + " of " + core.plan().rooms().size() + " core rooms where the core's own plan puts them, " + coreMounts
                + " core mounts, " + coreSeated + " core exhibits seated, " + coreStored + " core exhibits in storage, " + moved.size()
                + " core rooms or seats moved" + (moved.isEmpty() ? "" : " " + moved.subList(0, Math.min(4, moved.size()))));
            facts.add("PLAN " + plan.rooms().size() + " rooms, " + plan.mounts().size() + " mounts, " + seated + " exhibits seated, " + plan.inStorage().size()
                + " in storage, signature " + plan.signature());
            failures[0] += moved.size() + coreStored + (coreRooms == core.plan().rooms().size() ? 0 : 1);
            return null;
        }, home)
            .orTimeout(120, TimeUnit.SECONDS)
            .handle((done, error) -> {
                Throwable cause = error;
                while (cause != null && cause.getCause() != null) {
                    cause = cause.getCause();
                }
                say(ctx, LINE + (error != null ? "FAIL at " + cause + " (before that: " + String.join(" | ", facts) + ")"
                    : (failures[0] == 0 ? "PASS. " : "FAIL (" + failures[0] + " problems). ") + String.join(" | ", facts)));
                return null;
            });
    }
}
