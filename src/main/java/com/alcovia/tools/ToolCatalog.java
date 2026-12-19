package com.alcovia.tools;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * GET /tools serves tools.json as it is, and calls are checked against the same schemas, so what
 * the model is told and what the service accepts cannot drift apart.
 */
final class ToolCatalog {

    static final List<Map<String, Object>> TOOLS = load();

    private ToolCatalog() {}

    private static List<Map<String, Object>> load() {
        try (InputStream in = ToolCatalog.class.getResourceAsStream("/tools.json")) {
            return new ObjectMapper().readValue(in, new TypeReference<>() {});
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Returns the arguments, trimmed, or throws. Null or blank counts as not given. */
    @SuppressWarnings("unchecked")
    static Map<String, String> validate(String toolName, JsonNode args) {
        Map<String, Object> schema = TOOLS.stream()
                .filter(t -> t.get("name").equals(toolName))
                .map(t -> (Map<String, Object>) t.get("input_schema"))
                .findFirst()
                .orElseThrow(() -> ToolException.notFound("There is no tool with this name. See GET /tools."));
        Map<String, Map<String, Object>> properties = (Map<String, Map<String, Object>>) schema.get("properties");
        List<String> required = (List<String>) schema.get("required");

        if (!args.isObject()) {
            throw ToolException.invalidRequest("args must be a JSON object.");
        }
        args.fieldNames().forEachRemaining(name -> {
            // Ignoring an unknown filter would return unfiltered data as if it had been applied.
            if (!properties.containsKey(name)) {
                throw ToolException.invalidRequest("Unknown argument. " + toolName + " accepts only: "
                        + String.join(", ", properties.keySet()) + ".");
            }
        });

        Map<String, String> clean = new HashMap<>();
        properties.forEach((name, rule) -> {
            JsonNode value = args.path(name);
            boolean missing = value.isMissingNode() || value.isNull();
            if (!missing && !value.isTextual()) {
                throw ToolException.invalidRequest(name + " must be a single string.");
            }
            if (missing || value.textValue().isBlank()) {
                if (required.contains(name)) {
                    throw ToolException.invalidRequest(name + " is required.");
                }
                return;
            }
            String text = value.textValue().strip();
            List<String> options = (List<String>) rule.get("enum");
            if (options != null && !options.contains(text)) {
                throw ToolException.invalidRequest(name + " must be one of: " + String.join(", ", options) + ".");
            }
            clean.put(name, text);
        });
        return clean;
    }
}
