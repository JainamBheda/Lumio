package com.lumio.outreach.domain;

import static com.lumio.outreach.domain.DraftStatus.CLOSED;
import static com.lumio.outreach.domain.DraftStatus.DRAFTING;
import static com.lumio.outreach.domain.DraftStatus.FAILED;
import static com.lumio.outreach.domain.DraftStatus.FINDING_CONTACT;
import static com.lumio.outreach.domain.DraftStatus.NEEDS_USER;
import static com.lumio.outreach.domain.DraftStatus.QUEUED;
import static com.lumio.outreach.domain.DraftStatus.READY;
import static com.lumio.outreach.domain.DraftStatus.SENDING;
import static com.lumio.outreach.domain.DraftStatus.SENT;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.EnumSet;

import org.junit.jupiter.api.Test;

class DraftLifecycleTest {

	@Test
	void backgroundWorkMovesForwardOnly() {
		assertThat(QUEUED.canMoveTo(FINDING_CONTACT)).isTrue();
		assertThat(FINDING_CONTACT.canMoveTo(DRAFTING)).isTrue();
		assertThat(DRAFTING.canMoveTo(READY)).isTrue();
		assertThat(DRAFTING.canMoveTo(NEEDS_USER)).isTrue();
		assertThat(DRAFTING.canMoveTo(QUEUED)).isFalse();
		assertThat(READY.canMoveTo(DRAFTING)).isFalse();
		for (DraftStatus status : EnumSet.of(QUEUED, FINDING_CONTACT, DRAFTING)) {
			assertThat(status.canMoveTo(FAILED)).as(status.name()).isTrue();
			assertThat(status.inProgress()).isTrue();
			assertThat(status.editable()).isFalse();
		}
	}

	@Test
	void onlyAReadyOrSendingDraftCanBecomeSentAndSentOrClosedIsFinal() {
		assertThat(Arrays.stream(DraftStatus.values()).filter(status -> status.canMoveTo(SENT)))
				.containsExactlyInAnyOrder(READY, SENDING);
		assertThat(Arrays.stream(DraftStatus.values()).filter(status -> status.canMoveTo(CLOSED)))
				.containsExactlyInAnyOrder(READY, NEEDS_USER, FAILED);
		for (DraftStatus next : DraftStatus.values()) {
			assertThat(SENT.canMoveTo(next)).isFalse();
			assertThat(CLOSED.canMoveTo(next)).isFalse();
		}
	}

	@Test
	void aReadyDraftWaitsForAnAddressAgainWhenItsAddressOptsOut() {
		assertThat(READY.canMoveTo(NEEDS_USER)).isTrue();
		assertThat(NEEDS_USER.canMoveTo(READY)).isTrue();
		assertThat(FAILED.canMoveTo(QUEUED)).isTrue();
		assertThat(READY.editable()).isTrue();
		assertThat(NEEDS_USER.editable()).isTrue();
		assertThat(FAILED.editable()).isFalse();
	}

	@Test
	void onlyAReadyDraftEntersTheSendQueueAndLeavesItSentOrBackToReady() {
		assertThat(Arrays.stream(DraftStatus.values()).filter(status -> status.canMoveTo(SENDING))).containsExactly(READY);
		assertThat(SENDING.canMoveTo(SENT)).isTrue();
		assertThat(SENDING.canMoveTo(READY)).isTrue();
		assertThat(SENDING.canMoveTo(NEEDS_USER)).isTrue();
		assertThat(SENDING.canMoveTo(CLOSED)).isFalse();
		assertThat(SENDING.editable()).isFalse();
		assertThat(SENDING.inProgress()).as("no credit is held while sending").isFalse();
	}

	@Test
	void everyStatusHasOneFilter() {
		assertThat(Arrays.stream(DraftStatus.values()).map(DraftStatus::group).distinct())
				.containsExactlyInAnyOrder("IN_PROGRESS", "READY", "NEEDS_YOU", "SENT", "CLOSED");
		assertThat(FAILED.group()).isEqualTo("NEEDS_YOU");
		assertThat(SENDING.group()).isEqualTo("IN_PROGRESS");
		assertThat(SENT.group()).isEqualTo("SENT");
	}
}
