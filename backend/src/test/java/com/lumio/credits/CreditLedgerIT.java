package com.lumio.credits;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lumio.auth.api.AccountDataService;
import com.lumio.common.error.ApiException;
import com.lumio.credits.api.CreditService;
import com.lumio.credits.infrastructure.CreditLedgerRepository;

/** The ledger under real PostgreSQL locking: no double grants, no overdraft, no double charge. */
@SpringBootTest(properties = { "lumio.credits.free-plan-grant=3", "lumio.admin-emails=operator@example.com" })
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
class CreditLedgerIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@Autowired private CreditService credits;
	@Autowired private CreditLedgerRepository ledger;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private MockMvc mockMvc;
	@Autowired private AccountDataService accounts;

	private UUID owner;

	@BeforeEach
	void account() {
		owner = jdbc.queryForObject("INSERT INTO users (email) VALUES (?) RETURNING id", UUID.class,
				"credits-" + UUID.randomUUID() + "@example.com");
	}

	@Test
	void theFreePlanGrantIsAppliedOnceEvenWhenFirstReadsRace() throws Exception {
		List<CreditService.Balance> seen = parallel(10, i -> credits.balance(owner));
		assertThat(seen).allSatisfy(balance -> assertThat(balance.balance()).isEqualTo(3));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM credit_transactions WHERE user_id=? AND kind='GRANT'",
				Integer.class, owner)).isEqualTo(1);
		assertThat(ledger.ledgerSum(owner)).isEqualTo(3);
	}

	@Test
	void parallelReservationsNeverHoldMoreThanTheBalance() throws Exception {
		List<Object> outcomes = parallel(20, i -> {
			try {
				return credits.reserve(owner, UUID.randomUUID(), "Outreach draft", "test:" + i);
			}
			catch (ApiException refused) {
				return refused.code();
			}
		});
		assertThat(outcomes).filteredOn(CreditService.Reservation.class::isInstance).hasSize(3);
		assertThat(outcomes).filteredOn("INSUFFICIENT_CREDITS"::equals).hasSize(17);
		var balance = credits.balance(owner);
		assertThat(balance.balance()).isEqualTo(3);
		assertThat(balance.held()).isEqualTo(3);
		assertThat(balance.available()).isZero();
	}

	@Test
	void reusingAKeyReturnsTheSameHold() {
		var first = credits.reserve(owner, null, "Outreach draft", "draft:a");
		var again = credits.reserve(owner, null, "Outreach draft", "draft:a");
		assertThat(first.created()).isTrue();
		assertThat(again.created()).isFalse();
		assertThat(again.id()).isEqualTo(first.id());
		assertThat(credits.balance(owner).held()).isEqualTo(1);
	}

	@Test
	void committingSpendsExactlyOnceEvenWhenRetriedConcurrently() throws Exception {
		UUID draft = UUID.randomUUID();
		var hold = credits.reserve(owner, draft, "Outreach draft", "draft:" + draft);
		List<CreditService.Settlement> settlements = parallel(8, i -> credits.commit(hold.id()));
		assertThat(settlements).filteredOn(CreditService.Settlement::changed).hasSize(1);
		assertThat(settlements).allSatisfy(s -> assertThat(s.status()).isEqualTo(CreditService.SPENT));
		var balance = credits.balance(owner);
		assertThat(balance.balance()).isEqualTo(2);
		assertThat(balance.held()).isZero();
		assertThat(ledger.ledgerSum(owner)).isEqualTo(balance.balance());
		assertThat(jdbc.queryForObject("SELECT draft_id FROM credit_transactions WHERE user_id=? AND kind='SPEND'",
				UUID.class, owner)).isEqualTo(draft);
	}

	@Test
	void aReleasedHoldIsNeverChargedAndASpentOneIsNeverHandedBack() {
		var released = credits.reserve(owner, null, "Outreach draft", "draft:released");
		assertThat(credits.release(released.id(), "CONTACT_NOT_FOUND").changed()).isTrue();
		var lateCommit = credits.commit(released.id());
		assertThat(lateCommit.changed()).isFalse();
		assertThat(lateCommit.status()).isEqualTo(CreditService.RELEASED);

		var spent = credits.reserve(owner, null, "Outreach draft", "draft:spent");
		credits.commit(spent.id());
		var lateRelease = credits.release(spent.id(), "TIMEOUT");
		assertThat(lateRelease.changed()).isFalse();
		assertThat(lateRelease.status()).isEqualTo(CreditService.SPENT);

		assertThat(credits.balance(owner).balance()).isEqualTo(2);
		assertThat(ledger.ledgerSum(owner)).isEqualTo(2);
	}

	@Test
	void expiredHoldsAreHandedBackBySweep() {
		var hold = credits.reserve(owner, null, "Outreach draft", "draft:stale", Duration.ofSeconds(-1));
		var fresh = credits.reserve(owner, null, "Outreach draft", "draft:fresh");
		credits.releaseExpired();
		assertThat(ledger.findReservation(hold.id()).orElseThrow().releaseReason()).isEqualTo("EXPIRED");
		assertThat(ledger.findReservation(fresh.id()).orElseThrow().status().name()).isEqualTo("RESERVED");
		assertThat(credits.balance(owner).available()).isEqualTo(2);
		assertThat(credits.extend(fresh.id(), Duration.ofMinutes(5))).isTrue();
		assertThat(credits.extend(hold.id(), Duration.ofMinutes(5))).isFalse();
	}

	@Test
	void grantsAndTopUpsApplyOncePerKey() {
		credits.grant(owner, 5, "Support", "support:42");
		credits.grant(owner, 5, "Support", "support:42");
		credits.topUp(owner, 10, "pay_123");
		var balance = credits.topUp(owner, 10, "pay_123");
		assertThat(balance.balance()).isEqualTo(3 + 5 + 10);
		assertThat(ledger.ledgerSum(owner)).isEqualTo(balance.balance());
		assertThatThrownBy(() -> credits.grant(owner, 0, "Support", "support:0")).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void theAccountExportIncludesBalanceHistoryAndHolds() {
		String email = jdbc.queryForObject("SELECT email FROM users WHERE id=?", String.class, owner);
		var hold = credits.reserve(owner, null, "Outreach draft", "draft:export");
		credits.commit(hold.id());
		credits.reserve(owner, null, "Outreach draft", "draft:export-2");
		var export = accounts.export(email);
		assertThat(export.get("credits").get(0).get("balance").asInt()).isEqualTo(2);
		assertThat(export.get("creditHistory")).hasSize(2);
		assertThat(export.get("creditHolds")).hasSize(2);
		assertThat(export.get("creditHistory").toString()).doesNotContain("idempotency", "spend:");
	}

	@Test
	void deletingAnAccountRemovesItsCredits() {
		credits.reserve(owner, null, "Outreach draft", "draft:x");
		jdbc.update("DELETE FROM users WHERE id=?", owner);
		for (String table : List.of("credit_accounts", "credit_transactions", "credit_reservations")) {
			assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE user_id=?", Integer.class, owner))
					.as(table).isZero();
		}
	}

	@Test
	void theBalanceEndpointIsPrivateToTheSignedInAccount() throws Exception {
		String email = jdbc.queryForObject("SELECT email FROM users WHERE id=?", String.class, owner);
		mockMvc.perform(get("/api/v1/credits/me")).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/v1/credits/me").with(user(email)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.plan").value("FREE"))
				.andExpect(jsonPath("$.balance").value(3))
				.andExpect(jsonPath("$.available").value(3))
				.andExpect(jsonPath("$.recent[0].kind").value("GRANT"))
				.andExpect(jsonPath("$.recent[0].delta").value(3));
	}

	@Test
	void onlyAnAdministratorCanGrantCredits() throws Exception {
		String email = jdbc.queryForObject("SELECT email FROM users WHERE id=?", String.class, owner);
		String body = "{\"email\":\"" + email + "\",\"amount\":10,\"reason\":\"Beta tester\",\"reference\":\"t-1\"}";
		mockMvc.perform(post("/api/v1/admin/credits/grants").with(user(email)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());

		jdbc.update("INSERT INTO users (email, email_verified_at) VALUES ('operator@example.com', now()) ON CONFLICT DO NOTHING");
		for (int i = 0; i < 2; i++) {
			mockMvc.perform(post("/api/v1/admin/credits/grants").with(user("operator@example.com")).with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content(body))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.balance").value(13));
		}
		mockMvc.perform(post("/api/v1/admin/credits/grants").with(user("operator@example.com")).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body.replace(email, "nobody@example.com")))
				.andExpect(status().isNotFound());
	}

	@Test
	void aRefusedReservationExplainsWhyWithProblemJson() {
		credits.balance(owner);
		for (int i = 0; i < 3; i++) credits.reserve(owner, null, "Outreach draft", "fill:" + i);
		assertThatThrownBy(() -> credits.reserve(owner, null, "Outreach draft", "fill:4"))
				.isInstanceOfSatisfying(ApiException.class, refused -> {
					assertThat(refused.status()).isEqualTo(402);
					assertThat(refused.code()).isEqualTo("INSUFFICIENT_CREDITS");
				});
	}

	private interface Task<T> {
		T run(int index) throws Exception;
	}

	/** Starts every task at the same moment to make lock contention likely. */
	private static <T> List<T> parallel(int count, Task<T> task) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(count);
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<T>> futures = new ArrayList<>();
			for (int i = 0; i < count; i++) {
				int index = i;
				Callable<T> call = () -> {
					start.await();
					return task.run(index);
				};
				futures.add(pool.submit(call));
			}
			start.countDown();
			List<T> results = new ArrayList<>();
			for (Future<T> future : futures) results.add(future.get());
			return results;
		}
		finally {
			pool.shutdownNow();
		}
	}
}
