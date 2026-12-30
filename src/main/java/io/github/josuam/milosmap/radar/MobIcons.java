package io.github.josuam.milosmap.radar;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.josuam.milosmap.mixin.AgeableMobRendererAccessor;
import io.github.josuam.milosmap.mixin.ChickenRendererAccessor;
import io.github.josuam.milosmap.mixin.CowRendererAccessor;
import io.github.josuam.milosmap.mixin.PigRendererAccessor;
import io.github.josuam.milosmap.mixin.SulfurCubeRendererAccessor;
import io.github.josuam.milosmap.mixin.TropicalFishRendererAccessor;
import io.github.josuam.milosmap.mixin.ZombieNautilusRendererAccessor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.model.AdultAndBabyModelPair;
import net.minecraft.client.model.Model;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.AgeableMobRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.ChickenRenderState;
import net.minecraft.client.renderer.entity.state.CowRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.entity.state.NautilusRenderState;
import net.minecraft.client.renderer.entity.state.PigRenderState;
import net.minecraft.client.renderer.entity.state.TropicalFishRenderState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.fish.TropicalFish;
import org.joml.Matrix3x2f;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Das Gesicht einer Kreatur, aus ihrem Modell und ihrer Textur: die nach vorn zeigenden Flächen des Kopfes (ohne Kopf: des
 * ganzen Körpers). Dadurch stimmt es auch für Spielarten und Ressourcenpakete. Kleine Tiere, die von vorn kaum zu erkennen
 * sind ({@link #FROM_SIDE}), sieht man ganz von der Seite. Ohne Ergebnis zeigt die Karte einen Punkt.
 */
public final class MobIcons {
    private static final Logger LOG = LoggerFactory.getLogger("milos_map");
    /** Ganze Zahlen je Modellblock. */
    private static final float UNITS = 16 * 16;

    private static final Set<String> FROM_SIDE = Set.of("parrot", "armadillo", "tropical_fish", "salmon", "cod");
    /** Seite des Quadrats, das bei schrägen Flächen auf ihr Parallelogramm gezogen wird. */
    private static final int SQUARE = 256;

    /**
     * Eine Fläche im Bild; {@code x0..y1} umschließt sie. {@code slant}: bei der Seitenansicht liegt sie oft schräg und wird
     * dann aus einem Quadrat verzogen, sonst {@code null}.
     */
    private record Face(int x0, int y0, int x1, int y1, float u0, float u1, float v0, float v1, float depth, Matrix3x2f slant) {}

    /**
     * Ein fertiges Gesicht; Ecke {@code left/top}, Maße und {@code texel} (ein Punkt der Textur) in denselben Einheiten wie die
     * Flächen.
     */
    private record Icon(Identifier texture, List<Face> faces, int left, int top, int width, int height, float texel, int tint) {
        Icon tinted(int color) { return new Icon(texture, faces, left, top, width, height, texel, color); }
    }

    private record Shape(Object model, Identifier texture, boolean side) {}

    private static final Icon NONE = new Icon(null, List.of(), 0, 0, 0, 0, 1, -1);
    private static final Map<Shape, Icon> SHAPES = new HashMap<>();
    private static final Map<Entity, Icon> ENTITIES = new WeakHashMap<>();
    private static boolean reported;

    private MobIcons() {}

    /** Zeichnet die Kreatur um {@code (0, 0)}, {@code size} Punkte groß, ohne Rahmen; als Punkt in der Farbe ihrer Art. */
    /** Ab so vielen Blöcken Höhenunterschied steht ein Pfeil an der Kreatur. */
    public static final int LEVEL_APART = 3;

    /** -1: tiefer als du, 1: höher, 0: etwa auf deiner Höhe (oder ausgeschaltet). Gezeichnet um die Mitte der Kreatur. */
    public static int level(GuiGraphicsExtractor g, Radar.Spot spot, int size) {
        var player = Minecraft.getInstance().player;
        if (player == null || !RadarSettings.levels()) return 0;
        double apart = spot.entity().getY() - player.getY();
        if (Math.abs(apart) < LEVEL_APART) return 0;
        boolean up = apart > 0;
        // Ein kleines Dreieck rechts neben dem Kopf: oben rechts nach oben, unten rechts nach unten.
        int x = size / 2 + 3, y = up ? -3 : 0;
        for (int row = 0; row < 3; row++) {
            int half = up ? row : 2 - row;
            g.fill(x - half - 1, y + row - (row == 0 && up ? 1 : 0), x + half + 2, y + row + 1 + (row == 2 && !up ? 1 : 0), 0xFF101010);
        }
        for (int row = 0; row < 3; row++) {
            int half = up ? row : 2 - row;
            g.fill(x - half, y + row, x + half + 1, y + row + 1, up ? 0xFFFFD060 : 0xFF80C8FF);
        }
        return up ? 1 : -1;
    }

    public static void draw(GuiGraphicsExtractor g, Radar.Spot spot, int size) {
        Icon icon = RadarSettings.heads() && spot.kind() != RadarSettings.Kind.ITEMS ? of(spot.entity()) : NONE;
        g.pose().pushMatrix();
        if (icon == NONE) {
            g.pose().scale(0.5f, 0.5f);
            g.fill(-size + 1, -size + 1, size - 1, size - 1, 0xFF101010);
            g.fill(-size + 2, -size + 2, size - 2, size - 2, spot.kind().color);
            g.pose().popMatrix();
            return;
        }
        // Pixelgenau: in Bildschirmpunkten zeichnen, jeder Punkt der Textur gleich viele davon, die Ecke auf einem ganzen Punkt.
        float screen = (float) Minecraft.getInstance().getWindow().getGuiScale();
        Vector2f middle = g.pose().transformPosition(new Vector2f());
        // Eher aufrunden: Abgerundet wäre ein schmaler Kopf (Kälte-Huhn) sonst nur halb so groß wie die anderen.
        int each = Math.max(1, (int) Math.ceil(size * g.pose().m00() * screen * icon.texel() / Math.max(icon.width(), icon.height()) - 0.35f));
        float scale = each / icon.texel();
        int x = Math.round(middle.x * screen - icon.width() * scale / 2), y = Math.round(middle.y * screen - icon.height() * scale / 2);
        g.pose().identity();
        g.pose().scale(1 / screen, 1 / screen);
        g.pose().translate(x, y);
        for (Face face : icon.faces()) {
            if (face.slant() == null) {
                g.blit(icon.texture(), Math.round((face.x0() - icon.left()) * scale), Math.round((face.y0() - icon.top()) * scale),
                        Math.round((face.x1() - icon.left()) * scale), Math.round((face.y1() - icon.top()) * scale),
                        face.u0(), face.u1(), face.v0(), face.v1());
                continue;
            }
            g.pose().pushMatrix();
            g.pose().scale(scale, scale);
            g.pose().translate(-icon.left(), -icon.top());
            g.pose().mul(face.slant());
            g.blit(GuiPipeline.TEXTURED, icon.texture(), 0, 0, face.u0() * SQUARE, face.v0() * SQUARE, SQUARE, SQUARE,
                    Math.round((face.u1() - face.u0()) * SQUARE), Math.round((face.v1() - face.v0()) * SQUARE), SQUARE, SQUARE, icon.tint());
            g.pose().popMatrix();
        }
        g.pose().popMatrix();
    }

    private static Icon of(Entity entity) {
        Icon icon = ENTITIES.get(entity);
        if (icon == null) {
            try {
                icon = build(entity);
            } catch (RuntimeException e) {
                if (!reported) LOG.warn("No head for {}", entity.getType(), e);
                reported = true;
                icon = NONE;
            }
            ENTITIES.put(entity, icon);
        }
        return icon;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Icon build(Entity entity) {
        var renderer = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity);
        if (!(renderer instanceof LivingEntityRenderer living)) return NONE;
        LivingEntityRenderState state = (LivingEntityRenderState) ((net.minecraft.client.renderer.entity.EntityRenderer) living).createRenderState(entity, 1f);
        // Auch ein Junges bekommt das Gesicht der Großen: Modell und Textur passen dann sicher zusammen.
        state.isBaby = false;
        Identifier texture = living.getTextureLocation(state);
        Model model = model(living, state);
        boolean side = FROM_SIDE.contains(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath());
        Icon icon = SHAPES.computeIfAbsent(new Shape(model, texture, side), shape -> face(model, texture, side));
        // Der Tropenfisch ist eine graue Textur, die das Spiel erst einfärbt: hier in seiner Grundfarbe.
        return icon != NONE && state instanceof TropicalFishRenderState fish ? icon.tinted(0xFF000000 | fish.baseColor) : icon;
    }

    /**
     * Das Modell, das zur Textur dieser Kreatur gehört. Manche Zeichner stellen ihres erst beim Zeichnen um; {@code getModel}
     * gäbe dann das der zuletzt gezeichneten Spielart, und etwa eine Kuh bekäme die Textur auf das falsche Modell.
     */
    private static Model model(LivingEntityRenderer<?, ?, ?> living, LivingEntityRenderState state) {
        if (living instanceof AgeableMobRenderer<?, ?, ?> ageable) return ((AgeableMobRendererAccessor) ageable).milosmap$adultModel();
        if (state instanceof CowRenderState cow && living instanceof CowRendererAccessor all && cow.variant != null) {
            return adult(all.milosmap$models(), cow.variant.modelAndTexture().model());
        }
        if (state instanceof PigRenderState pig && living instanceof PigRendererAccessor all && pig.variant != null) {
            return adult(all.milosmap$models(), pig.variant.modelAndTexture().model());
        }
        if (state instanceof ChickenRenderState chicken && living instanceof ChickenRendererAccessor all && chicken.variant != null) {
            return adult(all.milosmap$models(), chicken.variant.modelAndTexture().model());
        }
        if (state instanceof NautilusRenderState nautilus && living instanceof ZombieNautilusRendererAccessor all && nautilus.variant != null) {
            return (Model) all.milosmap$models().get(nautilus.variant.modelAndTexture().model());
        }
        if (state instanceof TropicalFishRenderState fish && living instanceof TropicalFishRendererAccessor all) {
            return fish.pattern.base() == TropicalFish.Base.SMALL ? all.milosmap$small() : all.milosmap$large();
        }
        if (living instanceof SulfurCubeRendererAccessor cube) return cube.milosmap$normal();
        return living.getModel();
    }

    private static Model adult(Map<?, ?> models, Object type) {
        return ((AdultAndBabyModelPair<?>) models.get(type)).getModel(false);
    }

    private static Icon face(Model model, Identifier texture, boolean side) {
        model.resetPose();
        // Der schräge Pferdehals ließe von vorn zwischen Ohren und Gesicht eine Lücke: für das Bild gerade stellen.
        if (model.root().hasChild("head_parts")) model.root().getChild("head_parts").xRot = 0;
        List<Face> head = new ArrayList<>(), parts = new ArrayList<>(), body = new ArrayList<>();
        // Wie groß ein Punkt der Textur im jeweiligen Teil ist: Manche Modelle sind als Ganzes gestreckt (Pferd, Dorfbewohner).
        Map<Face, Float> texels = new IdentityHashMap<>();
        model.root().visit(new PoseStack(), (pose, path, index, cube) -> {
            // Die Krempe des Dorfbewohners ist groß und fast leer: sie würde das Gesicht klein machen.
            if (path.contains("rim")) return;
            // Die eingerollte Kugel des Gürteltiers ist sonst unsichtbar, läge aber von der Seite vor allem anderen.
            if (side && path.startsWith("/cube")) return;
            // Beim Pferd gehört das Maul nicht zum Kopf, ohne es bliebe nur ein dunkler Klotz.
            boolean isHead = path.matches(".*/head(/.*)?") || path.endsWith("/upper_mouth"), isPart = path.matches(".*/head[^/]*(/.*)?");
            for (ModelPart.Polygon polygon : cube.polygons) {
                Vector3f normal = pose.pose().transformDirection(new Vector3f(polygon.normal()));
                if ((side ? normal.x : normal.z) > -0.7f) continue;
                Face face = side ? slanted(pose, polygon) : flat(pose, polygon);
                if (face == null) continue;
                texels.put(face, pose.pose().getColumn(0, new Vector3f()).length() * 16);
                body.add(face);
                if (isHead) head.add(face);
                if (isPart) parts.add(face);
            }
        });
        model.resetPose();
        // Zuerst der Kopf selbst (beim Pferd ohne Hals), sonst alles, was so heißt, sonst die größte Fläche und was darauf liegt.
        // Von der Seite zählt das ganze Tier.
        List<Face> faces = side ? body : !head.isEmpty() ? head : !parts.isEmpty() ? parts : onLargest(body);
        if (faces.isEmpty()) return NONE;
        // Von hinten nach vorn.
        faces.sort(Comparator.comparingDouble((Face f) -> f.depth()).reversed());
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
        for (Face f : faces) {
            x0 = Math.min(x0, f.x0());
            y0 = Math.min(y0, f.y0());
            x1 = Math.max(x1, f.x1());
            y1 = Math.max(y1, f.y1());
        }
        Face main = faces.stream().max(Comparator.comparingLong((Face f) -> (long) (f.x1() - f.x0()) * (f.y1() - f.y0()))).orElseThrow();
        return new Icon(texture, List.copyOf(faces), x0, y0, Math.max(1, x1 - x0), Math.max(1, y1 - y0), texels.get(main), -1);
    }

    private static List<Face> onLargest(List<Face> faces) {
        Face large = faces.stream().max(Comparator.comparingLong((Face f) -> (long) (f.x1() - f.x0()) * (f.y1() - f.y0()))).orElse(null);
        List<Face> on = new ArrayList<>();
        if (large == null) return on;
        for (Face f : faces) {
            // Die Mitte zählt: die Augen des Schleims ragen ein wenig über seinen Körper.
            int x = (f.x0() + f.x1()) / 2, y = (f.y0() + f.y1()) / 2;
            if (x >= large.x0() && x <= large.x1() && y >= large.y0() && y <= large.y1()) on.add(f);
        }
        return on;
    }

    private static Face flat(PoseStack.Pose pose, ModelPart.Polygon polygon) {
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, depth = 0;
        float u0 = 0, u1 = 0, v0 = 0, v1 = 0;
        for (ModelPart.Vertex vertex : polygon.vertices()) {
            Vector3f at = pose.pose().transformPosition(new Vector3f(vertex.worldX(), vertex.worldY(), vertex.worldZ()));
            if (at.x < minX) { minX = at.x; u0 = vertex.u(); }
            if (at.x > maxX) { maxX = at.x; u1 = vertex.u(); }
            if (at.y < minY) { minY = at.y; v0 = vertex.v(); }
            if (at.y > maxY) { maxY = at.y; v1 = vertex.v(); }
            depth += at.z / 4;
        }
        int x0 = Math.round(minX * UNITS), x1 = Math.round(maxX * UNITS), y0 = Math.round(minY * UNITS), y1 = Math.round(maxY * UNITS);
        return x1 > x0 && y1 > y0 ? new Face(x0, y0, x1, y1, u0, u1, v0, v1, depth, null) : null;
    }

    /**
     * Eine Fläche von der Seite (Blick entlang +x, rechts im Bild ist −z). Gedrehte Teile (Körper und Schwanz des Papageis)
     * liegen schräg im Bild, darum als Parallelogramm aus den Ecken mit den kleinsten und größten Texturstellen.
     */
    private static Face slanted(PoseStack.Pose pose, ModelPart.Polygon polygon) {
        float u0 = Float.MAX_VALUE, v0 = Float.MAX_VALUE, u1 = -Float.MAX_VALUE, v1 = -Float.MAX_VALUE, depth = 0;
        for (ModelPart.Vertex vertex : polygon.vertices()) {
            u0 = Math.min(u0, vertex.u());
            u1 = Math.max(u1, vertex.u());
            v0 = Math.min(v0, vertex.v());
            v1 = Math.max(v1, vertex.v());
        }
        Vector2f origin = null, right = null, down = null;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (ModelPart.Vertex vertex : polygon.vertices()) {
            Vector3f at = pose.pose().transformPosition(new Vector3f(vertex.worldX(), vertex.worldY(), vertex.worldZ()));
            Vector2f seen = new Vector2f(-at.z * UNITS, at.y * UNITS);
            if (vertex.u() == u0 && vertex.v() == v0) origin = seen;
            if (vertex.u() == u1 && vertex.v() == v0) right = seen;
            if (vertex.u() == u0 && vertex.v() == v1) down = seen;
            minX = Math.min(minX, seen.x);
            maxX = Math.max(maxX, seen.x);
            minY = Math.min(minY, seen.y);
            maxY = Math.max(maxY, seen.y);
            depth += at.x / 4;
        }
        if (origin == null || right == null || down == null) return null;
        Vector2f across = right.sub(origin, new Vector2f()), along = down.sub(origin, new Vector2f());
        float area = across.x * along.y - across.y * along.x;
        if (Math.abs(area) < 1) return null;
        // Nie gespiegelt zeichnen: dann lieber die Textur von der anderen Seite her abtragen.
        if (area < 0) {
            origin.add(across);
            across.negate();
            float t = u0;
            u0 = u1;
            u1 = t;
        }
        Matrix3x2f slant = new Matrix3x2f(across.x / SQUARE, across.y / SQUARE, along.x / SQUARE, along.y / SQUARE, origin.x, origin.y);
        return new Face((int) Math.floor(minX), (int) Math.floor(minY), (int) Math.ceil(maxX), (int) Math.ceil(maxY), u0, u1, v0, v1, depth, slant);
    }

    /** Nach dem Wechsel von Ressourcen oder Welt neu bauen. */
    public static void clear() {
        SHAPES.clear();
        ENTITIES.clear();
    }
}
