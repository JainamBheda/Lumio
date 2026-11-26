package com.lumio.common.web;

import java.util.List;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.tags.Tag;

/** OpenAPI metadata and the reusable error schema. */
@Configuration
public class OpenApiConfig {

	@Bean
	public OpenAPI lumioOpenApi() {
		return new OpenAPI()
				.info(new Info()
						.title("Lumio API")
						.version("v1")
						.description("Privacy-conscious job discovery API. Product endpoints are not implemented; "
								+ "the health route verifies the foundation."))
				.tags(moduleTags());
	}

	/**
	 * springdoc builds its own components object while collecting request and
	 * response schemas, so the shared error schema must be added after that
	 * step to survive into the published document.
	 */
	@Bean
	OpenApiCustomizer apiErrorSchemaCustomizer() {
		return openApi -> {
			Components components = openApi.getComponents();
			if (components == null) {
				components = new Components();
				openApi.setComponents(components);
			}
			components.addSchemas("ApiError", apiErrorSchema());
		};
	}

	private static List<Tag> moduleTags() {
		return List.of(
				new Tag().name("common").description("Service metadata and health"),
				new Tag().name("auth").description("Identity and account security"),
				new Tag().name("profile").description("Candidate preferences"),
				new Tag().name("resume").description("Private resume data"),
				new Tag().name("company").description("Employer data from permitted sources"),
				new Tag().name("jobs").description("Job listings, provenance, and freshness"),
				new Tag().name("matching").description("Eligibility rules and compatibility estimates"),
				new Tag().name("contacts").description("Public hiring contacts and provenance"),
				new Tag().name("outreach").description("Candidate-owned drafts"),
				new Tag().name("applications").description("Candidate-owned application stages"),
				new Tag().name("reminders").description("Follow-up reminders"),
				new Tag().name("ai").description("Structured, evidence-grounded estimates"),
				new Tag().name("admin").description("Operator ingestion and source health"));
	}

	private static Schema<?> apiErrorSchema() {
		Schema<?> violation = new Schema<>()
				.type("object")
				.addProperty("field", stringSchema())
				.addProperty("code", stringSchema())
				.addProperty("message", stringSchema());

		return new Schema<>()
				.type("object")
				.description("RFC 9457 problem response with Lumio extensions")
				.addProperty("type", new Schema<>().type("string").format("uri"))
				.addProperty("title", stringSchema())
				.addProperty("status", new Schema<>().type("integer").format("int32"))
				.addProperty("detail", stringSchema())
				.addProperty("instance", new Schema<>().type("string").format("uri"))
				.addProperty("code", stringSchema())
				.addProperty("traceId", stringSchema())
				.addProperty("violations", new ArraySchema().items(violation));
	}

	private static Schema<?> stringSchema() {
		return new Schema<>().type("string");
	}

}
