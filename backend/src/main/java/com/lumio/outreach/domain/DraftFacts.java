package com.lumio.outreach.domain;

import java.util.List;

/** Everything a draft may say about the candidate and the job. Nothing else is shared or accepted. */
public record DraftFacts(String candidateName, String degree, Integer graduationYear, List<String> skills,
		List<String> projects, String jobTitle, String company) { }
