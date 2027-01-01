package io.github.josuam.milosmap.waypoints;

import io.github.josuam.milosmap.ServerRules;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.feature.Cached;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.tasks.TaskFeature;
import io.github.josuam.milosmap.tasks.Tasks;
import java.util.ArrayList;
import java.util.List;

/**
 * Wegpunkte und Todespunkte als einfache Marken, für die Minimap und die Markierungen in der Welt. Dieselben Objekte des
 * Kartenservers wie auf der großen Karte, nur gelesen.
 */
public final class Marks {
    /** {@code y} ist {@code null} ohne bekannte Höhe; {@code set} ist leer bei Todespunkten, {@code icon} leer ohne Symbol. */
    public record Mark(int x, Integer y, int z, String name, int color, boolean death, String set, String icon) {
        public Mark(int x, Integer y, int z, String name, int color, boolean death, String set) {
            this(x, y, z, name, color, death, set, "");
        }
    }

    private static final Cached<List<Mark>> MARKS = new Cached<>(), DEATHS = new Cached<>();

    private Marks() {}

    /** Nur für den Spieltest: Marken ohne Kartenserver. */
    private static volatile List<Mark> forTest;

    public static void useForTest(List<Mark> marks) {
        forTest = marks;
    }

    static boolean testing() {
        return forTest != null;
    }

    /**
     * Was im Spiel (Welt und Minimap) auf dieser Dimension ({@code overworld}, {@code nether}, {@code end}) steht: nur die
     * dafür eingeschalteten Sets und, je nach Einstellung, die Todespunkte.
     */
    public static List<Mark> in(String dimension) {
        if (ServerRules.blocked(ServerRules.Block.WAYPOINTS)) return List.of();
        if (forTest != null) return forTest;
        if (dimension == null) return List.of();
        boolean waypoints = Waypoints.shown(), own = Settings.deathsInWorld;
        boolean deaths = Members.member() && "on".equals(Settings.option("deathLayer", "on"));
        return MARKS.get(() -> read(dimension, waypoints, own, deaths), dimension, Members.objects().revision(), Members.world(),
                Members.role(), waypoints, own, deaths, OwnPointsFeature.revision(), OwnPointsFeature.points(),
                Settings.option(Waypoints.WORLD_ON, ""), Settings.option(Waypoints.WORLD_OFF, ""), Settings.optionsRevision());
    }

    /** Ein eigener Todespunkt, den auch der Kartenserver kennt, steht nur einmal da. */
    private static List<Mark> joined(List<Mark> server, List<Mark> own) {
        if (own.isEmpty()) return server;
        List<Mark> all = new ArrayList<>(server);
        for (Mark mark : own) {
            if (!mark.death() || server.stream().noneMatch(s -> s.death() && Math.abs(s.x() - mark.x()) <= 2 && Math.abs(s.z() - mark.z()) <= 2)) {
                all.add(mark);
            }
        }
        return all;
    }

    private static List<Mark> read(String dimension, boolean waypoints, boolean ownDeaths, boolean serverDeaths) {
        List<Mark> marks = new ArrayList<>();
        if (waypoints) {
            for (Waypoints.Spot spot : Waypoints.spots(dimension, true)) {
                if (!spot.death() && Waypoints.inWorld(spot.set())) {
                    marks.add(new Mark(spot.x(), spot.y(), spot.z(), spot.name(), spot.color(), false, spot.set(), spot.icon()));
                }
            }
        }
        if (ownDeaths) marks.addAll(OwnPointsFeature.marks(dimension));
        if (serverDeaths) marks = new ArrayList<>(joined(deaths(dimension), marks));
        return List.copyOf(marks);
    }

    /** Die Todespunkte dieser Welt und Dimension. */
    static List<Mark> deaths(String dimension) {
        if (ServerRules.blocked(ServerRules.Block.WAYPOINTS)) return List.of();
        if (forTest != null) return forTest.stream().filter(Mark::death).toList();
        boolean member = Members.member();
        return DEATHS.get(() -> deaths(dimension, member), dimension, member, Members.objects().revision(), Members.world(),
                OwnPointsFeature.revision(), OwnPointsFeature.points());
    }

    private static List<Mark> deaths(String dimension, boolean member) {
        List<Mark> own = OwnPointsFeature.marks(dimension);
        if (!member) return own;
        List<Mark> marks = new ArrayList<>();
        for (Tasks.Death death : TaskFeature.deaths()) {
            if (dimension.equals(death.dimension())
                    && (death.world() == null || Members.world() == null || death.world().equals(Members.world()))) {
                marks.add(new Mark(death.x(), death.y(), death.z(), death.name(), OwnPointsFeature.DEATH, true, ""));
            }
        }
        return joined(marks, own);
    }
}
