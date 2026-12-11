package com.stepx.swipeclean;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Restore the same card by identity, ignoring files removed while working another pile. */
final class DeckCheckpoint {
    static final class Restored<T> {
        final List<T> cards = new ArrayList<>();
        int index;
    }

    static <T> Restored<T> restore(List<String> savedKeys, int savedIndex, Map<String, T> live) {
        Restored<T> result = new Restored<>();
        for (int i = 0; i < savedKeys.size(); i++) {
            T card = live.get(savedKeys.get(i));
            if (card == null) continue;
            if (i < savedIndex) result.index++;
            result.cards.add(card);
        }
        return result;
    }

    static <T> List<String> keys(List<T> deck, Function<T, String> identify) {
        List<String> out = new ArrayList<>(deck.size());
        for (T item : deck) out.add(identify.apply(item));
        return out;
    }

    private DeckCheckpoint() {}
}
