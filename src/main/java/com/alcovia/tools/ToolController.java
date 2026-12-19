package com.alcovia.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** HTTP only. Every tool answer, refusals included, is HTTP 200 with the body from the brief. */
@RestController
public class ToolController {

    private final ToolService tools;
    private final ObjectMapper json = new ObjectMapper();

    public ToolController(ToolService tools) {
        this.tools = tools;
    }

    @GetMapping("/tools")
    public List<Map<String, Object>> list() {
        return ToolCatalog.TOOLS;
    }

    /** Reads the raw body, so broken JSON gets our error format instead of Spring's 400. */
    @PostMapping("/tools/{name}")
    public Map<String, Object> call(@PathVariable("name") String name, InputStream body) {
        try {
            return Map.of("ok", true, "data", tools.call(name, parse(body)));
        } catch (ToolException e) {
            return Map.of("ok", false, "error", Map.of("code", e.code(), "message", e.getMessage()));
        }
    }

    @PostMapping("/reset")
    public Map<String, Object> reset() {
        tools.reset();
        return Map.of("ok", true, "data", Map.of());
    }

    private JsonNode parse(InputStream body) {
        try {
            return json.readTree(body);
        } catch (IOException e) {
            throw ToolException.invalidRequest("The body must be valid JSON.");
        }
    }
}
