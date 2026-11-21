package com.hexvane.aetherhaven.workplace;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.hexvane.aetherhaven.workplace.WorkplaceOrders.Mode.*;

/** A recipe the game makes players learn, such as a pie, can be ordered when the town shares it or the ordering player knows it. */
@Tag("town")
class WorkplaceRecipeKnowledgeTest {
    private static CraftingRecipe recipe(String output, boolean knowledgeRequired, int memoriesLevel) {
        var input = new MaterialQuantity("Plant_Fruit_Apple", null, null, 3, null);
        var result = new MaterialQuantity(output, null, null, 1, null);
        return new CraftingRecipe(new MaterialQuantity[]{input}, result, new MaterialQuantity[]{result}, 1, null, 5, knowledgeRequired, memoriesLevel);
    }

    @Test void aLearnedRecipeIsUnlockedWhenTheTownSharesItOrThePlayerKnowsIt() {
        var pie = recipe("Food_Pie_Apple", true, 0);
        assertTrue(pie.isKnowledgeRequired(), "The fixture is a recipe players must learn");
        var town = new TownRecord();
        // Neither: the line tells the player both ways to unlock it.
        assertEquals(WorkplaceRecipe.NEEDS_KNOWLEDGE, WorkplaceRecipe.nativeUnlockIssue(pie, town, 1, false));
        assertEquals(WorkplaceRecipe.NEEDS_KNOWLEDGE, WorkplaceRecipe.nativeUnlockIssue(pie, null, 1, false));
        assertEquals("Learn this recipe yourself, or have the town unlock it.", WorkplaceRecipe.NEEDS_KNOWLEDGE);
        // The player knows it.
        assertNull(WorkplaceRecipe.nativeUnlockIssue(pie, town, 1, true));
        assertNull(WorkplaceRecipe.nativeUnlockIssue(pie, null, 1, true));
        // The town shares it, as reputation and quest rewards do.
        town.addTownSharedCraftRecipeItemId("Food_Pie_Apple");
        assertNull(WorkplaceRecipe.nativeUnlockIssue(pie, town, 1, false));
        assertNull(WorkplaceRecipe.nativeUnlockIssue(pie, town, 1, true));
        // Sharing another recipe does not unlock this one.
        assertEquals(WorkplaceRecipe.NEEDS_KNOWLEDGE,
            WorkplaceRecipe.nativeUnlockIssue(recipe("Food_Pie_Meat", true, 0), town, 1, false));
    }

    @Test void aRecipeNobodyHasToLearnIsUnaffected() {
        var bread = recipe("Food_Bread", false, 0);
        assertNull(WorkplaceRecipe.nativeUnlockIssue(bread, new TownRecord(), 1, false));
        assertNull(WorkplaceRecipe.nativeUnlockIssue(bread, null, 1, true));
        assertFalse(WorkplaceRecipe.knownBy(bread, Set.of("Food_Bread")), "Only recipes the game makes players learn count as known");
        assertEquals("Recipe unavailable.", WorkplaceRecipe.nativeUnlockIssue(null, new TownRecord(), 1, true));
    }

    @Test void knowingTheRecipeDoesNotSkipTheMemoriesLevel() {
        var pie = recipe("Food_Pie_Pumpkin", true, 3);
        assertEquals("Requires Memories level 3.", WorkplaceRecipe.nativeUnlockIssue(pie, null, 2, true));
        assertNull(WorkplaceRecipe.nativeUnlockIssue(pie, null, 3, true));
        var town = new TownRecord(); town.addTownSharedCraftRecipeItemId("Food_Pie_Pumpkin");
        assertEquals("Requires Memories level 3.", WorkplaceRecipe.nativeUnlockIssue(pie, town, 1, false));
    }

    @Test void aPlayerKnowsARecipeByItsOutputItemAsTheGameRecordsIt() {
        var pie = recipe("Food_Pie_Apple", true, 0);
        assertTrue(WorkplaceRecipe.knownBy(pie, Set.of("Food_Pie_Apple", "Food_Pie_Meat")));
        assertFalse(WorkplaceRecipe.knownBy(pie, Set.of("Food_Pie_Meat")));
        assertFalse(WorkplaceRecipe.knownBy(pie, Set.of()));
        assertFalse(WorkplaceRecipe.knownBy(pie, null));
        assertFalse(WorkplaceRecipe.knownBy(null, Set.of("Food_Pie_Apple")));
    }

    /** The ordering player's knowledge stays with the task, so townsfolk keep working while that player is offline. */
    @Test void aTaskKeepsItsOrderingPlayersKnowledgeAcrossSaves() {
        var site = new ApprenticeWorkplace("Kitchen", com.hexvane.aetherhaven.townsfolk.TownsfolkWorkType.COOKING,
            WorkplaceArea.corners(1, 100, 1, 4, 4));
        assertNull(site.orders().add("native/pie", COUNT, 2, true));
        assertNull(site.orders().add("native/pie", MAINTAIN, 4));
        var gson = new Gson();
        var restored = gson.fromJson(gson.toJson(site), ApprenticeWorkplace.class).orders().list();
        assertTrue(restored.get(0).recipeKnown());
        assertFalse(restored.get(1).recipeKnown());
        // A save from before this existed has no field and reads as not known.
        var old = gson.fromJson("{\"name\":\"Old kitchen\",\"type\":\"cooking\",\"orders\":{\"orders\":[{\"recipeId\":\"native/pie\",\"mode\":\"COUNT\",\"quantity\":1}]}}",
            ApprenticeWorkplace.class).orders().list().getFirst();
        assertFalse(old.recipeKnown());
        // A player who knows the recipe later marks it, one way only.
        assertTrue(old.markRecipeKnown());
        assertFalse(old.markRecipeKnown());
        assertTrue(old.recipeKnown());
    }
}
