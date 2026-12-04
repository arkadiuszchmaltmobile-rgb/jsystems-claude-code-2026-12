package com.hwservice.copilot.api;

import com.hwservice.copilot.cases.CaseRecord;
import com.hwservice.copilot.cases.CaseRepository;
import com.hwservice.copilot.cases.CaseService;
import com.hwservice.copilot.cases.CaseService.DecisionRequest;
import com.hwservice.copilot.cases.EvaluationRow.Mode;
import com.hwservice.copilot.config.BusinessDateProvider;
import com.hwservice.copilot.domain.CaseStatus;
import com.hwservice.copilot.domain.CaseType;
import com.hwservice.copilot.domain.Catalogs;
import com.hwservice.copilot.image.ImageService;
import com.hwservice.copilot.sampledata.SampleDataRepository;
import com.hwservice.copilot.sampledata.SampleDataRepository.OrderSnapshot;
import com.hwservice.copilot.streaming.ProgressHub;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** REST endpoints of ADR-001 §5 (except chat). */
@RestController
@RequestMapping("/api")
public class CaseController {

    private final CaseService service;
    private final CaseRepository cases;
    private final SampleDataRepository sample;
    private final ImageService images;
    private final ProgressHub hub;
    private final BusinessDateProvider businessDate;

    public CaseController(CaseService service, CaseRepository cases, SampleDataRepository sample, ImageService images,
                          ProgressHub hub, BusinessDateProvider businessDate) {
        this.service = service;
        this.cases = cases;
        this.sample = sample;
        this.images = images;
        this.hub = hub;
        this.businessDate = businessDate;
    }

    public record Option(String value, String label) {
    }

    @GetMapping("/config")
    Map<String, Object> config() {
        var reasons = new LinkedHashMap<String, List<Option>>();
        for (CaseType t : CaseType.values()) {
            reasons.put(t.name(), Catalogs.reasonsFor(t).stream()
                    .map(r -> new Option(r, Catalogs.REASON_LABELS.get(r))).toList());
        }
        var map = new LinkedHashMap<String, Object>();
        map.put("businessDate", businessDate.businessDate());
        map.put("categories", Catalogs.CATEGORIES.stream()
                .map(c -> new Option(c, Catalogs.CATEGORY_LABELS.get(c))).toList());
        map.put("reasonCategories", reasons);
        map.put("maxImageMb", 10);
        map.put("maxDescription", CaseService.MAX_DESCRIPTION);
        return map;
    }

    @GetMapping("/orders/{orderId}")
    OrderSnapshot order(@PathVariable int orderId) {
        return sample.findOrder(orderId)
                .orElseThrow(() -> ApiProblem.notFound("Nie znaleziono zamówienia o tym numerze"));
    }

    @PostMapping(value = "/cases", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<CaseService.Submitted> submit(@RequestPart("case") String caseJson,
                                                 @RequestPart(value = "image", required = false) MultipartFile image) {
        byte[] bytes;
        try {
            bytes = image == null ? null : image.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return ResponseEntity.accepted().body(service.submit(caseJson, bytes));
    }

    @GetMapping("/cases")
    List<CaseViews.ListItem> list(@RequestParam(required = false) String status) {
        return cases.list("awaiting".equalsIgnoreCase(status)).stream().map(CaseViews::listItem).toList();
    }

    @GetMapping("/cases/{id}")
    CaseViews.Detail detail(@PathVariable UUID id) {
        return view(id);
    }

    private CaseViews.Detail view(UUID id) {
        CaseRecord c = service.require(id);
        return CaseViews.detail(c, cases.latestEvaluation(id).orElse(null), cases.messages(id), hub.isActive(id));
    }

    @GetMapping(value = "/cases/{id}/image", produces = MediaType.IMAGE_JPEG_VALUE)
    ResponseEntity<byte[]> image(@PathVariable UUID id) {
        service.require(id);
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).contentType(MediaType.IMAGE_JPEG)
                .body(images.load(id));
    }

    @GetMapping(value = "/cases/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter events(@PathVariable UUID id) {
        CaseRecord c = service.require(id);
        ProgressHub.Event idle;
        if (c.status() == CaseStatus.PROCESSING) {
            idle = new ProgressHub.Event("failed", Map.of("step", "PIPELINE",
                    "message", "Ocena sprawy została przerwana. Odśwież stronę lub spróbuj ponownie."));
        } else {
            idle = new ProgressHub.Event("done", Map.of("status", c.status().name()));
        }
        return hub.subscribe(id, idle);
    }

    @PostMapping("/cases/{id}/reevaluate")
    ResponseEntity<Map<String, UUID>> reevaluate(@PathVariable UUID id) {
        service.rerun(id, Mode.REEVALUATE);
        return ResponseEntity.accepted().body(Map.of("caseId", id));
    }

    @PostMapping("/cases/{id}/retry")
    ResponseEntity<Map<String, UUID>> retry(@PathVariable UUID id) {
        service.rerun(id, Mode.RETRY);
        return ResponseEntity.accepted().body(Map.of("caseId", id));
    }

    @PostMapping("/cases/{id}/decision")
    CaseViews.Detail decision(@PathVariable UUID id, @RequestBody DecisionRequest request) {
        service.decide(id, request);
        return view(id);
    }
}
