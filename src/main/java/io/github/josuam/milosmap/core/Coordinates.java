package io.github.josuam.milosmap.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Koordinaten aus eingefügtem Text: „12 64 -30“, „12, 64, -30“, „12,5 64 -30,2“ oder die Zeile von F3+C. */
public final class Coordinates {
    private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?");

    private Coordinates() {}

    /** Die ganzen Blöcke aller Zahlen im Text (abgerundet), oder eine leere Liste, wenn noch anderes darin steht. */
    public static List<Integer> parse(String text) {
        String words = text.trim();
        // F3+C: „/execute in … run tp @s X Y Z Drehung Neigung“.
        int tp = words.indexOf("tp @s ");
        boolean command = tp >= 0;
        if (command) words = words.substring(tp + 6);
        String[] parts = words.split("\\s+");
        // Mit Leerzeichen getrennt darf das Komma ein Dezimalkomma sein, sonst trennt es die Zahlen.
        boolean decimal = parts.length > 1;
        for (String part : parts) decimal &= part.matches("-?\\d+(,\\d+)?[;,]?");
        List<String> tokens = new ArrayList<>();
        if (decimal) {
            for (String part : parts) tokens.add(part.replaceAll("[;,]$", "").replace(',', '.'));
        } else {
            for (String token : words.split("[\\s,;/|]+")) if (!token.isEmpty()) tokens.add(token);
        }
        List<Integer> numbers = new ArrayList<>();
        for (String token : tokens) {
            Matcher number = NUMBER.matcher(token);
            if (!number.matches() || token.length() > 16) return List.of();
            double value = Math.floor(Double.parseDouble(token));
            if (Math.abs(value) > 30_000_000) return List.of();
            numbers.add((int) value);
        }
        return command && numbers.size() > 3 ? numbers.subList(0, 3) : numbers;
    }
}
