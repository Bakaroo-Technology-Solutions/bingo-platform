package com.bakaroo.bingo.backend;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Validate the live document without coupling new API operations to a saved snapshot. */
final class OpenApiContractValidator {
    private static final Set<String> METHODS = Set.of("get", "put", "post", "delete", "patch", "options", "head", "trace");

    static boolean matchesSnapshot(JsonNode expected, JsonNode actual) {
        return expected.equals((left, right) -> {
            if (left.isNumber() && right.isNumber()) {
                return left.decimalValue().compareTo(right.decimalValue());
            }
            return left.equals(right) ? 0 : 1;
        }, actual);
    }

    static List<String> problems(JsonNode document) {
        List<String> problems = new ArrayList<>();
        if (!document.path("openapi").asText().startsWith("3.")) problems.add("Expected OpenAPI version 3");
        JsonNode paths = document.path("paths");
        if (!paths.isObject() || paths.isEmpty()) problems.add("No API paths generated");
        Set<String> operationIds = new HashSet<>();
        paths.properties().forEach(path -> path.getValue().properties().forEach(method -> {
            if (!METHODS.contains(method.getKey())) return;
            String location = method.getKey().toUpperCase() + " " + path.getKey();
            JsonNode operation = method.getValue();
            String id = operation.path("operationId").asText();
            if (id.isBlank()) problems.add(location + ": missing operationId");
            else if (!operationIds.add(id)) problems.add(location + ": duplicate operationId " + id);
            JsonNode responses = operation.path("responses");
            if (!responses.isObject() || responses.isEmpty()) problems.add(location + ": missing responses");
        }));
        checkReferences(document, document, "", problems);
        return problems;
    }

    private static void checkReferences(JsonNode root, JsonNode node, String path, List<String> problems) {
        if (node.isObject()) {
            JsonNode reference = node.get("$ref");
            if (reference != null && reference.isTextual() && reference.asText().startsWith("#/")) {
                try {
                    if (root.at(reference.asText().substring(1)).isMissingNode()) {
                        problems.add(path + ": unresolved reference " + reference.asText());
                    }
                } catch (IllegalArgumentException exception) {
                    problems.add(path + ": invalid reference " + reference.asText());
                }
            }
            node.properties().forEach(field -> checkReferences(root, field.getValue(),
                    path + "/" + field.getKey().replace("~", "~0").replace("/", "~1"), problems));
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) checkReferences(root, node.get(i), path + "/" + i, problems);
        }
    }
}
