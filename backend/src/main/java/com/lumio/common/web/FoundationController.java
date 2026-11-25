package com.lumio.common.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Foundation route available before product features are implemented. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "common", description = "Service metadata and health")
public class FoundationController {

	@GetMapping("/health")
	@Operation(summary = "Application health", description = "Reports that the API process is running.")
	@ApiResponse(responseCode = "200", description = "The API process is running.")
	public HealthView health() {
		return new HealthView("up", "lumio-backend", "v1");
	}

}
