package com.hexvane.aetherhaven.plotcreator;

import com.google.gson.*;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.hunter.HuntArenaLayout;
import com.hexvane.aetherhaven.villager.data.VillagerDefinitionCatalog;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import java.nio.file.*;
import java.util.*;
import org.joml.Vector3d;
import org.joml.Vector3i;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class CoreBuildingSpecialtiesTest {
    // Keep this historical list fixed: every subsequent core building automatically enters the prefab audit.
    private static final Set<String> PRE_FOUR_BUILDINGS=Set.of("town_hall","blacksmith_shop","clown_tent","farm","restaurant","guild_hall","builders_hut","furniture_shop","crystal_keepers_shop","flower_shop","halloween","inn","lumbermill","market_stall","miners_hut","bomb_shop","gaia_altar","barn");
    private static PlotCreatorDraft draft(String id) {
        var d=new PlotCreatorDraft();d.setConstructionId(id);d.setKinds(List.of(PlotBuildingKind.WORK));
        d.setCornerFirst(new Vector3i(-20,0,-20));d.setCornerSecond(new Vector3i(20,12,20));d.setPlotAnchor(new Vector3i(0,1,0));
        d.setDisplayName("Test");d.setPrefabPath("test.prefab.json");return d;
    }
    @Test void everyCoreVillagerBuildingMustHaveAnExplicitSpecialtyAudit() {
        var villagers=VillagerDefinitionCatalog.loadFromAssetPacksOrClasspath(getClass().getClassLoader());
        for(var v:villagers.allByNpcRoleId().values())if(v.getWorkConstructionId()!=null)
            assertTrue(CoreBuildingSpecialties.auditedBuildings().containsKey(v.getWorkConstructionId()),
                "New core building must be audited and added to the creator/editor requirements: "+v.getWorkConstructionId());
    }
    @Test void everyFourPointZeroBuildingSpecialBlockIsCoveredByAGuidedStep() throws Exception {
        // These props have no gameplay interaction or specialty placement requirement.
        var decorative=Set.of("Aetherhaven_Clear_Tank_Pane", "Aetherhaven_Smokestack", "Aetherhaven_Stable_Water_Trough");
        for(String id:CoreBuildingSpecialties.auditedBuildings().keySet()) {
            // Outpost repairs are audited too; their definitions live in Buildings/Outposts under their own id.
            boolean outpost=id.startsWith("outpost_");
            String name=outpost?id:id.substring("plot_".length());
            if(PRE_FOUR_BUILDINGS.contains(name))continue;
            var def=JsonParser.parseString(Files.readString(Path.of("src/main/resources/Server/Aetherhaven/Buildings/"+(outpost?"Outposts/"+id:"plot_"+name)+".json"))).getAsJsonObject();
            var prefab=JsonParser.parseString(Files.readString(Path.of("src/main/resources/Server/Prefabs",def.get("prefabPath").getAsString()))).getAsJsonObject();
            var actual=new HashSet<String>();
            for(var cell:prefab.getAsJsonArray("blocks"))actual.add(cell.getAsJsonObject().get("name").getAsString());
            var steps=PlotBuildingKindRequirements.defaultRequirements(draft(id),null);
            for(String block:actual)if((block.startsWith("Aetherhaven_")||block.startsWith("Bench_"))&&!decorative.contains(block)) {
                assertTrue(PlotBuildingKindRequirements.isSpecialBlockType(block),name+" has unaudited specialty equipment: "+block);
                if("Aetherhaven_Management_Block".equals(block))assertTrue(steps.stream().anyMatch(s->s.type()==PlotCreatorSubstepType.MANAGEMENT_BLOCK));
                else if("Aetherhaven_Production_Storage".equals(block))assertTrue(steps.stream().anyMatch(s->s.type()==PlotCreatorSubstepType.PRODUCTION_STORAGE),name+" must require its output storage");
                else assertTrue(CoreBuildingSpecialties.required(draft(id),null).contains(block),name+" must explicitly require "+block);
            }
            for(String block:CoreBuildingSpecialties.auditedBuildings().get(id))assertTrue(actual.contains(block),name+" must actually ship "+block);
            var d=draft(id);assertRequired(d);
            var edited=draft(id);PlotCreatorDraftLoader.loadIntoDraft(edited,new Gson().fromJson(def,ConstructionDefinition.class));assertRequired(edited);
            var variant=draft("plot_community_"+name);variant.setCountsAsConstructionIds(List.of(id));assertRequired(variant);
        }
    }
    /** The four repaired outposts: every bed in the shipped prefab is a declared bed, and the standard's place is left alone. */
    @Test void repairedOutpostsDeclareEveryBedAndLeaveTheSocketFree() throws Exception {
        for(int n=1;n<=4;n++) {
            String id="outpost_quartzite_00"+n;
            // The stockpile is the only functional equipment of a repaired outpost (landmarks stage 5).
            assertEquals(List.of("Aetherhaven_Outpost_Stockpile"),CoreBuildingSpecialties.auditedBuildings().get(id),id+" is audited as holding its stockpile");
            var def=JsonParser.parseString(Files.readString(Path.of("src/main/resources/Server/Aetherhaven/Buildings/Outposts/"+id+".json"))).getAsJsonObject();
            var type=JsonParser.parseString(Files.readString(Path.of("src/main/resources/Server/Aetherhaven/Landmarks/Quartzite_Outpost_00"+n+".json"))).getAsJsonObject();
            var plan=type.getAsJsonObject("outpost");
            assertEquals(id,plan.get("constructionId").getAsString());
            assertFalse(def.get("consumesPlotToken").getAsBoolean(),id+" must never be offered at the plot bench");
            var prefab=JsonParser.parseString(Files.readString(Path.of("src/main/resources/Server/Prefabs",def.get("prefabPath").getAsString()))).getAsJsonObject();
            assertEquals("Aetherhaven.Outposts.Quartzite_Outpost_00"+n+"_Repaired",plan.get("repairedPrefab").getAsString());
            int ax=prefab.get("anchorX").getAsInt(),ay=prefab.get("anchorY").getAsInt(),az=prefab.get("anchorZ").getAsInt();
            var cells=new HashMap<String,String>();var beds=new TreeSet<String>();
            for(var e:prefab.getAsJsonArray("blocks")) {
                var b=e.getAsJsonObject();String at=(b.get("x").getAsInt()-ax)+","+(b.get("y").getAsInt()-ay)+","+(b.get("z").getAsInt()-az);
                String block=b.get("name").getAsString();cells.put(at,block);
                assertFalse(block.contains("Spawner"),id+" carries a spawner at "+at);
                if(block.endsWith("_Bed")&&!b.has("filler"))beds.add(at);
            }
            assertFalse(prefab.has("entities")&&prefab.getAsJsonArray("entities").size()>0,id+" carries the ruin's spawn markers");
            var declared=new TreeSet<String>();
            for(var e:def.getAsJsonArray("pois")) {
                var row=e.getAsJsonObject();
                if(!"SLEEP".equals(row.get("interactionKind").getAsString()))continue;
                String at=row.get("localX").getAsInt()+","+row.get("localY").getAsInt()+","+row.get("localZ").getAsInt();
                assertEquals(row.get("blockTypeId").getAsString(),cells.get(at),id+" bed row "+at+" names the block that stands there");
                declared.add(at);
            }
            assertEquals(beds,declared,id+" declares every bed of its prefab");
            assertEquals(plan.get("beds").getAsInt(),beds.size(),id+" bed count matches its Landmark type");
            assertEquals(beds.size(),def.get("maxHomeResidents").getAsInt());
            for(var e:type.getAsJsonArray("sockets")) {
                var at=e.getAsJsonObject().getAsJsonArray("localPos");
                for(int up=0;up<=4;up++) {
                    String cell=at.get(0).getAsInt()+","+(at.get(1).getAsInt()+up)+","+at.get(2).getAsInt();
                    if(up==0) {
                        assertEquals("Rock_Quartzite_Cobble",cells.get(cell),id+" needs a flush courtyard floor at "+cell);
                    } else {
                        assertNull(cells.get(cell),id+" writes into the standard's place at "+cell);
                    }
                }
            }
        }
    }
    /** AGENTS.md: required animal and spawn positions are audited like equipment. The Stables' horse spot is one. */
    @Test void theStablesHorseSpotIsRequiredForNewEditedAndVariantStables() throws Exception {
        var def=new Gson().fromJson(Files.readString(Path.of("src/main/resources/Server/Aetherhaven/Buildings/plot_stables.json")),ConstructionDefinition.class);
        var fresh=draft("plot_stables");
        var edited=draft("plot_stables");PlotCreatorDraftLoader.loadIntoDraft(edited,def);
        var variant=draft("plot_community_stables");variant.setCountsAsConstructionIds(List.of("plot_stables"));
        for(var d:List.of(fresh,edited,variant)) {
            d.setImportantSpotsConfirmed(true);d.getSelectedSpots().clear();
            var steps=PlotBuildingKindRequirements.forDraft(d,null);
            assertTrue(steps.stream().anyMatch(r->r.type()==PlotCreatorSubstepType.HORSE_PADDOCK&&r.minCount()==1),"Cannot omit the horse spot: "+d.getConstructionId());
        }
        assertEquals("horsePaddockRequired",PlotCreatorProductionRules.validationError(fresh,null));
        assertEquals("horsePaddockRequired",PlotCreatorProductionRules.validationError(variant,null));
        assertNull(PlotCreatorProductionRules.validationError(edited,null),"The shipped Stables records its horse spot");
    }
    @Test void productionStorageCannotBeUncheckedForNewOrEditedProductionVariants() {
        var d=draft("plot_community_druid");d.setCountsAsConstructionIds(List.of("plot_druid"));d.setImportantSpotsConfirmed(true);
        d.getSelectedSpots().add(PlotCreatorSpotEntry.of(PlotCreatorSubstepType.PRODUCTION_STORAGE,0));
        var steps=PlotBuildingKindRequirements.forDraft(d,null);
        assertEquals(1,steps.stream().filter(r->r.type()==PlotCreatorSubstepType.PRODUCTION_STORAGE).count());
        assertEquals(1,steps.stream().filter(r->r.type()==PlotCreatorSubstepType.PRODUCTION_STORAGE).findFirst().orElseThrow().minCount());
    }
    private static void assertRequired(PlotCreatorDraft d) {
        d.setImportantSpotsConfirmed(true);d.getSelectedSpots().clear();d.getSelectedSpots().add(PlotCreatorSpotEntry.of(PlotCreatorSubstepType.MANAGEMENT_BLOCK,1));
        var steps=PlotBuildingKindRequirements.forDraft(d,null);
        for(String block:CoreBuildingSpecialties.required(d,null))assertTrue(steps.stream().anyMatch(r->r.type()==PlotCreatorSubstepType.SPECIALTY_BLOCK&&block.equals(r.workResidentKind())&&r.minCount()==1),"Cannot omit "+block);
    }
    @Test void bothWritersRejectMissingEquipmentAndPreserveRecordedSpecialty(@TempDir Path dir) throws Exception {
        var d=draft("plot_warehouse");
        assertThrows(java.io.IOException.class,()->PlotCreatorJsonWriter.writeBuilding(dir.resolve("new.json"),d));
        assertThrows(java.io.IOException.class,()->BuildingEditorJsonWriter.writeMerged(dir.resolve("edit.json"),d,Map.of()));
        var p=new PlotCreatorPoiDraft();p.setLocal(0,0,0);p.setBlockTypeId("Aetherhaven_Warehouse_Ledger_Desk");p.setTags(List.of(CoreBuildingSpecialties.TAG));d.getPois().add(p);
        assertNull(CoreBuildingSpecialties.validationError(d,null));
        BuildingEditorJsonWriter.writeMerged(dir.resolve("edit.json"),d,Map.of());
        assertTrue(Files.readString(dir.resolve("edit.json")).contains(CoreBuildingSpecialties.TAG));
        p.setLocal(999,0,0);assertEquals("specialtyRequired",CoreBuildingSpecialties.validationError(d,null));
    }
    /**
     * Landmarks stage 9: every outpost stage (camp, Hold, Stronghold) and the outpost house audits its beds, and each
     * stage its stockpile. Both writers refuse a draft that drops a bed or the stockpile, for a new draft, an edit of the
     * shipped definition and a variant, at all four turns, and what they save loads back still complete.
     */
    @Test void outpostStagesAndTheOutpostHouseRequireEveryBedAndTheStockpile(@TempDir Path dir) throws Exception {
        var beds=CoreBuildingSpecialties.auditedBeds();
        for(int n=1;n<=4;n++)for(String s:List.of("","_hold","_stronghold"))assertTrue(beds.containsKey("outpost_quartzite_00"+n+s),"outpost_quartzite_00"+n+s+" audits its beds");
        assertTrue(beds.containsKey("outpost_house_quartzite"));
        for(var entry:beds.entrySet()) {
            String id=entry.getKey();int want=entry.getValue();
            var def=new Gson().fromJson(Files.readString(Path.of("src/main/resources/Server/Aetherhaven/Buildings/Outposts/"+id+".json")),ConstructionDefinition.class);
            assertEquals(want,def.getMaxHomeResidents(),id+" audits as many beds as it houses");
            var shippedBeds=def.getPois().stream().filter(p->p.getTags().contains("SLEEP")).toList();
            assertEquals(want,shippedBeds.size(),id+" declares every audited bed");
            boolean stockpile=CoreBuildingSpecialties.auditedBuildings().get(id).contains("Aetherhaven_Outpost_Stockpile");
            assertEquals(!id.startsWith("outpost_house"),stockpile,id+" stockpile audit");
            var fresh=draft(id);
            var edited=draft(id);PlotCreatorDraftLoader.loadIntoDraft(edited,def);
            var variant=draft("plot_community_"+id);variant.setCountsAsConstructionIds(List.of(id));
            for(var d:List.of(fresh,edited,variant)) {
                d.setImportantSpotsConfirmed(true);d.getSelectedSpots().clear();
                var steps=PlotBuildingKindRequirements.forDraft(d,null);
                assertTrue(steps.stream().anyMatch(r->r.type()==PlotCreatorSubstepType.SLEEP_POI&&r.minCount()>=want),"Cannot omit beds: "+d.getConstructionId());
                if(stockpile)assertTrue(steps.stream().anyMatch(r->r.type()==PlotCreatorSubstepType.SPECIALTY_BLOCK&&"Aetherhaven_Outpost_Stockpile".equals(r.workResidentKind())&&r.minCount()==1),"Cannot omit the stockpile: "+d.getConstructionId());
            }
            for(Rotation yaw:List.of(Rotation.None,Rotation.Ninety,Rotation.OneEighty,Rotation.TwoSeventy)) {
                var d=draft(id);d.setRotationYaw(yaw.name());d.getPois().clear();
                // One bed short: refused by the save barrier and by both writers.
                for(int i=0;i<want-1;i++)d.getPois().add(bed(-6+2*i,1,-4));
                int equipmentX=3;
                for(String block:CoreBuildingSpecialties.auditedBuildings().get(id)) {
                    var equipment=new PlotCreatorPoiDraft();
                    equipment.setLocal(equipmentX++,1,3);
                    equipment.setBlockTypeId(block);
                    equipment.setTags(List.of(CoreBuildingSpecialties.TAG));
                    equipment.setInteractionKind("NONE");
                    d.getPois().add(equipment);
                }
                assertEquals("bedsRequired",CoreBuildingSpecialties.validationError(d,null),id+" at "+yaw);
                assertThrows(java.io.IOException.class,()->PlotCreatorJsonWriter.writeBuilding(dir.resolve(id+yaw+"short.json"),d));
                assertThrows(java.io.IOException.class,()->BuildingEditorJsonWriter.writeMerged(dir.resolve(id+yaw+"short_edit.json"),d,Map.of()));
                d.getPois().add(bed(-6+2*(want-1),1,-4));
                // Every marker turns with the building and comes back to the same local cell.
                for(var p:d.getPois()) {
                    var world=PlotCreatorLocalCoords.toWorldBlock(d,new int[]{p.getLocalX(),p.getLocalY(),p.getLocalZ()});
                    assertTrue(d.isInsideBounds(world),id+" marker inside at "+yaw);
                    assertArrayEquals(new int[]{p.getLocalX(),p.getLocalY(),p.getLocalZ()},PlotCreatorLocalCoords.toLocal(d,world),id+" turns back at "+yaw);
                }
                if(stockpile) {
                    var noCrib=draft(id);noCrib.setRotationYaw(yaw.name());noCrib.getPois().clear();
                    for(var p:d.getPois())if(!CoreBuildingSpecialties.matches(p,"Aetherhaven_Outpost_Stockpile"))noCrib.getPois().add(p);
                    assertEquals("specialtyRequired",CoreBuildingSpecialties.validationError(noCrib,null),id+" without its stockpile at "+yaw);
                }
                assertNull(CoreBuildingSpecialties.validationError(d,null),id+" complete at "+yaw);
                // Saved and loaded back, still complete; edited and saved again, still complete.
                var file=dir.resolve(id+"_"+yaw+".json");
                PlotCreatorJsonWriter.writeBuilding(file,d);
                var saved=new Gson().fromJson(Files.readString(file),ConstructionDefinition.class);
                assertEquals(want,saved.getPois().stream().filter(p->p.getTags().contains("SLEEP")).count(),id+" saves every bed at "+yaw);
                var reloaded=draft(id);reloaded.setRotationYaw(yaw.name());PlotCreatorDraftLoader.loadIntoDraft(reloaded,saved);
                assertNull(CoreBuildingSpecialties.validationError(reloaded,null),id+" reloads complete at "+yaw);
                BuildingEditorJsonWriter.writeMerged(file,reloaded,new Gson().fromJson(Files.readString(file),new com.google.gson.reflect.TypeToken<Map<String,Object>>(){}.getType()));
                var edited2=new Gson().fromJson(Files.readString(file),ConstructionDefinition.class);
                assertEquals(want,edited2.getPois().stream().filter(p->p.getTags().contains("SLEEP")).count(),id+" edit keeps every bed at "+yaw);
            }
        }
    }
    private static PlotCreatorPoiDraft bed(int x,int y,int z) {
        var p=new PlotCreatorPoiDraft();p.setLocal(x,y,z);p.setBlockTypeId("Furniture_Tavern_Bed");p.setTags(List.of("SLEEP","ENERGY"));p.setInteractionKind("SLEEP");return p;
    }
    @Test void arenaPreviewExactlyMatchesLiveHuntAtEveryRotation() {
        for(Rotation yaw:List.of(Rotation.None,Rotation.Ninety,Rotation.OneEighty,Rotation.TwoSeventy)) {
            var d=draft("plot_monster_hunter");d.setRotationYaw(yaw.name());
            var p=new PlotCreatorPoiDraft();p.setLocal(2,1,3);p.setBlockTypeId("Aetherhaven_Hunt_Beacon");p.setTags(List.of(CoreBuildingSpecialties.TAG));d.getPois().add(p);
            var block=PlotCreatorLocalCoords.toWorldBlock(d,new int[]{2,1,3});
            var live=HuntArenaLayout.of(new Vector3d(block.x+.5,block.y+1,block.z+.5),yaw);
            var markers=PlotCreatorSpotMarkerCollector.collect(d,null,null);
            var portal=markers.stream().filter(m->m.nameplateText().equals("Hunt portal opens here")).findFirst().orElseThrow();
            assertEquals((int)Math.floor(live.portal().x),portal.x());assertEquals((int)Math.floor(live.portal().y),portal.y());assertEquals((int)Math.floor(live.portal().z),portal.z());
            assertEquals(live.yawTowardBeacon(),portal.facingYawWorldRadians());
            assertEquals(4,markers.size());
        }
    }
    @Test void authoredArenaFacingSurvivesRefreshSaveAndLoadAndMatchesEveryPlacedRotation(@TempDir Path dir) throws Exception {
        var d=draft("plot_monster_hunter");d.setProductionStorageLocalPos(new int[]{0,0,0});
        var marked=new PlotCreatorPoiDraft();marked.setLocal(2,1,3);marked.setBlockTypeId("Aetherhaven_Hunt_Beacon");
        marked.setTags(List.of(CoreBuildingSpecialties.TAG));marked.setInteractionTargetYawDegrees(37f);
        var rescanned=new PlotCreatorPoiDraft();rescanned.setLocal(2,1,3);rescanned.setBlockTypeId(marked.getBlockTypeId());rescanned.setTags(marked.getTags());
        CoreBuildingSpecialties.preserveFacing(List.of(marked),rescanned);
        assertEquals(37f,rescanned.getInteractionTargetYawDegrees());d.getPois().add(rescanned);
        var gson=new Gson();var file=dir.resolve("lodge.json");
        PlotCreatorJsonWriter.writeBuilding(file,d);
        var def=gson.fromJson(Files.readString(file),ConstructionDefinition.class);
        assertEquals(37f,HuntArenaLayout.savedFacing(def));
        PlotCreatorDraftLoader.loadIntoDraft(d,def);
        BuildingEditorJsonWriter.writeMerged(file,d,gson.fromJson(Files.readString(file),new com.google.gson.reflect.TypeToken<Map<String,Object>>(){}.getType()));
        var edited=gson.fromJson(Files.readString(file),ConstructionDefinition.class);
        assertEquals(37f,HuntArenaLayout.savedFacing(edited));
        for(Rotation turn:List.of(Rotation.None,Rotation.Ninety,Rotation.OneEighty,Rotation.TwoSeventy)) {
            d.setRotationYaw(turn.name());
            var block=PlotCreatorLocalCoords.toWorldBlock(d,new int[]{2,1,3});
            var center=new Vector3d(block.x+.5,block.y+1,block.z+.5);
            var live=HuntArenaLayout.of(center,turn,HuntArenaLayout.savedFacing(edited));
            float yaw=com.hexvane.aetherhaven.construction.PrefabYaw.worldFromPrefabLocal(turn,(float)Math.toRadians(37));
            assertEquals(-Math.sin(yaw)*4,live.portal().x-center.x,1e-6);
            assertEquals(-Math.cos(yaw)*4,live.portal().z-center.z,1e-6);
            var portal=PlotCreatorSpotMarkerCollector.collect(d,null,null).stream()
                .filter(m->m.nameplateText().equals("Hunt portal opens here")).findFirst().orElseThrow();
            assertEquals((int)Math.floor(live.portal().x),portal.x());
            assertEquals((int)Math.floor(live.portal().z),portal.z());
            assertEquals(live.yawTowardBeacon(),portal.facingYawWorldRadians());
        }
    }

}
