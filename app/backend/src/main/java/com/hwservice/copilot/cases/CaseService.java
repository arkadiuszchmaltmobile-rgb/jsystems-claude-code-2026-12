package com.hwservice.copilot.cases;

import com.hwservice.copilot.api.ApiProblem;
import com.hwservice.copilot.api.ApiProblem.FieldError;
import com.hwservice.copilot.cases.EvaluationRow.Mode;
import com.hwservice.copilot.config.BusinessDateProvider;
import com.hwservice.copilot.domain.CaseStatus;
import com.hwservice.copilot.domain.CaseType;
import com.hwservice.copilot.domain.Catalogs;
import com.hwservice.copilot.domain.Decision;
import com.hwservice.copilot.domain.DecisionSource;
import com.hwservice.copilot.domain.FieldWarning;
import com.hwservice.copilot.image.ImageService;
import com.hwservice.copilot.pipeline.CasePipeline;
import com.hwservice.copilot.sampledata.SampleDataRepository;
import com.hwservice.copilot.sampledata.SampleDataRepository.OrderItem;
import com.hwservice.copilot.sampledata.SampleDataRepository.OrderSnapshot;
import com.hwservice.copilot.streaming.ProgressHub;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/** Case submission, form checks (AC-03..AC-11) and decision commands (ADR-001 §3.4, §3.8). */
public class CaseService {

    public static final long MAX_IMAGE_BYTES = 10L * 1024 * 1024;
    public static final int MAX_DESCRIPTION = 2000;

    public record CaseForm(String type, Integer orderId, Integer productId, String category, String model,
                           String purchaseDate, String reasonCategory, String description) {
    }

    public record DecisionRequest(String action, String decision, String comment) {
    }

    public record Submitted(UUID caseId, String number) {
    }

    private final CaseRepository cases;
    private final SampleDataRepository sample;
    private final ImageService images;
    private final CasePipeline pipeline;
    private final ProgressHub hub;
    private final BusinessDateProvider businessDate;
    private final JsonMapper json;

    public CaseService(CaseRepository cases, SampleDataRepository sample, ImageService images, CasePipeline pipeline,
                       ProgressHub hub, BusinessDateProvider businessDate, JsonMapper json) {
        this.cases = cases;
        this.sample = sample;
        this.images = images;
        this.pipeline = pipeline;
        this.hub = hub;
        this.businessDate = businessDate;
        this.json = json;
    }

    public Submitted submit(String caseJson, byte[] image) {
        CaseForm f;
        try {
            f = json.readValue(caseJson, CaseForm.class);
        } catch (RuntimeException e) {
            throw new ApiProblem(400, "Nieprawidłowe dane formularza");
        }
        var errors = new ArrayList<FieldError>();
        CaseType type = parseType(f.type());
        if (type == null) {
            errors.add(new FieldError("type", "Wybierz typ sprawy"));
        }
        if (f.category() == null || !Catalogs.CATEGORIES.contains(f.category())) {
            errors.add(new FieldError("category", "Wybierz kategorię sprzętu"));
        }
        String model = f.model() == null ? "" : f.model().trim();
        if (model.isEmpty()) {
            errors.add(new FieldError("model", "Podaj nazwę modelu"));
        } else if (model.length() > 120) {
            errors.add(new FieldError("model", "Nazwa modelu może mieć najwyżej 120 znaków"));
        }
        LocalDate purchase = null;
        try {
            purchase = f.purchaseDate() == null ? null : LocalDate.parse(f.purchaseDate());
        } catch (DateTimeParseException e) {
            purchase = null;
        }
        if (purchase == null) {
            errors.add(new FieldError("purchaseDate", "Podaj datę zakupu"));
        } else if (purchase.isAfter(businessDate.businessDate())) {
            errors.add(new FieldError("purchaseDate", "Data zakupu nie może być późniejsza niż data bieżąca systemu"));
        }
        if (type != null && (f.reasonCategory() == null || !Catalogs.reasonsFor(type).contains(f.reasonCategory()))) {
            errors.add(new FieldError("reasonCategory", "Wybierz kategorię powodu"));
        }
        String description = f.description() == null ? "" : f.description();
        if (description.length() > MAX_DESCRIPTION) {
            errors.add(new FieldError("description", "Opis może mieć najwyżej 2000 znaków"));
        } else if (type == CaseType.COMPLAINT && description.isBlank()) {
            errors.add(new FieldError("description", "Opis jest wymagany dla reklamacji"));
        }
        if (image == null || image.length == 0) {
            errors.add(new FieldError("image", "Dodaj zdjęcie urządzenia"));
        }
        Optional<OrderSnapshot> order = f.orderId() == null ? Optional.empty() : sample.findOrder(f.orderId());
        OrderItem item = null;
        if (order.isPresent()) {
            var items = order.get().items();
            if (items.size() == 1) {
                item = items.getFirst();
            } else {
                item = items.stream().filter(i -> f.productId() != null && i.productId() == f.productId())
                        .findFirst().orElse(null);
                if (item == null) {
                    errors.add(new FieldError("productId", "Wybierz produkt z zamówienia"));
                }
            }
        }
        if (!errors.isEmpty()) {
            throw new ApiProblem(400, "Popraw zaznaczone pola formularza", errors);
        }
        if (image.length > MAX_IMAGE_BYTES) {
            throw new ApiProblem(413, "Plik przekracza limit 10 MB");
        }
        byte[] jpeg = images.prepare(image);

        var warnings = new ArrayList<FieldWarning>();
        String productName = model;
        Integer productId = f.productId();
        if (item != null) {
            productName = item.name();
            productId = item.productId();
            if (!item.category().equals(f.category())) {
                warnings.add(new FieldWarning("category", f.category(), item.category()));
            }
            if (!item.name().trim().toLowerCase(Locale.ROOT).equals(model.toLowerCase(Locale.ROOT))) {
                warnings.add(new FieldWarning("model", model, item.name()));
            }
            if (!order.get().orderDate().equals(purchase)) {
                warnings.add(new FieldWarning("purchaseDate", purchase.toString(), order.get().orderDate().toString()));
            }
        }

        var id = UUID.randomUUID();
        var now = Instant.now();
        String number = cases.nextNumber();
        String imagePath = images.save(id, jpeg);
        cases.insert(new CaseRecord(id, number, type, f.orderId(), f.orderId() == null ? null : order.isPresent(),
                productId, productName, f.category(), model, purchase, f.reasonCategory(),
                description.isBlank() ? null : description, order.orElse(null), warnings, imagePath,
                CaseStatus.PROCESSING, null, null, null, null, null, businessDate.businessDate(), now, now));
        if (!pipeline.start(id, Mode.INITIAL)) {
            throw ApiProblem.conflict("Ocena sprawy już trwa");
        }
        return new Submitted(id, number);
    }

    private static CaseType parseType(String value) {
        try {
            return value == null ? null : CaseType.valueOf(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public CaseRecord require(UUID id) {
        return cases.find(id).orElseThrow(() -> ApiProblem.notFound("Nie znaleziono sprawy"));
    }

    public void decide(UUID id, DecisionRequest req) {
        CaseRecord c = require(id);
        guardOpen(c);
        String action = req == null ? null : req.action();
        if ("CONFIRM".equals(action)) {
            if (c.status() != CaseStatus.READY_FOR_CONFIRMATION || c.proposedDecision() == null) {
                throw ApiProblem.conflict(
                        "Zatwierdzenie jednym kliknięciem jest dostępne tylko dla spraw gotowych do zatwierdzenia");
            }
            if (!cases.saveDecision(id, c.proposedDecision(), DecisionSource.AI, null, Instant.now())) {
                throw ApiProblem.conflict("Sprawa ma już decyzję końcową");
            }
            return;
        }
        if (!"DECIDE".equals(action)) {
            throw new ApiProblem(400, "Nieznana akcja", List.of(new FieldError("action", "Nieznana akcja")));
        }
        var errors = new ArrayList<FieldError>();
        Decision decision = null;
        try {
            decision = req.decision() == null ? null : Decision.valueOf(req.decision());
        } catch (IllegalArgumentException e) {
            decision = null;
        }
        if (decision == null) {
            errors.add(new FieldError("decision", "Wybierz decyzję"));
        }
        String comment = req.comment() == null ? "" : req.comment().trim();
        if (comment.length() < 10) {
            errors.add(new FieldError("comment", "Komentarz musi mieć co najmniej 10 znaków"));
        }
        if (!errors.isEmpty()) {
            throw new ApiProblem(400, errors.getFirst().message(), errors);
        }
        if (!cases.saveDecision(id, decision, DecisionSource.HUMAN, comment, Instant.now())) {
            throw ApiProblem.conflict("Sprawa ma już decyzję końcową");
        }
    }

    public void rerun(UUID id, Mode mode) {
        CaseRecord c = require(id);
        guardOpen(c);
        if (mode == Mode.RETRY) {
            var latest = cases.latestEvaluation(id);
            if (latest.isEmpty() || latest.get().failedStep == null) {
                throw ApiProblem.conflict("Nie ma kroku do ponowienia");
            }
        }
        if (!pipeline.start(id, mode)) {
            throw ApiProblem.conflict("Ocena sprawy już trwa");
        }
    }

    private void guardOpen(CaseRecord c) {
        if (c.status() == CaseStatus.DECIDED) {
            throw ApiProblem.conflict("Sprawa ma już decyzję końcową");
        }
        if (hub.isActive(c.id()) || c.status() == CaseStatus.PROCESSING) {
            throw ApiProblem.conflict("Ocena sprawy trwa — poczekaj na jej zakończenie");
        }
    }
}
