package com.hexvane.aetherhaven.plotcreator;

import com.google.gson.*;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Audited core-building equipment, shared by creation, editing and both save barriers. */
public final class CoreBuildingSpecialties {
    public static final String TAG="BUILDING_SPECIALTY";
    private static final Map<String,Integer> BEDS=new LinkedHashMap<>();
    private static final Map<String,List<String>> BUILDINGS=load();
    private CoreBuildingSpecialties() {}
    /**
     * Each entry is a list of required equipment blocks, or {@code {"equipment": [...], "beds": n}} for a building whose
     * beds are required too (the outpost stages and the outpost house: a resident count set in creation).
     */
    private static Map<String,List<String>> load() {
        try(var in=CoreBuildingSpecialties.class.getClassLoader().getResourceAsStream("Server/Aetherhaven/core_building_specialties.json")) {
            if(in==null)throw new IllegalStateException("Missing core building specialty audit");
            var root=JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject();
            var out=new LinkedHashMap<String,List<String>>();
            for(var entry:root.entrySet()) {
                JsonElement v=entry.getValue();
                JsonArray list=v.isJsonArray()?v.getAsJsonArray():v.getAsJsonObject().has("equipment")?v.getAsJsonObject().getAsJsonArray("equipment"):new JsonArray();
                out.put(entry.getKey(),list.asList().stream().map(JsonElement::getAsString).toList());
                if(v.isJsonObject()&&v.getAsJsonObject().has("beds"))BEDS.put(entry.getKey(),v.getAsJsonObject().get("beds").getAsInt());
            }
            return Collections.unmodifiableMap(out);
        } catch(java.io.IOException e){throw new IllegalStateException("Cannot load core building specialties",e);}
    }
    public static Map<String,List<String>> auditedBuildings(){return BUILDINGS;}
    /** Buildings whose beds are audited, with how many each must have. */
    public static Map<String,Integer> auditedBeds(){return Collections.unmodifiableMap(BEDS);}
    /** Beds the draft's building must keep (0 when its beds are not audited). */
    public static int requiredBeds(PlotCreatorDraft draft,AetherhavenPlugin plugin) {
        if(draft.isDecorationOnly()||draft.isFestivalMode()||draft.isPropMode()||draft.isWallMode())return 0;
        var ids=new HashSet<>(draft.getCountsAsConstructionIds());ids.add(draft.getConstructionId());ids.add(draft.getEditingConstructionId());
        int most=0;
        for(var entry:BEDS.entrySet())for(String id:ids)
            if(entry.getKey().equals(id)||id!=null&&plugin!=null&&plugin.getConstructionCatalog().matchesGameplayConstruction(id,entry.getKey()))most=Math.max(most,entry.getValue());
        return most;
    }
    public static boolean isSpecialty(String block){return block!=null&&(BUILDINGS.values().stream().anyMatch(b->b.contains(block))||ShopDisplayAuthoring.isShopDisplay(block));}
    public static String label(String block) {
        if("Aetherhaven_Hunt_Beacon".equals(block))return "Hunt Beacon and arena preview";
        if("Aetherhaven_Warehouse_Ledger_Desk".equals(block))return "Warehouse Ledger Desk";
        if("Aetherhaven_Museum_Door".equals(block))return "Museum Door";
        if("Bench_Alchemy".equals(block))return "Alchemist's Workbench";
        if("Bench_Farming".equals(block))return "Farmer's Workbench";
        if("Bench_WorkBench".equals(block))return "Workbench";
        if("Bench_Tannery".equals(block))return "Tanning Rack";
        return block==null?"Specialty block":block.replace("Aetherhaven_","").replace('_',' ');
    }
    public static List<String> required(PlotCreatorDraft draft,AetherhavenPlugin plugin) {
        return List.copyOf(requiredCounts(draft,plugin).keySet());
    }
    /** Each required block with how many the building needs: one of each audited block, and a shop's displays by its stock list. */
    public static Map<String,Integer> requiredCounts(PlotCreatorDraft draft,AetherhavenPlugin plugin) {
        var result=audited(draft,plugin);
        if(result.isEmpty()&&(draft.isDecorationOnly()||draft.isFestivalMode()||draft.isPropMode()||draft.isWallMode()))return Map.of();
        ShopDisplayAuthoring.requiredDisplays(draft,plugin).forEach((block,count)->result.merge(block,count,Math::max));
        return Collections.unmodifiableMap(result);
    }
    /** The audited equipment alone, one of each block, from core_building_specialties.json. */
    static LinkedHashMap<String,Integer> audited(PlotCreatorDraft draft,AetherhavenPlugin plugin) {
        if(draft.isDecorationOnly()||draft.isFestivalMode()||draft.isPropMode()||draft.isWallMode())return new LinkedHashMap<>();
        var ids=new HashSet<>(draft.getCountsAsConstructionIds());ids.add(draft.getConstructionId());ids.add(draft.getEditingConstructionId());
        var result=new LinkedHashMap<String,Integer>();
        for(var entry:BUILDINGS.entrySet())for(String id:ids)
            if(entry.getKey().equals(id)||id!=null&&plugin!=null&&plugin.getConstructionCatalog().matchesGameplayConstruction(id,entry.getKey()))
                for(String block:entry.getValue())result.merge(block,1,Math::max);
        return result;
    }
    /** How many of a required block the draft needs (0 when it is not required). */
    public static int requiredCount(PlotCreatorDraft draft,AetherhavenPlugin plugin,String block) {
        return requiredCounts(draft,plugin).getOrDefault(block,0);
    }
    static void enforce(PlotCreatorDraft draft,AetherhavenPlugin plugin,List<PlotBuildingKindRequirements.SubstepRequirement> steps) {
        for(var need:requiredCounts(draft,plugin).entrySet()) {
            steps.removeIf(r->r.type()==PlotCreatorSubstepType.SPECIALTY_BLOCK&&need.getKey().equals(r.workResidentKind()));
            steps.add(new PlotBuildingKindRequirements.SubstepRequirement(PlotCreatorSubstepType.SPECIALTY_BLOCK,need.getValue(),need.getKey()));
        }
        // Audited beds: the sleep step asks for every bed, whatever was selected or confirmed.
        int beds=requiredBeds(draft,plugin);
        if(beds>0) {
            int had=steps.stream().filter(r->r.type()==PlotCreatorSubstepType.SLEEP_POI).mapToInt(PlotBuildingKindRequirements.SubstepRequirement::minCount).max().orElse(0);
            steps.removeIf(r->r.type()==PlotCreatorSubstepType.SLEEP_POI);
            steps.add(new PlotBuildingKindRequirements.SubstepRequirement(PlotCreatorSubstepType.SLEEP_POI,Math.max(had,beds)));
        }
    }
    public static boolean matches(PlotCreatorPoiDraft poi,String block) {
        return poi.getTags().contains(TAG)&&Objects.equals(block,poi.getBlockTypeId());
    }
    /** Re-read actual blocks on editor load and before export: deleted markers cannot satisfy the save barrier. */
    static void refresh(com.hypixel.hytale.server.core.universe.world.World world,PlotCreatorDraft draft,AetherhavenPlugin plugin) {
        var counts=requiredCounts(draft,plugin);var required=counts.keySet();if(required.isEmpty())return;
        var min=draft.boundsMin();var max=draft.boundsMax();
        long volume=((long)max.x-min.x+1)*((long)max.y-min.y+1)*((long)max.z-min.z+1);
        var previous = List.copyOf(draft.getPois());
        draft.getPois().removeIf(p->p.getTags().contains(TAG)&&required.contains(p.getBlockTypeId()));
        if(volume<=0||volume>2_000_000)return;
        var found=new java.util.HashMap<String,Integer>();
        for(int x=min.x;x<=max.x;x++)for(int z=min.z;z<=max.z;z++)for(int y=min.y;y<=max.y;y++) {
            var section=com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.blockSectionAt(world,x,y,z);
            if(section==null||section.getFiller(x,y,z)!=0)continue;
            var block=com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.blockType(world,x,y,z);if(block==null)continue;
            String id=block.getDefaultStateKey()==null?block.getId():block.getDefaultStateKey();
            if(!required.contains(id)||found.getOrDefault(id,0)>=counts.get(id))continue;
            found.merge(id,1,Integer::sum);
            int[] local=PlotCreatorLocalCoords.toLocal(draft,new org.joml.Vector3i(x,y,z));
            var poi=new PlotCreatorPoiDraft();poi.setLocal(local[0],local[1],local[2]);poi.setTags(List.of(TAG));poi.setBlockTypeId(id);poi.setInteractionKind("NONE");preserveFacing(previous,poi);draft.getPois().add(poi);
            if(counts.entrySet().stream().allMatch(e->found.getOrDefault(e.getKey(),0)>=e.getValue()))return;
        }
    }
    /** Revalidation must retain authored facing on the same specialty block. */
    static void preserveFacing(List<PlotCreatorPoiDraft> previous, PlotCreatorPoiDraft found) {
        for (var old : previous) if (matches(old, found.getBlockTypeId())
            && old.getLocalX() == found.getLocalX() && old.getLocalY() == found.getLocalY() && old.getLocalZ() == found.getLocalZ()) {
            found.setInteractionTargetYawDegrees(old.getInteractionTargetYawDegrees());
            return;
        }
    }
    static String validateArena(com.hypixel.hytale.server.core.universe.world.World world,PlotCreatorDraft draft) {
        for(var poi:draft.getPois())if(matches(poi,com.hexvane.aetherhaven.hunter.HuntService.BEACON)) {
            var center=PlotCreatorLocalCoords.toWorldBlock(draft,new int[]{poi.getLocalX(),poi.getLocalY()+1,poi.getLocalZ()});
            for(int x=center.x-4;x<=center.x+4;x++)for(int z=center.z-4;z<=center.z+4;z++)
                if(!draft.isInsideBounds(new org.joml.Vector3i(x,center.y,z))||!com.hexvane.aetherhaven.autonomy.VillagerBlockUtil.isNpcStandColumn(world,x,center.y,z))return "huntArenaRequired";
        }
        return null;
    }
    static String validationError(PlotCreatorDraft draft,AetherhavenPlugin plugin) {
        int beds=requiredBeds(draft,plugin);
        if(beds>0&&draft.getPois().stream().filter(p->p.getTags().contains("SLEEP")&&draft.isInsideBounds(PlotCreatorLocalCoords.toWorldBlock(draft,new int[]{p.getLocalX(),p.getLocalY(),p.getLocalZ()}))).count()<beds)return "bedsRequired";
        for(var need:requiredCounts(draft,plugin).entrySet())
            if(draft.getPois().stream().filter(p->matches(p,need.getKey())&&draft.isInsideBounds(PlotCreatorLocalCoords.toWorldBlock(draft,new int[]{p.getLocalX(),p.getLocalY(),p.getLocalZ()})))
                .map(p->p.getLocalX()+":"+p.getLocalY()+":"+p.getLocalZ()).distinct().count()<need.getValue())return "specialtyRequired";
        return null;
    }
}
