package com.lumio.auth.api;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** The signed-in candidate's extension key. The key itself can't reach these: they need the session. */
@RestController
@RequestMapping("/api/v1/extension-key")
@Tag(name = "extension-key", description = "Connecting the browser extension")
public class ExtensionKeyController {

	private final ExtensionKeyService keys;

	public ExtensionKeyController(ExtensionKeyService keys) {
		this.keys = keys;
	}

	@GetMapping
	@Operation(summary = "Whether a browser is connected")
	public ExtensionKeyService.Status status(@AuthenticationPrincipal UserDetails principal) {
		return keys.status(email(principal));
	}

	@PostMapping
	@Operation(summary = "Create a key, shown once; an earlier key stops working")
	public ExtensionKeyService.Created create(@AuthenticationPrincipal UserDetails principal) {
		return keys.create(email(principal));
	}

	@DeleteMapping
	@Operation(summary = "End the key")
	public ExtensionKeyService.Status revoke(@AuthenticationPrincipal UserDetails principal) {
		return keys.revoke(email(principal));
	}

	private static String email(UserDetails principal) {
		return principal == null ? null : principal.getUsername();
	}
}
