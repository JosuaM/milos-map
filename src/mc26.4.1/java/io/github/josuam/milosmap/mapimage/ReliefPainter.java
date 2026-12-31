package io.github.josuam.milosmap.mapimage;

import io.github.josuam.milosmap.core.MapPiece;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.core.Camera3d;
import io.github.josuam.milosmap.core.ImageRenderer;
import io.github.josuam.milosmap.core.Relief3d.Mesh;
import io.github.josuam.milosmap.mixin.GuiGraphicsAccessor;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryUtil;

/**
 * Zeichnet die Stücke der Karte räumlich ({@link Camera3d}), mit echter Tiefe in ein eigenes Bild, das dann in der Oberfläche liegt
 * (Minecraft 26.4.1). Je Ansicht (Karte, Minimap) einer. Nur Spielthread, außer {@link #pack}.
 */
public final class ReliefPainter {
    private static final int CORNER = Mesh.NUMBERS * 4, UNIFORM = GpuBuffer.USAGE_UNIFORM, FRAME = 48, PLACE = 32;
    private static final int DATA = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING;
    /** Das Spiel macht aus vier Ecken die Dreiecke 0-1-2 und 2-3-0. Ab oben rechts gegen den Uhrzeigersinn gezählt bleibt die Diagonale dieselbe wie auf der Webseite. */
    private static final int[] ORDER = {1, 0, 2, 3};
    private static final VertexFormat FORMAT = VertexFormat.builder(0).addAttribute("Ort", GpuFormat.RGB32_FLOAT)
            .addAttribute("Bildort", GpuFormat.RGB32_FLOAT).addAttribute("Licht", GpuFormat.RGB32_FLOAT).build();
    private static final RenderPipeline SOLID = pipeline(false), CLEAR = pipeline(true);

    private static RenderPipeline pipeline(boolean clear) {
        Identifier shader = Identifier.fromNamespaceAndPath(MilosMapClient.MOD_ID, "core/relief");
        var builder = RenderPipeline.builder().withLocation(Identifier.fromNamespaceAndPath(MilosMapClient.MOD_ID, clear ? "pipeline/relief_clear" : "pipeline/relief"))
                .withVertexShader(shader).withFragmentShader(shader)
                .withBindGroupLayout(BindGroupLayout.builder().withUniform("Kamera", UniformType.UNIFORM_BUFFER).withUniform("Stueck", UniformType.UNIFORM_BUFFER)
                        .withUniform("Bild", UniformType.COMBINED_IMAGE_SAMPLER).withUniform("Lampen", UniformType.COMBINED_IMAGE_SAMPLER).build())
                .withVertexBinding(0, FORMAT).withPrimitiveTopology(PrimitiveTopology.QUADS).withCull(true)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, !clear))
                .withColorTargetState(clear ? new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA) : ColorTargetState.DEFAULT);
        if (clear) builder.withShaderDefine("KLAR");
        return builder.build();
    }

    /** Die Grafikkarte kann es nicht: Die Karte bleibt dann flach. */
    private static volatile boolean broken;

    public static boolean works() { return !broken; }

    // ----- Ein Stück --------------------------------------------------------------------------------------------------------------

    /** Ein Stück, fertig zum Hochladen: das Bild in allen Verkleinerungen, danach die Ecken. Muss geschlossen werden. */
    static final class Packed implements AutoCloseable {
        private final Mesh mesh;
        private final byte[] glow;
        private final int px, wide, high, levels;
        private ByteBuffer data;

        private Packed(Mesh mesh, byte[] glow, int px, int wide, int high, int levels, ByteBuffer data) {
            this.mesh = mesh;
            this.glow = glow;
            this.px = px;
            this.wide = wide;
            this.high = high;
            this.levels = levels;
            this.data = data;
        }

        @Override
        public void close() {
            if (data != null) MemoryUtil.memFree(data);
            data = null;
        }
    }

    /** Rechnet die Verkleinerungen und ordnet die Ecken; auf einem Rechenfaden. */
    static Packed pack(MapPiece.Raised image, int px) {
        Mesh mesh = image.mesh();
        int wide = image.width(), high = image.height(), levels = Integer.numberOfTrailingZeros(px) + 1, size = 0;
        for (int l = 0; l < levels; l++) size += (wide >> l) * (high >> l) * 4;
        float[] corners = mesh.corners();
        ByteBuffer data = MemoryUtil.memAlloc(size + corners.length * 4);
        IntBuffer out = data.slice(0, size).order(data.order()).asIntBuffer();
        // Mit der Deckung malgenommen: So stimmen auch die Verkleinerungen an den Rändern von Löchern.
        int[] from = new int[wide * high];
        int[] argb = image.argb();
        for (int i = 0; i < from.length; i++) {
            int c = argb[i], a = c >>> 24;
            // Fast alles ist deckend: dann nur Rot und Blau tauschen, ohne zu rechnen.
            from[i] = a == 255 ? c & 0xFF00FF00 | (c & 255) << 16 | c >> 16 & 255
                    : a == 0 ? 0 : a << 24 | (c & 255) * a / 255 << 16 | (c >> 8 & 255) * a / 255 << 8 | (c >> 16 & 255) * a / 255;
        }
        out.put(from);
        for (int l = 1; l < levels; l++) {
            int w = wide >> l, h = high >> l, before = w * 2;
            int[] to = new int[w * h];
            for (int y = 0, i = 0; y < h; y++) {
                for (int x = 0, j = y * 2 * before; x < w; x++, i++, j += 2) {
                    int a = from[j], b = from[j + 1], c = from[j + before], d = from[j + before + 1];
                    // Je zwei Farben auf einmal; die Mitte wird gerundet.
                    int even = (a & 0xFF00FF) + (b & 0xFF00FF) + (c & 0xFF00FF) + (d & 0xFF00FF) + 0x20002 >>> 2 & 0xFF00FF;
                    int odd = (a >>> 8 & 0xFF00FF) + (b >>> 8 & 0xFF00FF) + (c >>> 8 & 0xFF00FF) + (d >>> 8 & 0xFF00FF) + 0x20002 >>> 2 & 0xFF00FF;
                    to[i] = even | odd << 8;
                }
            }
            out.put(to);
            from = to;
        }
        FloatBuffer points = data.slice(size, corners.length * 4).order(data.order()).asFloatBuffer();
        for (int quad = 0; quad < corners.length; quad += 4 * Mesh.NUMBERS) for (int c : ORDER) points.put(corners, quad + c * Mesh.NUMBERS, Mesh.NUMBERS);
        return new Packed(mesh, image.glow(), px, wide, high, levels, data);
    }

    /** Ein Stück auf der Grafikkarte. */
    public static final class Piece implements AutoCloseable {
        public final Mesh mesh;
        /** So viel Platz braucht es, in Bildpunkten zu vier Byte. */
        final long pixels;
        private final int px, wide, high, levels;
        private final GpuTexture image, lamps;
        private final GpuTextureView imageView, lampsView;
        private final GpuBuffer corners;

        Piece(Packed packed) {
            mesh = packed.mesh;
            px = packed.px;
            wide = packed.wide;
            high = packed.high;
            levels = packed.levels;
            GpuDevice device = RenderSystem.getDevice();
            CommandEncoder encoder = device.createCommandEncoder();
            image = device.createTexture("milos_map relief", DATA, GpuFormat.RGBA8_UNORM, wide, high, 1, levels);
            int at = 0;
            for (int l = 0; l < levels; l++) {
                int w = wide >> l, h = high >> l;
                encoder.writeToTexture(image, packed.data.slice(at, w * h * 4), l, 0, 0, 0, w, h);
                at += w * h * 4;
            }
            imageView = device.createTextureView(image);
            int length = packed.data.capacity() - at;
            corners = length == 0 ? null : device.createBuffer(() -> "milos_map relief", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, packed.data.slice(at, length));
            if (packed.glow == null) {
                lamps = null;
                lampsView = null;
            } else {
                lamps = lamps(device, encoder, packed.glow, mesh.blocks() + 2);
                lampsView = device.createTextureView(lamps);
            }
            pixels = (long) wide * high * 4 / 3 + length / 4;
        }

        @Override
        public void close() {
            imageView.close();
            image.close();
            if (lamps != null) {
                lampsView.close();
                lamps.close();
            }
            if (corners != null) corners.close();
        }
    }

    /** Wie hell es nachts je Block ist: ein Bildpunkt je Block, dazwischen weich. */
    private static GpuTexture lamps(GpuDevice device, CommandEncoder encoder, byte[] glow, int side) {
        GpuTexture lamps = device.createTexture("milos_map relief lamps", DATA, GpuFormat.RGBA8_UNORM, side, side, 1, 1);
        ByteBuffer data = MemoryUtil.memCalloc(glow.length * 4);
        try {
            for (int i = 0; i < glow.length; i++) data.put(i * 4, glow[i]);
            encoder.writeToTexture(lamps, data, 0, 0, 0, 0, side, side);
        } finally {
            MemoryUtil.memFree(data);
        }
        return lamps;
    }

    private static GpuTextureView gloom;

    private static GpuTextureView gloom(GpuDevice device, CommandEncoder encoder) {
        if (gloom == null) gloom = device.createTextureView(lamps(device, encoder, new byte[1], 1));
        return gloom;
    }

    // ----- Eine Ansicht -----------------------------------------------------------------------------------------------------------

    /** Ein Stück mit seiner Nordwestecke in der Welt. */
    public record Placed(Piece piece, int x, int z) {}

    /**
     * Was gezeichnet wird: {@code x, z} die Stelle in der Bildmitte, {@code pixels} Bildschirmpunkte je Block, {@code turn} die Drehung,
     * {@code wide}, {@code high} das Bild in Bildschirmpunkten, {@code middleX}, {@code middleY} die Bildmitte darin, {@code steps} wie deutlich
     * die Höhenstufen sind.
     */
    public record View(double x, double z, double pixels, double turn, int wide, int high, double middleX, double middleY, float plants, float steps) {}

    private record Shown(List<Placed> pieces, View view, float level, float tilt, float dark) {}

    private GpuTexture color, depth;
    private GpuTextureView colorView, depthView;
    private Shown shown;

    /**
     * Zeichnet die Stücke, wenn sich seit dem letzten Bild etwas geändert hat, und legt das Bild in die Fläche {@code shape} (Ecken der
     * Reihe nach, in Oberflächenpunkten); es reicht von {@code left, top} an {@code across} weit nach rechts und {@code down} weit nach unten.
     */
    public void draw(GuiGraphicsExtractor g, List<Placed> pieces, Camera3d camera, View view, float[] shape, float left, float top, float across, float down,
            ScreenRectangle bounds) {
        if (broken || pieces.isEmpty() || view.wide <= 0 || view.high <= 0) return;
        Shown now = new Shown(List.copyOf(pieces), view, camera.level(), camera.tilt(), camera.dark());
        if (!now.equals(shown)) {
            shown = null;
            try {
                paint(now);
            } catch (RuntimeException e) {
                broken = true;
                MilosMapClient.LOG.warn("Could not draw the map in 3D", e);
                return;
            }
            shown = now;
        }
        ((GuiGraphicsAccessor) g).milosmap$renderState().addGuiElement(new Picture(shape, left, top, across, down,
                TextureSetup.singleTexture(colorView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)), bounds));
    }

    private void resize(GpuDevice device, int wide, int high) {
        if (color != null && color.getWidth(0) == wide && color.getHeight(0) == high) return;
        close();
        color = device.createTexture("milos_map relief view", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT, GpuFormat.RGBA8_UNORM, wide, high, 1, 1);
        depth = device.createTexture("milos_map relief depth", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_RENDER_ATTACHMENT, GpuFormat.D32_FLOAT, wide, high, 1, 1);
        colorView = device.createTextureView(color);
        depthView = device.createTextureView(depth);
    }

    private void paint(Shown now) {
        GpuDevice device = RenderSystem.getDevice();
        CommandEncoder encoder = device.createCommandEncoder();
        View view = now.view;
        resize(device, view.wide, view.high);
        int step = device.getDeviceInfo().limits().minUniformOffsetAlignment(), slot = (Math.max(FRAME, PLACE) + step - 1) / step * step, most = 0;
        GpuTextureView dark = gloom(device, encoder);
        ByteBuffer data = MemoryUtil.memCalloc(slot * (now.pieces.size() + 1));
        GpuBufferSlice uniforms;
        try {
            double sx = 2 * view.pixels / view.wide, sy = -2 * view.pixels / view.high, cos = Math.cos(view.turn), sin = Math.sin(view.turn);
            floats(data, 0, cos * sx, sin * sy, -sin * sx, cos * sy, 2 * view.middleX / view.wide - 1, 1 - 2 * view.middleY / view.high, now.level, now.tilt, view.plants, now.dark, view.steps, 0);
            for (int i = 0; i < now.pieces.size(); i++) {
                Placed p = now.pieces.get(i);
                floats(data, slot * (i + 1), p.x - view.x, p.z - view.z, p.piece.mesh.blocks(), p.piece.px, p.piece.wide, p.piece.high, 0, p.piece.levels - 1);
                most = Math.max(most, p.piece.mesh.quads());
            }
            uniforms = encoder.transientMemory().uploadStaging(data, step, UNIFORM);
        } finally {
            MemoryUtil.memFree(data);
        }
        GpuSampler sharp = RenderSystem.getSamplerCache().getSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, FilterMode.LINEAR, FilterMode.NEAREST, true);
        GpuSampler soft = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        var order = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        GpuBuffer indices = order.getBuffer(Math.max(1, most) * 6);
        try (RenderPass pass = encoder.createRenderPass(() -> "milos_map relief", RenderPassLayouts.COLOR_DEPTH, colorView, Optional.of(new Vector4f()), depthView,
                OptionalDouble.of(RenderSystem.DEFAULT_DEPTH_CLEAR_VALUE))) {
            // Erst alles Feste, dann das Durchscheinende unter Wasser, dann Wasser darüber, zuletzt Glas: jedes Mal alle Stücke, denn Tiefes
            // rückt zur Bildmitte und liegt dann auch unter dem Wasser des Nachbarn, hohes Glas dagegen über seinen Pflanzen.
            for (int part = 0; part < 4; part++) {
                if (part < 2) pass.setPipeline(RenderSystem.getCompiledPipeline(part == 0 ? SOLID : CLEAR, pass.activeSubpass()));
                pass.setUniform("Kamera", uniforms.slice(0, FRAME));
                pass.setIndexBuffer(indices, order.type());
                for (int i = 0; i < now.pieces.size(); i++) {
                    Piece piece = now.pieces.get(i).piece;
                    Mesh mesh = piece.mesh;
                    int count = part == 0 ? mesh.solid() : part == 1 ? mesh.deep() : part == 2 ? mesh.clear() : mesh.glass();
                    int before = part == 0 ? 0 : part == 1 ? mesh.solid() : part == 2 ? mesh.solid() + mesh.deep() : mesh.quads() - mesh.glass();
                    if (count == 0) continue;
                    pass.setUniform("Stueck", uniforms.slice((long) slot * (i + 1), PLACE));
                    pass.setUniform("Bild", piece.imageView, sharp);
                    pass.setUniform("Lampen", piece.lampsView == null ? dark : piece.lampsView, soft);
                    pass.setVertexBuffer(0, piece.corners.slice());
                    pass.drawIndexed(count * 6, 1, 0, before * 4, 0);
                }
            }
        }
    }

    private static void floats(ByteBuffer to, int at, double... values) {
        for (int i = 0; i < values.length; i++) to.putFloat(at + i * 4, (float) values[i]);
    }

    /** Das fertige Bild in der Oberfläche, auf die Fläche {@code shape} geschnitten. */
    private record Picture(float[] shape, float left, float top, float across, float down, TextureSetup textureSetup, ScreenRectangle bounds) implements GuiElementRenderState {
        private static final Matrix3x2f STRAIGHT = new Matrix3x2f();

        @Override
        public void buildVertices(VertexConsumer out) {
            int n = shape.length / 2;
            // Als Fächer in Vierecken; im Zweifel ist die vierte Ecke die dritte noch einmal (ein Dreieck).
            for (int i = 1; i + 1 < n; i += 2) {
                corner(out, 0);
                corner(out, i);
                corner(out, i + 1);
                corner(out, Math.min(i + 2, n - 1));
            }
        }

        private void corner(VertexConsumer out, int i) {
            float x = shape[2 * i], y = shape[2 * i + 1];
            out.addVertexWith2DPose(STRAIGHT, x, y).setUv((x - left) / across, 1 - (y - top) / down).setColor(-1);
        }

        @Override public GuiPipeline pipeline() { return GuiPipeline.TEXTURED_PREMULTIPLIED_ALPHA; }
        @Override public ScreenRectangle scissorArea() { return null; }
    }

    /** Gibt den Platz auf der Grafikkarte frei; beim nächsten Bild entsteht alles neu. */
    public void close() {
        shown = null;
        if (color == null) return;
        colorView.close();
        depthView.close();
        color.close();
        depth.close();
        color = depth = null;
    }
}
