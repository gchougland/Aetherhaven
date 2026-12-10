package com.hexvane.aetherhaven.landmark.roster;

import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

/** Matches stationary guardian markers, before their NPCs move, to the declared encounter. */
final class AuthoredGuardians {
    private AuthoredGuardians() {}

    static boolean accepts(LandmarkType type, LandmarkRecord record, String marker, Vector3d position) {
        return type.guardians().isEmpty() || find(type.guardians(), record, marker, position) >= 0;
    }

    static boolean defeated(LandmarkType type, LandmarkRecord record, LandmarkRoster roster) {
        if (type.guardians().isEmpty()) return true;
        // Two frost knights in the shale tower have identical markers. Each needs a distinct defeated slot.
        var missing = new ArrayList<>(type.guardians());
        for (RosterSlot slot : roster.slots()) {
            if ((slot.killed().isEmpty() && !slot.terminallyEmpty()) || !slot.isClear()) continue;
            int index = find(missing, record, slot.markerId(), new Vector3d(slot.x(), slot.y(), slot.z()));
            if (index >= 0) missing.remove(index);
        }
        return missing.isEmpty();
    }

    static List<LandmarkType.Guardian> missing(LandmarkType type, LandmarkRecord record, LandmarkRoster roster) {
        var missing = new ArrayList<>(type.guardians());
        for (var slot : roster.slots()) {
            int i = find(missing, record, slot.markerId(), new Vector3d(slot.x(), slot.y(), slot.z()));
            if (i >= 0) missing.remove(i);
        }
        return missing;
    }

    static Vector3d generatedPosition(LandmarkType.Guardian g, LandmarkRecord record) {
        var offset = new Vector3d(g.x() - .5, g.y(), g.z() - .5);
        PrefabRotation.VALUES[record.rotation()].rotate(offset);
        return offset.add(record.originX() + .5, record.originY(), record.originZ() + .5);
    }

    private static int find(List<LandmarkType.Guardian> guardians, LandmarkRecord record, String marker, Vector3d position) {
        // GeneratedEntityChunk rotates around the cell centre. PrefabUtil pastes around the grid origin.
        var inverse = PrefabRotation.VALUES[Math.floorMod(-record.rotation(), 4)];
        var local = new Vector3d(position).sub(record.originX(), record.originY(), record.originZ());
        var generated = new Vector3d(local).sub(.5, 0, .5);
        inverse.rotate(generated);
        generated.add(.5, 0, .5);
        inverse.rotate(local);
        for (int i = 0; i < guardians.size(); i++) {
            var g = guardians.get(i);
            if (g.marker().equals(marker) && (generated.distanceSquared(g.x(), g.y(), g.z()) < .0001
                || local.distanceSquared(g.x(), g.y(), g.z()) < .0001)) return i;
        }
        return -1;
    }
}
