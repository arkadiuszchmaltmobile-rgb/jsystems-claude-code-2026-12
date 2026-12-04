package com.hwservice.copilot.cases;

import com.hwservice.copilot.ai.port.ImageDescription;
import com.hwservice.copilot.ai.port.JevJudgments;
import com.hwservice.copilot.ai.port.Proposal;
import com.hwservice.copilot.domain.CaseStatus;
import com.hwservice.copilot.domain.CaseType;
import com.hwservice.copilot.domain.Decision;
import com.hwservice.copilot.domain.DecisionSource;
import com.hwservice.copilot.domain.FieldWarning;
import com.hwservice.copilot.routing.RoutingOutcome;
import com.hwservice.copilot.routing.Thresholds;
import com.hwservice.copilot.rules.RulesResult;
import com.hwservice.copilot.sampledata.SampleDataRepository.OrderSnapshot;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence of cases, evaluations and chat messages (ADR-004 §4). */
@Repository
public class CaseRepository {

    public record MessageRow(String id, UUID caseId, String role, String kind, String text, UUID evaluationId,
                             Integer evaluationSequence, Instant createdAt) {
    }

    public record ListRow(UUID id, String number, Instant createdAt, CaseType type, String productName,
                          Decision proposedDecision, Decision finalDecision, CaseStatus status,
                          DecisionSource decisionSource) {
    }

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public CaseRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public String nextNumber() {
        long n = jdbc.sql("SELECT NEXT VALUE FOR case_number_seq").query(Long.class).single();
        return "SP-%06d".formatted(n);
    }

    public void insert(CaseRecord c) {
        jdbc.sql("""
                        INSERT INTO cases (id, number, type, order_id, order_found, product_id, product_name, category, model,
                          purchase_date, reason_category, description, order_snapshot, warnings, image_path, status,
                          proposed_decision, business_date, created_at, updated_at)
                        VALUES (:id, :number, :type, :orderId, :orderFound, :productId, :productName, :category, :model,
                          :purchaseDate, :reason, :description, :snapshot, :warnings, :imagePath, :status,
                          :proposed, :businessDate, :createdAt, :updatedAt)""")
                .param("id", c.id())
                .param("number", c.number())
                .param("type", c.type().name())
                .param("orderId", c.orderId())
                .param("orderFound", c.orderFound())
                .param("productId", c.productId())
                .param("productName", c.productName())
                .param("category", c.category())
                .param("model", c.model())
                .param("purchaseDate", c.purchaseDate())
                .param("reason", c.reasonCategory())
                .param("description", c.description())
                .param("snapshot", toJson(c.orderSnapshot()))
                .param("warnings", toJson(c.warnings()))
                .param("imagePath", c.imagePath())
                .param("status", c.status().name())
                .param("proposed", name(c.proposedDecision()))
                .param("businessDate", c.businessDate())
                .param("createdAt", ts(c.createdAt()))
                .param("updatedAt", ts(c.updatedAt()))
                .update();
    }

    public Optional<CaseRecord> find(UUID id) {
        return jdbc.sql("SELECT * FROM cases WHERE id = :id").param("id", id).query(this::mapCase).optional();
    }

    public List<ListRow> list(boolean awaitingOnly) {
        String where = awaitingOnly ? "WHERE status <> 'DECIDED'" : "";
        return jdbc.sql("""
                        SELECT id, number, created_at, type, product_name, proposed_decision, final_decision, status,
                          decision_source FROM cases %s ORDER BY created_at DESC, number DESC""".formatted(where))
                .query((rs, n) -> new ListRow(rs.getObject("id", UUID.class), rs.getString("number"),
                        instant(rs, "created_at"), CaseType.valueOf(rs.getString("type")),
                        rs.getString("product_name"), decision(rs.getString("proposed_decision")),
                        decision(rs.getString("final_decision")), CaseStatus.valueOf(rs.getString("status")),
                        rs.getString("decision_source") == null ? null : DecisionSource.valueOf(rs.getString("decision_source"))))
                .list();
    }

    public void updateStatus(UUID id, CaseStatus status, Decision proposed, Instant now) {
        jdbc.sql("UPDATE cases SET status = :status, proposed_decision = :proposed, updated_at = :now WHERE id = :id")
                .param("status", status.name()).param("proposed", name(proposed)).param("now", ts(now)).param("id", id)
                .update();
    }

    /** Sets status only if the case is not decided; returns false when it was (used to claim a run). */
    public boolean markProcessing(UUID id, Instant now) {
        return jdbc.sql("UPDATE cases SET status = 'PROCESSING', updated_at = :now WHERE id = :id AND status <> 'DECIDED'")
                .param("now", ts(now)).param("id", id).update() == 1;
    }

    /** Saves the final decision unless one exists already; returns false when the case was decided before. */
    public boolean saveDecision(UUID id, Decision decision, DecisionSource source, String comment, Instant now) {
        return jdbc.sql("""
                        UPDATE cases SET status = 'DECIDED', final_decision = :decision, decision_source = :source,
                          decision_comment = :comment, decided_at = :now, updated_at = :now
                        WHERE id = :id AND status <> 'DECIDED' AND status <> 'PROCESSING'""")
                .param("decision", decision.name()).param("source", source.name()).param("comment", comment)
                .param("now", ts(now)).param("id", id)
                .update() == 1;
    }

    // ---- evaluations ----

    @Transactional
    public void saveEvaluation(EvaluationRow e) {
        int updated = jdbc.sql("""
                        UPDATE case_evaluations SET steps = :steps, failed_step = :failed, image_description = :image,
                          rule_results = :rules, jev_judgments = :jev, jev_raw = :jevRaw, routing_outcome = :outcome,
                          routing_reason = :reason, routing_triggers = :triggers, proposed_decision = :proposed,
                          proposal_label = :label, conflict = :conflict, finished_at = :finished
                        WHERE id = :id""")
                .params(evaluationParams(e))
                .update();
        if (updated == 0) {
            jdbc.sql("""
                            INSERT INTO case_evaluations (id, case_id, sequence, mode, steps, failed_step, image_description,
                              rule_results, jev_judgments, jev_raw, thresholds, routing_outcome, routing_reason,
                              routing_triggers, proposed_decision, proposal_label, conflict, business_date, created_at,
                              finished_at)
                            VALUES (:id, :caseId, :sequence, :mode, :steps, :failed, :image, :rules, :jev, :jevRaw,
                              :thresholds, :outcome, :reason, :triggers, :proposed, :label, :conflict, :businessDate,
                              :created, :finished)""")
                    .params(evaluationParams(e))
                    .update();
        }
    }

    private java.util.Map<String, Object> evaluationParams(EvaluationRow e) {
        var p = new java.util.HashMap<String, Object>();
        p.put("id", e.id);
        p.put("caseId", e.caseId);
        p.put("sequence", e.sequence);
        p.put("mode", e.mode.name());
        p.put("steps", toJson(e.steps));
        p.put("failed", e.failedStep);
        p.put("image", toJson(e.imageDescription));
        p.put("rules", toJson(e.rules));
        p.put("jev", toJson(e.jev));
        p.put("jevRaw", e.jev == null ? null : e.jev.raw());
        p.put("thresholds", toJson(e.thresholds));
        p.put("outcome", e.routingOutcome == null ? null : e.routingOutcome.name());
        p.put("reason", e.routingReason);
        p.put("triggers", toJson(e.routingTriggers));
        p.put("proposed", name(e.proposedDecision));
        p.put("label", e.proposalLabel);
        p.put("conflict", toJson(e.conflict));
        p.put("businessDate", e.businessDate);
        p.put("created", ts(e.createdAt));
        p.put("finished", ts(e.finishedAt));
        return p;
    }

    public Optional<EvaluationRow> latestEvaluation(UUID caseId) {
        return jdbc.sql("SELECT * FROM case_evaluations WHERE case_id = :id ORDER BY sequence DESC LIMIT 1")
                .param("id", caseId).query(this::mapEvaluation).optional();
    }

    public List<EvaluationRow> evaluations(UUID caseId) {
        return jdbc.sql("SELECT * FROM case_evaluations WHERE case_id = :id ORDER BY sequence")
                .param("id", caseId).query(this::mapEvaluation).list();
    }

    // ---- messages ----

    public void insertMessage(MessageRow m) {
        jdbc.sql("""
                        INSERT INTO case_messages (id, case_id, role, kind, text, evaluation_id, created_at)
                        VALUES (:id, :caseId, :role, :kind, :text, :evaluationId, :createdAt)""")
                .param("id", m.id()).param("caseId", m.caseId()).param("role", m.role()).param("kind", m.kind())
                .param("text", m.text()).param("evaluationId", m.evaluationId()).param("createdAt", ts(m.createdAt()))
                .update();
    }

    public List<MessageRow> messages(UUID caseId) {
        return jdbc.sql("""
                        SELECT m.*, e.sequence AS eval_seq FROM case_messages m
                        LEFT JOIN case_evaluations e ON e.id = m.evaluation_id
                        WHERE m.case_id = :id ORDER BY m.created_at, m.id""")
                .param("id", caseId)
                .query((rs, n) -> new MessageRow(rs.getString("id"), rs.getObject("case_id", UUID.class),
                        rs.getString("role"), rs.getString("kind"), rs.getString("text"),
                        rs.getObject("evaluation_id", UUID.class), (Integer) rs.getObject("eval_seq"),
                        instant(rs, "created_at")))
                .list();
    }

    // ---- mapping ----

    private CaseRecord mapCase(ResultSet rs, int n) throws SQLException {
        return new CaseRecord(
                rs.getObject("id", UUID.class), rs.getString("number"), CaseType.valueOf(rs.getString("type")),
                (Integer) rs.getObject("order_id"), (Boolean) rs.getObject("order_found"),
                (Integer) rs.getObject("product_id"), rs.getString("product_name"), rs.getString("category"),
                rs.getString("model"), rs.getObject("purchase_date", LocalDate.class), rs.getString("reason_category"),
                rs.getString("description"), fromJson(rs.getString("order_snapshot"), OrderSnapshot.class),
                fromJson(rs.getString("warnings"), new TypeReference<List<FieldWarning>>() {
                }),
                rs.getString("image_path"), CaseStatus.valueOf(rs.getString("status")),
                decision(rs.getString("proposed_decision")), decision(rs.getString("final_decision")),
                rs.getString("decision_source") == null ? null : DecisionSource.valueOf(rs.getString("decision_source")),
                rs.getString("decision_comment"), instant(rs, "decided_at"),
                rs.getObject("business_date", LocalDate.class), instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private EvaluationRow mapEvaluation(ResultSet rs, int n) throws SQLException {
        var e = new EvaluationRow();
        e.id = rs.getObject("id", UUID.class);
        e.caseId = rs.getObject("case_id", UUID.class);
        e.sequence = rs.getInt("sequence");
        e.mode = EvaluationRow.Mode.valueOf(rs.getString("mode"));
        e.steps = new java.util.ArrayList<>(fromJson(rs.getString("steps"),
                new TypeReference<List<EvaluationRow.StepState>>() {
                }));
        e.failedStep = rs.getString("failed_step");
        e.imageDescription = fromJson(rs.getString("image_description"), ImageDescription.class);
        e.rules = fromJson(rs.getString("rule_results"), RulesResult.class);
        e.jev = fromJson(rs.getString("jev_judgments"), JevJudgments.class);
        e.thresholds = fromJson(rs.getString("thresholds"), Thresholds.class);
        String outcome = rs.getString("routing_outcome");
        e.routingOutcome = outcome == null ? null : RoutingOutcome.valueOf(outcome);
        e.routingReason = rs.getString("routing_reason");
        List<String> triggers = fromJson(rs.getString("routing_triggers"), new TypeReference<List<String>>() {
        });
        e.routingTriggers = triggers == null ? List.of() : triggers;
        e.proposedDecision = decision(rs.getString("proposed_decision"));
        e.proposalLabel = rs.getString("proposal_label");
        e.conflict = fromJson(rs.getString("conflict"), Proposal.Conflict.class);
        e.businessDate = rs.getObject("business_date", LocalDate.class);
        e.createdAt = instant(rs, "created_at");
        e.finishedAt = instant(rs, "finished_at");
        return e;
    }

    private String toJson(Object value) {
        return value == null ? null : json.writeValueAsString(value);
    }

    private <T> T fromJson(String text, Class<T> type) {
        return text == null ? null : json.readValue(text, type);
    }

    private <T> T fromJson(String text, TypeReference<T> type) {
        return text == null ? null : json.readValue(text, type);
    }

    private static String name(Enum<?> e) {
        return e == null ? null : e.name();
    }

    private static Decision decision(String s) {
        return s == null ? null : Decision.valueOf(s);
    }

    private static OffsetDateTime ts(Instant i) {
        return i == null ? null : i.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        var odt = rs.getObject(column, OffsetDateTime.class);
        return odt == null ? null : odt.toInstant();
    }
}
