package com.lumio.resume.api;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.lumio.resume.api.ResumeManagementService.StoredResume;
import com.lumio.resume.api.ResumeResponses.ResumeResponse;
import com.lumio.resume.domain.ResumeUploadMode;

/** Session-authenticated endpoints for the current user's private resume. */
@RestController
@RequestMapping("/api/v1/resume/me")
@Tag(name = "Resume", description = "Private resume file management for the authenticated account")
public class ResumeController {
	private final ResumeManagementService resumes;

	public ResumeController(ResumeManagementService resumes) { this.resumes = resumes; }

	@GetMapping
	@Operation(summary = "Get the current user's resume metadata")
	public ResumeResponse get(@AuthenticationPrincipal UserDetails principal) {
		return resumes.get(principal.getUsername());
	}

	@PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@Operation(summary = "Upload the first resume for the current user")
	public ResponseEntity<ResumeResponse> create(@AuthenticationPrincipal UserDetails principal,
			@RequestParam("file") MultipartFile file) {
		return ResponseEntity.status(HttpStatus.CREATED)
				.body(resumes.upload(principal.getUsername(), file, ResumeUploadMode.CREATE));
	}

	@PutMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@Operation(summary = "Replace the current user's resume")
	public ResumeResponse replace(@AuthenticationPrincipal UserDetails principal,
			@RequestParam("file") MultipartFile file) {
		return resumes.upload(principal.getUsername(), file, ResumeUploadMode.REPLACE);
	}

	@GetMapping("/download")
	@Operation(summary = "Download the current user's private resume")
	public ResponseEntity<StreamingResponseBody> download(@AuthenticationPrincipal UserDetails principal) {
		StoredResume stored = resumes.open(principal.getUsername());
		ContentDisposition disposition = ContentDisposition.attachment()
				.filename(stored.originalFilename(), StandardCharsets.UTF_8).build();
		StreamingResponseBody body = output -> {
			try (stored) {
				stored.stream().transferTo(output);
			} catch (IOException exception) {
				throw new IllegalStateException("Resume download failed.", exception);
			}
		};
		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
				.header(HttpHeaders.CACHE_CONTROL, "private, no-store")
				.header("X-Content-Type-Options", "nosniff")
				.contentType(MediaType.parseMediaType(stored.mimeType()))
				.contentLength(stored.size())
				.body(body);
	}

	@DeleteMapping
	@Operation(summary = "Delete the current user's resume")
	public ResponseEntity<Void> delete(@AuthenticationPrincipal UserDetails principal) {
		resumes.delete(principal.getUsername());
		return ResponseEntity.noContent().build();
	}
}
