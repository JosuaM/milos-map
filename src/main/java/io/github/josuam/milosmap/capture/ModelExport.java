package io.github.josuam.milosmap.capture;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.mapimage.BlockModels;
import io.github.josuam.milosmap.core.MapStore;
import io.github.josuam.milosmap.core.Pillars;
import io.github.josuam.milosmap.share.PictureExport;
import io.github.josuam.milosmap.share.PillarCells;
import io.github.josuam.milosmap.share.core.Pictures;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Schreibt für die Webseite die Formen aller Blöcke, die keine ganzen sind: dieselben Flächen, die {@link BlockModels} für die Karte
 * im Spiel baut. {@code {"bilder": [PNG 32 x 32, base64], "modelle": [[versetzt, sinkt, [Fläche …]]], "arten": {"Name|Quader": Modell}}},
 * eine Fläche: [Bild, getönt, Licht, 12 Ecken in Sechzehnteln, 8 Stellen im Bild]. Nur der Export ({@code texturen.mjs}) ruft das auf. Spielthread.
 */
public final class ModelExport {
    private ModelExport() {}

    private static final int SIZE = 32;

    public static int run(Minecraft mc, Path file) throws IOException {
        Path temp = Files.createTempDirectory("modelle-");
        MapStore store = new MapStore(temp, 4);
        PaletteBuilder palette = new PaletteBuilder(store);
        JsonArray pictures = new JsonArray(), models = new JsonArray();
        JsonObject kinds = new JsonObject();
        Map<String, Integer> pictureAt = new HashMap<>(), modelAt = new HashMap<>(), spriteAt = new HashMap<>();
        Set<String> seen = new HashSet<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            List<BlockState> states = new ArrayList<>();
            states.add(block.defaultBlockState()); // das Übliche zuerst
            states.addAll(block.getStateDefinition().getPossibleStates());
            for (BlockState state : states) {
                String look = PictureExport.seenAs(mc, state);
                if (look == null) continue;
                byte[] shape = PillarCells.shapeOf(state);
                if (shape.length == 0) continue;
                StringBuilder key = new StringBuilder(look.substring(look.indexOf(':') + 1)).append('|');
                for (int i = 0; i < shape.length; i++) key.append(i > 0 ? "," : "").append(shape[i]);
                if (!seen.add(key.toString())) continue;
                Pillars.Model model = BlockModels.of(mc, state, palette);
                if (model == null) continue;
                JsonArray faces = new JsonArray();
                for (Pillars.Face face : model.faces()) {
                    Integer picture = spriteAt.get(face.sprite());
                    if (picture == null) {
                        String png = picture(store.textureFile(face.sprite()));
                        if (png == null) continue;
                        picture = pictureAt.computeIfAbsent(png, p -> {
                            pictures.add(p);
                            return pictures.size() - 1;
                        });
                        spriteAt.put(face.sprite(), picture);
                    }
                    JsonArray entry = new JsonArray();
                    entry.add(picture);
                    entry.add(face.tinted() ? 1 : 0);
                    entry.add(Math.round(face.light() * 100) / 100f);
                    for (float at : face.at()) entry.add(Math.round(at * 1600) / 100f);
                    for (float uv : face.uv()) entry.add(Math.round(uv * 10000) / 10000f);
                    faces.add(entry);
                }
                if (faces.isEmpty()) continue;
                JsonArray entry = new JsonArray();
                entry.add(model.offset() ? 1 : 0);
                entry.add(model.sink() ? 1 : 0);
                entry.add(faces);
                kinds.addProperty(key.toString(), modelAt.computeIfAbsent(entry.toString(), m -> {
                    models.add(entry);
                    return models.size() - 1;
                }));
            }
        }
        JsonObject all = new JsonObject();
        all.add("bilder", pictures);
        all.add("modelle", models);
        all.add("arten", kinds);
        Files.writeString(file, all.toString());
        return kinds.size();
    }

    /** Die Textur auf 32 x 32 Punkte: vergrößert mit harten Pixeln, verkleinert jeder Punkt aus der Mitte seines Felds. */
    private static String picture(Path texture) throws IOException {
        if (!Files.exists(texture)) return null;
        BufferedImage from = ImageIO.read(texture.toFile());
        if (from == null) return null;
        int w = from.getWidth(), h = Math.min(from.getHeight(), w); // bewegte Texturen: das erste Bild
        // Graue Bilder rechnet Java beim Lesen der Farbe auf eine andere Kurve um (Stein würde fast weiß): dort die Werte selbst nehmen.
        boolean grey = from.getColorModel().getColorSpace().getType() == java.awt.color.ColorSpace.TYPE_GRAY;
        int[] argb = new int[SIZE * SIZE];
        for (int y = 0; y < SIZE; y++)
            for (int x = 0; x < SIZE; x++) {
                int fx = (int) ((x + 0.5) * w / SIZE), fy = (int) ((y + 0.5) * h / SIZE);
                int colour = from.getRGB(fx, fy);
                if (grey) colour = colour & 0xFF000000 | from.getRaster().getSample(fx, fy, 0) * 0x010101;
                argb[y * SIZE + x] = colour;
            }
        return Base64.getEncoder().encodeToString(Pictures.png(argb, SIZE));
    }
}
