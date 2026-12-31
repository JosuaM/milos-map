package io.github.josuam.milosmap.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Regeln für Gebiete ohne Spiel: Arten, Status, wer was darf (wie {@code rechte.js} am Kartenserver), das Aussehen (wie
 * {@code s26map/dorfstyle.js}: Status = Farbe, Art = Form) und die Striche gestrichelter Ränder und Schraffuren.
 */
public final class AreaRules {
    public static final String FREE_ART = "flaeche";
    /** Die Arten in der Reihenfolge der Auswahl. */
    public static final List<String> ARTS = List.of("haus", "feld", "grundstueck", "platz", FREE_ART);
    public static final List<String> STATUS = List.of("fertig", "umbau", "abriss", "anfrage", "imbau");
    private static final int[] STATUS_RGB = {0x3FBF5F, 0xFFD93D, 0xE5484D, 0x6A9BD8, 0xFF8A1F};
    public static final List<String> FURNISHING = List.of("fertig", "wenig", "mittel", "viel");
    private static final int[] FURNISHING_RGB = {0x4FE070, 0xFFE14D, 0xFF9A2E, 0xFF5C6C};
    public static final List<String> LINES = List.of("voll", "gestrichelt", "gepunktet", "schraffiert");
    public static final int THICKEST = 6;

    private AreaRules() {}

    /** Freie Flächen gehören ihrem Ersteller, der Dorfplan dem Team und den Helfern, Projektflächen nur dem Team. */
    public enum Group { FREE, PLAN, PROJECT }

    public static Group group(String art, String plan) {
        if ("projekt".equals(art)) return Group.PROJECT;
        return plan == null || plan.isEmpty() ? Group.FREE : Group.PLAN;
    }

    /** Ändern. {@code mine}: selbst angelegt. */
    public static boolean mayEdit(Group group, boolean team, boolean helper, boolean mine) {
        return switch (group) {
            case PROJECT -> team;
            case PLAN -> team || helper;
            case FREE -> team || mine;
        };
    }

    /** Löschen; Projektflächen löscht nur der Betreiber, den die Mod nicht kennt. */
    public static boolean mayDelete(Group group, boolean team, boolean helper, boolean mine) {
        return group != Group.PROJECT && mayEdit(group, team, helper, mine);
    }

    public static int statusColor(String status) {
        int at = STATUS.indexOf(status);
        return at < 0 ? -1 : STATUS_RGB[at];
    }

    public static int furnishingColor(String furnishing) {
        int at = FURNISHING.indexOf(furnishing);
        return at < 0 ? -1 : FURNISHING_RGB[at];
    }

    /** Ob die Art eine Einrichtung hat (Häuser und Grundstücke). */
    public static boolean furnished(String art) {
        return art.equals("haus") || art.equals("grundstueck");
    }

    /**
     * Wie ein Gebiet aussieht. {@code line}: {@code voll}, {@code gestrichelt} oder {@code gepunktet}; Farben als 0xAARRGGBB.
     */
    public record Look(int fill, int border, int width, String line, boolean hatched, int hatch) {}

    /**
     * Status vor eigener Farbe vor Farbe des Sets; Art als Form; Linienart und Dicke des Sets gelten für den Rand.
     * {@code own} und {@code setColor}: 0xRRGGBB oder -1; {@code setLine} leer und {@code setWidth} 0: keine Vorgabe.
     */
    public static Look look(String art, String status, int own, int setColor, String setLine, int setWidth, boolean chosen) {
        int base = statusColor(status);
        if (base < 0) base = own >= 0 ? own : setColor >= 0 ? setColor : art.equals("platz") ? 0xD6C7A6 : 0xFFFFFF;
        int fill = 0x28, width = 1, border = base;
        String line = "voll";
        boolean hatched = false;
        switch (art) {
            case "haus" -> {
                fill = 0xB0;
                width = 2;
                border = shade(base, 0.42);
            }
            case "feld" -> hatched = true;
            case "grundstueck" -> {
                fill = 0x18;
                width = 3;
                line = "gepunktet";
            }
            case "platz" -> {
                fill = 0x8C;
                border = 0xEFE4CC;
            }
            // Freie Gebiete sollen auch klein und weit draußen auffallen.
            default -> {
                fill = 0x38;
                width = 2;
            }
        }
        switch (setLine == null ? "" : setLine) {
            case "voll", "gestrichelt", "gepunktet" -> line = setLine;
            case "schraffiert" -> {
                line = "voll";
                hatched = true;
            }
            default -> {}
        }
        if (setWidth > 0) width = Math.min(THICKEST, setWidth);
        if (chosen) {
            fill = Math.min(0xD0, fill + 0x28);
            width++;
        }
        return new Look(fill << 24 | base, 0xFF000000 | border, width, line, hatched, 0xD0000000 | base);
    }

    /** Heller ({@code factor} über 1) oder dunkler. */
    public static int shade(int rgb, double factor) {
        int out = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            out |= (int) Math.max(0, Math.min(255, Math.round((rgb >> shift & 255) * factor))) << shift;
        }
        return out;
    }

    // ----- Striche ----------------------------------------------------------------------------------------------------------

    public interface Stroke {
        void line(double ax, double ay, double bx, double by);
    }

    /**
     * Die Strecke a–b in Striche der Länge {@code on} mit Lücken {@code off}. Was außerhalb des Bildes {@code w}×{@code h}
     * liegt, entsteht gar nicht erst. {@code phase}: wo im Muster die Strecke beginnt; zurück: wo die nächste weitermacht.
     */
    public static double dashes(double ax, double ay, double bx, double by, double on, double off, double phase, double w, double h,
            Stroke out) {
        double dx = bx - ax, dy = by - ay, length = Math.hypot(dx, dy), step = on + off;
        double after = (phase + length) % step;
        if (length == 0 || step <= 0) return after;
        double from = 0, to = 1;
        double[] p = {-dx, dx, -dy, dy};
        double[] q = {ax + 8, w + 8 - ax, ay + 8, h + 8 - ay};
        for (int i = 0; i < 4; i++) {
            if (p[i] == 0) {
                if (q[i] < 0) return after;
                continue;
            }
            double r = q[i] / p[i];
            if (p[i] < 0) from = Math.max(from, r);
            else to = Math.min(to, r);
        }
        if (from >= to) return after;
        double start = from * length, end = to * length;
        for (double at = Math.floor((phase + start) / step) * step - phase; at < end; at += step) {
            double one = Math.max(start, at), two = Math.min(end, at + on);
            if (two > one) out.line(ax + dx * one / length, ay + dy * one / length, ax + dx * two / length, ay + dy * two / length);
        }
        return after;
    }

    /**
     * Schräge Striche (von links unten nach rechts oben) im Inneren der Ringe, alle {@code spacing} Bildpunkte; {@code shift}
     * hält das Muster beim Schieben der Karte an seinem Platz.
     */
    public static void hatch(List<List<double[]>> rings, double spacing, double shift, double w, double h, Stroke out) {
        double low = Double.MAX_VALUE, high = -Double.MAX_VALUE;
        for (List<double[]> ring : rings) {
            for (double[] p : ring) {
                low = Math.min(low, p[0] + p[1]);
                high = Math.max(high, p[0] + p[1]);
            }
        }
        low = Math.max(0, low);
        high = Math.min(w + h, high);
        List<Double> cuts = new ArrayList<>();
        double first = Math.floor((low - shift) / spacing) * spacing + shift;
        for (double c = first; c <= high; c += spacing) {
            cuts.clear();
            for (List<double[]> ring : rings) {
                for (int i = 0, j = ring.size() - 1; i < ring.size(); j = i++) {
                    double[] a = ring.get(j), b = ring.get(i);
                    double sa = a[0] + a[1] - c, sb = b[0] + b[1] - c;
                    if (sa > 0 != sb > 0) cuts.add(a[0] + (b[0] - a[0]) * sa / (sa - sb));
                }
            }
            cuts.sort(null);
            for (int i = 0; i + 1 < cuts.size(); i += 2) {
                double one = Math.max(Math.max(0, c - h), cuts.get(i)), two = Math.min(Math.min(w, c), cuts.get(i + 1));
                if (two > one) out.line(one, c - one, two, c - two);
            }
        }
    }
}
