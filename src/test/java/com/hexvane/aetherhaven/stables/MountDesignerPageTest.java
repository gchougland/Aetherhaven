package com.hexvane.aetherhaven.stables;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MountDesignerPageTest {
    @Test
    void rawNamesFromOtherPacksReadAsWords() {
        assertEquals("Horse Tamed", MountDesignerPage.pretty("Horse_Tamed"));
        assertEquals("Dark Bay", MountDesignerPage.pretty("darkBay"));
        assertEquals("Grey", MountDesignerPage.pretty("Grey"));
    }
}
