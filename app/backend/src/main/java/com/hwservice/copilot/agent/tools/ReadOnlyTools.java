package com.hwservice.copilot.agent.tools;

import com.hwservice.copilot.sampledata.ProductCardRepository;
import com.hwservice.copilot.sampledata.SampleDataRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only chat tools (ADR-002 §3.6, AC-40, AC-41). There are no write tools; results are scoped to the customer of
 * the case when one is known.
 */
public class ReadOnlyTools {

    private final SampleDataRepository sample;
    private final ProductCardRepository cards;
    private final JsonMapper json;

    public ReadOnlyTools(SampleDataRepository sample, ProductCardRepository cards, JsonMapper json) {
        this.sample = sample;
        this.cards = cards;
        this.json = json;
    }

    /** Function tool declarations for the Responses API (strict schemas). */
    public static List<Map<String, Object>> declarations() {
        return List.of(
                tool("get_order", "Zwraca dane zamówienia: datę, status, klienta, produkty i liczbę wcześniejszych zgłoszeń.",
                        Map.of("orderId", Map.of("type", "integer", "description", "Numer zamówienia"))),
                tool("get_customer_history", "Zwraca wcześniejsze reklamacje i zwroty klienta oraz zapisane sprawy.",
                        Map.of("customerId", Map.of("type", "integer", "description", "Identyfikator klienta"))),
                tool("search_product_cards", "Wyszukuje fragmenty kart produktów (specyfikacja, gwarancja, znane problemy).",
                        Map.of("query", Map.of("type", "string", "description", "Słowa kluczowe, np. nazwa modelu i problem"))));
    }

    private static Map<String, Object> tool(String name, String description, Map<String, Object> props) {
        var params = new LinkedHashMap<String, Object>();
        params.put("type", "object");
        params.put("additionalProperties", false);
        params.put("required", List.copyOf(props.keySet()));
        params.put("properties", props);
        return Map.of("type", "function", "name", name, "description", description, "strict", true, "parameters", params);
    }

    public record Result(String outputJson, boolean ok) {
    }

    public Result execute(String name, String argumentsJson, Integer scopeCustomerId) {
        try {
            JsonNode args = json.readTree(argumentsJson == null || argumentsJson.isBlank() ? "{}" : argumentsJson);
            return switch (name) {
                case "get_order" -> getOrder(args.path("orderId").asInt(), scopeCustomerId);
                case "get_customer_history" -> history(args.path("customerId").asInt(), scopeCustomerId);
                case "search_product_cards" -> ok(Map.of("results", cards.search(args.path("query").asString(""), 3)));
                default -> error("Nieznane narzędzie: " + name);
            };
        } catch (RuntimeException e) {
            return error("Nie udało się wykonać narzędzia " + name + ".");
        }
    }

    private Result getOrder(int orderId, Integer scopeCustomerId) {
        var order = sample.findOrder(orderId);
        if (order.isEmpty()) {
            return error("Nie znaleziono zamówienia " + orderId + ".");
        }
        if (scopeCustomerId != null && order.get().customer().id() != scopeCustomerId) {
            return error("Zamówienie " + orderId + " należy do innego klienta niż klient tej sprawy.");
        }
        return ok(order.get());
    }

    private Result history(int customerId, Integer scopeCustomerId) {
        if (scopeCustomerId != null && customerId != scopeCustomerId) {
            return error("Dostępna jest tylko historia klienta tej sprawy (id " + scopeCustomerId + ").");
        }
        if (scopeCustomerId == null) {
            return error("Sprawa nie ma zweryfikowanego zamówienia, więc historia klienta jest niedostępna.");
        }
        return ok(Map.of("customerId", customerId, "items", sample.customerHistory(customerId)));
    }

    private Result ok(Object value) {
        return new Result(json.writeValueAsString(value), true);
    }

    private Result error(String message) {
        return new Result(json.writeValueAsString(Map.of("error", message)), false);
    }
}
