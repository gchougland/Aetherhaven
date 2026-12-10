package com.hexvane.aetherhaven.placement.keys;

import com.hexvane.aetherhaven.placement.PlotPlacementSession.ControlMode;
import javax.annotation.Nonnull;

/**
 * How the two mode keys move between modes, apart from game state so it can be tested.
 *
 * <ul>
 *   <li>Switch tool mode toggles the ground modes, Move and Walk. From an overhead view it lands in Move.</li>
 *   <li>Placement camera cycles your own view, then each overhead angle, then back to your own view and the mode you
 *       were in before.</li>
 * </ul>
 */
final class PlacementModes {
    private PlacementModes() {}

    @Nonnull
    static ControlMode afterModeKey(@Nonnull ControlMode mode) {
        return mode == ControlMode.MOVE ? ControlMode.WALK : ControlMode.MOVE;
    }

    /** Where the camera key leads: the mode, and the overhead angle to use (ignored outside Overhead). */
    record CameraStep(@Nonnull ControlMode mode, int angle) {}

    @Nonnull
    static CameraStep afterCameraKey(@Nonnull ControlMode mode, int angle, @Nonnull ControlMode before, int angles) {
        if (mode != ControlMode.OVERHEAD) {
            return new CameraStep(ControlMode.OVERHEAD, 0);
        }
        if (angle + 1 < angles) {
            return new CameraStep(ControlMode.OVERHEAD, angle + 1);
        }
        return new CameraStep(before == ControlMode.OVERHEAD ? ControlMode.MOVE : before, 0);
    }
}
