package io.github.josuam.milosmap;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.josuam.milosmap.sharedmap.SharedAssets;
import io.github.josuam.milosmap.sharedmap.SharedPalette;
import io.github.josuam.milosmap.core.Drafts;
import io.github.josuam.milosmap.drawing.Boards;
import io.github.josuam.milosmap.drawing.LocalStrokes;
import io.github.josuam.milosmap.photos.PhotoImages;
import io.github.josuam.milosmap.photos.PhotoStore;
import io.github.josuam.milosmap.tasks.Tasks;
import io.github.josuam.milosmap.waypoints.Places;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;

/** Prüft ohne Minecraft, was lokal gespeichert und vom Kartenserver gelesen wird: Entwürfe, Striche, Gruppen, Fotos, Orte. */
public final class EtappeSelfTest {
    private EtappeSelfTest() {}

    public static void run(Path folder) throws IOException {
        Files.createDirectories(folder);
        drafts(folder.resolve("drafts.json"));
        strokes(folder.resolve(LocalStrokes.FILE));
        photos(folder.resolve(PhotoStore.FILE));
        pictures();
        boards();
        tasks();
        places();
        baseWithoutFlags();
    }

    private static void baseWithoutFlags() {
        SharedAssets assets = new SharedAssets(null, "", "", () -> {});
        assets.index = new JsonObject();
        require(new SharedPalette(null, assets, "").flagsOf(3) == 0, "a base map without flags");
    }

    private static void drafts(Path file) throws IOException {
        Drafts drafts = new Drafts(file);
        drafts.put("a", "Haus\nbauen");
        require(new Drafts(file).get("a").equals("Haus\nbauen"), "a draft survives");
        drafts.put("a", "");
        require(new Drafts(file).get("a").isEmpty(), "an empty draft is gone");
        Files.writeString(file, "{ halb");
        require(new Drafts(file).get("a").isEmpty() && Files.exists(file.resolveSibling("drafts.json.broken")), "a broken file is kept");
    }

    private static void strokes(Path file) throws IOException {
        LocalStrokes strokes = new LocalStrokes(file);
        String id = LocalStrokes.newId();
        strokes.put(id, object("{'daten':{'breite':4}}"));
        var saved = new LocalStrokes(file).all();
        require(saved.size() == 1 && saved.getFirst().get("id").getAsString().equals(id)
                && saved.getFirst().get("typ").getAsString().equals("drawing"), "a stroke survives");
        strokes.remove(id);
        require(new LocalStrokes(file).all().isEmpty(), "erased");

        // Nur gerade nicht lesbar: nie darüber schreiben. (Windows kennt diese Sperre nicht, dort entfällt die Prüfung.)
        strokes.put(id, object("{'daten':{'breite':4}}"));
        if (file.toFile().setReadable(false) && !Files.isReadable(file)) {
            LocalStrokes locked = new LocalStrokes(file);
            boolean refused = false;
            try {
                locked.put(LocalStrokes.newId(), object("{'daten':{'breite':2}}"));
            } catch (IOException expected) {
                refused = true;
            }
            require(refused, "an unreadable file is not overwritten");
            file.toFile().setReadable(true);
            locked.put(LocalStrokes.newId(), object("{'daten':{'breite':2}}"));
            require(new LocalStrokes(file).all().size() == 2, "and nothing is lost once it can be read");
        }
        file.toFile().setReadable(true);
    }

    private static void photos(Path file) throws IOException {
        PhotoStore store = new PhotoStore(file);
        PhotoStore.Photo photo = new PhotoStore.Photo("a.png", "overworld", 1, 64, 2, 90, 0, 5, "", "");
        store.put(photo);
        store.put(photo.withMarker("m"));
        store.put(photo.shared("obj"));
        List<PhotoStore.Photo> saved = new PhotoStore(file).all();
        require(saved.size() == 2 && saved.stream().anyMatch(p -> p.marker().equals("m"))
                && saved.stream().anyMatch(p -> !p.local() && p.marker().isEmpty()), "photos: " + saved);
        for (PhotoStore.Photo p : saved) store.remove(store.all().getFirst());
        require(new PhotoStore(file).all().isEmpty(), "photos removed");
    }

    /** Auch ein Bild aus lauter Rauschen bleibt unter der Grenze des Kartenservers. */
    private static void pictures() throws IOException {
        BufferedImage noise = new BufferedImage(2560, 1440, BufferedImage.TYPE_INT_ARGB);
        Random random = new Random(1);
        for (int y = 0; y < noise.getHeight(); y++) {
            for (int x = 0; x < noise.getWidth(); x++) noise.setRGB(x, y, 0xFF000000 | random.nextInt(0x1000000));
        }
        byte[] jpeg = PhotoImages.jpeg(noise);
        require(jpeg.length <= PhotoImages.MOST_BYTES && jpeg.length > 100 && (jpeg[0] & 0xFF) == 0xFF && (jpeg[1] & 0xFF) == 0xD8, "jpeg " + jpeg.length);
    }

    private static void boards() {
        var boards = Boards.read(List.of(
                object("{'id':'b','daten':{'name':'Zwei','leiter':{'id':'AA-1','name':'A'},'mitglieder':[{'id':'bb2','name':'B'}]}}"),
                object("{'id':'kaputt','daten':{}}")));
        require(boards.size() == 1 && boards.getFirst().mine("aa1") && boards.getFirst().mine("bb2") && !boards.getFirst().mine("cc3"), "boards");
    }

    private static void tasks() {
        var list = Tasks.list(List.of(
                object("{'id':'a','welt':1,'daten':{'titel':'A','status':'uebernommen','plaetze':0,'kategorie':'bauen','bauart':'vorlage',"
                        + "'vorlage':'Haus','uebernommen':[{'id':'a-1','name':'Alex'},{'id':'b2','name':'Bo'}]}}"),
                object("{'id':'b','welt':1,'daten':{'titel':'B','status':'uebernommen','uebernommenVon':{'id':'a-1','name':'Alex'}}}")), 1);
        Tasks.Task many = list.stream().filter(t -> t.id().equals("a")).findFirst().orElseThrow();
        Tasks.Task one = list.stream().filter(t -> t.id().equals("b")).findFirst().orElseThrow();
        require(many.slots() == 0 && many.free() && many.mine("a1") && many.names().equals("Alex, Bo")
                && many.extra().category().equals("bauen") && many.extra().template().equals("Haus"), "several people");
        require(one.slots() == 1 && !one.free() && one.mine("a1") && one.extra().empty(), "one person");
    }

    private static void places() {
        Places.Info village = Places.read(object("{'id':'d','daten':{'titel':'Inseldorf','beschreibung':'Die Mitte','plan':'../x.png',"
                + "'mitglieder':'Alex, Bo; Alex','bilder':['abc'],'fotos':['fotos/dorf.webp','fotos/../geheim.png']}}"));
        require(village.special() && village.area().equals("dorf") && village.text().equals("Die Mitte") && village.plan().isEmpty()
                && village.members().equals(List.of("Alex", "Bo")) && village.pictures().equals(List.of("abc", "web:fotos/dorf.webp")),
                "special place: " + village);
        var homes = Places.homes(List.of(
                object("{'id':'1','daten':{'titel':'Steves Haus','farbe':'#4a90e2'}}"),
                object("{'id':'2','daten':{'titel':'WG','mitglieder':'Zoe, Alex'}}"),
                object("{'id':'3','daten':{'titel':'Farm','farbe':'#ffffff'}}")));
        require(homes.stream().map(Places.Home::name).toList().equals(List.of("Alex", "Steves Haus", "Zoe")), "homes: " + homes);
    }

    private static JsonObject object(String data) {
        return JsonParser.parseString(data.replace('\'', '"')).getAsJsonObject();
    }

    private static void require(boolean ok, String what) {
        if (!ok) throw new IllegalStateException("Etappe: " + what);
    }
}
