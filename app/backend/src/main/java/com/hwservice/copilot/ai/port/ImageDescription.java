package com.hwservice.copilot.ai.port;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Structured result of image analysis (ADR-002 §3.3). Complaint fields are null for returns and the other way round.
 */
public record ImageDescription(
        @JsonProperty("isElectronicDevice") boolean isElectronicDevice,
        @JsonProperty("usable") boolean usable,
        @JsonProperty("unusableReason") String unusableReason,
        @JsonProperty("damageVisible") Boolean damageVisible,
        @JsonProperty("damageType") String damageType,
        @JsonProperty("likelyCause") String likelyCause,
        @JsonProperty("userCausedLikely") Tri userCausedLikely,
        @JsonProperty("signsOfUse") SignsOfUse signsOfUse,
        @JsonProperty("complete") Tri complete,
        @JsonProperty("originalPackagingVisible") Boolean originalPackagingVisible,
        @JsonProperty("resaleableAsNew") Tri resaleableAsNew,
        @JsonProperty("summaryPl") String summaryPl) {

    public enum Tri { YES, NO, UNCLEAR }

    public enum SignsOfUse { NONE, MINOR, MAJOR, UNCLEAR }

    public static ImageDescription complaint(boolean device, boolean usable, String unusableReason, boolean damageVisible,
                                             String damageType, String likelyCause, Tri userCaused, String summaryPl) {
        return new ImageDescription(device, usable, unusableReason, damageVisible, damageType, likelyCause, userCaused,
                null, null, null, null, summaryPl);
    }

    public static ImageDescription forReturn(boolean device, boolean usable, String unusableReason, SignsOfUse signs,
                                             Tri complete, boolean packaging, Tri resaleable, String summaryPl) {
        return new ImageDescription(device, usable, unusableReason, null, null, null, null,
                signs, complete, packaging, resaleable, summaryPl);
    }

    /** False when the photo does not show a device or cannot be judged (AC-23). */
    @JsonIgnore
    public boolean usableForDecision() {
        return usable && isElectronicDevice;
    }
}
