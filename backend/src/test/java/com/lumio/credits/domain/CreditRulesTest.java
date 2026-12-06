package com.lumio.credits.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class CreditRulesTest {

	@Test
	void heldCreditsAreNotAvailable() {
		assertThat(CreditRules.available(15, 0)).isEqualTo(15);
		assertThat(CreditRules.available(3, 2)).isEqualTo(1);
		assertThat(CreditRules.canReserve(3, 2)).isTrue();
		assertThat(CreditRules.canReserve(3, 3)).isFalse();
		assertThat(CreditRules.canReserve(0, 0)).isFalse();
		assertThat(CreditRules.available(1, 4)).isZero();
	}

	@Test
	void keysTieOperationsToOneAccountOrReservation() {
		UUID user = UUID.randomUUID();
		UUID reservation = UUID.randomUUID();
		assertThat(CreditRules.freePlanGrantKey(user)).isEqualTo(CreditRules.freePlanGrantKey(user)).contains(user.toString());
		assertThat(CreditRules.spendKey(reservation)).isNotEqualTo(CreditRules.spendKey(UUID.randomUUID()));
	}

	@Test
	void rejectsMissingOrOversizedInput() {
		assertThatThrownBy(() -> CreditRules.requireKey(" ")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> CreditRules.requireKey("k".repeat(161))).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> CreditRules.requireReason(null)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> CreditRules.requireGrant(0)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> CreditRules.requireGrant(10_001)).isInstanceOf(IllegalArgumentException.class);
		assertThat(CreditRules.requireReason("  Outreach draft ")).isEqualTo("Outreach draft");
	}

	@Test
	void onlyHeldReservationsCanStillChange() {
		assertThat(ReservationStatus.RESERVED.settled()).isFalse();
		assertThat(ReservationStatus.COMMITTED.settled()).isTrue();
		assertThat(ReservationStatus.RELEASED.settled()).isTrue();
	}
}
