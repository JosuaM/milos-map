package io.github.josuam.milosmap.people;

/** Ein Spieler, wie er überall genannt wird: UUID ohne Striche (leer, solange unbekannt) und Name. */
public record Person(String uuid, String name) {}
