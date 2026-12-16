package com.hexvane.aetherhaven.ui;

import static org.junit.jupiter.api.Assertions.*;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import org.junit.jupiter.api.Test;

/** A click on one material of a plot sign must reach the page with the material it names. */
class PlotConstructionEventDataTest {
    private static PlotConstructionPage.PageData decode(String json) throws Exception {
        return PlotConstructionPage.PageData.CODEC.decodeJson(new RawJsonReader(json.toCharArray()), ExtraInfo.THREAD_LOCAL.get());
    }

    /** Event values are sent as text, the way the cell's binding appends them. */
    @Test
    void aMaterialCellClickDecodesItsIndex() throws Exception {
        assertEquals(3, decode("{\"Action\":\"DepositMaterial\",\"MaterialIndex\":\"3\"}").materialIndex());
    }

    @Test
    void theDepositAllClickCarriesNoIndex() throws Exception {
        assertNull(decode("{\"Action\":\"DepositMaterials\"}").materialIndex());
    }
}
