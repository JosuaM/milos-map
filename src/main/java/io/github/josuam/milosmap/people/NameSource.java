package io.github.josuam.milosmap.people;

import java.util.concurrent.CompletableFuture;

/** Eine Stelle außerhalb der Karte, die zu Name oder UUID den Spieler nennt; austauschbar (später etwa laby.net). */
public interface NameSource {
    /** Der Spieler mit genau diesem Namen; {@code null} im Ergebnis: den gibt es nicht. */
    CompletableFuture<Person> byName(String name);

    /** Der Spieler zu dieser UUID ohne Striche; {@code null} im Ergebnis: die gibt es nicht. */
    CompletableFuture<Person> byUuid(String uuid);
}
