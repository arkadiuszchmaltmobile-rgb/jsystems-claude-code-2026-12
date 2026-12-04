package com.hwservice.copilot.api;

import com.hwservice.copilot.cases.CaseRecord;
import com.hwservice.copilot.cases.CaseRepository;
import com.hwservice.copilot.domain.CaseStatus;
import com.hwservice.copilot.domain.CaseType;
import com.hwservice.copilot.domain.Decision;
import com.hwservice.copilot.domain.DecisionSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** AC-65 / ADR-004 §3.5: an override is a human decision that differs from the AI proposal. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class StatsApiIT {

    @Autowired
    MockMvc mvc;
    @Autowired
    CaseRepository cases;

    void decided(CaseType type, String reason, String product, Decision proposed, Decision fin, DecisionSource source) {
        var id = UUID.randomUUID();
        var now = Instant.now();
        cases.insert(new CaseRecord(id, cases.nextNumber(), type, null, null, null, product, "laptop", product,
                LocalDate.parse("2026-06-01"), reason, "opis", null, List.of(), "images/x.jpg",
                CaseStatus.PROCESSING, null, null, null, null, null, LocalDate.parse("2026-07-01"), now, now));
        cases.updateStatus(id, CaseStatus.REQUIRES_HUMAN, proposed, now);
        cases.saveDecision(id, fin, source, source == DecisionSource.HUMAN ? "Komentarz pracownika" : null, now);
    }

    @Test
    void countsOnlyHumanDecisionsThatDifferFromTheProposal() throws Exception {
        decided(CaseType.COMPLAINT, "battery issue", "Nexon X15", Decision.ACCEPTED, Decision.ACCEPTED, DecisionSource.AI);
        decided(CaseType.COMPLAINT, "battery issue", "Nexon X15", Decision.ACCEPTED, Decision.ACCEPTED, DecisionSource.HUMAN);
        decided(CaseType.RETURN, "changed mind", "Pixelon P9 Lite", Decision.ACCEPTED, Decision.REJECTED, DecisionSource.HUMAN);

        mvc.perform(get("/api/stats/overrides").param("from", "2020-01-01").param("to", "2099-12-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total.decisions").value(3))
                .andExpect(jsonPath("$.total.overrides").value(1))
                .andExpect(jsonPath("$.byType[?(@.key == 'RETURN')].overrides").value(1))
                .andExpect(jsonPath("$.byType[?(@.key == 'COMPLAINT')].decisions").value(2))
                .andExpect(jsonPath("$.byType[?(@.key == 'COMPLAINT')].overrides").value(0))
                .andExpect(jsonPath("$.byReasonCategory[?(@.key == 'changed mind')].share").value(1.0))
                .andExpect(jsonPath("$.byProduct[?(@.key == 'Nexon X15')].decisions").value(2));
    }

    @Test
    void emptyPeriodReturnsZeros() throws Exception {
        mvc.perform(get("/api/stats/overrides").param("from", "2001-01-01").param("to", "2001-01-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total.decisions").value(0))
                .andExpect(jsonPath("$.total.share").value(0.0))
                .andExpect(jsonPath("$.byType").isEmpty());
    }

    @Test
    void invalidRangeIsRejected() throws Exception {
        mvc.perform(get("/api/stats/overrides").param("from", "2026-07-01").param("to", "2026-01-01"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/stats/overrides").param("from", "nie-data").param("to", "2026-01-01"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void defaultPeriodEndsAtTheBusinessDate() throws Exception {
        mvc.perform(get("/api/stats/overrides"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.to").value("2026-07-01"))
                .andExpect(jsonPath("$.from").value("2026-04-02"));
    }
}
