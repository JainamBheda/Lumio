package com.lumio.alerts.api;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.lumio.alerts.domain.AlertSchedule.Frequency;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/job-alerts")
@Tag(name = "job-alerts", description = "New matches by email, daily or weekly")
public class JobAlertController {

	private final JobAlertService alerts;

	public JobAlertController(JobAlertService alerts) {
		this.alerts = alerts;
	}

	public record Choice(Frequency frequency) { }

	@GetMapping
	@Operation(summary = "Your job alert settings")
	public JobAlertService.Settings settings(@AuthenticationPrincipal UserDetails account) {
		return alerts.settings(account.getUsername());
	}

	@PutMapping
	@Operation(summary = "Choose daily, weekly or no alerts")
	public JobAlertService.Settings choose(@AuthenticationPrincipal UserDetails account, @RequestBody Choice choice) {
		return alerts.choose(account.getUsername(), choice.frequency());
	}

	/**
	 * RFC 8058 one-click stop, named in the {@code List-Unsubscribe} header of every alert. Mail providers POST here
	 * without cookies, so it takes no CSRF token; the random token in the link is the proof.
	 */
	@PostMapping("/one-click")
	@Operation(summary = "Stop alerts with the link from an email; no account needed")
	public ResponseEntity<Void> oneClick(@RequestParam(name = "t", required = false) String token) {
		return alerts.stop(token) ? ResponseEntity.ok().build() : ResponseEntity.badRequest().build();
	}

	/** Mail scanners open links, so a GET changes nothing: it leads to the page with the button. */
	@GetMapping("/one-click")
	public ResponseEntity<Void> oneClickPage(@RequestParam(name = "t", required = false) String token) {
		return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(alerts.stopPage(token)))
				.header("Referrer-Policy", "no-referrer").build();
	}
}
