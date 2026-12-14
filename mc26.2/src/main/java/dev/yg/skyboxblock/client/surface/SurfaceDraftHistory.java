package dev.yg.skyboxblock.client.surface;

import java.util.ArrayDeque;
import java.util.Map;

/** Raw fields deliberately include incomplete text. Only an explicit save changes the server document. */
final class SurfaceDraftHistory {
    static final int LIMIT = 64;
    private static final long TYPING_GAP = 750_000_000L;
    private final ArrayDeque<Map<String, String>> past = new ArrayDeque<>();
    private final ArrayDeque<Map<String, String>> future = new ArrayDeque<>();
    private Map<String, String> current;
    private String typingField;
    private long lastKeystroke;

    void reset(Map<String, String> fields) {
        past.clear();
        future.clear();
        current = Map.copyOf(fields);
        breakTyping();
    }

    void breakTyping() { typingField = null; }
    boolean canUndo() { return !past.isEmpty(); }
    boolean canRedo() { return !future.isEmpty(); }

    void record(Map<String, String> fields, String input, long now) {
        if (current == null || current.equals(fields)) return;
        // A numeric component or a pasted name should not require undoing every character.
        if (input == null || !input.equals(typingField) || now - lastKeystroke > TYPING_GAP) {
            if (past.size() == LIMIT) past.removeFirst();
            past.addLast(current);
        }
        typingField = input;
        lastKeystroke = now;
        future.clear();
        current = Map.copyOf(fields);
    }

    boolean step(boolean redo, Map<String, String> fields) {
        var from = redo ? future : past;
        if (from.isEmpty()) return false;
        breakTyping();
        (redo ? past : future).addLast(current);
        current = from.removeLast();
        fields.clear();
        fields.putAll(current);
        return true;
    }
}
