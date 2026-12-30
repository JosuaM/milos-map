package io.github.josuam.milosmap.mapscreen;

import io.github.josuam.milosmap.Guide;
import io.github.josuam.milosmap.MapBridge;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import io.github.josuam.milosmap.core.EdgeMarks;
import io.github.josuam.milosmap.core.Names;
import io.github.josuam.milosmap.core.Tracks;
import io.github.josuam.milosmap.radar.MobIcons;
import io.github.josuam.milosmap.radar.Radar;
import io.github.josuam.milosmap.radar.RadarSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.world.phys.Vec3;

/**
 * Wer auf der Karte zu sehen ist: du, die anderen Spieler (im Bild als Kopf, außerhalb als Randmarke), die Kreaturen um dich,
 * und wem die Karte folgt.
 */
final class PlayerMarks {
    /** Innerer Rand für projizierte Spieler; oben und unten bleiben samt Kopfgröße und Pfeil die Bedienzeilen frei. */
    private static final int EDGE = 28, EDGE_TOP = 48, EDGE_BOTTOM = 34;
    /** Randmarken, die näher beieinander lägen, werden eine: sonst überdecken sie sich. */
    private static final int EDGE_APART = 38;
    private static final int PLAYER_ONLINE = 0xFF5AD18A, PLAYER_AFK = 0xFFD9A23A;

    /** Ein anklickbarer Kopf: wessen er ist, seine Mitte und wie weit die Maus davon weg sein darf. */
    record Head(String name, int x, int z, int reach) {}

    /** Ein außerhalb liegender Spieler: seine Stelle auf dem inneren Kartenrand und seine Richtung (Länge 1). */
    private record EdgeHit(SharedMap.Player player, double x, double z, double dx, double dz) {}

    private final MapScreen screen;
    private final MapViewport view;
    private final SidePanel panel;
    /** Wem die Karte folgt (Spielername), oder {@code null}. Ziehen an der Karte beendet das. */
    private String following;
    /** Die Köpfe des letzten Bildes: zum Anklicken und für den Namen unter der Maus. */
    private final List<Head> heads = new ArrayList<>();
    /** Die Randmarken des Bildes und die Namen unter der Maus, am Ende über allem gezeichnet. */
    private List<List<EdgeHit>> edgeGroups = List.of();
    private String edgeTooltip;
    /** Die Spieler des Kartenservers nach Namen; neu sortiert nur, wenn eine neue Liste da ist. */
    private List<SharedMap.Player> sortedFrom, sorted = List.of();

    PlayerMarks(MapScreen screen, MapViewport view, SidePanel panel) {
        this.screen = screen;
        this.view = view;
        this.panel = panel;
    }

    // ----- Jemandem folgen -----------------------------------------------------------------------------------------------

    String following() { return following; }

    void stopFollowing() {
        following = null;
    }

    void follow(String name) {
        following = name.equalsIgnoreCase(following) ? null : name;
    }

    /** Hält die verfolgte Person in der Mitte, solange sie in der gezeigten Dimension ist. */
    void keepFollowed(String viewed) {
        if (following == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && following.equalsIgnoreCase(mc.getUser().getName())) {
            if (Names.dimensionOf(viewed).equals(Names.dimensionOf(MilosMapClient.currentLayer()))) view.centerOn(mc.player.getX(), mc.player.getZ());
            return;
        }
        String dimension = SharedMap.positionDimension(viewed);
        if (dimension == null) return;
        for (SharedMap.Player other : SharedMap.players()) {
            if (!other.name().equalsIgnoreCase(following) || !other.dimension().equals(dimension)) continue;
            Vec3 seen = MapBridge.inSight(dimension).get(other.name().toLowerCase(Locale.ROOT));
            Tracks.Point at = seen != null ? new Tracks.Point(seen.x, seen.z) : SharedMap.position(other);
            view.centerOn(at.x(), at.z());
        }
    }

    // ----- Zeichnen ------------------------------------------------------------------------------------------------------

    /**
     * Kreaturen, andere Spieler und du, in der verschobenen Karte; merkt sich dabei die Köpfe neu. Liefert den Namen der
     * Kreatur unter der Maus, sonst {@code null}.
     */
    String draw(GuiGraphicsExtractor g, String viewed, String dimension, int mx, int my) {
        edgeTooltip = null;
        heads.clear();
        String creature = drawCreatures(g, viewed, mx, my);
        drawOthers(g, viewed);
        drawSelf(g, dimension);
        return creature;
    }

    /** You, with your own head. */
    private void drawSelf(GuiGraphicsExtractor g, String dimension) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !Names.dimensionOf(dimension).equals(Names.dimensionOf(MilosMapClient.currentLayer()))) return;
        Vec3 here = mc.player.getPosition(mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
        // Unter einem Dach oder in der Luft zählt deine Höhe, nicht die des obersten Blocks. Unter der Netherdecke sagt sie nichts.
        double[] seenAt = mc.level != null && mc.level.dimensionType().hasCeiling() ? screen.place(here.x, here.z) : screen.place(here.x, here.y, here.z);
        double hx = seenAt[0], hz = seenAt[1];
        int px = (int) Math.round(hx), pz = (int) Math.round(hz);
        g.pose().pushMatrix();
        g.pose().translate((float) (hx - px), (float) (hz - pz));
        rim(g, px, pz, 0xFFFFFFFF);
        PlayerFaceExtractor.extractRenderState(g, mc.player.getSkin(), px - 3, pz - 3, 6);
        g.pose().popMatrix();
        heads.add(new Head(mc.getUser().getName(), px, pz, 6));
    }

    /** Der Name unter der Maus: eines Spielers, sonst der Kreatur {@code creature}; {@code true}: dort steht einer. */
    boolean drawHoverName(GuiGraphicsExtractor g, String creature, int mx, int my) {
        String hovered = null;
        for (Head head : heads) if (Math.abs(mx - head.x()) <= head.reach() && Math.abs(my - head.z()) <= head.reach()) hovered = head.name();
        if (hovered != null && !panel.contains(mx, my)) drawName(g, hovered);
        else if (creature != null && !panel.contains(mx, my)) GuiStyle.tooltip(g, screen.font(), creature, mx + 8, my + 8, screen.width, screen.height);
        return hovered != null || creature != null;
    }

    /** Kreaturen um dich, nur auf deiner Ebene und nah genug herangezoomt; gibt den Namen unter der Maus zurück. */
    private String drawCreatures(GuiGraphicsExtractor g, String layer, int mouseX, int mouseY) {
        if (!RadarSettings.onMap() || MapViewport.zoom() < 0.5 || !Names.dimensionOf(layer).equals(Names.dimensionOf(MilosMapClient.currentLayer()))) return null;
        int size = RadarSettings.size();
        String under = null;
        for (Radar.Spot spot : Radar.around()) {
            double[] at = screen.place(spot.x(), spot.entity().getY(), spot.z());
            int x = (int) Math.round(at[0]), z = (int) Math.round(at[1]);
            if (x < 0 || x > screen.width || z < 0 || z > screen.height) continue;
            g.pose().pushMatrix();
            g.pose().translate(x, z);
            MobIcons.draw(g, spot, size);
            MobIcons.level(g, spot, size);
            g.pose().popMatrix();
            if (Math.abs(mouseX - x) <= 3 && Math.abs(mouseY - z) <= 3) under = spot.entity().getDisplayName().getString();
        }
        return under;
    }

    /**
     * Die anderen Spieler der Karte: sichtbar wie bisher mit Kopf und Name; außerhalb des Ausschnitts als kleine,
     * gruppierbare Randmarke. Die Liste kommt schon rechtegeprüft vom Kartenserver, die Randlogik erweitert keine Sichtbarkeit.
     */
    private void drawOthers(GuiGraphicsExtractor g, String layer) {
        edgeGroups = List.of();
        Minecraft mc = Minecraft.getInstance();
        // The name the map server gives the dimension, with the world prefix if the world has one.
        String dimension = SharedMap.positionDimension(layer), me = mc.getUser().getName();
        List<SharedMap.Player> shared = SharedMap.players();
        if (dimension == null || shared.isEmpty() || ServerRules.blocked(ServerRules.Block.PLAYERS)) return;
        List<EdgeHit> outside = new ArrayList<>();
        Map<String, Vec3> near = MapBridge.inSight(dimension);
        for (SharedMap.Player other : byName(shared)) {
            if (!other.dimension().equals(dimension) || other.name().equalsIgnoreCase(me)) continue;
            // In Sichtweite zählt, was der Client selbst sieht; sonst wird zwischen den Meldungen gerechnet.
            Vec3 seen = near.get(other.name().toLowerCase(Locale.ROOT));
            Tracks.Point at = seen != null ? new Tracks.Point(seen.x, seen.z) : SharedMap.position(other);
            double[] in = seen != null ? screen.place(at.x(), seen.y, at.z()) : screen.place(at.x(), at.z());
            double bx = in[0], bz = in[1];
            int x = (int) Math.round(bx), z = (int) Math.round(bz);
            if (x >= 0 && x <= screen.width && z >= 0 && z <= screen.height) {
                g.pose().pushMatrix();
                g.pose().translate((float) (bx - x), (float) (bz - z));
                drawVisiblePlayer(g, other, x, z);
                g.pose().popMatrix();
                continue;
            }
            EdgeHit hit = edgeHit(other, bx, bz);
            if (hit != null) outside.add(hit);
        }
        edgeGroups = EdgeMarks.group(outside, EdgeHit::x, EdgeHit::z, EDGE_APART);
        g.pose().pushMatrix();
        g.pose().translate(-view.shiftX(), -view.shiftZ());
        for (List<EdgeHit> group : edgeGroups) drawEdgeGroup(g, group);
        g.pose().popMatrix();
    }

    private List<SharedMap.Player> byName(List<SharedMap.Player> players) {
        if (players != sortedFrom) {
            sortedFrom = players;
            sorted = new ArrayList<>(players);
            sorted.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        }
        return sorted;
    }

    /** Spieler im sichtbaren Ausschnitt: ein kleiner Kopf an der echten Position; der Name erscheint erst unter der Maus. */
    private void drawVisiblePlayer(GuiGraphicsExtractor g, SharedMap.Player other, int x, int z) {
        rim(g, x, z, other.afk() ? PLAYER_AFK : PLAYER_ONLINE);
        MapBridge.head(g, other.name(), x - 3, z - 3, 6);
        heads.add(new Head(other.name(), x, z, 6));
    }

    /** Ein dünner Rahmen um einen 6 großen Kopf: je ein halber Punkt Farbe und Schwarz. */
    private static void rim(GuiGraphicsExtractor g, int x, int z, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, z);
        g.pose().scale(0.5f, 0.5f);
        g.fill(-8, -8, 8, 8, 0xFF000000);
        g.fill(-7, -7, 7, 7, color);
        g.pose().popMatrix();
    }

    private void drawName(GuiGraphicsExtractor g, String name) {
        for (Head head : heads) {
            if (!head.name().equals(name)) continue;
            int w = screen.font().width(name);
            g.fill(head.x() - w / 2 - 2, head.z() + 7, head.x() + w / 2 + 2, head.z() + 17, 0xC0000000);
            g.centeredText(screen.font(), name, head.x(), head.z() + 8, 0xFFFFFFFF);
            return;
        }
    }

    /** Wen die Karte unter diesem Punkt zeigt: ein Kopf oder eine Randmarke. */
    Head headAt(double x, double y) {
        for (int i = heads.size() - 1; i >= 0; i--) {
            Head head = heads.get(i);
            if (Math.abs(x - head.x()) <= head.reach() && Math.abs(y - head.z()) <= head.reach()) return head;
        }
        for (List<EdgeHit> group : edgeGroups) {
            EdgeHit first = group.get(0);
            int reach = edgeBox(group.size()) / 2 + 2;
            int gx = (int) Math.round(first.x()), gz = (int) Math.round(first.z());
            if (Math.abs(x - gx) <= reach && Math.abs(y - gz) <= reach) return new Head(first.player().name(), gx, gz, reach);
        }
        return null;
    }

    // ----- Randmarken ----------------------------------------------------------------------------------------------------

    /** Erster Schnitt des Strahls Kartenmitte → Spieler mit dem freien inneren Bildrand. */
    private EdgeHit edgeHit(SharedMap.Player player, double x, double z) {
        int width = screen.width, height = screen.height;
        int right = panel.section() == null ? EDGE + 8 : panel.width() + SidePanel.RAIL + 24;
        double minX = EDGE, maxX = width - right, minY = EDGE_TOP, maxY = height - EDGE_BOTTOM;
        if (maxX <= minX + 30) { minX = EDGE; maxX = width - EDGE; }
        if (maxY <= minY + 30) { minY = EDGE_TOP; maxY = height - EDGE_BOTTOM; }
        double[] at = EdgeMarks.place(x, z, width / 2.0, height / 2.0, minX, maxX, minY, maxY);
        double dx = x - width / 2.0, dz = z - height / 2.0, length = Math.hypot(dx, dz);
        return at == null || length == 0 ? null : new EdgeHit(player, at[0], at[1], dx / length, dz / length);
    }

    private static int edgeBox(int count) {
        return count == 1 ? 10 : 18;
    }

    /** Eine kompakte Randmarke: bis zu drei Köpfe, Mengenabzeichen und ein Pfeil in Richtung der Spieler. */
    private void drawEdgeGroup(GuiGraphicsExtractor g, List<EdgeHit> group) {
        EdgeHit first = group.get(0);
        int x = (int) Math.round(first.x()), z = (int) Math.round(first.z()), count = group.size();
        boolean afk = true;
        double dx = 0, dz = 0;
        for (EdgeHit hit : group) {
            afk &= hit.player().afk();
            dx += hit.dx();
            dz += hit.dz();
        }
        if (Math.hypot(dx, dz) < 0.01) {
            dx = first.dx();
            dz = first.dz();
        }
        int color = afk ? PLAYER_AFK : PLAYER_ONLINE;
        int box = edgeBox(count);
        g.fill(x - box / 2 - 1, z - box / 2 - 1, x + box / 2 + 1, z + box / 2 + 1, 0xE0000000);
        g.fill(x - box / 2, z - box / 2, x + box / 2, z + box / 2, color);
        if (count == 1) {
            MapBridge.head(g, first.player().name(), x - 4, z - 4, 8);
        } else {
            int[][] places = {{-7, -3, 7}, {-3, -5, 7}, {1, -7, 7}};
            int shown = Math.min(3, count);
            for (int i = 0; i < shown; i++) {
                MapBridge.head(g, group.get(i).player().name(), x + places[i][0], z + places[i][1], places[i][2]);
            }
            String number = count > 99 ? "99+" : String.valueOf(count);
            int nw = screen.font().width(number) + 3;
            g.fill(x + box / 2 - nw, z + box / 2 - 8, x + box / 2 + 1, z + box / 2 + 1, 0xE0000000);
            g.text(screen.font(), number, x + box / 2 - nw + 2, z + box / 2 - 7, 0xFFFFFFFF);
        }

        double length = Math.hypot(dx, dz);
        int ax = GuiStyle.clamp((int) Math.round(x + dx / length * 12), 5, screen.width - 5);
        int az = GuiStyle.clamp((int) Math.round(z + dz / length * 12), 7, screen.height - 4);
        // Die Kartenrichtung: Norden ist oben, nicht die Blickrichtung des eigenen Spielers.
        String arrow = Guide.arrow(Math.toDegrees(Math.atan2(dx, -dz)));
        int aw = screen.font().width(arrow);
        g.fill(ax - aw / 2 - 2, az - 2, ax + aw / 2 + 2, az + 8, 0xD0000000);
        g.centeredText(screen.font(), arrow, ax, az, color);
    }

    /** Merkt die Namen der Randmarke unter der Maus für {@link #drawEdgeTooltip}. */
    void findEdgeTooltip(int mouseX, int mouseY) {
        for (List<EdgeHit> group : edgeGroups) {
            EdgeHit first = group.get(0);
            int reach = edgeBox(group.size()) / 2 + 4;
            if (Math.abs(mouseX - Math.round(first.x())) > reach || Math.abs(mouseY - Math.round(first.z())) > reach) continue;
            StringBuilder names = new StringBuilder();
            for (int i = 0; i < Math.min(3, group.size()); i++) {
                if (i > 0) names.append(", ");
                names.append(group.get(i).player().name());
            }
            if (group.size() > 3) names.append(" +").append(group.size() - 3);
            edgeTooltip = names.toString();
        }
    }

    void drawEdgeTooltip(GuiGraphicsExtractor g, int mx, int my) {
        if (edgeTooltip != null) GuiStyle.tooltip(g, screen.font(), edgeTooltip, mx + 8, my + 8, screen.width, screen.height);
    }
}
