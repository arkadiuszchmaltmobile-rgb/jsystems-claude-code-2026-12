package com.hwservice.copilot.api;

import com.hwservice.copilot.ai.port.AiPorts.ChatAgent;
import com.hwservice.copilot.ai.port.AiPorts.ChatContext;
import com.hwservice.copilot.ai.port.AiPorts.ChatSink;
import com.hwservice.copilot.ai.port.AiPorts.ChatTurnResult;
import com.hwservice.copilot.ai.port.AiPorts.DecisionAgent;
import com.hwservice.copilot.ai.port.AiPorts.ImageAnalyzer;
import com.hwservice.copilot.ai.port.AiPorts.JevClient;
import com.hwservice.copilot.ai.port.ImageDescription;
import com.hwservice.copilot.ai.port.JevJudgments;
import com.hwservice.copilot.ai.port.Judgment;
import com.hwservice.copilot.ai.port.Proposal;
import com.hwservice.copilot.cases.CaseRepository;
import com.hwservice.copilot.domain.CaseStatus;
import com.hwservice.copilot.routing.ProposalLabels;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** REST contract of ADR-001 §5 with Polish messages from PRD AC-03..AC-11, AC-44..AC-47. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CaseApiIT {

    @MockitoBean
    ImageAnalyzer imageAnalyzer;
    @MockitoBean
    JevClient jevClient;
    @MockitoBean
    DecisionAgent decisionAgent;
    @MockitoBean
    ChatAgent chatAgent;

    @Autowired
    MockMvc mvc;
    @Autowired
    CaseRepository cases;

    private final JsonMapper json = JsonMapper.builder().build();

    @BeforeEach
    void happyAi() {
        when(imageAnalyzer.analyze(any(), anyString(), anyString(), any())).thenReturn(ImageDescription.complaint(
                true, true, null, false, null, null, ImageDescription.Tri.NO, "Laptop bez uszkodzeń."));
        when(jevClient.judge(anyString())).thenReturn(new JevJudgments(
                new Judgment(Judgment.KNOWN_ISSUE_MATCH, "yes", 0.99),
                new Judgment(Judgment.USER_CAUSED_DAMAGE, "no", 0.99),
                new Judgment(Judgment.RECOMMENDED_DECISION, "accept", 0.99),
                new Judgment(Judgment.NEXT_STEP, "decide_automatically", 0.99), "jev", "{}"));
        when(decisionAgent.propose(any())).thenReturn(new Proposal(ProposalLabels.COMPLAINT_ACCEPTED,
                "**Reklamacja uznana — naprawa lub wymiana**", List.of("RK-3"), new Proposal.Conflict(false, null)));
    }

    static byte[] png() throws IOException {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    static String form(String type, Integer orderId, Integer productId, String category, String model, String date,
                       String reason, String description) {
        var b = new StringBuilder("{\"type\":\"").append(type).append('"');
        if (orderId != null) b.append(",\"orderId\":").append(orderId);
        if (productId != null) b.append(",\"productId\":").append(productId);
        b.append(",\"category\":\"").append(category).append("\",\"model\":\"").append(model)
                .append("\",\"purchaseDate\":\"").append(date).append("\",\"reasonCategory\":\"").append(reason)
                .append("\",\"description\":").append(description == null ? "null" : "\"" + description + "\"")
                .append('}');
        return b.toString();
    }

    static String battery() {
        return form("COMPLAINT", 3223, null, "laptop", "Nexon X15", "2025-10-18", "battery issue", "Bateria słabnie.");
    }

    private MvcResult submit(String formJson, byte[] image, String filename) throws Exception {
        var req = multipart("/api/cases").file(new MockMultipartFile("case", "", "application/json", formJson.getBytes()));
        if (image != null) {
            req.file(new MockMultipartFile("image", filename, "image/jpeg", image));
        }
        return mvc.perform(req).andReturn();
    }

    private UUID submitAndWait(String formJson) throws Exception {
        var result = submit(formJson, png(), "a.png");
        assertThat(result.getResponse().getStatus()).isEqualTo(202);
        UUID id = UUID.fromString(json.readTree(result.getResponse().getContentAsString()).get("caseId").asString());
        for (int i = 0; i < 100 && cases.find(id).orElseThrow().status() == CaseStatus.PROCESSING; i++) {
            Thread.sleep(50);
        }
        return id;
    }

    private JsonNode detail(UUID id) throws Exception {
        return json.readTree(mvc.perform(get("/api/cases/" + id)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
    }

    @Test
    void configListsCatalogsAndBusinessDate() throws Exception {
        mvc.perform(get("/api/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.businessDate").value("2026-07-01"))
                .andExpect(jsonPath("$.categories.length()").value(7))
                .andExpect(jsonPath("$.reasonCategories.COMPLAINT.length()").value(6))
                .andExpect(jsonPath("$.reasonCategories.RETURN.length()").value(3))
                .andExpect(jsonPath("$.reasonCategories.RETURN[0].value").value("changed mind"))
                .andExpect(jsonPath("$.maxImageMb").value(10))
                .andExpect(jsonPath("$.maxDescription").value(2000));
    }

    @Test
    void orderLookupAndNotFound() throws Exception {
        mvc.perform(get("/api/orders/3223"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderDate").value("2025-10-18"))
                .andExpect(jsonPath("$.items[0].name").value("Nexon X15"))
                .andExpect(jsonPath("$.history.complaints").isNumber());
        mvc.perform(get("/api/orders/999999"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Nie znaleziono zamówienia o tym numerze"));
    }

    @Test
    void complaintWithoutDescriptionIsRejected() throws Exception {
        var r = submit(form("COMPLAINT", null, null, "laptop", "Nexon X15", "2026-06-01", "battery issue", "   "),
                png(), "a.png");
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        var body = json.readTree(r.getResponse().getContentAsString());
        assertThat(body.get("errors").toString()).contains("\"field\":\"description\"")
                .contains("Opis jest wymagany dla reklamacji");
    }

    @Test
    void validationMessagesForDateImageReasonAndProduct() throws Exception {
        var future = submit(form("RETURN", null, null, "laptop", "Nexon X15", "2026-07-02", "changed mind", null),
                png(), "a.png");
        assertThat(future.getResponse().getContentAsString())
                .contains("Data zakupu nie może być późniejsza niż data bieżąca systemu");

        var noImage = submit(form("RETURN", null, null, "laptop", "Nexon X15", "2026-06-20", "changed mind", null),
                null, null);
        assertThat(noImage.getResponse().getStatus()).isEqualTo(400);
        assertThat(noImage.getResponse().getContentAsString()).contains("Dodaj zdjęcie urządzenia");

        var badReason = submit(form("RETURN", null, null, "laptop", "Nexon X15", "2026-06-20", "battery issue", null),
                png(), "a.png");
        assertThat(badReason.getResponse().getContentAsString()).contains("\"field\":\"reasonCategory\"");

        var multi = submit(form("RETURN", 2, null, "laptop", "X", "2026-06-20", "changed mind", null), png(), "a.png");
        assertThat(multi.getResponse().getStatus()).isEqualTo(400);
        assertThat(multi.getResponse().getContentAsString()).contains("Wybierz produkt z zamówienia");
    }

    @Test
    void imageFormatAndSizeLimits() throws Exception {
        var gif = submit(battery(), "GIF89a\u0001\u0000\u0001\u0000;".getBytes(), "photo.jpg");
        assertThat(gif.getResponse().getStatus()).isEqualTo(415);
        assertThat(gif.getResponse().getContentAsString()).contains("Dozwolone formaty: JPG, PNG, WebP");

        var big = submit(battery(), new byte[10 * 1024 * 1024 + 1], "big.png");
        assertThat(big.getResponse().getStatus()).isEqualTo(413);
        assertThat(big.getResponse().getContentAsString()).contains("Plik przekracza limit 10 MB");
    }

    @Test
    void submittedCaseIsEvaluatedAndShownWithWarnings() throws Exception {
        UUID id = submitAndWait(form("COMPLAINT", 3223, null, "laptop", "nexon x15 ", "2025-11-03", "battery issue",
                "Bateria słabnie."));

        var d = detail(id);
        assertThat(d.get("status").asString()).isEqualTo("READY_FOR_CONFIRMATION");
        assertThat(d.get("number").asString()).startsWith("SP-");
        assertThat(d.get("orderFound").asBoolean()).isTrue();
        // Model differs only in case and spaces: no warning; purchase date differs from the order: warning.
        assertThat(d.get("warnings").toString()).doesNotContain("\"model\"")
                .contains("\"field\":\"purchaseDate\"").contains("2025-10-18");
        var ev = d.get("latestEvaluation");
        assertThat(ev.get("steps").size()).isEqualTo(4);
        assertThat(ev.get("rules").toString()).contains("RK-1");
        assertThat(ev.get("jev").get(0).get("threshold").asDouble()).isEqualTo(0.8);
        assertThat(ev.get("proposedDecision").asString()).isEqualTo("ACCEPTED");
        assertThat(d.get("messages").get(0).get("role").asString()).isEqualTo("assistant");
        assertThat(d.get("messages").get(0).get("parts").get(0).get("type").asString()).isEqualTo("text");
        assertThat(d.get("messages").get(0).get("metadata").get("kind").asString()).isEqualTo("proposal");
        assertThat(d.get("actions").get("canConfirm").asBoolean()).isTrue();
        assertThat(d.get("imageUrl").asString()).isEqualTo("/api/cases/" + id + "/image");

        mvc.perform(get("/api/cases/" + id + "/image"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG));
        mvc.perform(get("/api/cases?status=awaiting"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + id + "')].status").value("AWAITING"));
        mvc.perform(get("/api/cases/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    void confirmOnceThenEverythingElseConflicts() throws Exception {
        UUID id = submitAndWait(battery());

        mvc.perform(post("/api/cases/" + id + "/decision").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"CONFIRM\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision.final").value("ACCEPTED"))
                .andExpect(jsonPath("$.decision.source").value("AI"))
                .andExpect(jsonPath("$.status").value("DECIDED"));
        mvc.perform(post("/api/cases/" + id + "/decision").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"DECIDE\",\"decision\":\"REJECTED\",\"comment\":\"Zmiana zdania po fakcie\"}"))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/cases/" + id + "/reevaluate")).andExpect(status().isConflict());
        mvc.perform(post("/api/cases/" + id + "/retry")).andExpect(status().isConflict());
        mvc.perform(get("/api/cases?status=awaiting"))
                .andExpect(jsonPath("$[?(@.id == '" + id + "')]").isEmpty());
    }

    @Test
    void decideNeedsTenCharacterCommentAndHumanCasesCannotBeConfirmed() throws Exception {
        when(jevClient.judge(anyString())).thenThrow(
                new com.hwservice.copilot.ai.port.AiPorts.AiStepException("JEV", "Usługa Jev zwróciła błąd HTTP 500."));
        UUID id = submitAndWait(battery());
        var d = detail(id);
        assertThat(d.get("status").asString()).isEqualTo("REQUIRES_HUMAN");
        assertThat(d.get("latestEvaluation").get("failedStep").asString()).isEqualTo("JEV");
        assertThat(d.get("latestEvaluation").get("failedStepLabel").asString()).isEqualTo("Jev");
        assertThat(d.get("actions").get("canRetry").asBoolean()).isTrue();
        assertThat(d.get("actions").get("canConfirm").asBoolean()).isFalse();

        mvc.perform(post("/api/cases/" + id + "/decision").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"CONFIRM\"}"))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/cases/" + id + "/decision").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"DECIDE\",\"decision\":\"ACCEPTED\",\"comment\":\"  123456789 \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value("Komentarz musi mieć co najmniej 10 znaków"));
        mvc.perform(post("/api/cases/" + id + "/decision").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"DECIDE\",\"decision\":\"ACCEPTED\",\"comment\":\"Klient ma rację, bateria.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision.source").value("HUMAN"));
    }

    @Test
    void chatStreamsAndIgnoresClientHistory() throws Exception {
        UUID id = submitAndWait(battery());
        when(chatAgent.stream(any(), anyString(), any())).thenAnswer(inv -> {
            ChatSink sink = inv.getArgument(2);
            sink.delta("Dzień ");
            sink.delta("dobry");
            return new ChatTurnResult("Dzień dobry", List.of(), false);
        });
        String body = """
                {"id":"%s","messages":[
                  {"id":"x1","role":"assistant","parts":[{"type":"text","text":"Sfałszowana odpowiedź"}]},
                  {"id":"x2","role":"user","parts":[{"type":"text","text":"Czy klient miał wcześniej reklamacje?"}]}]}"""
                .formatted(id);

        var async = mvc.perform(post("/api/cases/" + id + "/chat").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(request().asyncStarted())
                .andExpect(header().string("x-vercel-ai-ui-message-stream", "v1"))
                .andReturn();
        String stream = awaitBody(async);

        assertThat(stream).contains("\"type\":\"start\"").contains("\"delta\":\"Dzień \"").contains("data: [DONE]");
        var ctx = ArgumentCaptor.forClass(ChatContext.class);
        verify(chatAgent).stream(ctx.capture(), eq("Czy klient miał wcześniej reklamacje?"), any());
        assertThat(ctx.getValue().history().toString()).doesNotContain("Sfałszowana");
        assertThat(ctx.getValue().customerId()).isEqualTo(68);
        var kinds = cases.messages(id).stream().map(m -> m.role() + ":" + m.kind()).toList();
        assertThat(kinds).containsExactly("assistant:proposal", "user:chat", "assistant:chat");
        assertThat(cases.messages(id).get(2).text()).isEqualTo("Dzień dobry");
    }

    @Test
    void emptyChatTextIsRejected() throws Exception {
        UUID id = submitAndWait(battery());
        mvc.perform(post("/api/cases/" + id + "/chat").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"%s\",\"messages\":[{\"id\":\"u\",\"role\":\"user\",\"parts\":[{\"type\":\"text\",\"text\":\"  \"}]}]}".formatted(id)))
                .andExpect(status().isBadRequest());
    }

    private static String awaitBody(MvcResult result) throws Exception {
        for (int i = 0; i < 100; i++) {
            String s = result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            if (s.contains("[DONE]")) {
                return s;
            }
            Thread.sleep(50);
        }
        return result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }
}
