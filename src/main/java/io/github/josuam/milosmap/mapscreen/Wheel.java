package io.github.josuam.milosmap.mapscreen;

/**
 * Scrollen in ganzen Zeilen: Eine Raste des Mausrads ist ein Schritt. Ein Trackpad meldet viele winzige Bewegungen; sie
 * werden gesammelt, statt dass jede gleich eine Zeile weiter springt.
 */
public final class Wheel {
    private double rest;

    /** Wie viele Schritte diese Bewegung ergibt, mit Vorzeichen. */
    public int steps(double amount) {
        if (Math.abs(amount) >= 1) {
            rest = 0;
            return (int) Math.signum(amount);
        }
        if (rest * amount < 0) rest = 0; // Richtungswechsel
        rest += amount;
        int steps = (int) rest;
        rest -= steps;
        return steps;
    }
}
