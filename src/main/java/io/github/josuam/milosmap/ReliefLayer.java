package io.github.josuam.milosmap;

import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.josuam.milosmap.core.Relief3d;
import io.github.josuam.milosmap.core.Relief3d.Mesh;
import io.github.josuam.milosmap.mixin.GuiGraphicsAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2f;

import java.util.Arrays;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Zeichnet die Stücke der Karte räumlich ({@link Relief3d}). Die Oberfläche des Spiels kennt keine Tiefe: Deshalb kommt zuerst, was
 * weit von der Bildmitte weg ist, und was näher an ihr steht, deckt es zu. So auch die Reihenfolge der Stücke untereinander.
 */
final class ReliefLayer {
    /** Wände, die auf dem Bildschirm schmaler sind, fallen weg (Bildpunkte). */
    private static final float THINNEST = 0.3f;

    /**
     * Je Fläche entweder acht Orte, vier Bildkanten, zwei Helligkeiten (0 bis 255), oder viermal Ort und Bildstelle (x, y, u, v) und eine
     * Helligkeit; an Stelle 17 dann 1.
     */
    private static final int CORNERS = 18;
    /** Die Flächen des Stücks, das gerade gerechnet wird; nur der Spielthread zeichnet. */
    private static float[] sheet = new float[CORNERS * 1024];
    private static int used;
    /** Steht die Karte still, bleiben die gerechneten Flächen stehen: Sie je Bild neu zu rechnen kostet schwache PCs viel. */
    private static final Map<Mesh, Still> STILL = new WeakHashMap<>(), STANDING = new WeakHashMap<>();

    private static final class Still {
        private View view;
        private int x, z;
        private float[] corners;
    }

    private ReliefLayer() {}

    /** Die Karte ist zu. */
    static void forget() { STILL.clear(); STANDING.clear(); }

    /** {@code left} …: der sichtbare Ausschnitt; alles in Blöcken ab dem Anker der Karte, {@code tilt} aus {@link Relief3d#tilt}. */
    record View(float middleX, float middleZ, float tilt, float pixels, float left, float top, float right, float bottom) {}

    /** Legt ein Stück an seine Stelle (in Blöcken ab dem Anker; die Lage in {@code g.pose()}). */
    static void draw(GuiGraphicsExtractor g, MapTextures.Tex tex, int x, int z, View view) {
        draw(g, tex, x, z, view, null, null, false);
    }

    /** Was steht und über allem liegt, erst nach allen Stücken: Es ragt nach Norden in die Zeile, die nach ihm gezeichnet wurde. */
    static void drawStanding(GuiGraphicsExtractor g, MapTextures.Tex tex, int x, int z, View view) {
        draw(g, tex, x, z, view, null, null, true);
    }

    /** {@code clip}: nur, was in dieser konvexen Fläche liegt (in Blöcken ab dem Anker), sichtbar in {@code within}; für die Minimap. */
    static void draw(GuiGraphicsExtractor g, MapTextures.Tex tex, int x, int z, View view, float[] clip, ScreenRectangle within, boolean standing) {
        Mesh mesh = tex.mesh();
        float n = mesh.blocks(), left = Float.MAX_VALUE, top = Float.MAX_VALUE, right = -Float.MAX_VALUE, bottom = -Float.MAX_VALUE;
        for (float over : new float[] {mesh.lowest(), mesh.highest()}) {
            float k = Relief3d.lift(over, view.tilt);
            left = Math.min(left, x + (x - view.middleX) * k);
            top = Math.min(top, z + (z - view.middleZ) * k - 3); // Geneigtes ragt nach Norden hinaus
            right = Math.max(right, x + n + (x + n - view.middleX) * k);
            bottom = Math.max(bottom, z + n + (z + n - view.middleZ) * k);
        }
        if (right < view.left || left > view.right || bottom < view.top || top > view.bottom) return;
        Matrix3x2f pose = new Matrix3x2f(g.pose());
        // Etwas größer: Auch Stücke, die sich nur berühren, bleiben in ihrer Reihenfolge.
        int x0 = (int) Math.floor(pose.m00 * left + pose.m20) - 1, y0 = (int) Math.floor(pose.m11 * top + pose.m21) - 1;
        int x1 = (int) Math.ceil(pose.m00 * right + pose.m20) + 1, y1 = (int) Math.ceil(pose.m11 * bottom + pose.m21) + 1;
        var texture = Minecraft.getInstance().getTextureManager().getTexture(tex.id());
        ((GuiGraphicsAccessor) g).milosmap$renderState().addGuiElement(new Piece(mesh, x, z, tex.size(), tex.height(), view,
                TextureSetup.singleTexture(texture.textureView(), texture.sampler()), pose,
                within != null ? within : new ScreenRectangle(x0, y0, x1 - x0, y1 - y0), clip, standing));
    }

    /** {@code wide}, {@code high}: Größe des Bildes in Bildpunkten. */
    private record Piece(Mesh mesh, int x, int z, int wide, int high, View view, TextureSetup textureSetup, Matrix3x2f pose, ScreenRectangle bounds,
            float[] clip, boolean standing) implements GuiElementRenderState {
        @Override
        public void buildVertices(VertexConsumer out) {
            Still still = (standing ? STANDING : STILL).computeIfAbsent(mesh, m -> new Still());
            boolean same = view.equals(still.view) && x == still.x && z == still.z;
            if (same && still.corners != null) {
                emit(out, still.corners, still.corners.length);
                return;
            }
            used = 0;
            compute();
            // Erst ab dem zweiten gleichen Bild: Beim Schieben wäre das Aufheben nur Arbeit.
            still.corners = same ? Arrays.copyOf(sheet, used) : null;
            still.view = view;
            still.x = x;
            still.z = z;
            emit(out, sheet, used);
        }

        private void emit(VertexConsumer out, float[] c, int end) {
            for (int i = 0; i < end; i += CORNERS) {
                if (clip != null) {
                    clipped(out, c, i);
                    continue;
                }
                if (c[i + 17] > 0) {
                    int color = 0xFF000000 | (int) c[i + 16] * 0x010101;
                    for (int k = 0; k < 4; k++) out.addVertexWith2DPose(pose, c[i + 4 * k], c[i + 4 * k + 1]).setUv(c[i + 4 * k + 2], c[i + 4 * k + 3]).setColor(color);
                    continue;
                }
                float u0 = c[i + 8], v0 = c[i + 9], u1 = c[i + 10], v1 = c[i + 11];
                int color = 0xFF000000 | (int) c[i + 12] * 0x010101, below = 0xFF000000 | (int) c[i + 13] * 0x010101;
                out.addVertexWith2DPose(pose, c[i], c[i + 1]).setUv(u0, v0).setColor(color);
                out.addVertexWith2DPose(pose, c[i + 2], c[i + 3]).setUv(u0, v1).setColor(below);
                out.addVertexWith2DPose(pose, c[i + 4], c[i + 5]).setUv(u1, v1).setColor(below);
                out.addVertexWith2DPose(pose, c[i + 6], c[i + 7]).setUv(u1, v0).setColor(color);
            }
        }

        /** Ein Viereck auf die Fläche geschnitten, als Fächer. Je Ecke: x, y, u, v, Helligkeit. */
        private void clipped(VertexConsumer out, float[] c, int i) {
            if (c[i + 17] > 0) {
                float[] free = new float[20];
                for (int k = 0; k < 4; k++) { System.arraycopy(c, i + 4 * k, free, 5 * k, 4); free[5 * k + 4] = c[i + 16]; }
                fan(out, free);
                return;
            }
            float u0 = c[i + 8], v0 = c[i + 9], u1 = c[i + 10], v1 = c[i + 11], top = c[i + 12], below = c[i + 13];
            float[] shape = {c[i], c[i + 1], u0, v0, top, c[i + 2], c[i + 3], u0, v1, below,
                    c[i + 4], c[i + 5], u1, v1, below, c[i + 6], c[i + 7], u1, v0, top};
            fan(out, shape);
        }

        private void fan(VertexConsumer out, float[] shape) {
            float area = 0;
            for (int a = 0, n = clip.length / 2; a < n; a++) {
                int b = (a + 1) % n;
                area += clip[2 * a] * clip[2 * b + 1] - clip[2 * b] * clip[2 * a + 1];
            }
            float turn = Math.signum(area);
            for (int a = 0, n = clip.length / 2; a < n && shape.length > 0; a++) {
                int b = (a + 1) % n;
                shape = half(shape, clip[2 * a], clip[2 * a + 1], (clip[2 * b] - clip[2 * a]) * turn, (clip[2 * b + 1] - clip[2 * a + 1]) * turn);
            }
            int n = shape.length / 5;
            for (int k = 1; k + 1 < n; k += 2) {
                vertex(out, shape, 0);
                vertex(out, shape, k);
                vertex(out, shape, k + 1);
                vertex(out, shape, Math.min(k + 2, n - 1));
            }
        }

        private void vertex(VertexConsumer out, float[] shape, int n) {
            int at = n * 5;
            out.addVertexWith2DPose(pose, shape[at], shape[at + 1]).setUv(shape[at + 2], shape[at + 3])
                    .setColor(0xFF000000 | (int) shape[at + 4] * 0x010101);
        }

        /** Behält, was links der Kante von {@code ax, ay} in Richtung {@code dx, dy} liegt. */
        private static float[] half(float[] p, float ax, float ay, float dx, float dy) {
            int n = p.length / 5, count = 0;
            float[] out = new float[(n + 1) * 5];
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                float a = dx * (p[i * 5 + 1] - ay) - dy * (p[i * 5] - ax), b = dx * (p[j * 5 + 1] - ay) - dy * (p[j * 5] - ax);
                if (a >= 0) {
                    System.arraycopy(p, i * 5, out, count, 5);
                    count += 5;
                }
                if (a >= 0 != b >= 0) {
                    float t = a / (a - b);
                    for (int k = 0; k < 5; k++) out[count++] = p[i * 5 + k] + t * (p[j * 5 + k] - p[i * 5 + k]);
                }
            }
            return count == out.length ? out : Arrays.copyOf(out, count);
        }

        private void compute() {
            int[] units = mesh.units();
            float mx = view.middleX - x, mz = view.middleZ - z;
            if (standing) { // von Norden nach Süden: Das Südlichere lehnt sich über das Nördlichere
                for (int a = 0; a < mesh.unitCount(); a++) unit(a, mx, mz);
                return;
            }
            // Die Zeilen von beiden Rändern zur Mitte hin; in jeder ebenso die Oberseiten.
            int from = 0, to = mesh.unitCount();
            while (from < to) {
                int first = units[from * 4 + 3], last = units[(to - 1) * 4 + 3];
                boolean upper = mz - first - 0.5f >= last + 0.5f - mz;
                int a = from, b = to;
                if (upper) while (from < to && units[from * 4 + 3] == first) from++;
                else while (to > from && units[(to - 1) * 4 + 3] == last) to--;
                if (upper) b = from; else a = to;
                while (a < b) {
                    float west = mx - units[a * 4 + 2], east = units[(b - 1) * 4 + 1] - mx;
                    unit(west >= east ? a++ : --b, mx, mz);
                }
            }
        }

        private void unit(int unit, float mx, float mz) {
            float[] q = mesh.quads();
            int blocks = mesh.blocks(), px = wide / blocks;
            float tilt = view.tilt, inset = 0.01f;
            for (int i = mesh.units()[unit * 4] * Mesh.NUMBERS, end = mesh.units()[unit * 4 + 4] * Mesh.NUMBERS; i < end; i += Mesh.NUMBERS) {
                if (q[i + 10] > 1.5f) {
                    if (standing == q[i + 15] > 0) model(q, i, mx, mz, px, blocks);
                    continue;
                }
                float x0 = q[i], z0 = q[i + 1], x1 = q[i + 2], z1 = q[i + 3];
                boolean flat = q[i + 10] > 0, leans = q[i + 13] != 0 || q[i + 14] != 0;
                if (standing != q[i + 15] > 0) continue;
                // Die Neigung wirkt wie eine Kamera weit im Süden: Davon hängt ab, welche Seite zu sehen ist.
                float eye = leans ? mz + Relief3d.LEAN / Math.max(tilt, 1e-6f) : mz;
                // Oben links, unten links, unten rechts, oben rechts; eine Wand hat unten dieselben Orte wie oben.
                float ax = x0, az = z0, bx = x0, bz = flat ? z1 : z0, cx = x1, cz = z1, dx = x1, dz = flat ? z0 : z1;
                if (!flat) {
                    // Nur Wände, die zur Mitte zeigen, und nicht hauchdünne.
                    float away = (x0 - mx) * (z1 - z0) - (z0 - eye) * (x1 - x0);
                    if (away <= 0 || away * (q[i + 4] - q[i + 6]) * tilt * view.pixels < THINNEST) continue;
                }
                float ka = Relief3d.lift(q[i + 4], tilt), kd = Relief3d.lift(q[i + 5], tilt), kb = Relief3d.lift(q[i + 6], tilt), kc = Relief3d.lift(q[i + 7], tilt);
                ax += (ax - mx) * ka;
                az += (az - mz) * ka;
                bx += (bx - mx) * kb;
                bz += (bz - mz) * kb;
                cx += (cx - mx) * kc;
                cz += (cz - mz) * kc;
                dx += (dx - mx) * kd;
                dz += (dz - mz) * kd;
                az += q[i + 13];
                dz += q[i + 13];
                bz += q[i + 14];
                cz += q[i + 14];
                if (Math.max(Math.max(ax, bx), Math.max(cx, dx)) + x < view.left || Math.min(Math.min(ax, bx), Math.min(cx, dx)) + x > view.right
                        || Math.max(Math.max(az, bz), Math.max(cz, dz)) + z < view.top || Math.min(Math.min(az, bz), Math.min(cz, dz)) + z > view.bottom) continue;
                int tile = (int) q[i + 8];
                float u0, v0, u1, v1;
                if (tile < 0) {
                    u0 = x0 * px;
                    v0 = z0 * px;
                    u1 = x1 * px;
                    v1 = z1 * px;
                } else {
                    int part = (int) q[i + 11];
                    float s = px / 16f, u = tile % blocks * px, v = (blocks + 1 + tile / blocks) * px;
                    u0 = u + (part & 31) * s;
                    v0 = v + (part >> 5 & 31) * s;
                    u1 = u + (part >> 10 & 31) * s;
                    v1 = v + (part >> 15 & 31) * s;
                }
                u0 = (u0 + inset) / wide;
                u1 = (u1 - inset) / wide;
                v0 = (v0 + inset) / high;
                v1 = (v1 - inset) / high;
                if (used + CORNERS > sheet.length) sheet = Arrays.copyOf(sheet, sheet.length * 2);
                float[] c = sheet;
                int at = used;
                c[at] = ax + x;
                c[at + 1] = az + z;
                c[at + 2] = bx + x;
                c[at + 3] = bz + z;
                c[at + 4] = cx + x;
                c[at + 5] = cz + z;
                c[at + 6] = dx + x;
                c[at + 7] = dz + z;
                c[at + 8] = u0;
                c[at + 9] = v0;
                c[at + 10] = u1;
                c[at + 11] = v1;
                c[at + 17] = 0;
                c[at + 12] = Math.round(q[i + 9] * 255);
                c[at + 13] = Math.round(q[i + 12] * 255);
                used = at + CORNERS;
            }
        }

        /** Eine Fläche eines Blockmodells: vier freie Ecken, jede mit ihrer Stelle im Bild; abgewandte fallen weg. */
        private void model(float[] q, int i, float mx, float mz, int px, int blocks) {
            int tile = (int) q[i + 8];
            float tu = tile % blocks * px, tv = (blocks + 1 + tile / blocks) * px;
            if (used + CORNERS > sheet.length) sheet = Arrays.copyOf(sheet, sheet.length * 2);
            float[] c = sheet;
            int at = used;
            float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
            for (int k = 0; k < 4; k++) {
                float lift = Relief3d.lift(q[i + 4 + k], view.tilt), wx = q[i + k], wz = q[i + 16 + k];
                float px0 = wx + (wx - mx) * lift, pz0 = wz + (wz - mz) * lift;
                c[at + 4 * k] = px0 + x;
                c[at + 4 * k + 1] = pz0 + z;
                // Knapp innerhalb der Kachel, sonst blutet die Nachbarkachel an den Rand.
                c[at + 4 * k + 2] = (tu + Math.max(0.01f, Math.min(px - 0.01f, q[i + 20 + k] * px))) / wide;
                c[at + 4 * k + 3] = (tv + Math.max(0.01f, Math.min(px - 0.01f, q[i + 24 + k] * px))) / high;
                minX = Math.min(minX, px0 + x);
                maxX = Math.max(maxX, px0 + x);
                minZ = Math.min(minZ, pz0 + z);
                maxZ = Math.max(maxZ, pz0 + z);
            }
            float area = 0;
            for (int k = 0; k < 4; k++) {
                int n = (k + 1) % 4;
                area += c[at + 4 * k] * c[at + 4 * n + 1] - c[at + 4 * n] * c[at + 4 * k + 1];
            }
            // Von vorn gesehen laufen die Ecken auf dem Schirm gegen den Uhrzeigersinn (y nach unten): Fläche negativ.
            if (area > -THINNEST / view.pixels / view.pixels || maxX < view.left || minX > view.right || maxZ < view.top || minZ > view.bottom) return;
            c[at + 16] = Math.round(q[i + 9] * 255);
            c[at + 17] = 1; // Kennzeichen: freie Ecken
            used = at + CORNERS;
        }

        @Override public GuiPipeline pipeline() { return GuiPipeline.TEXTURED; }
        @Override public ScreenRectangle scissorArea() { return null; }
    }
}
