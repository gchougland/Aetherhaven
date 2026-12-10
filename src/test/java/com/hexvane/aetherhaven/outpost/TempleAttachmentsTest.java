package com.hexvane.aetherhaven.outpost;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.landmark.LandmarkRotation;
import com.hexvane.aetherhaven.outpost.TempleAttachments.*;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class TempleAttachmentsTest {
    private static Map<String,Template> templates() throws Exception {
        String app=System.getenv("APPDATA");
        assumeTrue(app!=null);
        Path path=Path.of(app,"Hytale/install/pre-release/package/game/latest/Assets.zip");
        assumeTrue(Files.isRegularFile(path));
        Map<String,Template> result=new LinkedHashMap<>();
        try(var zip=new ZipFile(path.toFile())) {
            for(int n=1;n<=9;n++) {
                String id=n==9?"Tower_001":"Bridge_00"+n;
                String source="Server/Prefabs/"+TempleAttachments.VANILLA+(n==9?"Tower/":"Bridge/Geometry/")+"Forgotten_Temple_Portal_"+id+".prefab.json";
                try(var reader=new InputStreamReader(zip.getInputStream(zip.getEntry(source)))) {
                    Document vanilla=new Gson().fromJson(reader,Document.class);
                    Document repaired=Document.read(Path.of("src/main/resources/Server/Prefabs",TempleAttachments.REPAIRED+id+".prefab.json"));
                    assertArrayEquals(new int[]{vanilla.anchorX(),vanilla.anchorY(),vanilla.anchorZ()},
                        new int[]{repaired.anchorX(),repaired.anchorY(),repaired.anchorZ()});
                    result.put(id,new Template(id,vanilla,repaired));
                }
            }
        }
        return result;
    }

    private static final class Site implements View {
        final Map<Pos,String> blocks=new HashMap<>();
        final Map<Pos,Integer> levels=new HashMap<>();
        boolean loaded=true;
        public boolean ready(int x,int y,int z){return loaded;}
        public String name(Pos p){return blocks.getOrDefault(p,"Empty");}
        public int terrain(int x,int z){return levels.getOrDefault(new Pos(x,0,z),104);}
    }
    @Test void findsTheActualLengthsHeightsAndVariantsAtEveryTempleRotation() throws Exception {
        Map<String,Template> templates=templates();
        for(int rootTurn=0;rootTurn<4;rootTurn++)for(boolean spawn:List.of(false,true)) {
            Site site=new Site();
            List<Piece> expected=new ArrayList<>();
            for(int arm=0;arm<3;arm++) {
                int facing=LandmarkRotation.normalize(rootTurn+new int[]{3,2,1}[arm]);
                Pos first=new Pos((arm-1)*10,7,arm==1?-22:-12).world(-55,100,98,rootTurn);
                int length=spawn?5:new int[]{1,3,5}[arm];
                for(int i=0;i<length;i++) {
                    Pos anchor=new Pos(0,0,i*9).world(first.x(),first.y(),first.z(),facing);
                    int y=spawn || i==0?first.y():first.y()+i-2;
                    String id=i==4?"Tower_001":"Bridge_00"+(1+(rootTurn+arm*3+i)%8);
                    Piece piece=new Piece(id,anchor.x(),y,anchor.z(),facing,arm,i);
                    expected.add(piece);
                    site.levels.put(new Pos(piece.x(),0,piece.z()),y);
                    templates.get(id).source.forEach((local,block)->site.blocks.put(local.world(piece.x(),y,piece.z(),facing),block.name()));
                }
            }
            List<Piece> matched=TempleAttachments.discover(site,templates,-55,100,98,rootTurn);
            assertEquals(15,matched.size());
            for (Piece nativePiece : expected) assertEquals(nativePiece,matched.get(5*nativePiece.arm()+nativePiece.index()));
            assertEquals(12*32+3*96, TempleAttachments.fullRockCost(matched));
            int radius=TempleAttachments.radius(matched,templates,-55,98,32);
            for(Piece piece:expected) {
                var bounds=templates.get(piece.id()).bounds.placed(piece.x(),piece.y(),piece.z(),piece.turn());
                for(int x:List.of(bounds.minX(),bounds.maxX()))for(int z:List.of(bounds.minZ(),bounds.maxZ()))
                    assertTrue(OutpostTerritory.inRing(-55,98,radius,x,z));
            }
            site.loaded=false;
            assertNull(TempleAttachments.discover(site,templates,-55,100,98,rootTurn));
        }
    }

    @Test void aBlankSiteGetsCompleteBridgesAndTowersAndResumesFromKnownPieces() throws Exception {
        var templates = templates();
        Site site = new Site();
        Piece old = new Piece("Bridge_008", -10, 107, -12, 3, 0, 0);
        List<Piece> pieces = TempleAttachments.discover(site,templates,0,100,0,0,List.of(old));
        assertEquals(old,pieces.getFirst());
        List<Edit> edits = TempleAttachments.buildEdits(pieces,templates);
        Map<Pos,Voxel> built = new HashMap<>();
        for (Edit edit : edits) {
            if (TempleAttachments.mayReplace(edit,TempleAttachments.AIR)) built.put(edit.at(),edit.to());
            assertFalse(TempleAttachments.mayReplace(edit,edit.to()),"repeat edit at "+edit.at());
        }
        for (Piece piece : pieces) {
            if (piece.index() < 4) {
                for (int z=1;z<=9;z++) for (int x=-1;x<=1;x++) {
                    Pos deck = new Pos(x,2,z).world(piece.x(),piece.y(),piece.z(),piece.turn());
                    assertNotNull(built.get(deck),"missing bridge deck "+deck);
                }
            } else {
                var template = templates.get(piece.id());
                // The build must include unchanged native masonry as well as the repair overlay.
                long restored = template.source.entrySet().stream()
                    .filter(e -> !template.overlay.containsKey(e.getKey()))
                    .filter(e -> {
                        Pos p = e.getKey().world(piece.x(),piece.y(),piece.z(),piece.turn());
                        Voxel actual = built.get(p);
                        return actual != null && actual.name().equals(e.getValue().name());
                    }).count();
                assertTrue(restored > 1000, "missing tower structure on arm "+piece.arm());
            }
        }
        // A completed, saved plan retains its identities even with no chunks currently loaded.
        site.loaded=false;
        assertEquals(pieces,TempleAttachments.discover(site,templates,0,100,0,0,pieces));
        assertNull(TempleAttachments.discover(site,templates,0,100,0,0,List.of(old)));
    }

    @Test void joinsTheDeckToTheMeasuredNextHeightAndPreservesUnrelatedBlocks() throws Exception {
        var templates=templates();
        var pieces=List.of(new Piece("Bridge_007",0,100,0,0,0,0),new Piece("Bridge_003",0,103,9,0,0,1));
        var edits=TempleAttachments.buildEdits(pieces,templates);
        for(int z=7;z<=9;z++) {
            int row=z;
            assertTrue(edits.stream().anyMatch(e->e.at().equals(new Pos(0,102+row-6,row)) && e.to().name().startsWith("Rock_Marble_Brick")));
        }
        for(var edit:edits) {
            assertFalse(TempleAttachments.mayReplace(edit,new Voxel("Furniture_Crude_Chest_Small",0,0)));
            assertFalse(TempleAttachments.mayReplace(edit,new Voxel("Soil_Dirt",0,0)));
        }
        var o=new OutpostRecord(UUID.randomUUID(),UUID.randomUUID(),0,0,64,64);
        o.templePieces=pieces;o.templeAttachmentCursor=17;
        var roundtrip=new Gson().fromJson(new Gson().toJson(o),OutpostRecord.class);
        assertEquals(pieces,roundtrip.templePieces);
        assertEquals(17,roundtrip.templeAttachmentCursor);
    }

    @Test void towerStairsHaveHeadroomAndThePavilionFloorOnlyOpensOverTheFlights() throws Exception {
        Template tower = templates().get("Tower_001");
        var restored = new HashMap<>(tower.source);
        restored.putAll(tower.overlay);
        String stairs = "Rock_Marble_Brick_Stairs";
        String landing = "Rock_Marble_Brick_Smooth";
        for (int x = -1; x <= 1; x++) {
            for (int z = -4; z <= 1; z++) assertTowerTread(restored, x, z + 6, z, stairs, 2);
        }
        for (int x = -2; x <= 2; x++) assertTowerTread(restored, x, 7, 2, landing, 0);
        for (int side : List.of(-2, 2)) {
            assertTowerTread(restored, side, 8, 1, stairs, 0);
            assertTowerTread(restored, side, 9, 0, stairs, 0);
            assertTowerTread(restored, side, 9, -1, landing, 0);
            assertTowerTread(restored, side / 2, 10, -1, stairs, side < 0 ? 3 : 1);
        }
        assertTowerTread(restored, 0, 10, -1, landing, 0);
        assertTowerTread(restored, 0, 11, -2, stairs, 0);
        // Both pin locations and their neighbouring floor belong to the intact deck.
        for (var cell : tower.source.entrySet()) {
            Pos p = cell.getKey();
            if (p.y() != 12 || cell.getValue().name().equals(TempleAttachments.EMPTY)) continue;
            int z = p.z() - 7;
            boolean overStairs = z == -1 && Math.abs(p.x()) <= 2
                || Math.abs(p.x()) == 2 && (z == 0 || z == 1);
            assertEquals(overStairs, restored.get(p).name().equals(TempleAttachments.EMPTY), p.toString());
        }
    }

    private static void assertTowerTread(Map<Pos,Voxel> cells, int x, int y, int z, String name, int rotation) {
        // Tower asset coordinates relative to its raw anchor (0, -1, -7).
        Pos floor = new Pos(x, y + 1, z + 7);
        assertEquals(new Voxel(name, rotation, 0), cells.get(floor), floor.toString());
        // The player's 1.85-block body can straddle the next half-height riser.
        for (int h = 1; h <= 3; h++) {
            Pos above = new Pos(floor.x(), floor.y() + h, floor.z());
            assertEquals(TempleAttachments.AIR.name(), cells.getOrDefault(above, TempleAttachments.AIR).name(), above.toString());
        }
    }

    @Test void upperPillarCapitalsFlareTowardTheCeilingInEveryOverworldTemple() throws Exception {
        String app = System.getenv("APPDATA");
        assumeTrue(app != null);
        Path assets = Path.of(app, "Hytale/install/pre-release/package/game/latest/Assets.zip");
        assumeTrue(Files.isRegularFile(assets));
        Path server = Path.of("src/main/resources/Server");
        try (var zip = new ZipFile(assets.toFile())) {
            for (String biome : List.of("Grasslands", "Drylands", "Snowlands", "Firelands")) {
                String temple = "Forgotten_Temple_" + biome;
                var overlay = Document.read(server.resolve("Prefabs/Aetherhaven/Temples/" + temple + "_Restored.prefab.json"));
                try (var reader = Files.newBufferedReader(server.resolve("Aetherhaven/Landmarks/" + temple + ".json"))) {
                    var sources = com.google.gson.JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("prefabs");
                    for (var source : sources) {
                        String path = source.getAsString();
                        try (var raw = new InputStreamReader(zip.getInputStream(zip.getEntry("Server/Prefabs/" + path)))) {
                            var cells = new Gson().fromJson(raw, Document.class).cells();
                            cells.putAll(overlay.cells());
                            assertTrue(checkCapitals(cells, path) > 0);
                        }
                    }
                }
            }
        }
        Template tower = templates().get("Tower_001");
        var cells = new HashMap<>(tower.source);
        cells.putAll(tower.overlay);
        assertEquals(8, checkCapitals(cells, tower.id));
    }

    private static int checkCapitals(Map<Pos,Voxel> cells, String prefab) {
        int capitals = 0;
        for (var entry : cells.entrySet()) {
            Pos at = entry.getKey();
            Voxel cap = entry.getValue();
            if (!cap.name().endsWith("_Pillar_Base")) continue;
            if (cap.name().equals(cells.getOrDefault(new Pos(at.x(), at.y()+1, at.z()), TempleAttachments.AIR).name())) continue;
            // Some capitals are stacked moldings. The outermost course must meet the ceiling broad side up.
            int y = at.y() - 1;
            while (cap.name().equals(cells.getOrDefault(new Pos(at.x(), y, at.z()), TempleAttachments.AIR).name())) y--;
            String shaft = cap.name().replace("_Pillar_Base", "_Pillar_Middle");
            if (!shaft.equals(cells.getOrDefault(new Pos(at.x(), y, at.z()), TempleAttachments.AIR).name())) continue;
            assertEquals(2, cap.rotation() / 4, prefab + " capital at " + at);
            capitals++;
        }
        return capitals;
    }
}
