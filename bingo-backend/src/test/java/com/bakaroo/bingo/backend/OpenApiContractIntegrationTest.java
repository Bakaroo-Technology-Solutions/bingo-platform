package com.bakaroo.bingo.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OpenApiContractIntegrationTest extends MySqlIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ObjectMapper objectMapper;

    @Test
    void generatedOpenApiHasValidOperationsAndSchemas() throws Exception {
        JsonNode generatedSpec = objectMapper.readTree(mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
        Path diagnosticPath = Path.of("target", "surefire-reports", "openapi-generated.json");
        Files.createDirectories(diagnosticPath.getParent());
        objectMapper.writerWithDefaultPrettyPrinter().writeValue(diagnosticPath.toFile(), generatedSpec);
        if (Boolean.getBoolean("updateOpenApi")) {
            Path checkedInSpecPath = Path.of(System.getProperty("user.dir")).resolve("openapi.json");
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(checkedInSpecPath.toFile(), generatedSpec);
        }

        JsonNode checkedInSpec = objectMapper.readTree(Path.of("openapi.json").toFile());
        assertEquals(checkedInSpec, generatedSpec,
                () -> "Generated OpenAPI contract differs from openapi.json. "
                        + "Review the contract changes and refresh the snapshot through the approved "
                        + "OpenApiContractIntegrationTest -DupdateOpenApi=true process. "
                        + "Generated contract: " + diagnosticPath);

        var problems = OpenApiContractValidator.problems(generatedSpec);
        assertTrue(problems.isEmpty(), () -> "Invalid generated OpenAPI contract:\n"
                + String.join("\n", problems.stream().limit(25).toList())
                + (problems.size() > 25 ? "\nAdditional problems omitted." : "")
                + "\nFull contract: " + diagnosticPath);
        assertEquals("bearer", generatedSpec.at("/components/securitySchemes/bearerAuth/scheme").asText());
        assertTrue(generatedSpec.path("security").isArray(), "Global authentication must be documented");
        assertTrue(java.util.stream.StreamSupport.stream(generatedSpec.path("security").spliterator(), false)
                .anyMatch(requirement -> requirement.has("bearerAuth")), "Global bearer authentication is required");

        JsonNode adminLogin = generatedSpec.path("paths").path("/api/v1/admin/login").path("post");
        assertTrue(adminLogin.has("requestBody"));
        assertEquals("#/components/schemas/AdminLoginRequest",
                adminLogin.path("requestBody").path("content").path("application/json")
                        .path("schema").path("$ref").asText());
        assertEquals("#/components/schemas/AuthResponse",
                adminLogin.path("responses").path("200").path("content").path("*/*")
                        .path("schema").path("$ref").asText());
        assertTrue(adminLogin.path("security").isArray());
        assertEquals(0, adminLogin.path("security").size(),
                "Admin login must be documented as unauthenticated");
    }
}
