package com.hwservice.copilot.sampledata;

import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** {@code known-issues.yml} joined with the product cards (ADR-001 §3.5). */
public class KnownIssueCatalog {

    public record ProductEntry(String name, String cardFile, List<KnownIssue> issues) {
    }

    private final Map<String, ProductEntry> byNormalizedName;
    private final ProductCardRepository cards;

    KnownIssueCatalog(Map<String, ProductEntry> byNormalizedName, ProductCardRepository cards) {
        this.byNormalizedName = byNormalizedName;
        this.cards = cards;
    }

    public static KnownIssueCatalog load(ProductCardRepository cards) {
        try (InputStream in = KnownIssueCatalog.class.getResourceAsStream("/known-issues.yml")) {
            if (in == null) {
                throw new IllegalStateException("known-issues.yml missing from classpath");
            }
            Map<String, Object> root = new Yaml().load(in);
            var map = new LinkedHashMap<String, ProductEntry>();
            for (Object p : (List<?>) root.get("products")) {
                var product = (Map<?, ?>) p;
                String name = (String) product.get("name");
                String card = (String) product.get("card");
                if (cards.text(card).isEmpty()) {
                    throw new IllegalStateException("Card " + card + " for " + name + " not found");
                }
                var issues = new ArrayList<KnownIssue>();
                for (Object i : (List<?>) product.get("issues")) {
                    var issue = (Map<?, ?>) i;
                    issues.add(new KnownIssue(
                            (String) issue.get("id"), name, (String) issue.get("title"),
                            KnownIssue.Label.valueOf((String) issue.get("label")),
                            date(issue.get("batchFrom")), date(issue.get("batchTo")),
                            ((List<?>) issue.get("reasons")).stream().map(String::valueOf).toList(),
                            (String) issue.get("quote"), card));
                }
                map.put(ProductCardRepository.normalize(name), new ProductEntry(name, card, List.copyOf(issues)));
            }
            return new KnownIssueCatalog(map, cards);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static LocalDate date(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Date d) {
            return d.toInstant().atZone(ZoneOffset.UTC).toLocalDate();
        }
        return LocalDate.parse(value.toString());
    }

    public Optional<ProductEntry> find(String productName) {
        var entry = byNormalizedName.get(ProductCardRepository.normalize(productName));
        if (entry != null) {
            return Optional.of(entry);
        }
        // A card without a catalog entry still counts as a card with no labelled issues.
        String file = ProductCardRepository.fileNameFor(productName);
        return cards.text(file).map(t -> new ProductEntry(productName.trim(), file, List.of()));
    }

    public Optional<String> cardText(String productName) {
        return find(productName).flatMap(e -> cards.text(e.cardFile()));
    }

    public List<KnownIssue> allIssues() {
        return byNormalizedName.values().stream().flatMap(e -> e.issues().stream()).toList();
    }

    public ProductCardRepository cards() {
        return cards;
    }
}
