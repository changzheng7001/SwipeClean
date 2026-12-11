package com.stepx.swipeclean;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Local review decisions. Marking never changes the underlying media. */
final class ReviewState {
    enum Decision { MARKED, LATER }

    private final Map<String, Decision> decisions = new LinkedHashMap<>();

    ReviewState(Set<String> stored) {
        for (String entry : stored) {
            if (entry.length() < 3 || entry.charAt(1) != ':') continue;
            if (entry.charAt(0) == 'M') set(entry.substring(2), Decision.MARKED);
            if (entry.charAt(0) == 'L') set(entry.substring(2), Decision.LATER);
        }
    }

    void set(String key, Decision decision) { decisions.put(key, decision); }
    Decision get(String key) { return decisions.get(key); }
    void clear(String key) { decisions.remove(key); }
    int clearLater() {
        int before = decisions.size();
        decisions.values().removeIf(decision -> decision == Decision.LATER);
        return before - decisions.size();
    }

    Set<String> snapshot() {
        Set<String> out = new HashSet<>();
        for (Map.Entry<String, Decision> entry : decisions.entrySet()) {
            out.add((entry.getValue() == Decision.MARKED ? "M:" : "L:") + entry.getKey());
        }
        return out;
    }

    static long daysAfter(long startSeconds, int days, ZoneId zone) {
        LocalDate local = java.time.Instant.ofEpochSecond(startSeconds).atZone(zone).toLocalDate();
        return local.plusDays(days).atStartOfDay(zone).toEpochSecond();
    }
}
