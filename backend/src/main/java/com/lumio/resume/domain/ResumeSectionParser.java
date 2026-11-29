package com.lumio.resume.domain;

import java.util.List;

import com.lumio.resume.domain.ResumeExtractionSchema.FieldValue;
import com.lumio.resume.domain.ResumeExtractionSchema.SourceSection;

/** Small deterministic parser for one recognizable section or contact pattern. */
public interface ResumeSectionParser {
	SourceSection section();
	List<FieldValue> parse(List<String> lines);
}
