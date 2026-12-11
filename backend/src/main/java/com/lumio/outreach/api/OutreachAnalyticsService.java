package com.lumio.outreach.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.outreach.infrastructure.DraftStore;
import com.lumio.outreach.infrastructure.OutreachOperationsStore;
import com.lumio.outreach.infrastructure.OutreachOperationsStore.CodeCount;

/** Draft totals for the candidate's own workspace figures, and drafting and sending figures for operators. */
@Service
public class OutreachAnalyticsService {

	/** Feature name AI calls for styled emails are recorded under. */
	public static final String DRAFT_FEATURE = StyledDraftWriter.FEATURE;

	private final DraftStore drafts;
	private final OutreachOperationsStore operations;

	public OutreachAnalyticsService(DraftStore drafts, OutreachOperationsStore operations) {
		this.drafts = drafts;
		this.operations = operations;
	}

	public record Problem(String code, long count) { }

	/**
	 * Since a point in time: styled drafts by status, ready drafts by how they were written, request-to-ready times,
	 * draft problems, sends by status and their last errors; and the send queues paused now.
	 */
	public record Operations(Map<String, Long> drafts, Map<String, Long> readyBy, long timedDrafts, long readyP50Ms,
			long readyP95Ms, List<Problem> draftProblems, Map<String, Long> sends, List<Problem> sendErrors,
			List<Problem> pausedQueues) { }

	@Transactional(readOnly = true)
	public long count(UUID user) {
		return drafts.count(user);
	}

	@Transactional(readOnly = true)
	public Operations operations(Instant since) {
		var timing = operations.readyTiming(since);
		return new Operations(operations.draftsByStatus(since), operations.readyByGenerator(since), timing.drafts(),
				timing.p50Ms(), timing.p95Ms(), problems(operations.draftProblems(since)), operations.sendsByStatus(since),
				problems(operations.sendErrors(since)), problems(operations.pausedQueues()));
	}

	private static List<Problem> problems(List<CodeCount> counts) {
		return counts.stream().map(count -> new Problem(count.code(), count.count())).toList();
	}
}
