package io.github.josuam.milosmap.people;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Prüft die gemerkten Namen ohne Minecraft (Teil von {@code ./gradlew selfTest}). */
public final class PeopleSelfTest {
    private PeopleSelfTest() {}

    public static void run(Path folder) throws IOException {
        String a = "0000000000004000800000000000000a", b = "0000000000004000800000000000000b";
        Path file = folder.resolve("names.json");
        NameBook book = new NameBook(file);
        book.seen(a, "Alt_Name", false);
        book.seen(a, "Neu_Name", false);
        require(book.name(a).equals("Alt_Name"), "an unsure source does not rename");
        book.seen(a, "Neu_Name", true);
        require(book.formerly("alt_name").equals(List.of(a)), "the old name is found, any case");
        require(book.formerly("alt").isEmpty() && book.formerly("neu_name").isEmpty(), "only exactly the former name");
        book.seen(b, "Alt_Name", true);
        require(book.formerly("alt_name").equals(List.of(a)), "someone who has the name now is not a former one");
        book.seen(a, "Alt_Name", true);
        require(book.formerly("alt_name").isEmpty() && book.formerly("neu_name").equals(List.of(a)), "a name taken back");
        book.seen("0000000000002000800000000000000c", "Figur", true);
        book.seen(b, "nicht gültig", true);
        require(book.name("0000000000002000800000000000000c") == null && book.name(b).equals("Alt_Name"), "figures and bad names");
        book.save();
        NameBook again = new NameBook(file);
        require(again.name(a).equals("Alt_Name") && again.formerly("neu_name").equals(List.of(a)), "read back");
        Files.writeString(file, "{kaputt");
        require(new NameBook(file).name(a) == null && Files.exists(folder.resolve("names.json.broken")), "a broken file is set aside");
        require(NameBook.uuid("00000000-0000-4000-8000-00000000000A").equals(a) && NameBook.uuid("alex") == null, "uuid");
        require(NameBook.dashed(a).equals("00000000-0000-4000-8000-00000000000a"), "dashed uuid");
    }

    private static void require(boolean ok, String what) {
        if (!ok) throw new IllegalStateException("People: " + what);
    }
}
