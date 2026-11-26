package com.lumio.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import io.swagger.v3.oas.models.OpenAPI;

/** Verifies the shared error schema survives springdoc's schema generation. */
class OpenApiConfigTest {

	private final OpenApiConfig config = new OpenApiConfig();

	@Test
	void customizerAddsApiErrorAfterComponentsAreRebuilt() {
		OpenAPI openApi = config.lumioOpenApi();
		// springdoc replaces the components object while collecting generated
		// request and response schemas, so start from that state.
		openApi.setComponents(null);

		config.apiErrorSchemaCustomizer().customise(openApi);

		assertThat(openApi.getComponents()).isNotNull();
		assertThat(openApi.getComponents().getSchemas()).containsKey("ApiError");
		assertThat(openApi.getComponents().getSchemas().get("ApiError").getProperties())
				.containsKeys("code", "detail", "traceId", "violations");
	}

}
