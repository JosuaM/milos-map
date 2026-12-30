package io.github.josuam.milosmap.core;

import static io.github.josuam.milosmap.core.SelfTest.*;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;

/** Selbsttest für Licht, Relief, Wasser und Fernfarben. */
final class LightSelfTest {
    private LightSelfTest() {}

    /** Die Beleuchtung: eben bleibt unverändert, Türme werfen Schatten nach Südosten, Gruben sind dunkler, auch über Kachelränder. */
    static void lighting() throws Exception {
        Light flat = new Light((x, z) -> 64, 40, 100);
        flat.at(0, 0, 64, false, true);
        if (flat.light(0.5f, 0.5f, 0.1f) != 1 || flat.shade(0.5f, 0.5f) != 0) throw new IllegalStateException("Flat ground is not neutral");
        Light tower = new Light((x, z) -> x == 0 && z == 0 ? 72 : 64, 40, 100);
        tower.at(2, 1, 64, false, true);
        float behind = tower.shade(0.5f, 0.5f);
        tower.at(-2, -1, 64, false, true);
        if (behind <= 0.05f || tower.shade(0.5f, 0.5f) != 0) throw new IllegalStateException("The shadow falls the wrong way");
        tower.at(0, 0, 72, false, true);
        if (tower.light(0.02f, 0.5f, 0.1f) <= tower.light(0.98f, 0.5f, 0.1f)) throw new IllegalStateException("A raised block has no edges");
        Light pit = new Light((x, z) -> Math.abs(x) < 2 && Math.abs(z) < 2 ? 58 : 64, 40, 100);
        pit.at(0, 0, 58, false, false);
        if (pit.light(0.5f, 0.5f, 0) >= 0.95f) throw new IllegalStateException("A pit is not darker");
        // Schnee brennt nicht aus: Aufhellen nähert sich Weiß nur an, Abdunkeln multipliziert, eben bleibt die Farbe.
        if (Light.lit(250, 1.15f, 255) > 255 || Light.lit(250, 1, 255) != 250 || Light.lit(200, 0.5f, 255) != 100) throw new IllegalStateException("Light clips");
        Light missing = new Light((x, z) -> Short.MIN_VALUE, 40, 100);
        missing.at(0, 0, 64, false, true);
        if (missing.light(0.5f, 0.5f, 0.1f) != 1 || missing.shade(0.5f, 0.5f) != 0) throw new IllegalStateException("Unknown heights change the light");
        // Über einem Höhenfeld (Kartenbilder) und über die Schnittstelle (Export) kommt dasselbe heraus.
        int side = 64, margin = 21;
        short[] ground = new short[side * side];
        java.util.Random rough = new java.util.Random(11);
        for (int i = 0; i < ground.length; i++) ground[i] = rough.nextInt(20) == 0 ? Short.MIN_VALUE : (short) (60 + rough.nextInt(12));
        Light quick = new Light(ground, side, margin, 40, 100);
        Light general = new Light((x, z) -> x + margin < 0 || z + margin < 0 || x + margin >= side || z + margin >= side
                ? Short.MIN_VALUE : ground[(z + margin) * side + x + margin], 40, 100);
        for (int z = -margin; z < side - margin; z++) {
            for (int x = -margin; x < side - margin; x++) {
                quick.at(x, z, 64, false, true);
                general.at(x, z, 64, false, true);
                if (quick.light(0.1f, 0.9f, 0.1f) != general.light(0.1f, 0.9f, 0.1f) || quick.shade(0.3f, 0.6f) != general.shade(0.3f, 0.6f)) {
                    throw new IllegalStateException("The two ways light differently at " + x + " " + z);
                }
            }
        }
        // Übersicht einer Kachel: Eine Mauer am Ostrand der westlichen Nachbarkachel beschattet ihren Westrand.
        Path folder = Files.createTempDirectory("milosmap-light");
        MapStore store = new MapStore(folder, 8);
        short stone = (short) store.palette.idFor("minecraft/block/stone", Palette.OPAQUE, 0xFF808080, "stone");
        Region west = new Region(-1, 0), here = new Region(0, 0);
        for (int z = 0; z < Region.SIZE; z++) {
            for (int x = 0; x < Region.SIZE; x++) {
                west.set(Region.index(x, z), new short[] {0, 0, stone}, new short[] {0, 0, (short) (x == Region.SIZE - 1 ? 74 : 64)}, new int[] {0, 0, 0xFFFFFF});
                here.set(Region.index(x, z), new short[] {0, 0, stone}, new short[] {0, 0, 64}, new int[] {0, 0, 0xFFFFFF});
            }
        }
        store.keep("minecraft_overworld", west);
        store.keep("minecraft_overworld", here);
        Textures textures = new Textures(store);
        Overview.Shading shading = new Overview.Shading(40, 100, (dx, dz) -> store.heights("minecraft_overworld", dx, dz));
        int[] lit = Overview.colors(here, textures, 1, shading), plain = Overview.colors(here, textures);
        int edge = 100 * Region.SIZE + 2, middle = 100 * Region.SIZE + 200;
        if ((lit[edge] & 255) >= (lit[middle] & 255) - 8) throw new IllegalStateException("No shadow across the tile edge");
        if (lit[middle] != plain[middle]) throw new IllegalStateException("Light changed flat ground");
        if ((Overview.colors(here, textures, 4, new Overview.Shading(40, 100, null))[0] & 0xFF000000) == 0) {
            throw new IllegalStateException("The coarse lit picture is empty");
        }
        long before = store.surroundingStamp("minecraft_overworld", 0, 0);
        west.set(0, new short[] {0, 0, stone}, new short[] {0, 0, 90}, new int[] {0, 0, 0xFFFFFF});
        west.write(folder.resolve("minecraft_overworld").resolve("r.-1.0.hrm"));
        if (new MapStore(folder, 8).surroundingStamp("minecraft_overworld", 0, 0) == before) {
            throw new IllegalStateException("A changed neighbour keeps the old lit image");
        }
    }

    /** Hänge verlaufen weich, um Plattformen liegt kein Saum, und die Morgensonne wirft die Schatten nach Westen. */
    static void softLightAndSun() {
        java.util.Random rough = new java.util.Random(3);
        int[] hill = new int[40];
        for (int i = 1; i < hill.length; i++) hill[i] = hill[i - 1] + rough.nextInt(2); // Stufen von höchstens einem Block
        Light slope = new Light((x, z) -> 64 + hill[Math.floorMod(x + z / 2, 40)], 0, 100);
        for (int x = 8; x < 30; x++) {
            slope.at(x, 0, 64 + hill[x], false, true);
            float east = slope.light(1, 0.5f, 0.1f);
            slope.at(x + 1, 0, 64 + hill[x + 1], false, true);
            float west = slope.light(0, 0.5f, 0.1f);
            require(Math.abs(east - west) < 0.02f, "no hard edge on a slope at " + x + ": " + east + " / " + west);
        }
        Light platform = new Light((x, z) -> x < 0 ? 72 : 64, 0, 100);
        for (int x = 2; x < 12; x++) { // direkt an der Wand darf es etwas dunkler sein, weiter weg gar nicht
            platform.at(x, 0, 64, false, true);
            float beside = platform.light(0.5f, 0.5f, 0.1f);
            require(x < 6 ? beside > 0.8f : beside == 1, "no rim of shade beside a platform at " + x + ": " + beside);
        }
        // Ein Baum (schmaler als das Gelände) ändert das Relief ringsum nicht, ein langer Hang wird eine ruhige Fläche.
        Light tree = new Light((x, z) -> Math.abs(x) < 2 && Math.abs(z) < 2 ? 70 : 64, 0, 100);
        tree.at(-6, -6, 64, false, false);
        require(tree.light(0.5f, 0.5f, 0) == 1, "a tree does not shade the ground around it");
        Light ramp = new Light((x, z) -> 64 + Math.floorDiv(x, 3), 0, 100);
        ramp.at(40, 0, 64 + 13, false, false);
        float one = ramp.light(0.5f, 0.5f, 0);
        ramp.at(41, 0, 64 + 13, false, false);
        require(one > 1.02f && Math.abs(one - ramp.light(0.5f, 0.5f, 0)) < 0.03f, "a slope towards the light is evenly brighter: " + one);
        require(Light.sunStep(0) == Light.SUN_MORNING && Light.sunStep(23500) == Light.SUN_MORNING && Light.sunStep(6000) == Light.SUN_NOON
                && Light.sunStep(10000) == Light.SUN_EVENING && Light.sunStep(18000) == Light.SUN_FIXED, "sun steps");
        Light.Heights tower = (x, z) -> x == 0 && z == 0 ? 72 : 64;
        Light morning = new Light(tower, 40, 100, Light.SUN_MORNING), evening = new Light(tower, 40, 100, Light.SUN_EVENING);
        morning.at(-3, 2, 64, false, true);
        evening.at(-3, 2, 64, false, true);
        require(morning.shade(0.5f, 0.5f) > 0.05f && evening.shade(0.5f, 0.5f) == 0, "the morning shadow falls to the west");
        // Zeitmaß: ein Detailstück bei 8 Bildpunkten je Block über rauem Gelände.
        int side = 32 + 2 * Light.margin(100), margin = Light.margin(100);
        short[] ground = new short[side * side];
        for (int i = 0; i < ground.length; i++) ground[i] = (short) (60 + rough.nextInt(4));
        float sum = 0;
        long best = Long.MAX_VALUE;
        for (int run = 0; run < 20; run++) {
            long start = System.nanoTime();
            Light light = new Light(ground, side, margin, 40, 100);
            for (int z = 0; z < 32; z++) for (int x = 0; x < 32; x++) {
                light.at(x, z, ground[(z + margin) * side + x + margin], false, true);
                for (int p = 0; p < 64; p++) sum += light.light((p % 8 + 0.5f) / 8, (p / 8 + 0.5f) / 8, 0.125f) + light.shade((p % 8 + 0.5f) / 8, (p / 8 + 0.5f) / 8);
            }
            best = Math.min(best, System.nanoTime() - start);
        }
        require(sum > 0, "light computed");
        System.out.println("  light  piece of 32 blocks at 8 px: " + best / 1000 + " µs");
    }

    /** Ein Haus und ein Baum auf flachem Boden: alle Wände da, Oberseiten lückenlos, die Maus trifft das Dach. */
    static void relief() {
        int n = 32, wide = n + 2 * Relief3d.MARGIN;
        float[] heights = new float[wide * wide];
        byte[] kind = new byte[wide * wide];
        Arrays.fill(heights, 64);
        for (int z = 10; z < 20; z++) for (int x = 8; x < 20; x++) heights[(z + Relief3d.MARGIN) * wide + x + Relief3d.MARGIN] = 70;
        Relief3d.Mesh house = Relief3d.mesh(heights, kind, n, (x, z, part, depth) -> 5);
        int blocks = 0, walls = 0;
        float[] corners = house.corners();
        for (int i = 0, last = 3 * Relief3d.Mesh.NUMBERS; i < corners.length; i += 4 * Relief3d.Mesh.NUMBERS) {
            if (corners[i + 5] == Relief3d.FLAT) blocks += Math.round((corners[i + last] - corners[i]) * (corners[i + last + 1] - corners[i + 1]));
            else if (corners[i + 5] != Relief3d.BEHIND) walls++;
        }
        require(blocks == n * n && walls == 2 * (10 + 12) * 6, "house walls down to the ground");
        require(house.over()[12 * n + 10] == 70 && house.over()[0] == 64 && house.terrain()[0] == 64 && house.peaks()[3 * n / 4 + 3] == 70 && house.lows()[0] == 64, "heights of a piece");
        for (int z = 24; z < 29; z++) for (int x = 24; x < 29; x++) {
            heights[(z + Relief3d.MARGIN) * wide + x + Relief3d.MARGIN] = 70;
            kind[(z + Relief3d.MARGIN) * wide + x + Relief3d.MARGIN] = Relief3d.LEAVES;
        }
        int[] seen = new int[Relief3d.Part.values().length];
        Relief3d.mesh(heights, kind, n, (x, z, part, depth) -> { seen[part.ordinal()]++; return 0; });
        require(seen[Relief3d.Part.FLOOR.ordinal()] == 25 && seen[Relief3d.Part.TRUNK.ordinal()] == 4 * 5, "floor and one trunk under a tree");
        require(!Camera3d.shown(6, 1080) && Camera3d.shown(6.1, 1080) && !Camera3d.shown(12, 2160) && Camera3d.tilt(6, 100, 100, 0, 0) == 0 && Camera3d.tilt(9, 100, 100, 0, 0) > 0
                && Camera3d.tilt(20, 60, 60, 80, 0) < Camera3d.tilt(20, 60, 60, 0, 0) && Camera3d.plants(12, 1080) == 1 && Camera3d.plants(24, 1080) == 0, "camera by zoom and height");
        // Die Bildmitte liegt weit im Osten: Das Dach rückt nach Westen über den Boden daneben, der Boden bleibt an seinem Platz.
        Camera3d camera = new Camera3d();
        camera.fields(java.util.List.of(new Camera3d.Field(0, 0, house), new Camera3d.Field(n, 0, Relief3d.mesh(flat(wide), new byte[wide * wide], n, (x, z, part, depth) -> 0))));
        camera.follow(40, 15, 20, 1920, 1080, 1920, 1080, 0, 0);
        require(Math.abs(camera.level() - 64) < 1.5 && camera.tilt() > 0, "camera stands above the ground: " + camera.level());
        double[] roof = camera.shift(8.5, 15.5), hit = camera.pointed(roof[0], roof[1]), wall = camera.pointed(roof[0] - 0.2, roof[1]);
        require(roof[0] < 8.5 && Math.abs(hit[0] - 8.5) < 0.01 && Math.abs(hit[1] - 15.5) < 0.01 && wall[0] >= 8, "the pointer hits the leaning roof");
        double[] ground = camera.pointed(2, 15);
        require(Math.abs(ground[0] - 2) < 1, "the pointer hits the ground");
        require(camera.placed(8.5, 15.5, 71)[0] == roof[0] && camera.placed(-500, 3, 90)[0] == -500, "markers stand on the roof, and stay in place where nothing is known");
        camera.reset();
        require(camera.shift(8.5, 15.5)[0] == 8.5 && camera.pointed(3, 4)[0] == 3, "flat again");
        require(Relief3d.below("minecraft:oak_stairs", 1).contains("minecraft:oak_planks") && Relief3d.below("minecraft:grass_block", 2).contains("minecraft:dirt")
                && Relief3d.below("minecraft:stone", 3).isEmpty() && Relief3d.trunk("minecraft:birch_leaves").equals("minecraft:birch_log"), "what walls are made of");
    }

    static float[] flat(int wide) {
        float[] heights = new float[wide * wide];
        Arrays.fill(heights, 64);
        return heights;
    }

    /** Seerosen und geflutete Pflanzen haben die Höhe der Wasseroberfläche; Felder werden nicht glattgezogen und lassen keine Streifen. */
    static void waterAndFields() throws Exception {
        MapStore store = new MapStore(Files.createTempDirectory("milosmap-water"), 8);
        short water = (short) store.palette.idFor("t/water", Palette.WATER, 0x3F76E4, "minecraft:water");
        short lily = (short) store.palette.idFor("t/lily", 0, 0x20801F, "minecraft:lily_pad");
        short kelp = (short) store.palette.idFor("t/kelp", 0, 0x508030, "minecraft:kelp");
        short sand = (short) store.palette.idFor("t/sand", Palette.OPAQUE, 0xDBD3A0, "minecraft:sand");
        Region region = new Region(0, 0);
        region.set(0, new short[] {lily, water, sand}, new short[] {63, 62, 50}, new int[] {0, 0, 0});
        region.set(1, new short[] {kelp, 0, sand}, new short[] {62, 0, 50}, new int[] {0, 0, 0});
        region.set(2, new short[] {water, kelp, sand}, new short[] {62, 62, 50}, new int[] {0, 0, 0});
        for (int i = 0; i < 3; i++) require(region.surfaceHeight(i, store.palette) == 62, "water surface in column " + i);
        // Feld: ein dichtes Gewächs behält nah gezeichnet sein Muster.
        writeNoiseTexture(store, "t/soil", 0x6B3A20, 20);
        writePlantTexture(store, "t/wheat");
        short soil = (short) store.palette.idFor("t/soil", Palette.OPAQUE, 0x6B3A20, "minecraft:farmland");
        short wheat = (short) store.palette.idFor("t/wheat", 0, 0xB0A030, "minecraft:wheat");
        Region field = new Region(0, 0);
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            field.set(Region.index(x, z), new short[] {wheat, 0, soil}, new short[] {64, 0, 63}, new int[] {0xFFFFFF, 0, 0xFFFFFF});
        }
        store.keep("minecraft_overworld", field);
        int[] near = new MapPiece(store).draw("minecraft_overworld", 4, 4, 4, 8, 0, 100);
        require(Arrays.stream(near).distinct().count() > 2, "a field is not drawn in one colour");
        // Gewächs aus zwei quer stehenden Flächen: kein durchsichtiger Streifen am Blockrand.
        int[] yellow = new int[256];
        Arrays.fill(yellow, 0xFFC0A030);
        float[][] uv = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
        java.util.List<TopView.Face> crop = new java.util.ArrayList<>();
        for (float z : new float[] {0.25f, 0.75f}) crop.add(new TopView.Face(new float[][] {{0, 1, z}, {0, 0, z}, {1, 0, z}, {1, 1, z}}, uv, yellow, 16, false));
        TopView.View grown = TopView.draw(crop);
        for (int x = 0; x < 16; x++) require((grown.argb()[x] >>> 24) > 0 && (grown.argb()[15 * 16 + x] >>> 24) > 0, "no stripe at the edge of a crop");
        require(Arrays.stream(grown.argb()).anyMatch(c -> (c >>> 24) < 255), "a crop stays see-through for the map");
    }

    /** Weit draußen hat jeder Block dieselbe Farbe wie der Durchschnitt des nah gezeichneten: Wasser, Laub, Pflanzen und Glas. */
    /** Aus Xaero: Seerosen ohne Wasser darunter und Seegras ohne Wasser darum bekommen es beim Laden. */
    static void missingWater() throws Exception {
        MapStore store = new MapStore(Files.createTempDirectory("water"), 2);
        short water = (short) store.palette.idFor("water", Palette.WATER, 1, "minecraft:water");
        short lily = (short) store.palette.idFor("lily", 0, 1, "minecraft:lily_pad");
        short grass = (short) store.palette.idFor("seagrass", 0, 1, "minecraft:seagrass");
        short sand = (short) store.palette.idFor("sand", Palette.OPAQUE, 1, "minecraft:sand");
        Region r = store.region("minecraft_overworld", 0, 0, true);
        r.set(0, new short[] {lily, 0, sand}, new short[] {63, 0, 62}, new int[3]);
        r.set(1, new short[] {grass, 0, sand}, new short[] {62, 0, 61}, new int[3]);
        store.keep("minecraft_overworld", r);
        store.saveAll();
        Region read = new MapStore(store.root(), 2).readRegion("minecraft_overworld", 0, 0);
        require(read.paletteId[0][0] == lily && read.paletteId[1][0] == water && read.height[1][0] == 62, "water below a lily pad");
        require(read.paletteId[0][1] == water && read.paletteId[1][1] == grass && read.paletteId[2][1] == sand, "water above seagrass");
    }

    static void farColours() throws Exception {
        MapStore store = new MapStore(Files.createTempDirectory("milosmap-far"), 8);
        writeNoiseTexture(store, "t/stone", 0x7F7F7F, 12);
        writeWaterTexture(store, "t/water", 0xB0B0B0, 180);
        writeLeavesTexture(store, "t/leaves");
        writePlantTexture(store, "t/plant");
        BufferedImage pane = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < 16; i++) { pane.setRGB(i, 0, 0xFFE0F0F8); pane.setRGB(0, i, 0xFFE0F0F8); }
        save(store, "t/glass", pane);
        String[] names = {"t/water", "t/leaves", "t/plant", "t/glass", "t/stone"};
        int[] flags = {Palette.WATER, Palette.LEAVES, 0, 0, Palette.OPAQUE};
        int[] tints = {0x3F76E4, 0x59AE30, 0xFFFFFF, 0xFFFFFF, 0xFFFFFF};
        short stone = (short) store.palette.idFor("t/stone", Palette.OPAQUE, 0x7F7F7F, "stone");
        Region region = new Region(0, 0);
        for (int n = 0; n < names.length; n++) {
            // Die gemerkte Durchschnittsfarbe ist absichtlich falsch: es zählt das Bild.
            short id = n == 4 ? stone : (short) store.palette.idFor(names[n], flags[n], 0xFF00FF, names[n]);
            for (int z = 0; z < 16; z++) for (int x = n * 16; x < n * 16 + 16; x++) {
                region.set(Region.index(x, z), new short[] {id, 0, stone}, new short[] {64, 0, (short) (n == 0 ? 58 : 64)}, new int[] {tints[n], 0, 0xFFFFFF});
            }
        }
        store.keep("minecraft_overworld", region);
        int[] far = Overview.colors(region, new Textures(store));
        for (int n = 0; n < names.length; n++) {
            int[] near = new MapPiece(store).draw("minecraft_overworld", n * 16 + 8, 8, 1, 16, 0, 100);
            int seen = far[8 * Region.SIZE + n * 16 + 8];
            for (int shift = 0; shift <= 16; shift += 8) {
                int sum = 0;
                for (int c : near) sum += c >> shift & 255;
                if (Math.abs(sum / near.length - (seen >> shift & 255)) > 3) {
                    throw new IllegalStateException(names[n] + " looks different from far away: " + Integer.toHexString(seen) + ", near " + sum / near.length + " at bit " + shift);
                }
            }
        }
    }
}
