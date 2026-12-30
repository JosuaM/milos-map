package io.github.josuam.milosmap.share;

import io.github.josuam.milosmap.share.core.Line;
import io.github.josuam.milosmap.share.core.Sender;

/** Das Recht des Spielers auf der geteilten Karte ("besitzer", "team" oder keines). */
final class ShareRights {
    private ShareRights() {}

    /** The one of the running connection, {@code null} without. */
    static String live() {
        Sender sender = ShareConnection.sender();
        return sender == null ? null : sender.rights();
    }

    /** The last one the map server confirmed for the map of the line, {@code null} if none. */
    static String remembered() {
        Line parsed = Line.parse(ShareConfig.line);
        if (parsed != null && !ShareConfig.rights.isEmpty() && ShareConfig.rightsMap.equals(parsed.host() + "/" + parsed.map())) return ShareConfig.rights;
        return null;
    }

    /** The map server confirmed a right in its welcome ({@code null}: none): remembered for {@link #remembered}. */
    static void confirmed(Line line, String right) {
        String key = line.host() + "/" + line.map();
        if (!key.equals(ShareConfig.rightsMap) && right == null) return;
        if (key.equals(ShareConfig.rightsMap) && (right == null ? "" : right).equals(ShareConfig.rights)) return;
        ShareConfig.rightsMap = key;
        ShareConfig.rights = right == null ? "" : right;
        ShareConfig.save();
    }
}
