package com.bakaroo.bingo.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OpenApiContractValidatorTest {
    private final ObjectMapper mapper = new ObjectMapper();

    private ObjectNode document() throws Exception {
        return (ObjectNode) mapper.readTree("""
                {"openapi":"3.1.0","paths":{
                  "/games":{"get":{"operationId":"games","responses":{"200":{"description":"OK"}}}}
                },"components":{"schemas":{"Game":{"type":"object"}}}}
                """);
    }

    @Test
    void acceptsNewEndpointWithoutSnapshotRefresh() throws Exception {
        var document = document();
        ((ObjectNode) document.path("paths")).set("/games/{id}/spectator-board", mapper.readTree("""
                {"get":{"operationId":"spectatorBoard","responses":{"200":{"description":"OK",
                "content":{"application/json":{"schema":{"$ref":"#/components/schemas/Game"}}}}}}}
                """));
        assertEquals(java.util.List.of(), OpenApiContractValidator.problems(document));
    }

    @Test
    void reportsBrokenReferencesWithoutDumpingDocument() throws Exception {
        var document = document();
        ((ObjectNode) document.path("components").path("schemas")).set("Broken", mapper.readTree("""
                {"type":"array","items":{"$ref":"#/components/schemas/Missing"}}
                """));
        assertEquals(java.util.List.of("/components/schemas/Broken/items: unresolved reference #/components/schemas/Missing"),
                OpenApiContractValidator.problems(document));
    }

    @Test
    void rejectsDuplicateOperationIdsAndMissingResponses() throws Exception {
        var document = document();
        ((ObjectNode) document.path("paths")).set("/other", mapper.readTree("""
                {"get":{"operationId":"games"}}
                """));
        var problems = OpenApiContractValidator.problems(document);
        assertTrue(problems.contains("GET /other: duplicate operationId games"));
        assertTrue(problems.contains("GET /other: missing responses"));
    }

    @Test
    void rejectsEmptyDocument() throws Exception {
        assertEquals(2, OpenApiContractValidator.problems(mapper.readTree("{}")).size());
    }

    @Test
    void snapshotComparisonAcceptsEquivalentNumericRepresentations() throws Exception {
        var snapshot = mapper.readTree("""
                {"schema":{"maximum":100,"minimum":0},"values":[1,2.50]}
                """);
        var generated = mapper.readTree("""
                {"schema":{"maximum":100.0,"minimum":0.0},"values":[1.0,2.5]}
                """);
        assertTrue(OpenApiContractValidator.matchesSnapshot(snapshot, generated));
    }

    @Test
    void snapshotComparisonRejectsRealContractChanges() throws Exception {
        var snapshot = mapper.readTree("""
                {"schema":{"maximum":100},"values":[1,2]}
                """);
        assertFalse(OpenApiContractValidator.matchesSnapshot(snapshot,
                mapper.readTree("{\"schema\":{\"maximum\":101},\"values\":[1,2]}")));
        assertFalse(OpenApiContractValidator.matchesSnapshot(snapshot,
                mapper.readTree("{\"schema\":{\"maximum\":\"100\"},\"values\":[1,2]}")));
        assertFalse(OpenApiContractValidator.matchesSnapshot(snapshot,
                mapper.readTree("{\"schema\":{\"maximum\":100},\"values\":[2,1]}")));
        assertFalse(OpenApiContractValidator.matchesSnapshot(snapshot,
                mapper.readTree("{\"schema\":{\"maximum\":100}}")));
    }

    @Test
    void validatesExistingDocumentationSnapshot() throws Exception {
        var problems = OpenApiContractValidator.problems(mapper.readTree(Path.of("openapi.json").toFile()));
        assertTrue(problems.isEmpty(), () -> String.join("\n", problems));
    }

    @Test
    void documentsOnlyPlayerLegacyRolesAndExplicitStaffAssignments() throws Exception {
        var schemas = mapper.readTree(Path.of("openapi.json").toFile()).path("components").path("schemas");
        for (String schemaName : java.util.List.of(
                "UserProfileResponse", "UserSummaryResponse", "AdminPlayerSummaryResponse",
                "AdminPlayerDetailResponse")) {
            assertEquals(java.util.List.of("PLAYER"),
                    mapper.convertValue(schemas.path(schemaName).path("properties").path("roles")
                            .path("items").path("enum"), mapper.getTypeFactory()
                                    .constructCollectionType(java.util.List.class, String.class)));
        }
        assertFalse(schemas.path("AdminUserCreateRequest").path("properties").has("roles"));
        assertFalse(schemas.path("AdminUserUpdateRequest").path("properties").has("roles"));
        assertFalse(schemas.path("SupportAssigneeResponse").path("properties").has("roles"));
        assertTrue(schemas.path("SupportAssigneeResponse").path("properties").has("staffRoles"));
        assertTrue(schemas.path("UserProfileResponse").path("properties").has("identityType"));
        assertTrue(schemas.path("UserSummaryResponse").path("properties").has("effectivePermissions"));
    }
}
