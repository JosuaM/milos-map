package io.github.josuam.milosmap.waypoints;

import io.github.josuam.milosmap.core.MemberList;
import io.github.josuam.milosmap.core.SafeFile;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Private Wegpunkte, ihre Sets, Todespunkte und der Verlauf des Gelöschten, ganz ohne Kartenserver: eine Datei je Server im
 * Ordner seiner Karte. Alles bleibt auf diesem Rechner. Ohne Spielklassen, damit der Selbsttest sie prüfen kann.
 */
public final class OwnPoints {
    public static final String FILE = "own-points.json";
    /** So viele Todespunkte bleiben, die neuesten. */
    public static final int DEATHS = 5;
    /** So viele gelöschte Punkte merkt sich der Verlauf. */
    public static final int HISTORY = 100;
    /** Das feste private Set; es läuft nie ab und lässt sich nicht löschen. */
    public static final String PRIVATE = "local";
    /** Laufzeiten eines Sets in Stunden; 0 = dauerhaft. */
    public static final List<Integer> LIFETIMES = List.of(0, 1, 12, 24, 72);

    /**
     * Ein Punkt. {@code dimension}: {@code overworld}, {@code nether} oder {@code end}. {@code set} {@code null}: das private
     * Set; {@code category}, {@code icon} und {@code people} dürfen fehlen (ältere Dateien).
     */
    public record Own(String name, String dimension, int x, int y, int z, boolean death, String set, String category, String icon,
            List<MemberList.Member> people) {
        public Own(String name, String dimension, int x, int y, int z, boolean death) {
            this(name, dimension, x, y, z, death, null, null, null);
        }

        public Own(String name, String dimension, int x, int y, int z, boolean death, String set, String category, String icon) {
            this(name, dimension, x, y, z, death, set, category, icon, null);
        }

        public String setId() { return set == null ? PRIVATE : set; }

        /** Die Mitglieder an diesem Punkt, nie {@code null}. */
        public List<MemberList.Member> members() { return people == null ? List.of() : people; }
    }

    /** Ein selbst angelegtes privates Set. {@code until}: Ablauf in Millisekunden, 0 = dauerhaft; {@code color} darf fehlen. */
    public record LocalSet(String id, String name, int hours, long until, String color) {}

    /**
     * Ein Eintrag im Verlauf. {@code server}: die Kennung des Server-Sets, aus dem der Punkt kam, sonst {@code null};
     * {@code setName}: wie das Set hieß; {@code color}: die Serverfarbe.
     */
    public record Gone(Own point, String setName, String server, String color, long at) {}

    /**
     * {@code privateColor}: die Farbe des festen privaten Sets, das nicht unter {@code sets} steht; {@code lines}: je Set
     * Linienart und Dicke seiner Gebiete.
     */
    private record Saved(List<Own> points, List<LocalSet> sets, List<Gone> history, String privateColor, Map<String, String> lines) {}

    private final Path file;
    private final List<Own> points = new ArrayList<>();
    private final List<LocalSet> sets = new ArrayList<>();
    private final List<Gone> history = new ArrayList<>();
    private String privateColor;
    private final Map<String, String> lines = new HashMap<>();
    private int revision;
    private boolean unread;

    public OwnPoints(Path file) {
        this.file = file;
        load();
    }

    /** Lässt sich die Datei nur gerade nicht lesen, bleibt sie, wie sie ist: nichts wird darüber geschrieben. */
    private void load() {
        unread = false;
        byte[] bytes;
        try {
            if (!Files.isRegularFile(file)) return;
            bytes = Files.readAllBytes(file);
        } catch (IOException e) {
            unread = true;
            return;
        }
        try {
            Saved saved = new Gson().fromJson(new String(bytes, StandardCharsets.UTF_8), Saved.class);
            if (saved != null) {
                if (saved.points() != null) saved.points().stream().filter(OwnPoints::whole).forEach(points::add);
                if (saved.sets() != null) saved.sets().stream().filter(s -> s != null && s.id() != null && s.name() != null).forEach(sets::add);
                if (saved.history() != null) saved.history().stream().filter(g -> g != null && whole(g.point())).forEach(history::add);
                privateColor = saved.privateColor();
                if (saved.lines() != null) lines.putAll(saved.lines());
            }
            revision++;
        } catch (JsonParseException e) {
            // Kaputt: beiseitelegen, damit das nächste Speichern nichts davon überschreibt.
            try {
                Files.move(file, file.resolveSibling(FILE + ".broken"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException stays) {
                unread = true;
            }
        }
    }

    /** Vor jeder Änderung: eine noch ungelesene Datei erst lesen, sonst ginge ihr Inhalt verloren. */
    private void ready() throws IOException {
        if (unread) load();
        if (unread) throw new IOException(FILE + " cannot be read");
    }

    private static boolean whole(Own p) {
        return p != null && p.name() != null && p.dimension() != null;
    }

    public List<Own> all() { return List.copyOf(points); }

    /** Die selbst angelegten Sets, ohne das feste private. */
    public List<LocalSet> sets() { return List.copyOf(sets); }

    /** Der Verlauf, das Neueste zuerst. */
    public List<Gone> history() { return List.copyOf(history); }

    public int revision() { return revision; }

    public List<Own> in(String dimension) {
        return points.stream().filter(p -> p.dimension().equals(dimension)).toList();
    }

    public LocalSet set(String id) {
        return sets.stream().filter(s -> s.id().equals(id)).findFirst().orElse(null);
    }

    /** Ein neuer Wegpunkt im privaten Set; ohne Namen heißt er „{@code prefix} N“ mit der nächsten freien Zahl. */
    public Own add(String name, String prefix, String dimension, int x, int y, int z) throws IOException {
        return add(name, prefix, dimension, x, y, z, null, null, null);
    }

    public Own add(String name, String prefix, String dimension, int x, int y, int z, String set, String category, String icon)
            throws IOException {
        ready();
        Own own = new Own(name == null || name.isBlank() ? freeName(prefix) : name, dimension, x, y, z, false,
                PRIVATE.equals(set) ? null : set, category, icon);
        points.add(own);
        save();
        return own;
    }

    private String freeName(String prefix) {
        for (int n = 1; ; n++) {
            String free = prefix + " " + n;
            if (points.stream().noneMatch(p -> p.name().equals(free))) return free;
        }
    }

    public boolean replace(Own old, Own changed) throws IOException {
        ready();
        int at = points.indexOf(old);
        if (at < 0) return false;
        points.set(at, changed);
        save();
        return true;
    }

    public void died(String name, String dimension, int x, int y, int z) throws IOException {
        ready();
        points.add(new Own(name, dimension, x, y, z, true));
        while (points.stream().filter(Own::death).count() > DEATHS) points.remove(points.stream().filter(Own::death).findFirst().orElseThrow());
        save();
    }

    /** Löscht einen Punkt; er steht danach im Verlauf. */
    public boolean remove(Own own) throws IOException {
        ready();
        if (!points.remove(own)) return false;
        keep(new Gone(own, setName(own.setId()), null, null, System.currentTimeMillis()));
        save();
        return true;
    }

    private String setName(String id) {
        LocalSet set = set(id);
        return set == null ? null : set.name();
    }

    /** Merkt einen Punkt, der auf dem Kartenserver gelöscht wurde. */
    public void remember(Own point, String setName, String server, String color) throws IOException {
        ready();
        keep(new Gone(point, setName, server, color, System.currentTimeMillis()));
        save();
    }

    private void keep(Gone gone) {
        history.addFirst(gone);
        while (history.size() > HISTORY) history.removeLast();
    }

    /** Nimmt einen Eintrag aus dem Verlauf (etwa nach dem Wiederanlegen auf dem Server). */
    public boolean forget(Gone gone) throws IOException {
        ready();
        if (!history.remove(gone)) return false;
        save();
        return true;
    }

    /** Holt einen privaten Punkt zurück; gibt es sein Set nicht mehr, ins private. */
    public Own restore(Gone gone) throws IOException {
        ready();
        if (!history.remove(gone)) return null;
        Own p = gone.point();
        Own back = set(p.setId()) != null || PRIVATE.equals(p.setId()) ? p
                : new Own(p.name(), p.dimension(), p.x(), p.y(), p.z(), p.death(), null, p.category(), p.icon(), p.people());
        points.add(back);
        save();
        return back;
    }

    private boolean known(String id) {
        return set(id) != null || history.stream().anyMatch(g -> g.point().setId().equals(id));
    }

    /** Jede Kennung nur einmal: Sonst erbte ein neues Set, was für ein gelöschtes eingestellt war, und der Verlauf legte dessen Punkte hinein. */
    public LocalSet addSet(String name) throws IOException {
        ready();
        String id;
        long n = System.currentTimeMillis();
        do id = PRIVATE + "-" + Long.toString(n++, 36);
        while (known(id));
        LocalSet set = new LocalSet(id, name, 0, 0, null);
        sets.add(set);
        save();
        return set;
    }

    /** Die Laufzeit eines Sets, gerechnet ab {@code now}; 0 = dauerhaft. Das feste private Set hat keine. */
    public boolean lifetime(String id, int hours, long now) throws IOException {
        ready();
        LocalSet set = set(id);
        if (set == null) return false;
        sets.set(sets.indexOf(set), new LocalSet(id, set.name(), hours, hours <= 0 ? 0 : now + hours * 3_600_000L, set.color()));
        save();
        return true;
    }

    /** Die Farbe eines privaten Sets ("#rrggbb"); leer: ohne. */
    public String color(String id) {
        LocalSet set = set(id);
        String color = PRIVATE.equals(id) ? privateColor : set == null ? null : set.color();
        return color == null ? "" : color;
    }

    /** {@code color} leer: ohne. */
    public void color(String id, String color) throws IOException {
        ready();
        String kept = color.isEmpty() ? null : color;
        LocalSet set = set(id);
        if (PRIVATE.equals(id)) privateColor = kept;
        else if (set != null) sets.set(sets.indexOf(set), new LocalSet(id, set.name(), set.hours(), set.until(), kept));
        else return;
        save();
    }

    /** Linienart und Dicke der Gebiete eines Sets („art:dicke“); leer: keine Vorgabe. */
    public String line(String id) {
        return lines.getOrDefault(id, "");
    }

    public void line(String id, String line) throws IOException {
        ready();
        if (line.isEmpty()) lines.remove(id);
        else lines.put(id, line);
        save();
    }

    /** Setzt die Mitglieder eines Punkts. */
    public void people(Own own, List<MemberList.Member> people) throws IOException {
        replace(own, new Own(own.name(), own.dimension(), own.x(), own.y(), own.z(), own.death(), own.set(), own.category(),
                own.icon(), people.isEmpty() ? null : List.copyOf(people)));
    }

    /** Löscht ein Set; seine Punkte stehen danach im Verlauf. */
    public boolean removeSet(String id) throws IOException {
        ready();
        LocalSet set = set(id);
        if (set == null) return false;
        long now = System.currentTimeMillis();
        for (Own p : List.copyOf(points)) {
            if (!p.death() && p.setId().equals(id)) {
                points.remove(p);
                keep(new Gone(p, set.name(), null, null, now));
            }
        }
        sets.remove(set);
        lines.remove(id);
        save();
        return true;
    }

    /** Räumt abgelaufene Sets weg (Punkte in den Verlauf) und nennt ihre Namen. */
    public List<String> expire(long now) throws IOException {
        // Läuft jede Sekunde: so erscheinen die Punkte wieder, sobald die Datei lesbar ist.
        if (unread) load();
        List<String> gone = new ArrayList<>();
        for (LocalSet set : List.copyOf(sets)) {
            if (set.until() > 0 && set.until() <= now) {
                removeSet(set.id());
                gone.add(set.name());
            }
        }
        return gone;
    }

    private void save() throws IOException {
        revision++;
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(FILE + ".tmp");
        Files.writeString(temp, new Gson().toJson(new Saved(points, sets, history, privateColor, lines)), StandardCharsets.UTF_8);
        SafeFile.replace(temp, file);
    }
}
