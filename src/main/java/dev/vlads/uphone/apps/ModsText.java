package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;

import java.util.ArrayList;
import java.util.List;

/** Words into lines for the mods screen. */
final class ModsText {
    private ModsText() {
    }

    /** Words into lines no wider than asked. */
    static List<String> lines(String text, float width) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split("\\s+")) {
            if (!line.isEmpty() && Draw.font().width(line + " " + word) > width) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (!line.isEmpty()) line.append(' ');
            line.append(word);
        }
        if (!line.isEmpty()) lines.add(line.toString());
        return lines;
    }
}
