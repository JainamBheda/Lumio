package com.lumio.resume.api;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/resume/me/tailored")
@Tag(name = "resume", description = "Private resume metadata and files")
public class TailoredCvController {

	private final TailoredCvService service;

	public TailoredCvController(TailoredCvService service) {
		this.service = service;
	}

	@GetMapping
	@Operation(summary = "Your confirmed CV ordered for one listing, with what changed and what is missing")
	public TailoredCvService.Preview preview(@AuthenticationPrincipal UserDetails user, @RequestParam UUID jobId) {
		return service.preview(email(user), jobId);
	}

	@GetMapping("/file")
	@Operation(summary = "The same CV as a PDF or Word file")
	public ResponseEntity<byte[]> file(@AuthenticationPrincipal UserDetails user, @RequestParam UUID jobId,
			@RequestParam TailoredCvService.Format format) {
		return attachment(service.file(email(user), jobId, format));
	}

	static ResponseEntity<byte[]> attachment(CvFileService.CvFile file) {
		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION,
						ContentDisposition.attachment().filename(file.filename(), StandardCharsets.UTF_8).build().toString())
				.header(HttpHeaders.CACHE_CONTROL, "private, no-store")
				.header("X-Content-Type-Options", "nosniff")
				.contentType(MediaType.parseMediaType(file.mimeType()))
				.body(file.content());
	}

	private static String email(UserDetails user) {
		return user == null ? null : user.getUsername();
	}
}
