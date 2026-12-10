package com.hexvane.aetherhaven.placement.keys;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.hexvane.aetherhaven.placement.PlotPlacementSession.ControlMode;
import org.junit.jupiter.api.Test;

class PlacementModesTest {
    @Test
    void theModeKeyTogglesTheGroundModesAndLeavesTheOverheadView() {
        assertEquals(ControlMode.WALK, PlacementModes.afterModeKey(ControlMode.MOVE));
        assertEquals(ControlMode.MOVE, PlacementModes.afterModeKey(ControlMode.WALK));
        assertEquals(ControlMode.MOVE, PlacementModes.afterModeKey(ControlMode.OVERHEAD));
    }

    @Test
    void theCameraKeyCyclesEveryAngleThenReturnsToTheModeBefore() {
        int angles = 3;
        PlacementModes.CameraStep step = PlacementModes.afterCameraKey(ControlMode.WALK, 0, ControlMode.MOVE, angles);
        assertEquals(new PlacementModes.CameraStep(ControlMode.OVERHEAD, 0), step);
        step = PlacementModes.afterCameraKey(step.mode(), step.angle(), ControlMode.WALK, angles);
        assertEquals(new PlacementModes.CameraStep(ControlMode.OVERHEAD, 1), step);
        step = PlacementModes.afterCameraKey(step.mode(), step.angle(), ControlMode.WALK, angles);
        assertEquals(new PlacementModes.CameraStep(ControlMode.OVERHEAD, 2), step);
        step = PlacementModes.afterCameraKey(step.mode(), step.angle(), ControlMode.WALK, angles);
        assertEquals(ControlMode.WALK, step.mode(), "the last angle goes back to your own view");
        assertEquals(ControlMode.MOVE,
            PlacementModes.afterCameraKey(ControlMode.OVERHEAD, 2, ControlMode.OVERHEAD, angles).mode());
    }
}
