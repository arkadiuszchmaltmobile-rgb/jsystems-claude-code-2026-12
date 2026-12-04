package com.hwservice.copilot;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** ADR-001 §3.3 (no LocalDate.now) and TAC-004-02 (no writes to sample tables outside migrations). */
class SourceScanTest {

    static List<Path> mainSources() throws IOException {
        try (Stream<Path> s = Files.walk(Path.of("src/main/java"))) {
            return s.filter(p -> p.toString().endsWith(".java")).toList();
        }
    }

    @Test
    void productionCodeNeverCallsLocalDateNow() throws IOException {
        for (Path p : mainSources()) {
            assertThat(Files.readString(p)).as(p.toString()).doesNotContain("LocalDate.now(");
        }
    }

    @Test
    void productionCodeNeverWritesSampleTables() throws IOException {
        var write = Pattern.compile("(?i)\\b(INSERT\\s+INTO|UPDATE|DELETE\\s+FROM|MERGE\\s+INTO)\\s+(products|customers|orders|order_items|complaints)\\b");
        for (Path p : mainSources()) {
            assertThat(write.matcher(Files.readString(p)).find()).as(p.toString()).isFalse();
        }
    }
}
