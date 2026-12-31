package io.github.josuam.milosmap.people;

import io.github.josuam.milosmap.MapBridge;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.search.LastSeen;
import io.github.josuam.milosmap.share.PlayerSearch;
import io.github.josuam.milosmap.share.core.PlayerHits;
import io.github.josuam.milosmap.sharedmap.SharedMap;
import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;

/** Spieler finden und zeigen: die eine Stelle für Suche, Gebiete, Wegpunkte und Mitgliedskarte. */
public final class People {
    /** Das Clan-Kürzel, Farbe als ARGB. */
    public record Tag(String text, int color) {}

    /**
     * Ein Treffer: {@code member} steht in der Liste der Karte, {@code outside} kommt von außerhalb, {@code formerly} hieß
     * früher wie das Suchwort.
     */
    public record Found(Person person, boolean member, boolean online, boolean outside, boolean formerly) {}

    private static final long SETTLE_MS = 400, FRESH_MS = 200, KEEP_MS = 10 * 60_000, FAILED_MS = 60_000;
    /** Im Spieltest wird nirgends draußen gefragt. */
    private static final boolean OFFLINE = System.getProperty("milosmap.test") != null;

    /** Eine Nachfrage draußen: {@code person} {@code null} heißt „gibt es nicht“, {@code pending}: noch unterwegs. */
    private record Looked(Person person, boolean pending, long until) {}

    private static final Map<String, Looked> LOOKED = new HashMap<>();
    private static final Map<String, Tag> TAGS = new ConcurrentHashMap<>();
    private static NameSource source = new MojangSource();
    private static NameBook book;
    /** Je Suchwort, damit sich die Suche und ein Namensfeld nicht gegenseitig die Wartezeit zurücksetzen. */
    private static final Map<String, Asked> ASKED = new LinkedHashMap<>(8, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Asked> eldest) {
            return size() > 8;
        }
    };
    private static boolean searching;

    private static final class Asked {
        final long at = System.currentTimeMillis();
        long computed;
        List<Found> hits = List.of();
        boolean searching;
    }

    private People() {}

    /** Eine andere Außenquelle. */
    public static void use(NameSource other) {
        source = other;
        LOOKED.clear();
        ASKED.clear();
    }

    static synchronized NameBook book() {
        if (book == null) book = new NameBook(FabricLoader.getInstance().getConfigDir().resolve("milos-map-names.json"));
        return book;
    }

    /** Wer zum Getippten passt; lädt im Hintergrund nach, deshalb bei Bedarf je Bild neu fragen. */
    public static List<Person> suggest(String query) {
        return find(query).stream().map(Found::person).toList();
    }

    /**
     * Wie {@link #suggest}, mit dem, was die Anzeige wissen muss: erst die Liste der Karte (und wer gerade hier spielt), passt
     * dort nichts, von außen; frühere Namen nur bei genau diesem Wort.
     */
    public static List<Found> find(String query) {
        String q = query.strip().toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        if (q.isEmpty()) return List.of();
        Asked asked = ASKED.computeIfAbsent(q, k -> new Asked());
        if (now - asked.computed >= FRESH_MS) {
            asked.computed = now;
            asked.hits = gather(q, now - asked.at >= SETTLE_MS);
            asked.searching = searching;
        }
        searching = asked.searching;
        return asked.hits;
    }

    /** Ob zum zuletzt Gefragten noch etwas kommen kann. */
    public static boolean searching() {
        return searching;
    }

    private static List<Found> gather(String q, boolean settled) {
        String uuid = NameBook.uuid(q);
        boolean name = q.matches("[a-z0-9_]{3,16}");
        Map<String, Found> found = new LinkedHashMap<>();
        for (Directory.Member m : Directory.members()) {
            if (m.name().toLowerCase(Locale.ROOT).contains(q) || m.uuid().equals(uuid)) {
                found.put(m.name().toLowerCase(Locale.ROOT), new Found(new Person(m.uuid(), m.name()), true,
                        m.online() || online(m.name()), false, false));
            }
        }
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) {
            for (var info : connection.getOnlinePlayers()) {
                String here = info.getProfile().name(), id = info.getProfile().id().toString().replace("-", "");
                if (here.toLowerCase(Locale.ROOT).contains(q) || id.equals(uuid)) {
                    book().seen(id, here, true);
                    found.putIfAbsent(here.toLowerCase(Locale.ROOT), new Found(new Person(id, here), false, true, false, false));
                }
            }
        }
        for (String id : book().formerly(q)) {
            Directory.Member member = Directory.of(new Person(id, ""));
            String current = member != null ? member.name() : book().name(id);
            if (current == null) continue;
            found.put(current.toLowerCase(Locale.ROOT), new Found(new Person(id, current), member != null, online(current), false, true));
        }
        boolean nothing = found.isEmpty();
        searching = !settled;
        if (settled) {
            if (name) {
                for (PlayerHits.Hit hit : PlayerSearch.hits(PlayerSearch.find(q))) {
                    if (!hit.tag().isEmpty()) TAGS.put(hit.name().toLowerCase(Locale.ROOT), new Tag(hit.tag(), hit.color()));
                    outside(found, q, nothing, new Person(hit.uuid(), hit.name()));
                }
                for (LastSeen.Player p : LastSeen.find(q)) outside(found, q, nothing, new Person(p.uuid(), p.name()));
            }
            boolean exact = uuid != null ? found.values().stream().anyMatch(f -> f.person().uuid().equals(uuid)) : found.containsKey(q);
            if (!exact && (name || uuid != null)) {
                Looked looked = look(uuid != null ? uuid : q, uuid != null);
                searching = looked.pending();
                Person person = looked.person();
                if (person != null) found.putIfAbsent(person.name().toLowerCase(Locale.ROOT), found(person, true));
            }
        }
        List<Found> list = new ArrayList<>(found.values());
        list.sort(Comparator.comparing((Found f) -> !f.person().name().toLowerCase(Locale.ROOT).startsWith(q))
                .thenComparing(f -> !f.member()).thenComparing(Found::outside)
                .thenComparing(f -> f.person().name().toLowerCase(Locale.ROOT)));
        return List.copyOf(list);
    }

    /** Ein Treffer von außen: nur, wenn drinnen nichts passt, oder wenn er genau so heißt. */
    private static void outside(Map<String, Found> found, String q, boolean nothing, Person person) {
        String key = person.name().toLowerCase(Locale.ROOT);
        book().seen(person.uuid(), person.name(), false);
        if (nothing ? key.contains(q) : key.equals(q)) found.putIfAbsent(key, found(person, true));
    }

    private static Found found(Person person, boolean outside) {
        return new Found(person, false, online(person.name()), outside, false);
    }

    private static Looked look(String key, boolean byUuid) {
        long now = System.currentTimeMillis();
        Looked looked = LOOKED.get(key);
        if (looked != null && now < looked.until()) return looked;
        if (OFFLINE) return new Looked(null, false, 0);
        LOOKED.values().removeIf(l -> now >= l.until());
        Looked waiting = new Looked(null, true, now + FAILED_MS);
        LOOKED.put(key, waiting);
        (byUuid ? source.byUuid(key) : source.byName(key)).whenComplete((person, error) -> Minecraft.getInstance().execute(() -> {
            if (error != null) {
                LOOKED.put(key, new Looked(null, false, System.currentTimeMillis() + FAILED_MS));
                return;
            }
            if (person != null) book().seen(person.uuid(), person.name(), true);
            LOOKED.put(key, new Looked(person, false, System.currentTimeMillis() + KEEP_MS));
            stale();
        }));
        return waiting;
    }

    /** Beim nächsten Fragen neu rechnen. */
    private static void stale() {
        ASKED.values().forEach(a -> a.computed = 0);
    }

    /** Ob der Spieler gerade hier spielt oder seinen Standort auf der Karte teilt. */
    public static boolean online(String name) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null && connection.getPlayerInfo(name) != null) return true;
        for (SharedMap.Player p : SharedMap.players()) if (p.name().equalsIgnoreCase(name)) return true;
        return false;
    }

    /** Das Clan-Kürzel wie im Spiel und auf der CastCrafter-Webseite, oder {@code null}. */
    public static Tag tag(Person person) {
        Tag tag = TAGS.get(person.name().toLowerCase(Locale.ROOT));
        return tag != null ? tag : LastSeen.tag(person.name());
    }

    /** Fragt Clan-Kürzel und „zuletzt online“ nach, wenn sie noch fehlen (einmal je Name, gemerkt). */
    public static void ask(Person person) {
        LastSeen.find(person.name());
        for (PlayerHits.Hit hit : PlayerSearch.hits(PlayerSearch.find(person.name()))) {
            if (!hit.tag().isEmpty()) TAGS.put(hit.name().toLowerCase(Locale.ROOT), new Tag(hit.tag(), hit.color()));
        }
    }

    /** Die Seite dieses Spielers bei NameMC, {@code null} ohne bekannte UUID. Gelesen wird sie nie, nur verlinkt. */
    public static URI nameMc(Person person) {
        String uuid = NameBook.uuid(person.uuid());
        return uuid == null ? null : URI.create("https://namemc.com/profile/" + NameBook.dashed(uuid));
    }

    /** Öffnet NameMC im Browser, mit der Rückfrage des Spiels. */
    public static void openNameMc(Screen parent, Person person) {
        URI link = nameMc(person);
        if (link != null) ConfirmLinkScreen.confirmLinkNow(parent, link);
    }

    /** Das kleine „n“-Zeichen (10 Punkte im Quadrat). */
    public static void drawNameMc(GuiGraphicsExtractor g, int x, int y, boolean lit) {
        int color = lit ? 0xFFFFFFFF : 0xFF909090;
        g.fill(x, y, x + 10, y + 10, 0xFF202020);
        g.outline(x, y, 10, 10, lit ? 0xFFA0A0A0 : 0xFF505050);
        g.fill(x + 3, y + 3, x + 4, y + 8, color);
        g.fill(x + 4, y + 3, x + 7, y + 4, color);
        g.fill(x + 6, y + 4, x + 7, y + 8, color);
    }

    /** Das Zeichen „hieß früher so“: eine kleine Uhr (9 Punkte). */
    public static void drawFormer(GuiGraphicsExtractor g, int x, int y) {
        int color = 0xFFB0B0B0;
        g.fill(x + 2, y, x + 7, y + 1, color);
        g.fill(x + 2, y + 8, x + 7, y + 9, color);
        g.fill(x, y + 2, x + 1, y + 7, color);
        g.fill(x + 8, y + 2, x + 9, y + 7, color);
        g.fill(x + 1, y + 1, x + 2, y + 2, color);
        g.fill(x + 7, y + 1, x + 8, y + 2, color);
        g.fill(x + 1, y + 7, x + 2, y + 8, color);
        g.fill(x + 7, y + 7, x + 8, y + 8, color);
        g.fill(x + 4, y + 2, x + 5, y + 5, color);
        g.fill(x + 5, y + 4, x + 7, y + 5, color);
    }

    /** Kopf und Name (12 Punkte hoch), dahinter das Clan-Kürzel; zurück: die belegte Breite. */
    public static int draw(GuiGraphicsExtractor g, Font font, Person person, int x, int y) {
        MapBridge.head(g, person.name(), x, y, 12);
        g.text(font, person.name(), x + 16, y + 2, 0xFFFFFFFF, true);
        int width = 16 + font.width(person.name());
        Tag tag = tag(person);
        if (tag != null) {
            g.text(font, tag.text(), x + width + 4, y + 2, tag.color(), true);
            width += 4 + font.width(tag.text());
        }
        if (ASKED.values().stream().anyMatch(a -> a.hits.stream().anyMatch(f -> f.formerly() && f.person().equals(person)))) {
            drawFormer(g, x + width + 4, y + 2);
            width += 13;
        }
        return width;
    }

    /** Beim Trennen: was zu dieser Karte gehört, geht; die gemerkten Namen bleiben. */
    static void disconnected() {
        Directory.clear();
        ASKED.clear();
        save(false);
    }

    static void save(boolean now) {
        NameBook names = book;
        if (names == null) return;
        Runnable write = () -> {
            try {
                names.save();
            } catch (java.io.IOException e) {
                MilosMapClient.LOG.warn("Cannot keep the names: {}", e.toString());
            }
        };
        if (now) write.run();
        else net.minecraft.util.Util.ioPool().execute(write);
    }
}
