package com.hwservice.copilot.ai.openrouter;

import com.hwservice.copilot.routing.ProposalLabels;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Strict JSON schemas for structured outputs (every property required; optional ones are nullable). */
final class Schemas {

    private Schemas() {
    }

    static Map<String, Object> imageDescription() {
        var props = new LinkedHashMap<String, Object>();
        props.put("isElectronicDevice", type("boolean"));
        props.put("usable", type("boolean"));
        props.put("unusableReason", nullableEnum("NOT_A_DEVICE", "TOO_DARK", "BLURRED", "OTHER"));
        props.put("damageVisible", nullable("boolean"));
        props.put("damageType", nullable("string"));
        props.put("likelyCause", nullable("string"));
        props.put("userCausedLikely", nullableEnum("YES", "NO", "UNCLEAR"));
        props.put("signsOfUse", nullableEnum("NONE", "MINOR", "MAJOR", "UNCLEAR"));
        props.put("complete", nullableEnum("YES", "NO", "UNCLEAR"));
        props.put("originalPackagingVisible", nullable("boolean"));
        props.put("resaleableAsNew", nullableEnum("YES", "NO", "UNCLEAR"));
        props.put("summaryPl", type("string"));
        return object(props);
    }

    static Map<String, Object> proposal() {
        var conflict = new LinkedHashMap<String, Object>();
        conflict.put("present", type("boolean"));
        conflict.put("descriptionPl", nullable("string"));
        var props = new LinkedHashMap<String, Object>();
        props.put("decisionLabel", Map.of("type", "string", "enum", ProposalLabels.ALL));
        props.put("messageMarkdown", type("string"));
        props.put("citedRuleIds", Map.of("type", "array", "items", type("string")));
        props.put("conflict", object(conflict));
        return object(props);
    }

    static Map<String, Object> object(Map<String, Object> properties) {
        return Map.of("type", "object", "additionalProperties", false,
                "required", List.copyOf(properties.keySet()), "properties", properties);
    }

    static Map<String, Object> type(String t) {
        return Map.of("type", t);
    }

    static Map<String, Object> nullable(String t) {
        return Map.of("type", List.of(t, "null"));
    }

    static Map<String, Object> nullableEnum(String... values) {
        var list = new ArrayList<Object>(Arrays.asList(values));
        list.add(null);
        var map = new LinkedHashMap<String, Object>();
        map.put("type", List.of("string", "null"));
        map.put("enum", list);
        return map;
    }
}
