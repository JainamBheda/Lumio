package com.lumio.resume.api;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.jobs.api.JobCatalogService;
import com.lumio.jobs.api.JobPostingFacts;
import com.lumio.profile.api.CandidateProfileService;
import com.lumio.resume.domain.CvDocxWriter;
import com.lumio.resume.domain.CvLook;
import com.lumio.resume.domain.CvPdfWriter;
import com.lumio.resume.domain.CvTailor;
import com.lumio.resume.domain.ResumeExtractionSchema.ResumeReviewData;
import com.lumio.resume.domain.TailoredCv;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * A CV for one listing, built when it is asked for from the facts the candidate confirmed, and not stored. The file they
 * uploaded stays as it is.
 */
@Service
public class TailoredCvService {

	/** {@code cv} is null until the candidate has confirmed their CV details. */
	public record Preview(boolean confirmed, String jobTitle, String company, boolean skillsKnown, TailoredCv cv,
			List<TailoredCv.Section> sections) { }

	public enum Format {
		PDF("application/pdf"), DOCX("application/vnd.openxmlformats-officedocument.wordprocessingml.document");

		private final String mimeType;

		Format(String mimeType) {
			this.mimeType = mimeType;
		}
	}

	private record Tailored(JobPostingFacts.Posting posting, List<String> asked, TailoredCv cv) { }

	private final AccountIdentityService identity;
	private final CandidateProfileService profiles;
	private final JobCatalogService jobs;
	private final JobPostingFacts postings;
	private final ObjectMapper mapper;

	public TailoredCvService(AccountIdentityService identity, CandidateProfileService profiles, JobCatalogService jobs,
			JobPostingFacts postings, ObjectMapper mapper) {
		this.identity = identity;
		this.profiles = profiles;
		this.jobs = jobs;
		this.postings = postings;
		this.mapper = mapper;
	}

	@Transactional(readOnly = true)
	public Preview preview(String email, UUID jobId) {
		Tailored made = tailor(email, jobId);
		return new Preview(made.cv() != null, made.posting().title(), made.posting().company(), !made.asked().isEmpty(), made.cv(),
				made.cv() == null ? List.of() : made.cv().sections());
	}

	@Transactional(readOnly = true)
	public CvFileService.CvFile file(String email, UUID jobId, Format format) {
		Tailored made = tailor(email, jobId);
		if (made.cv() == null) throw notConfirmed();
		return print(made.cv(), CvLook.PLAIN, format, filename(format, made.cv().fullName(), made.posting().title(), made.posting().company()));
	}

	/** The whole confirmed CV in the candidate's own order, for no listing in particular, printed in the look they chose. */
	@Transactional(readOnly = true)
	public CvFileService.CvFile designed(String email, CvLook look, Format format) {
		TailoredCv cv = facts(email).map(data -> CvTailor.tailor(data, List.of())).orElseThrow(TailoredCvService::notConfirmed);
		return print(cv, look, format, filename(format, cv.fullName(), "CV"));
	}

	private static CvFileService.CvFile print(TailoredCv cv, CvLook look, Format format, String filename) {
		try {
			byte[] content = format == Format.PDF ? CvPdfWriter.write(cv, look) : CvDocxWriter.write(cv, look);
			return new CvFileService.CvFile(filename, format.mimeType, content);
		}
		catch (CvPdfWriter.UnprintableException letters) {
			throw new ApiException(409, ErrorCodes.CONFLICT, "Use the Word file",
					"Your CV has letters the PDF can't show. Download the Word file instead.");
		}
		catch (IOException failure) {
			throw new IllegalStateException("The CV could not be written.", failure);
		}
	}

	private static ApiException notConfirmed() {
		return new ApiException(409, ErrorCodes.CONFLICT, "CV not confirmed", "Review and confirm your CV details first.");
	}

	/** Whether there are confirmed facts to build a CV from. */
	@Transactional(readOnly = true)
	public boolean available(String email) {
		return facts(email).isPresent();
	}

	private Tailored tailor(String email, UUID jobId) {
		UUID owner = identity.requireUserId(email);
		// Also refuses a listing this candidate may not see.
		List<String> listed = jobs.skills(jobId, owner);
		JobPostingFacts.Posting posting = postings.posting(jobId).orElseThrow(() -> new ApiException(404,
				ErrorCodes.RESOURCE_NOT_FOUND, "Job not found", "The requested job is unavailable."));
		List<String> ranked = postings.skillsAsked(jobId);
		List<String> asked = ranked.isEmpty() ? listed : ranked;
		return new Tailored(posting, asked, facts(email).map(data -> CvTailor.tailor(data, asked)).orElse(null));
	}

	private Optional<ResumeReviewData> facts(String email) {
		JsonNode data = profiles.getVerifiedResumeFacts(email).path("data");
		return data.isMissingNode() || data.isEmpty() ? Optional.empty() : Optional.of(mapper.treeToValue(data, ResumeReviewData.class));
	}

	/** "Asha Rao - Java Developer - Acme.pdf", with only letters, digits and plain punctuation. */
	private static String filename(Format format, String... parts) {
		String name = Stream.of(parts)
				.filter(part -> part != null && !part.isBlank())
				.map(part -> part.replaceAll("[^\\p{L}\\p{M}\\p{N} .,&+()-]+", " ").replaceAll("\\s+", " ").strip())
				.filter(part -> !part.isEmpty()).map(part -> part.length() > 60 ? part.substring(0, 60).strip() : part)
				.collect(Collectors.joining(" - "));
		return (name.isEmpty() ? "CV" : name) + "." + format.name().toLowerCase(Locale.ROOT);
	}
}
