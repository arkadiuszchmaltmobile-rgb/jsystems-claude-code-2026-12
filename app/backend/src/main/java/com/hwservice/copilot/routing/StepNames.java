package com.hwservice.copilot.routing;

/** Polish names of the pipeline steps shown in the UI (PRD 9.1). */
public final class StepNames {

    private StepNames() {
    }

    public static String pl(String step) {
        return switch (step) {
            case "IMAGE" -> "Analiza zdjęcia";
            case "RULES" -> "Reguły";
            case "JEV" -> "Jev";
            case "PROPOSAL" -> "Propozycja decyzji";
            default -> step;
        };
    }
}
