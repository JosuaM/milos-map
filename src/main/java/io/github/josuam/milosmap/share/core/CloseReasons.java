package io.github.josuam.milosmap.share.core;

import io.github.josuam.milosmap.share.core.Inbox.Event;
import io.github.josuam.milosmap.share.core.Sender.State;
import java.io.IOException;

/** What the end of a connection means: what can be tried again, and what cannot. */
final class CloseReasons {
    /** Ends a connection attempt for good: trying again would give the same answer. */
    static final class Final extends Exception {
        final State state;

        Final(State state, String detail) {
            super(detail);
            this.state = state;
        }
    }

    /** Ends a connection attempt for now: it says more than "cannot be reached", and it is tried again after a pause. */
    static final class Later extends IOException {
        final State state;

        Later(State state, String detail) {
            super(detail);
            this.state = state;
        }
    }

    private CloseReasons() {}

    /** The end of a connection as the map server explains it. Returns what can be tried again, throws what cannot. */
    static IOException closed(Event event) throws Final {
        String reason = event.text();
        String detail = event.closeCode() + " " + reason;
        switch (event.closeCode()) {
            case 4001 -> throw new Final(State.WRONG_KEY, detail);
            case 4002 -> {
                // Das Spiel holt sich von Mojang bald ein neues Zertifikat: später noch einmal, nicht für immer aufgeben.
                State why = refusal(reason);
                if (why == State.CERTIFICATE_EXPIRED) return new Later(why, detail);
                throw new Final(why, detail);
            }
            // Often only connections that broke off and that the server has not noticed yet.
            case 4003 -> {
                return new Later(State.TOO_MANY, detail);
            }
            case 4006 -> throw new Final(State.WRONG_WORLD, detail);
            case 1012 -> {
                // Der Server kann die Original-Fassungen gerade nicht prüfen: mit Pause noch einmal, sonst liefe es im Kreis.
                if (reason.startsWith("Originale")) return new Later(State.CONNECTING, detail);
                throw new Final(State.AREAS_CHANGED, detail);
            }
            case 4000 -> throw new Final(State.PROTOCOL, detail);
            case 4005 -> throw new Final(reason.endsWith("server") ? State.SERVER_TOO_OLD : State.MOD_TOO_OLD, detail);
            default -> {
                return new IOException("connection closed: " + detail);
            }
        }
    }

    static State refusal(String reason) {
        if (reason.endsWith("abgelaufen")) return State.CERTIFICATE_EXPIRED;
        if (reason.endsWith("mojang")) return State.CERTIFICATE_NOT_MOJANG;
        if (reason.endsWith("unterschrift")) return State.CERTIFICATE_SIGNATURE;
        if (reason.endsWith("gesperrt")) return State.BANNED;
        if (reason.endsWith("original")) return State.NOT_ORIGINAL;
        if (reason.endsWith("kein Mitglied")) return State.NOT_MEMBER;
        return State.CERTIFICATE_REFUSED;
    }
}
