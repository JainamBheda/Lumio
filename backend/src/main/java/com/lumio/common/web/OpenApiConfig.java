package com.lumio.common.web;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;

@Configuration
public class OpenApiConfig {

	@Bean
	public OpenAPI lumioOpenApi() {
		return new OpenAPI().info(new Info()
				.title("Lumio API")
				.version("v1")
				.description("Foundation specification. Product endpoints are not implemented."));
	}

}
