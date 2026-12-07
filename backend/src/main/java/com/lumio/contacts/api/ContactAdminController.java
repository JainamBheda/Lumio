package com.lumio.contacts.api;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.security.AdminAuthorizationService;
import com.lumio.company.api.CompanyDomainService.CompanyDomain;
import com.lumio.jobs.api.JobPostingFacts;

/** The operator's contact finder: run discovery for a listing and see each step, step hit rates, employer domains. */
@RestController
@RequestMapping("/api/v1/contacts/admin")
public class ContactAdminController {

	private final ContactDiscoveryService discovery;
	private final AdminAuthorizationService admin;

	public ContactAdminController(ContactDiscoveryService discovery, AdminAuthorizationService admin) {
		this.discovery = discovery;
		this.admin = admin;
	}

	@GetMapping("/jobs")
	public List<JobPostingFacts.Brief> jobs(@AuthenticationPrincipal UserDetails user, @RequestParam String company) {
		admin.requireAdmin(email(user));
		return discovery.listings(company);
	}

	@PostMapping("/discover")
	public ContactDiscoveryService.Discovery discover(@AuthenticationPrincipal UserDetails user,
			@RequestBody DiscoverRequest request) {
		admin.requireAdmin(email(user));
		if (request.jobId() == null) {
			throw new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid listing", "Choose a listing.");
		}
		return discovery.discover(request.jobId(), ContactDiscoveryService.Trigger.ADMIN);
	}

	@GetMapping("/stats")
	public ContactDiscoveryService.Stats stats(@AuthenticationPrincipal UserDetails user,
			@RequestParam(defaultValue = "30") int days) {
		admin.requireAdmin(email(user));
		return discovery.stats(days);
	}

	@PutMapping("/companies/{id}/domain")
	public CompanyDomain setDomain(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id,
			@RequestBody DomainRequest request) {
		admin.requireAdmin(email(user));
		if (request.domain() == null || request.domain().isBlank()) {
			throw new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid domain", "Enter the employer's domain.");
		}
		return discovery.setDomain(id, request.domain());
	}

	@DeleteMapping("/companies/{id}/domain")
	public CompanyDomain clearDomain(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id) {
		admin.requireAdmin(email(user));
		return discovery.setDomain(id, null);
	}

	private static String email(UserDetails user) {
		return user == null ? null : user.getUsername();
	}

	public record DiscoverRequest(UUID jobId) { }

	public record DomainRequest(String domain) { }
}
