package com.hwservice.copilot.rules;

import com.hwservice.copilot.ai.port.ImageDescription;
import com.hwservice.copilot.ai.port.ImageDescription.SignsOfUse;
import com.hwservice.copilot.ai.port.ImageDescription.Tri;
import com.hwservice.copilot.config.BusinessDateProvider;
import com.hwservice.copilot.domain.CaseType;
import com.hwservice.copilot.sampledata.KnownIssue;
import com.hwservice.copilot.sampledata.KnownIssueCatalog;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/** Deterministic company rules (PRD 11.2, ADR-001 §3.5). No Spring dependency; pure and unit-tested. */
public class RulesEngine {

    public static final int RETURN_WINDOW_DAYS = 14;
    public static final int WARRANTY_MONTHS = 24;

    private final BusinessDateProvider businessDate;
    private final KnownIssueCatalog catalog;

    public RulesEngine(BusinessDateProvider businessDate, KnownIssueCatalog catalog) {
        this.businessDate = businessDate;
        this.catalog = catalog;
    }

    public RulesResult evaluate(RuleInput in) {
        LocalDate today = businessDate.businessDate();
        long days = ChronoUnit.DAYS.between(in.purchaseDate(), today);
        // plusMonths clamps to the last day of the month (AC-15).
        LocalDate warrantyEnd = in.purchaseDate().plusMonths(WARRANTY_MONTHS);

        var rules = new ArrayList<RuleResult>();
        rules.add(orderRule(in));

        KnownIssue knownIssue = null;
        boolean decisive = false;
        boolean partialCandidate = false;
        boolean cardPresent = false;

        if (in.type() == CaseType.RETURN) {
            boolean inWindow = days <= RETURN_WINDOW_DAYS;
            rules.add(new RuleResult("ZW-1", "Zwrot w ciągu 14 dni",
                    inWindow ? RuleOutcome.PASS : RuleOutcome.FAIL, days + " dni", true));
            rules.add(signsOfUseRule(in.image()));
            rules.add(completenessRule(in.image()));
            var zw4 = partialRefundRule(in.image(), inWindow);
            partialCandidate = zw4.outcome() == RuleOutcome.FAIL;
            rules.add(zw4);
        } else {
            boolean inWarranty = !today.isAfter(warrantyEnd);
            rules.add(new RuleResult("RK-1", "Gwarancja 24 miesiące",
                    inWarranty ? RuleOutcome.PASS : RuleOutcome.FAIL, "do " + warrantyEnd, true));
            rules.add(userDamageRule(in.image()));

            var entry = catalog.find(in.productName());
            cardPresent = entry.isPresent();
            if (entry.isEmpty()) {
                rules.add(noCard("RK-3", "Znany problem kwalifikujący"));
                rules.add(noCard("RK-4", "Znany problem wyłączony z gwarancji"));
                rules.add(noCard("RK-5", "Okno partii produkcyjnej"));
                rules.add(noCard("RK-6", "Karta produktu"));
            } else {
                List<KnownIssue> applicable = entry.get().issues().stream()
                        .filter(i -> i.appliesTo(in.reasonCategory())).toList();
                KnownIssue qualifying = applicable.stream()
                        .filter(i -> i.label() == KnownIssue.Label.QUALIFYING).findFirst().orElse(null);
                KnownIssue excluded = applicable.stream()
                        .filter(i -> i.label() == KnownIssue.Label.EXCLUDED).findFirst().orElse(null);
                String product = entry.get().name();

                if (qualifying != null && qualifying.insideBatch(in.purchaseDate())) {
                    rules.add(new RuleResult("RK-3", "Znany problem kwalifikujący", RuleOutcome.PASS,
                            product + ": " + qualifying.title() + " (kwalifikuje się)", false));
                    knownIssue = qualifying;
                    decisive = true;
                } else if (qualifying != null) {
                    rules.add(new RuleResult("RK-3", "Znany problem kwalifikujący", RuleOutcome.FAIL,
                            product + ": " + qualifying.title() + " — zakup poza oknem partii", false));
                    knownIssue = qualifying;
                } else {
                    rules.add(new RuleResult("RK-3", "Znany problem kwalifikujący", RuleOutcome.FAIL,
                            "brak kwalifikującego znanego problemu dla tej kategorii", false));
                }

                if (excluded != null) {
                    rules.add(new RuleResult("RK-4", "Znany problem wyłączony z gwarancji", RuleOutcome.FAIL,
                            product + ": " + excluded.title() + " (wyłączony)", false));
                    if (!decisive) {
                        knownIssue = excluded;
                        decisive = true;
                    }
                } else {
                    rules.add(new RuleResult("RK-4", "Znany problem wyłączony z gwarancji", RuleOutcome.PASS,
                            "brak wyłączonego znanego problemu", false));
                }

                KnownIssue batchLimited = applicable.stream().filter(KnownIssue::batchLimited).findFirst().orElse(null);
                if (batchLimited == null) {
                    rules.add(new RuleResult("RK-5", "Okno partii produkcyjnej", RuleOutcome.PASS, "nie dotyczy", false));
                } else {
                    boolean inside = batchLimited.insideBatch(in.purchaseDate());
                    String window = batchLimited.batchFrom() != null
                            ? "okno od " + batchLimited.batchFrom() : "okno do " + batchLimited.batchTo();
                    rules.add(new RuleResult("RK-5", "Okno partii produkcyjnej",
                            inside ? RuleOutcome.PASS : RuleOutcome.FAIL,
                            "zakup " + in.purchaseDate() + ", " + window, false));
                }
                rules.add(new RuleResult("RK-6", "Karta produktu", RuleOutcome.PASS,
                        "karta: " + entry.get().cardFile(), false));
            }
        }

        List<String> failedHard = rules.stream()
                .filter(r -> r.hard() && r.outcome() == RuleOutcome.FAIL).map(RuleResult::id).toList();
        return new RulesResult(today, in.purchaseDate(), List.copyOf(rules), days, warrantyEnd, knownIssue,
                decisive, partialCandidate, failedHard, cardPresent);
    }

    private static RuleResult orderRule(RuleInput in) {
        String name = "Zamówienie istnieje i jest zrealizowane";
        return switch (in.order()) {
            case NOT_GIVEN -> new RuleResult("OG-1", name, RuleOutcome.NO_DATA, "nie podano numeru zamówienia", true);
            case NOT_FOUND -> new RuleResult("OG-1", name, RuleOutcome.NO_DATA, "nie znaleziono zamówienia", true);
            case FOUND -> new RuleResult("OG-1", name,
                    "completed".equals(in.orderStatus()) ? RuleOutcome.PASS : RuleOutcome.FAIL,
                    "status: " + in.orderStatus(), true);
        };
    }

    private static RuleResult noCard(String id, String name) {
        return new RuleResult(id, name, RuleOutcome.NO_DATA, "brak karty produktu", false);
    }

    private static RuleResult signsOfUseRule(ImageDescription image) {
        String name = "Brak śladów użytkowania";
        if (image == null || image.signsOfUse() == null || image.signsOfUse() == SignsOfUse.UNCLEAR
                || !image.usableForDecision()) {
            return new RuleResult("ZW-2", name, RuleOutcome.NO_DATA, "nie można ocenić ze zdjęcia", false);
        }
        return switch (image.signsOfUse()) {
            case NONE -> new RuleResult("ZW-2", name, RuleOutcome.PASS, "brak śladów użytkowania", false);
            case MINOR -> new RuleResult("ZW-2", name, RuleOutcome.FAIL, "drobne ślady użytkowania", false);
            default -> new RuleResult("ZW-2", name, RuleOutcome.FAIL, "wyraźne ślady użytkowania", false);
        };
    }

    private static RuleResult completenessRule(ImageDescription image) {
        String name = "Komplet w oryginalnym opakowaniu";
        if (image == null || image.complete() == null || image.complete() == Tri.UNCLEAR || !image.usableForDecision()) {
            return new RuleResult("ZW-3", name, RuleOutcome.NO_DATA, "nie można ocenić ze zdjęcia", false);
        }
        boolean box = Boolean.TRUE.equals(image.originalPackagingVisible());
        if (image.complete() == Tri.YES && box) {
            return new RuleResult("ZW-3", name, RuleOutcome.PASS, "komplet, oryginalne pudełko", false);
        }
        String value = (image.complete() == Tri.YES ? "komplet" : "niekompletny")
                + (box ? ", oryginalne pudełko" : ", brak oryginalnego pudełka");
        return new RuleResult("ZW-3", name, RuleOutcome.FAIL, value, false);
    }

    private static RuleResult partialRefundRule(ImageDescription image, boolean inWindow) {
        String name = "Częściowy zwrot (drobne ślady lub braki)";
        if (image == null || !image.usableForDecision()) {
            return new RuleResult("ZW-4", name, RuleOutcome.NO_DATA, "nie można ocenić ze zdjęcia", false);
        }
        boolean minorOrMissing = image.signsOfUse() == SignsOfUse.MINOR || image.complete() == Tri.NO;
        if (inWindow && minorOrMissing) {
            return new RuleResult("ZW-4", name, RuleOutcome.FAIL,
                    "drobne ślady użytkowania lub braki — kandydat na częściowy zwrot", false);
        }
        return new RuleResult("ZW-4", name, RuleOutcome.PASS, "nie dotyczy", false);
    }

    private static RuleResult userDamageRule(ImageDescription image) {
        String name = "Brak uszkodzeń z winy użytkownika";
        if (image == null || !image.usableForDecision() || image.userCausedLikely() == null
                || image.userCausedLikely() == Tri.UNCLEAR) {
            return new RuleResult("RK-2", name, RuleOutcome.NO_DATA, "nie można ocenić ze zdjęcia", false);
        }
        return image.userCausedLikely() == Tri.YES
                ? new RuleResult("RK-2", name, RuleOutcome.FAIL, "uszkodzenie z winy użytkownika: tak", false)
                : new RuleResult("RK-2", name, RuleOutcome.PASS, "uszkodzenie z winy użytkownika: nie", false);
    }
}
