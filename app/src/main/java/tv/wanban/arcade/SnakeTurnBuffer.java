package tv.wanban.arcade;

import java.util.ArrayDeque;

/** Preserves quick corner inputs without allowing the snake to reverse. */
final class SnakeTurnBuffer {
    private final ArrayDeque<Integer> turns = new ArrayDeque<>();
    private int direction = 1;

    void reset() { turns.clear(); direction = 1; }

    void offer(int next) {
        int previous = turns.isEmpty() ? direction : turns.peekLast();
        if (turns.size() < 2 && next != previous && (previous + 2) % 4 != next) turns.addLast(next);
    }

    int advance() {
        if (!turns.isEmpty()) direction = turns.removeFirst();
        return direction;
    }
}
