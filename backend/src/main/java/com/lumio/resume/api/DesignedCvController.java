package com.lumio.resume.api;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.lumio.resume.domain.CvLook;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** The candidate's confirmed CV in a design they pick, for the preview and the download. Nothing is stored. */
@RestController
@RequestMapping("/api/v1/resume/me/designed")
@Tag(name = "resume", description = "Private resume metadata and files")
public class DesignedCvController {

	private final TailoredCvService service;

	public DesignedCvController(TailoredCvService service) {
		this.service = service;
	}

	@GetMapping("/file")
	@Operation(summary = "The confirmed CV as a PDF or Word file in the chosen design")
	public ResponseEntity<byte[]> file(@AuthenticationPrincipal UserDetails user, @RequestParam TailoredCvService.Format format,
			@RequestParam(defaultValue = "CLASSIC") CvLook.Layout layout, @RequestParam(defaultValue = "BLACK") CvLook.Accent accent) {
		return TailoredCvController.attachment(service.designed(user == null ? null : user.getUsername(), new CvLook(layout, accent), format));
	}
}
