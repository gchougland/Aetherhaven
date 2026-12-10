package com.hexvane.aetherhaven.outpost;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.landmark.LandmarkBox;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hexvane.aetherhaven.landmark.LandmarkRotation;
import com.hexvane.aetherhaven.prefab.PrefabResolveUtil;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.builtin.worldgen.chunk.ChunkGenerator;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.WeakHashMap;
import java.util.Collections;

/** The three recursive child spawners of the grasslands gateway. Their actual choices live in the world. */
final class TempleAttachments {
    static final String TYPE = "aetherhaven:forgotten_temple_grasslands";
    static final String VANILLA = "Monuments/Unique/Temple/";
    static final String REPAIRED = "Aetherhaven/Temples/Attachments/";
    static final String EMPTY = "Empty";
    static final Voxel AIR = new Voxel(EMPTY, 0, 0);
    record Pos(int x, int y, int z) {
        Pos world(int ox, int oy, int oz, int turn) {
            int[] v = LandmarkRotation.toWorld(ox, oy, oz, turn, x, y, z);
            return new Pos(v[0],v[1],v[2]);
        }
    }
    record Voxel(String name, int rotation, int filler) {}
    record Raw(int x, int y, int z, String name, int rotation, int filler) {}
    record Document(int anchorX, int anchorY, int anchorZ, List<Raw> blocks) {
        Map<Pos,Voxel> cells() {
            Map<Pos,Voxel> result = new LinkedHashMap<>();
            for (Raw b : blocks) result.put(new Pos(b.x-anchorX, b.y-anchorY, b.z-anchorZ), new Voxel(b.name,b.rotation,b.filler));
            return result;
        }
        static Document read(Path p) throws IOException {
            try (var reader = Files.newBufferedReader(p)) { return new Gson().fromJson(reader, Document.class); }
        }
    }

    static final class Template {
        final String id;
        final Map<Pos,Voxel> source, overlay;
        final LandmarkBox bounds;
        final List<Map.Entry<Pos,Voxel>> probes;
        Template(String id, Document from, Document to) {
            this.id=id; source=from.cells(); overlay=to.cells();
            int[] lo={0,0,0}, hi={0,0,0};
            for (var cells : List.of(source,overlay)) for (Pos p : cells.keySet()) {
                lo[0]=Math.min(lo[0],p.x); lo[1]=Math.min(lo[1],p.y); lo[2]=Math.min(lo[2],p.z);
                hi[0]=Math.max(hi[0],p.x); hi[1]=Math.max(hi[1],p.y); hi[2]=Math.max(hi[2],p.z);
            }
            bounds=new LandmarkBox(lo[0],lo[1],lo[2],hi[0],hi[1],hi[2]);
            // Rare local details distinguish similar bridge variants; avoid the overlapping boundary courses.
            var candidates=source.entrySet().stream().filter(e -> e.getKey().z>=2 && e.getKey().z<=7 && e.getKey().y>=-3
                && !e.getValue().name.equals("Rock_Marble_Brick") && !e.getValue().name.equals("Rock_Marble") && !e.getValue().name.equals(EMPTY))
                .sorted(Comparator.comparingInt((Map.Entry<Pos,Voxel> e) -> e.getKey().y).thenComparingInt(e->e.getKey().z)
                    .thenComparingInt(e->e.getKey().x)).toList();
            probes=new ArrayList<>();
            int count=Math.min(32,candidates.size());
            for(int i=0;i<count;i++) probes.add(candidates.get(i*candidates.size()/count));
            if(count<8) throw new IllegalArgumentException("Missing native temple markers in "+id);
        }
        double score(View view, int x,int y,int z,int turn) {
            int hits=0, misses=0;
            for(var probe:probes) {
                if(probe.getValue().name.equals(view.name(probe.getKey().world(x,y,z,turn)))) hits++;
                else if(++misses>probes.size()/3) return 0;
            }
            return (double)hits/probes.size();
        }
    }

    record Piece(String id, int x, int y, int z, int turn, int arm, int index) {}
    interface View {
        String name(Pos pos);
        /** Original generator ground at a child configured to fit terrain. */
        int terrain(int x,int z);
        boolean ready(int x,int y,int z);
    }
    private static final class WorldView implements View {
        final World world;
        final Map<Pos,Boolean> sections=new HashMap<>();
        WorldView(World world) {this.world=world;}
        public String name(Pos p) {
            var type=ChunkSectionBlockUtil.blockType(world,p.x,p.y,p.z);
            return type==null?null:type.getId();
        }
        public int terrain(int x,int z) {
            if(world.getChunkStore().getGenerator() instanceof ChunkGenerator generator)
                return generator.getHeight((int)world.getWorldConfig().getSeed(),x,z);
            return ChunkSectionBlockUtil.surfaceHeightIfInMemory(world,x,z);
        }
        public boolean ready(int x,int y,int z) {
            if(y<0)return true;
            return sections.computeIfAbsent(new Pos(x>>5,y>>5,z>>5), section -> {
                var store=world.getChunkStore();
                if(store.getChunkSectionReference(section.x,section.y,section.z)!=null)return true;
                store.getChunkSectionReferenceAsync(section.x,section.y,section.z,GetChunkFlags.NONE);
                return false;
            });
        }
    }

    private static final class Assets {
        static final Map<String,Template> ALL=load();
        static Map<String,Template> load() {
            Map<String,Template> result=new LinkedHashMap<>();
            for(int i=1;i<=9;i++) {
                String id=i==9?"Tower_001":"Bridge_00"+i;
                String folder=i==9?"Tower/":"Bridge/Geometry/";
                try {
                    Path source=PrefabResolveUtil.resolvePrefabPath(VANILLA+folder+"Forgotten_Temple_Portal_"+id+".prefab.json");
                    Path target=PrefabResolveUtil.resolvePrefabPath(REPAIRED+id+".prefab.json");
                    if(source==null || target==null)throw new IOException("Missing temple prefab "+id);
                    result.put(id,new Template(id,Document.read(source),Document.read(target)));
                } catch(IOException e) { throw new IllegalStateException("Cannot read temple attachment "+id,e); }
            }
            return result;
        }
    }

    static List<Piece> discover(World world,LandmarkRecord site) {
        return discover(world,site,null);
    }

    static List<Piece> discover(World world, LandmarkRecord site, List<Piece> priorPieces) {
        // Repaired and partly repaired arms can no longer be identified from their ruined masonry.
        List<Piece> known = new ArrayList<>();
        var saved = site.peekAddonData(TYPE);
        if (saved != null && saved.has("attachments")) {
            Collections.addAll(known, new Gson().fromJson(saved.get("attachments"), Piece[].class));
        }
        if (priorPieces != null) known.addAll(priorPieces);
        return discover(new WorldView(world), Assets.ALL, site.originX(), site.originY(), site.originZ(), site.rotation(), known);
    }

    static void remember(World world, LandmarkRecord site, List<Piece> pieces) {
        site.getAddonData(TYPE).add("attachments",new Gson().toJsonTree(pieces));
        LandmarkRegistry.changed(world,site.id());
    }

    /** All three completed arms. Null while a plausible native piece is still loading. */
    static List<Piece> discover(View view,Map<String,Template> templates,int ox,int oy,int oz,int rotation) {
        return discover(view,templates,ox,oy,oz,rotation,List.of());
    }

    static List<Piece> discover(View view,Map<String,Template> templates,int ox,int oy,int oz,int rotation,List<Piece> known) {
        List<Piece> pieces=new ArrayList<>();
        int[] turns={3,2,1};
        for(int arm=0;arm<turns.length;arm++) {
            int turn=LandmarkRotation.normalize(rotation+turns[arm]);
            Pos start=new Pos((arm-1)*10,7,arm==1?-22:-12).world(ox,oy,oz,rotation);
            int previousY=start.y;
            for(int index=0;index<=4;index++) {
                Pos column=new Pos(0,0,index*9).world(start.x,0,start.z,turn);
                Piece saved = null;
                for (Piece piece : known) {
                    if (piece.arm == arm && piece.index == index && piece.x == column.x && piece.z == column.z
                        && piece.turn == turn && templates.containsKey(piece.id) && piece.id.startsWith("Tower") == (index == 4)) {
                        saved = piece;
                    }
                }
                if (saved != null) {
                    pieces.add(saved);
                    previousY = saved.y;
                    continue;
                }
                var heights=new java.util.LinkedHashSet<Integer>();
                heights.add(previousY); heights.add(start.y);
                int ground=view.terrain(column.x,column.z);
                if(ground>=0) heights.add(ground);
                boolean pending=false;
                Piece best=null;
                double score=0;
                for(int y:heights) {
                    boolean available=true;
                    // Every recognition marker lies in this slice; do not confuse an unloaded section with a missing arm.
                    int probeWidth = index == 4 ? 6 : 2;
                    for(int x:new int[]{-probeWidth,probeWidth}) for(int z:new int[]{2,7}) for(int dy:new int[]{-3,0,index==4?24:7}) {
                        Pos p=new Pos(x,dy,z).world(column.x,y,column.z,turn);
                        if(!view.ready(p.x,p.y,p.z)) available=false;
                    }
                    if(!available){pending=true;continue;}
                    for(Template template:templates.values()) {
                        if(template.id.startsWith("Tower")!=(index==4))continue;
                        double candidate=template.score(view,column.x,y,column.z,turn);
                        if(candidate>score) {
                            score=candidate;
                            best=new Piece(template.id,column.x,y,column.z,turn,arm,index);
                        }
                    }
                }
                if(pending && score<1)return null;
                if (best == null) {
                    // The normal (non-spawn) generator may end a branch after any span. The
                    // restored footprint uses the complete spawn variant's four spans and tower.
                    String id = index == 4 ? "Tower_001" : "Bridge_00" + (1 + (arm % 2) * 4 + index);
                    // Keep the start on the rotunda landing. A missing span can climb towards
                    // higher ground by at most one block per deck course. Span valleys level.
                    int y = index == 0 ? start.y : Math.clamp(ground, previousY, previousY + 9);
                    best = new Piece(id,column.x,y,column.z,turn,arm,index);
                }
                pieces.add(best); previousY=best.y;
            }
        }
        return pieces;
    }

    static int radius(List<Piece> pieces,int cx,int cz,int minimum) {
        return radius(pieces,Assets.ALL,cx,cz,minimum);
    }
    static int radius(List<Piece> pieces,Map<String,Template> templates,int cx,int cz,int minimum) {
        int radius=minimum;
        for(Piece piece:pieces) {
            LandmarkBox box=templates.get(piece.id).bounds.placed(piece.x,piece.y,piece.z,piece.turn);
            for(int x:new int[]{box.minX(),box.maxX()})for(int z:new int[]{box.minZ(),box.maxZ()})
                radius=Math.max(radius,(int)Math.ceil(Math.hypot(x-cx,z-cz))+OutpostTerritory.FOOTPRINT_MARGIN);
        }
        return radius;
    }

    record Edit(Pos at, Set<Voxel> from, Voxel to) {}
    private static final Map<OutpostRecord,List<Edit>> JOBS=Collections.synchronizedMap(new WeakHashMap<>());

    static void resetEdits(OutpostRecord outpost) {
        JOBS.remove(outpost);
    }

    static List<Edit> buildEdits(List<Piece> pieces,Map<String,Template> templates) {
        Map<Pos,Set<Voxel>> source=new HashMap<>();
        Map<Pos,Voxel> target=new LinkedHashMap<>();
        for(int i=0;i<pieces.size();i++) {
            Piece piece=pieces.get(i);
            Template template=templates.get(piece.id);
            PrefabRotation rotation=PrefabRotation.fromRotation(OutpostRepairService.yawFor(piece.turn));
            template.source.forEach((local,voxel)->source.computeIfAbsent(local.world(piece.x,piece.y,piece.z,piece.turn),
                ignored->new HashSet<>()).add(turned(voxel,rotation)));
            Map<Pos,Voxel> desired=new LinkedHashMap<>(template.source);
            desired.putAll(template.overlay);
            if(i+1<pieces.size() && pieces.get(i+1).arm==piece.arm && !piece.id.startsWith("Tower")) {
                int change=pieces.get(i+1).y-piece.y;
                if(change!=0) joinDeck(template,desired,change);
            }
            desired.forEach((local,voxel)-> {
                // The rotunda owns the last three stair treads at the eastern bridge mouth.
                if (piece.arm == 2 && piece.index == 0 && local.z == 0 && local.y == 2 && Math.abs(local.x) <= 1) return;
                Pos at = local.world(piece.x,piece.y,piece.z,piece.turn);
                // At shared seams the next span's empty fringe must not cut out existing deck.
                if (voxel.name.equals(EMPTY)) target.putIfAbsent(at,AIR);
                else target.put(at,turned(voxel,rotation));
            });
        }
        List<Edit> result=new ArrayList<>();
        target.forEach((at,to)->result.add(new Edit(at,source.getOrDefault(at,Set.of(AIR)),to)));
        // Stable across a restart. Supports and occupied lower courses are established before the rail above them.
        result.sort(Comparator.comparingInt((Edit e)->e.to.name.equals(EMPTY)?0:1)
            .thenComparingInt(e->e.at.y).thenComparingInt(e->e.at.x).thenComparingInt(e->e.at.z));
        return result;
    }

    private static Voxel turned(Voxel voxel,PrefabRotation rotation) {
        return voxel.name.equals(EMPTY)?AIR:new Voxel(voxel.name,rotation.getRotation(voxel.rotation),rotation.getFiller(voxel.filler));
    }

    /** Keep full-width landings and shift the last deck courses towards the next measured section. */
    static void joinDeck(Template template, Map<Pos,Voxel> desired, int change) {
        Map<Pos,Voxel> finished=new HashMap<>(template.source);
        finished.putAll(desired);
        int rows=Math.min(Math.abs(change),9);
        for(int z=10-rows;z<=9;z++) {
            int delta=(int)Math.round((double)change*(z-(9-rows))/rows);
            for(int x=-2;x<=2;x++) {
                var deck=finished.get(new Pos(x,2,z));
                if(deck==null || deck.name.equals(EMPTY))continue;
                int top=2;
                while(finished.containsKey(new Pos(x,top+1,z)) && !finished.get(new Pos(x,top+1,z)).name.equals(EMPTY)) top++;
                for(int y=Math.min(2,2+delta);y<=Math.max(top,top+delta);y++) {
                    Voxel to=y<2+delta?new Voxel("Rock_Marble_Brick",0,0)
                        :y>top+delta?AIR:finished.getOrDefault(new Pos(x,y-delta,z),AIR);
                    desired.put(new Pos(x,y,z),to);
                }
            }
        }
    }

    static int fullRockCost(List<Piece> pieces) {
        if(pieces==null)return 0;
        int cost=0;
        for(Piece piece:pieces) cost+=piece.id.startsWith("Tower")?96:32;
        return cost;
    }

    /** Quote the remaining work only. Returns -1 while a needed chunk section is loading. */
    static int remainingRockCost(World world,OutpostRecord outpost) {
        if(outpost.templePieces==null || outpost.templePieces.isEmpty())return 0;
        var edits=JOBS.computeIfAbsent(outpost,o->buildEdits(o.templePieces,Assets.ALL));
        int remaining=0;
        WorldView view=new WorldView(world);
        boolean loaded=true;
        for(Edit edit:edits) {
            Pos p=edit.at;
            if(p.y<0)continue;
            if(!view.ready(p.x,p.y,p.z)){loaded=false;continue;}
            if(eligible(world,edit))remaining++;
        }
        return loaded?(int)Math.ceil((double)fullRockCost(outpost.templePieces)*remaining/Math.max(1,edits.size())):-1;
    }

    private static boolean eligible(World world,Edit edit) {
        Pos p=edit.at;
        var data=ChunkSectionBlockUtil.blockComponentSectionAt(world,p.x,p.y,p.z);
        int index=ChunkUtil.indexBlock(p.x,p.y,p.z);
        if(data!=null && (data.getBlockHolder(index)!=null || data.getBlockReference(index)!=null))return false;
        var actual=ChunkSectionBlockUtil.blockType(world,p.x,p.y,p.z);
        if(actual==null)return false;
        return mayReplace(edit,new Voxel(actual.getId(),ChunkSectionBlockUtil.rotationIndex(world,p.x,p.y,p.z),
            ChunkSectionBlockUtil.filler(world,p.x,p.y,p.z)));
    }

    /** Runs a bounded finishing pass through the crew's identified annexes. A restart resumes from the saved cursor. */
    static boolean finish(World world,OutpostRecord outpost) {
        if(outpost.templePieces==null || outpost.templePieces.isEmpty() || outpost.templeAttachmentsDone)return true;
        List<Edit> edits=JOBS.computeIfAbsent(outpost,o->buildEdits(o.templePieces,Assets.ALL));
        int stop=Math.min(edits.size(),outpost.templeAttachmentCursor+256);
        for(;outpost.templeAttachmentCursor<stop;outpost.templeAttachmentCursor++) {
            Edit edit=edits.get(outpost.templeAttachmentCursor);
            Pos p=edit.at;
            if(!outpost.containsColumn(p.x,p.z) || p.y<0)continue;
            if(world.getChunkStore().getChunkSectionReferenceAtBlock(p.x,p.y,p.z)==null) {
                world.getChunkStore().getChunkSectionReferenceAsync(p.x>>5,p.y>>5,p.z>>5,GetChunkFlags.NONE);
                return false;
            }
            if(!eligible(world,edit))continue;
            Voxel to=edit.to;
            boolean written;
            if(to.name.equals(EMPTY)) {
                written=ChunkSectionBlockUtil.setBlockEmpty(world,p.x,p.y,p.z,
                    com.hexvane.aetherhaven.construction.ConstructionPasteOps.SET_BLOCK_SETTINGS_CLEAR);
            } else {
                int id=BlockType.getAssetMap().getIndex(to.name);
                if(id<0)throw new IllegalStateException("Missing temple repair material "+to.name);
                written=ChunkSectionBlockUtil.setBlock(world,p.x,p.y,p.z,id,BlockType.getAssetMap().getAsset(id),
                    to.rotation,to.filler,com.hexvane.aetherhaven.construction.ConstructionPasteOps.SET_BLOCK_SETTINGS_PLACE);
            }
            if(!written)return false;
        }
        if(outpost.templeAttachmentCursor<edits.size())return false;
        outpost.templeAttachmentsDone=true;
        JOBS.remove(outpost);
        return true;
    }

    static boolean mayReplace(Edit edit,Voxel actual) {
        if (actual.name.equals(EMPTY)) return !edit.to.name.equals(EMPTY);
        return !actual.equals(edit.to) && edit.from.contains(actual);
    }

    private TempleAttachments() {}
}
