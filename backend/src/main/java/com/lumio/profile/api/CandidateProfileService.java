package com.lumio.profile.api;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import tools.jackson.databind.JsonNode;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.events.CandidateFactsChanged;
import com.lumio.profile.api.CandidateProfileRequests.SaveProfileRequest;
import com.lumio.profile.api.CandidateProfileResponses.ProfileResponse;
import com.lumio.profile.domain.CandidateProfile;
import com.lumio.profile.infrastructure.CandidateProfileEntity;
import com.lumio.profile.infrastructure.CandidateProfileRepository;

/** Resolves ownership exclusively from the authenticated account. */
@Service
public class CandidateProfileService {
	private final AccountIdentityService accountIdentity;
	private final CandidateProfileRepository profiles;
	private final ApplicationEventPublisher events;

	public CandidateProfileService(AccountIdentityService accountIdentity, CandidateProfileRepository profiles,
			ApplicationEventPublisher events) {
		this.accountIdentity = accountIdentity;
		this.profiles = profiles;
		this.events = events;
	}

	@Transactional(readOnly = true)
	public ProfileResponse get(String authenticatedEmail) {
		UUID ownerId = accountIdentity.requireUserId(authenticatedEmail);
		return profiles.findById(ownerId).map(this::response).orElseGet(() -> response(new CandidateProfileEntity(ownerId)));
	}

	@Transactional
	public ProfileResponse save(String authenticatedEmail, SaveProfileRequest request) {
		UUID ownerId = accountIdentity.requireUserId(authenticatedEmail);
		CandidateProfileEntity profile = profiles.findById(ownerId).orElseGet(() -> new CandidateProfileEntity(ownerId));
		profile.update(clean(request.fullName()), request.graduationYear(), clean(request.degree()),
				clean(request.fieldOfStudy()), clean(request.institution()), clean(request.location()),
				array(request.targetRoles()), array(request.employmentTypes()), request.experienceBand(),
				array(request.preferredWorkModes()), request.savedStep());
		ProfileResponse saved = response(profiles.save(profile));
		events.publishEvent(new CandidateFactsChanged(ownerId));
		return saved;
	}

	/** Resume-module boundary used inside the resume confirmation transaction. */
	@Transactional
	public void confirmResumeFacts(UUID ownerId, JsonNode facts) {
		CandidateProfileEntity profile = profiles.findById(ownerId).orElseGet(() -> new CandidateProfileEntity(ownerId));
		profile.confirmResumeFacts(facts);
		profiles.save(profile);
		events.publishEvent(new CandidateFactsChanged(ownerId));
	}

	@Transactional(readOnly = true)
	public JsonNode getVerifiedResumeFacts(String authenticatedEmail) {
		UUID ownerId = accountIdentity.requireUserId(authenticatedEmail);
		return profiles.findById(ownerId).map(CandidateProfileEntity::verifiedResumeFacts)
				.orElseGet(() -> new tools.jackson.databind.json.JsonMapper().createObjectNode());
	}

	private ProfileResponse response(CandidateProfileEntity entity) {
		CandidateProfile profile = new CandidateProfile(entity.fullName(), entity.graduationYear(), entity.degree(),
				entity.fieldOfStudy(), entity.institution(), entity.location(), List.copyOf(Arrays.asList(entity.targetRoles())),
				List.copyOf(Arrays.asList(entity.employmentTypes())), entity.experienceBand(),
				List.copyOf(Arrays.asList(entity.preferredWorkModes())), entity.savedStep());
		return new ProfileResponse(profile.fullName(), profile.graduationYear(), profile.degree(), profile.fieldOfStudy(),
				profile.institution(), profile.location(), profile.targetRoles(), profile.employmentTypes(),
				profile.experienceBand(), profile.preferredWorkModes(), profile.savedStep(),
				profile.completenessPercent(), profile.complete());
	}

	private static String[] array(List<String> values) {
		return values == null ? new String[0] : values.stream().map(String::strip).toArray(String[]::new);
	}
	private static String clean(String value) { return value == null ? null : value.strip(); }
}
