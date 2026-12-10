package com.hexvane.aetherhaven.tenancy;

import com.google.gson.JsonParser;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShopDisplayFitTest {
    @Test void childGeometryHangsFromTheRotatedShapeCenterAndHiddenGeometryDoesNotEnlargeIt() {
        var model = JsonParser.parseString("""
            {"nodes":[{"position":{"x":10},"orientation":{"w":0.7071067811865476,"z":0.7071067811865476},
            "shape":{"type":"none","offset":{"x":2}},"children":[{"position":{"x":3},
            "shape":{"type":"quad","stretch":{"x":2},"settings":{"normal":"+X","size":{"x":6,"y":4}},
            "textureLayout":{"front":{}}}},{"position":{"x":1000},"shape":{"type":"box","visible":false,
            "settings":{"size":{"x":100,"y":100,"z":100}},"textureLayout":{"front":{}}}}]}]}
            """).getAsJsonObject();
        var bounds = ShopDisplayFit.measure(model);
        assertTrue(bounds.min().equals(new Vector3d(8, 5, -3), 1e-8));
        assertTrue(bounds.max().equals(new Vector3d(12, 5, 3), 1e-8));
    }

    @Test void offsetItemRestsOnItsSupportWithinAllThreeLimitsAtTheActualItemScale() {
        var bounds = new ShopDisplayFit.Bounds(new Vector3d(-5, -15, 3), new Vector3d(15, 5, 35));
        var fit = ShopDisplayFit.place(bounds, 2, new double[] {.25, .5, -.25}, new double[] {.4,.3,.2}, null);
        // The 32-unit depth occupies exactly .2 block. After 180° yaw the bounds center lies at (-5, *, -19).
        double unit = fit.entityScale() * 2.0 / 64;
        assertEquals(.2, 32 * unit, 1e-7);
        assertEquals(.5, fit.offset()[1] - 15 * unit, 1e-7);
        assertEquals(.25, fit.offset()[0] - 5 * unit, 1e-7);
        assertEquals(-.25, fit.offset()[2] - 19 * unit, 1e-7);
    }

    @Test void aBarrelForwardCrossbowHangsUprightFromTheRackHooks() {
        var bounds = new ShopDisplayFit.Bounds(new Vector3d(-24,-6,-10), new Vector3d(24,6,50));
        var fit = ShopDisplayFit.mount(bounds, 1, new double[] {0, .15625, -.217},
            new double[] {.235, .98, .135}, .81875, new double[] {0,-90,0});
        assertArrayEquals(new double[] {-90,0,0}, fit.rotation());
        double unit = fit.entityScale() / 64.0;
        double foot = fit.offset()[1] - 10 * unit;
        assertTrue(foot > .15625);
        assertEquals(.81875, foot + 60 * unit * .8, 1e-6);
    }

    @Test void turnedFlatGoodsAreSeatedAfterTheirPitchIsApplied() {
        var bounds = new ShopDisplayFit.Bounds(new Vector3d(-5, 0, -2), new Vector3d(5, 40, 2));
        var fit = ShopDisplayFit.place(bounds, .5, new double[] {0,.6,0}, new double[] {.25,.3,.2}, new double[] {-90,0,0});
        double unit = fit.entityScale() * .5 / 64;
        assertEquals(.2, 40 * unit, 1e-7);
        assertEquals(.6, fit.offset()[1] - 2 * unit, 1e-7);
        assertEquals(0, fit.offset()[2] + 20 * unit, 1e-7);
    }
}
