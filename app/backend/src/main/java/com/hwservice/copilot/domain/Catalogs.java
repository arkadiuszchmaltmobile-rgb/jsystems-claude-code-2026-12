package com.hwservice.copilot.domain;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Fixed value lists from the PRD (AC-01, AC-02); stored values are the English sample-data values. */
public final class Catalogs {

    public static final List<String> CATEGORIES =
            List.of("laptop", "router", "monitor", "smartphone", "headphones", "smartwatch", "tablet");

    public static final List<String> COMPLAINT_REASONS = List.of(
            "battery issue", "connectivity issues", "damaged in transport",
            "manufacturing defect", "performance issues", "screen defect");

    public static final List<String> RETURN_REASONS =
            List.of("changed mind", "does not meet expectations", "wrong item delivered");

    public static final Map<String, String> CATEGORY_LABELS = labels(
            "laptop", "Laptop", "router", "Router", "monitor", "Monitor", "smartphone", "Smartfon",
            "headphones", "Słuchawki", "smartwatch", "Smartwatch", "tablet", "Tablet");

    public static final Map<String, String> REASON_LABELS = labels(
            "battery issue", "Problem z baterią",
            "connectivity issues", "Problemy z łącznością",
            "damaged in transport", "Uszkodzenie w transporcie",
            "manufacturing defect", "Wada fabryczna",
            "performance issues", "Problemy z wydajnością",
            "screen defect", "Wada ekranu",
            "changed mind", "Zmiana decyzji",
            "does not meet expectations", "Nie spełnia oczekiwań",
            "wrong item delivered", "Dostarczono inny produkt");

    private Catalogs() {
    }

    public static List<String> reasonsFor(CaseType type) {
        return type == CaseType.COMPLAINT ? COMPLAINT_REASONS : RETURN_REASONS;
    }

    private static Map<String, String> labels(String... kv) {
        var map = new LinkedHashMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put(kv[i], kv[i + 1]);
        }
        return Map.copyOf(map);
    }
}
