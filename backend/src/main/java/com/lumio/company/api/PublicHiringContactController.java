package com.lumio.company.api;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.analytics.ProductEvents;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.security.AdminAuthorizationService;

@RestController
@RequestMapping("/api/v1/contacts")
public class PublicHiringContactController {

	private final PublicHiringContactService contacts;
	private final AdminAuthorizationService admin;
	private final AccountIdentityService identity;
	private final ProductEvents events;

	public PublicHiringContactController(PublicHiringContactService contacts, AdminAuthorizationService admin,
			AccountIdentityService identity, ProductEvents events) {
		this.contacts = contacts;
		this.admin = admin;
		this.identity = identity;
		this.events = events;
	}

	@GetMapping
	public List<PublicHiringContactService.Contact> list(@RequestParam String company) {
		if (company.isBlank() || company.length() > 200) {
			throw new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid company", "Enter a company name.");
		}
		return contacts.forCompany(company);
	}

	@PostMapping("/{id}/reports")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void report(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id,
			@RequestBody ReportRequest request) {
		UUID owner = identity.requireUserId(email(user));
		contacts.report(owner, id, String.valueOf(request.reason()), request.note());
		events.record(owner, ProductEvents.Name.CONTACT_REPORTED);
	}

	@PostMapping("/admin")
	@ResponseStatus(HttpStatus.CREATED)
	public Map<String, UUID> create(@AuthenticationPrincipal UserDetails user,
			@RequestBody PublicHiringContactService.NewContact request) {
		admin.requireAdmin(email(user));
		return Map.of("id", contacts.create(request));
	}

	@GetMapping("/admin/reports")
	public List<PublicHiringContactService.Report> reports(@AuthenticationPrincipal UserDetails user) {
		admin.requireAdmin(email(user));
		return contacts.openReports();
	}

	@PostMapping("/admin/reports/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void resolve(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id,
			@RequestParam boolean remove) {
		admin.requireAdmin(email(user));
		contacts.resolve(id, remove);
	}

	private static String email(UserDetails user) {
		return user == null ? null : user.getUsername();
	}

	public record ReportRequest(String reason, String note) { }
}
