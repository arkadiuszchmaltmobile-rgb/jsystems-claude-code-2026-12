package com.hwservice.copilot.sampledata;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;

/** Product cards {@code kb/*.md}, read once at startup (ADR-000 §5). Read-only. */
public class ProductCardRepository {

    public record CardSection(String file, String heading, String text) {
    }

    private final Map<String, String> cardsByFile = new TreeMap<>();

    public ProductCardRepository(Path kbDir) {
        try (Stream<Path> files = Files.list(kbDir)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".md")).toList()) {
                cardsByFile.put(p.getFileName().toString(), Files.readString(p, StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read product cards from " + kbDir.toAbsolutePath(), e);
        }
        if (cardsByFile.isEmpty()) {
            throw new IllegalStateException("No product cards found in " + kbDir.toAbsolutePath());
        }
    }

    public Optional<String> text(String file) {
        return Optional.ofNullable(cardsByFile.get(file));
    }

    public Map<String, String> all() {
        return Map.copyOf(cardsByFile);
    }

    /** Lower case, spaces replaced by hyphens: "Nexon X15" becomes "nexon-x15.md". */
    public static String fileNameFor(String productName) {
        return normalize(productName).replace(' ', '-') + ".md";
    }

    public static String normalize(String productName) {
        return productName == null ? "" : productName.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    /** Keyword search over card sections for the chat tool (ADR-002 §3.6): top {@code limit} by matched words. */
    public List<CardSection> search(String query, int limit) {
        String[] words = normalize(query).split("[^\\p{L}\\p{N}]+");
        var scored = new ArrayList<Map.Entry<CardSection, Integer>>();
        cardsByFile.forEach((file, text) -> {
            for (CardSection section : sections(file, text)) {
                String hay = normalize(file + " " + section.heading() + " " + section.text());
                int score = 0;
                for (String w : words) {
                    if (w.length() >= 3 && hay.contains(w)) {
                        score++;
                    }
                }
                if (score > 0) {
                    scored.add(Map.entry(section, score));
                }
            }
        });
        return scored.stream()
                .sorted(Map.Entry.<CardSection, Integer>comparingByValue(Comparator.reverseOrder()))
                .limit(limit)
                .map(Map.Entry::getKey)
                .toList();
    }

    private static List<CardSection> sections(String file, String text) {
        var result = new ArrayList<CardSection>();
        String title = text.lines().findFirst().orElse(file).replaceFirst("^#\\s*", "");
        String heading = title;
        var body = new StringBuilder();
        for (String line : text.lines().skip(1).toList()) {
            if (line.startsWith("## ")) {
                if (!body.toString().isBlank()) {
                    result.add(new CardSection(file, heading, body.toString().trim()));
                }
                heading = title + " / " + line.substring(3).trim();
                body.setLength(0);
            } else {
                body.append(line).append('\n');
            }
        }
        if (!body.toString().isBlank()) {
            result.add(new CardSection(file, heading, body.toString().trim()));
        }
        return result;
    }
}
