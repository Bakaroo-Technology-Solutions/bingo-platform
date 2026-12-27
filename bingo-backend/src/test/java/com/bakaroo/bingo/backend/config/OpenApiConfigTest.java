package com.bakaroo.bingo.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.NumberSchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.Operation;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OpenApiConfigTest {

    @Test
    void documentsExactDecimalRequestAndResponseFields() {
        ObjectSchema request = new ObjectSchema();
        request.setProperties(new LinkedHashMap<>(Map.of("amount", new NumberSchema())));

        ObjectSchema response = new ObjectSchema();
        response.setProperties(new LinkedHashMap<>(Map.of(
                "amount", new NumberSchema(),
                "percentage", new NumberSchema(),
                "winningPrizeAmounts", new ObjectSchema().additionalProperties(new NumberSchema()))));

        OpenAPI openApi = new OpenAPI()
                .components(new Components()
                        .addSchemas("MoneyRequest", request)
                        .addSchemas("MoneyResponse", response))
                .paths(new Paths().addPathItem("/money", new PathItem().post(new Operation()
                        .requestBody(new RequestBody().content(new Content().addMediaType(
                                "application/json",
                                new MediaType().schema(new Schema<>().$ref("#/components/schemas/MoneyRequest")))))
                        .responses(new ApiResponses().addApiResponse("200", new ApiResponse().content(
                                new Content().addMediaType(
                                        "application/json",
                                        new MediaType().schema(new Schema<>().$ref(
                                                "#/components/schemas/MoneyResponse")))))))));

        new OpenApiConfig().exactDecimalContract().customise(openApi);

        Schema<?> requestAmount = request.getProperties().get("amount");
        assertThat(requestAmount.getType()).isNull();
        assertThat(requestAmount.getOneOf()).hasSize(2);
        assertThat(requestAmount.getOneOf()).extracting(Schema::getType)
                .containsExactly("number", "string");

        assertThat(response.getProperties()).containsKeys(
                "amountExact", "percentageExact", "winningPrizeAmountsExact");
        assertThat(response.getProperties().get("amount").getType()).isEqualTo("number");
        assertThat(response.getProperties().get("amountExact").getType()).isEqualTo("string");
        assertThat(response.getProperties().get("percentageExact").getType()).isEqualTo("string");
        assertThat(response.getProperties().get("winningPrizeAmountsExact").getType()).isEqualTo("object");
    }
}
