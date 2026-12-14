package edu.sfsu.csc413.chess.view.online;

import java.util.List;
import java.util.stream.Collectors;

/** Writes this API's small response schema; requests use JDK form decoding. */
final class OnlineJson {
    private OnlineJson() {}

    static String admission(RoomService.Admission admission) {
        return "{\"token\":" + quote(admission.token()) + ",\"state\":" + state(admission.state()) + "}";
    }

    static String state(RoomService.State s) {
        RoomService.Proposal p = s.proposal();
        String proposal = p == null ? "null" : "{\"id\":" + quote(p.id())
                + ",\"proposedBy\":" + quote(p.proposedBy().name())
                + ",\"positionVersion\":" + p.positionVersion() + "}";
        return "{\"room\":" + quote(s.room()) + ",\"you\":" + quote(s.you().name())
                + ",\"ready\":" + s.ready() + ",\"version\":" + s.version()
                + ",\"positionVersion\":" + s.positionVersion() + ",\"turn\":" + quote(s.turn().name())
                + ",\"status\":" + quote(s.status().name()) + ",\"board\":" + quote(s.board())
                + ",\"legalMoves\":" + array(s.legalMoves()) + ",\"history\":" + array(s.history())
                + ",\"message\":" + quote(s.message()) + ",\"randomChanges\":" + s.randomChanges()
                + ",\"proposal\":" + proposal + ",\"announcement\":" + quote(s.announcement()) + "}";
    }

    static String error(String code, String message) {
        return "{\"code\":" + quote(code) + ",\"error\":" + quote(message) + "}";
    }

    private static String array(List<String> values) {
        return values.stream().map(OnlineJson::quote).collect(Collectors.joining(",", "[", "]"));
    }

    private static String quote(String value) {
        StringBuilder text = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> text.append("\\\"");
                case '\\' -> text.append("\\\\");
                case '\n' -> text.append("\\n");
                case '\r' -> text.append("\\r");
                case '\t' -> text.append("\\t");
                default -> {
                    if (c < 32) text.append(String.format("\\u%04x", (int) c));
                    else text.append(c);
                }
            }
        }
        return text.append('"').toString();
    }
}
