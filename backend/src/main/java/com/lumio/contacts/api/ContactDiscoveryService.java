package com.lumio.contacts.api;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.privacy.EmailHash;
import com.lumio.common.tasks.TaskQueue;
import com.lumio.company.api.CompanyDomainService;
import com.lumio.company.api.CompanyDomainService.CompanyDomain;
import com.lumio.company.api.PublicHiringContactService;
import com.lumio.contacts.domain.CompanyDomains;
import com.lumio.contacts.domain.ContactRanking;
import com.lumio.contacts.domain.ContactRanking.Flag;
import com.lumio.contacts.domain.ContactSource;
import com.lumio.contacts.domain.ContactType;
import com.lumio.contacts.domain.EmailFinder;
import com.lumio.contacts.domain.EmailRules;
import com.lumio.contacts.domain.FoundAddress;
import com.lumio.contacts.domain.JobPostContactExtractor;
import com.lumio.contacts.domain.MailDomainChecker;
import com.lumio.contacts.domain.SiteContactExtractor;
import com.lumio.contacts.domain.SiteReader;
import com.lumio.contacts.domain.SiteWalk;
import com.lumio.contacts.infrastructure.ContactStore;
import com.lumio.contacts.infrastructure.ContactStore.MailDomain;
import com.lumio.contacts.infrastructure.ContactStore.NewContact;
import com.lumio.contacts.infrastructure.ContactStore.SiteCheck;
import com.lumio.contacts.infrastructure.ContactStore.StoredContact;
import com.lumio.jobs.api.EmployerBoardPage;
import com.lumio.jobs.api.JobPostingFacts;
import com.lumio.jobs.api.JobPostingFacts.Posting;

import tools.jackson.databind.ObjectMapper;

/**
 * Finds a published hiring contact for a listing, in this order, stopping as soon as a good one is known:
 *
 * <ol>
 * <li>What is already stored for the employer, including contacts the Lumio team checked.</li>
 * <li>The listing's own text.</li>
 * <li>A few pages of the employer's own site, at most once every few weeks.</li>
 * <li>Checks on every new address: syntax, whether its domain receives mail, throwaway domains, and whether it is
 * on the employer's domain.</li>
 * <li>The best address: one this listing gives, then a checked or named hiring person, then a hiring inbox. With
 * none, the candidate is asked to add one.</li>
 * </ol>
 *
 * <p>Nothing is guessed: no address patterns, no mailbox probing, no people search. Addresses that opted out or were
 * removed are never stored or returned. Discovery for one employer runs one at a time, so two listings never read
 * the same site twice.
 */
@Service
public class ContactDiscoveryService {

	public static final String TASK = "CONTACT_DISCOVERY";
	private static final Duration MAIL_DOMAIN_FRESH = Duration.ofDays(7);
	private static final Duration FAILED_SITE_RETRY = Duration.ofDays(1);
	private static final Duration WEBSITE_RECHECK = Duration.ofDays(30);
	private static final int OTHERS_SHOWN = 5;
	private static final List<String> STEP_ORDER = List.of("DOMAIN", "CACHE", "JOB_POST", "COMPANY_SITE", "FINDER", "CHECKS",
			"CHOICE");

	/** ADMIN: the operator's trace; TASK: a draft or a queued search; PREFETCH: ahead of time for a candidate's best matches. */
	public enum Trigger {
		ADMIN, TASK, PREFETCH
	}

	public enum Outcome {
		/** A person, or an address the listing itself gives. */
		FOUND,
		/** Only a hiring or general inbox. */
		GENERIC,
		/** Nothing published: the candidate adds an address they found. */
		NEEDS_USER
	}

	/** One step of a run. Details hold counts, reasons and the employer's domain, never an address. */
	public record Step(String step, String status, int count, String detail, long ms) { }

	/**
	 * An address with where it came from. {@code badges}: {@code PUBLISHED_BY_EMPLOYER}, {@code CHECKED_BY_LUMIO},
	 * {@code GENERIC_INBOX}. {@code flags}: {@code DIFFERENT_DOMAIN}, {@code PERSONAL_MAILBOX}, {@code MAIL_UNCHECKED}.
	 * {@code confidence} is an estimate, never a promise the address works.
	 */
	public record ContactView(UUID id, String email, String name, String role, String type, String source,
			String sourceUrl, String evidence, double confidence, String verification, List<String> badges,
			List<String> flags, Instant checkedAt, boolean fromThisListing) { }

	public record Discovery(UUID runId, UUID jobId, UUID companyId, String company, String domain, String domainSource,
			Outcome outcome, ContactView best, List<ContactView> others, List<Step> steps, long durationMs) { }

	public record StepStats(String step, long ran, long found, long skipped, long blocked, long failed, double hitRate) { }

	public record Stats(int days, long runs, long found, long generic, long needsUser, long p50Ms, long p95Ms,
			List<StepStats> steps) { }

	private final ContactStore store;
	private final JobPostingFacts postings;
	private final CompanyDomainService domains;
	private final EmployerBoardPage boards;
	private final PublicHiringContactService operators;
	private final SiteReader site;
	private final MailDomainChecker mail;
	private final TaskQueue tasks;
	private final TransactionTemplate transactions;
	private final ObjectMapper mapper;
	private final int sitePages;
	private final Duration siteFresh;
	private final Duration siteEmpty;
	private final List<EmailFinder> finders;
	private final boolean finderEnabled;
	private final int finderMaxLeads;

	public ContactDiscoveryService(ContactStore store, JobPostingFacts postings, CompanyDomainService domains,
			EmployerBoardPage boards, PublicHiringContactService operators, SiteReader site, MailDomainChecker mail, TaskQueue tasks,
			PlatformTransactionManager transactionManager, ObjectMapper mapper,
			@Value("${lumio.contacts.site-pages:6}") int sitePages,
			@Value("${lumio.contacts.site-fresh-days:90}") int siteFreshDays,
			@Value("${lumio.contacts.site-empty-days:30}") int siteEmptyDays,
			org.springframework.beans.factory.ObjectProvider<EmailFinder> finders,
			@Value("${lumio.contacts.finder.enabled:false}") boolean finderEnabled,
			@Value("${lumio.contacts.finder.max-leads:5}") int finderMaxLeads) {
		this.finders = finders.orderedStream().toList();
		this.finderEnabled = finderEnabled;
		this.finderMaxLeads = Math.max(1, Math.min(10, finderMaxLeads));
		this.store = store;
		this.postings = postings;
		this.domains = domains;
		this.boards = boards;
		this.operators = operators;
		this.site = site;
		this.mail = mail;
		this.tasks = tasks;
		this.transactions = new TransactionTemplate(transactionManager);
		this.mapper = mapper;
		this.sitePages = Math.max(1, Math.min(10, sitePages));
		this.siteFresh = Duration.ofDays(Math.max(1, siteFreshDays));
		this.siteEmpty = Duration.ofDays(Math.max(1, siteEmptyDays));
	}

	/** Queues discovery for a listing; a listing already waiting is not queued twice. */
	public boolean enqueue(UUID jobId) {
		return tasks.enqueue(TASK, jobId.toString(), Map.of("job", jobId.toString()));
	}

	/**
	 * Runs discovery for a listing now. The site may be read during the call, so it can take several seconds.
	 *
	 * @throws ApiException 404 when the listing doesn't exist
	 */
	public Discovery discover(UUID jobId, Trigger trigger) {
		Posting posting = postings.posting(jobId)
				.orElseThrow(() -> new ApiException(404, ErrorCodes.NOT_FOUND, "Not found", "The listing is unavailable."));
		long started = System.nanoTime();
		return transactions.execute(status -> run(posting, trigger, started));
	}

	private Discovery run(Posting posting, Trigger trigger, long started) {
		UUID companyId = posting.companyId();
		store.lockCompany(companyId);
		List<Step> steps = new ArrayList<>();
		Checks checks = new Checks();

		// The employer's own domain, from what is already known about it.
		long at = System.nanoTime();
		CompanyDomain company = domains.get(companyId).orElseThrow();
		String domain = company.domain();
		String domainSource = company.source();
		if (!company.setByOperator()) {
			List<String> postedEmails = new ArrayList<>(store.publicPostingEmails(companyId));
			if (!posting.privateListing()) postedEmails.addAll(JobPostContactExtractor.addresses(posting.description()));
			var inferred = CompanyDomains.infer(company.name(), websiteOf(company, posting), postings.careersPages(companyId),
					postings.publicLinks(companyId), postedEmails, postings.linksInText(companyId));
			if (inferred.isPresent()) {
				domain = inferred.get().domain();
				domainSource = inferred.get().source().name();
				domains.learned(companyId, domain, domainSource);
			}
		}
		steps.add(step("DOMAIN", domain == null ? "NONE" : "FOUND", domain == null ? 0 : 1, domain == null
				? "Not known: no website on its job board or record, and no careers page, link or address on its own domain."
				: domain + " (" + domainSourceText(domainSource) + ").", at));

		// 1. What is already known, including contacts the Lumio team checked.
		at = System.nanoTime();
		int checked = mirrorOperatorContacts(companyId, domain, checks);
		long known = store.visible(companyId, posting.ownerUserId()).stream().filter(StoredContact::usable).count();
		Optional<SiteCheck> siteCheck = store.siteCheck(companyId);
		steps.add(step("CACHE", known > 0 ? "FOUND" : "NONE", (int) known, cacheDetail(known, checked, siteCheck), at));

		// 2. The listing's own text and apply link.
		at = System.nanoTime();
		List<FoundAddress> fromPost = new ArrayList<>(JobPostContactExtractor.extract(posting.description(), posting.sourceUrl()));
		applyLinkAddress(posting).filter(a -> fromPost.stream().noneMatch(f -> f.email().equals(a.email())))
				.ifPresent(fromPost::add);
		Set<String> keptFromPost = save(fromPost, ContactSource.JOB_POSTING, posting, domain, checks);
		store.keepOnlyPosting(posting.jobId(), keptFromPost);
		steps.add(step("JOB_POST", keptFromPost.isEmpty() ? "NONE" : "FOUND", keptFromPost.size(),
				postDetail(fromPost, keptFromPost.size()), at));

		// 3. The employer's own site, unless a good contact is known or it was read recently.
		at = System.nanoTime();
		List<StoredContact> ranked = rank(store.visible(companyId, posting.ownerUserId()), posting.jobId());
		ContactRanking.Candidate leading = ranked.isEmpty() ? null : candidate(ranked.get(0), posting.jobId());
		if (ContactRanking.enough(leading)) {
			steps.add(step("COMPANY_SITE", "SKIPPED", 0, "A hiring contact is already known, so the site wasn't read.", at));
		}
		else if (domain == null) {
			steps.add(step("COMPANY_SITE", "SKIPPED", 0, "The employer's domain isn't known.", at));
		}
		else if (recentlyRead(siteCheck, domain)) {
			SiteCheck last = siteCheck.orElseThrow();
			long days = Duration.between(last.checkedAt(), Instant.now()).toDays();
			steps.add(step("COMPANY_SITE", "SKIPPED", 0, "Read " + (days == 0 ? "today" : days + (days == 1 ? " day" : " days")
					+ " ago") + " (" + last.outcome().toLowerCase(Locale.ROOT) + "); not read again yet.", at));
		}
		else {
			SiteWalk.Outcome walk = SiteWalk.walk(domain, site, sitePages);
			int kept = 0;
			if (walk.status() == SiteWalk.Status.FOUND || walk.status() == SiteWalk.Status.NONE) {
				Set<String> keptFromSite = save(walk.addresses(), ContactSource.COMPANY_SITE, posting, domain, checks);
				store.keepOnlySite(companyId, keptFromSite);
				kept = keptFromSite.size();
			}
			String outcome = kept > 0 ? "FOUND" : walk.status() == SiteWalk.Status.FOUND ? "NONE" : walk.status().name();
			store.saveSiteCheck(companyId, domain, outcome, walk.pagesRead());
			steps.add(step("COMPANY_SITE", outcome, kept, walk.detail(), at));
		}

		// 4. An address finder provider, when one is enabled: only addresses the employer's own page shows are kept.
		at = System.nanoTime();
		ranked = rank(store.visible(companyId, posting.ownerUserId()), posting.jobId());
		leading = ranked.isEmpty() ? null : candidate(ranked.get(0), posting.jobId());
		steps.add(finder(posting, company.name(), domain, leading, checks, at));

		// 5. Checks made while saving.
		steps.add(new Step("CHECKS", "DONE", checks.lookedUp, checks.detail(), checks.nanos / 1_000_000));

		// 6. The suggestion.
		at = System.nanoTime();
		ranked = rank(store.visible(companyId, posting.ownerUserId()), posting.jobId());
		StoredContact best = ranked.isEmpty() ? null : ranked.get(0);
		Outcome outcome = best == null ? Outcome.NEEDS_USER
				: ContactRanking.genericOnly(candidate(best, posting.jobId())) ? Outcome.GENERIC : Outcome.FOUND;
		steps.add(step("CHOICE", outcome.name(), ranked.size(), choiceDetail(best, posting.jobId()), at));

		long duration = (System.nanoTime() - started) / 1_000_000;
		UUID runId = store.saveRun(companyId, posting.jobId(), trigger.name(), outcome.name(), best == null ? null : best.id(),
				mapper.writeValueAsString(steps), duration);
		return new Discovery(runId, posting.jobId(), companyId, company.name(), domain, domainSource, outcome,
				best == null ? null : view(best, posting.jobId()),
				ranked.stream().skip(1).limit(OTHERS_SHOWN).map(contact -> view(contact, posting.jobId())).toList(), steps,
				duration);
	}

	/**
	 * The employer's website: the one on its record, or the one its own job board page links to, read at most every
	 * {@link #WEBSITE_RECHECK} and then kept on the record.
	 */
	private String websiteOf(CompanyDomain company, Posting posting) {
		if (company.website() != null && !company.website().isBlank() || posting.privateListing()) return company.website();
		Optional<Instant> checked = domains.websiteCheckedAt(company.companyId());
		if (checked.isPresent() && checked.get().isAfter(Instant.now().minus(WEBSITE_RECHECK))) return null;
		String website = boards.website(company.companyId())
				.filter(link -> CompanyDomains.infer(company.name(), link, List.of(), List.of(), List.of()).isPresent()).orElse(null);
		domains.websiteChecked(company.companyId(), website);
		return website;
	}

	/** Hit rates per step and run timing over the last {@code days} days. */
	public Stats stats(int days) {
		int window = Math.max(1, Math.min(365, days));
		Instant since = Instant.now().minus(Duration.ofDays(window));
		Map<String, Object> totals = store.runTotals(since);
		Map<String, Map<String, Long>> byStep = new HashMap<>();
		store.stepCounts(since).forEach(count -> byStep.computeIfAbsent(count.step(), k -> new HashMap<>())
				.merge(count.status(), count.runs(), Long::sum));
		List<StepStats> steps = new ArrayList<>();
		for (String step : STEP_ORDER) {
			Map<String, Long> counts = byStep.getOrDefault(step, Map.of());
			long total = counts.values().stream().mapToLong(Long::longValue).sum();
			long skipped = counts.getOrDefault("SKIPPED", 0L);
			long found = counts.getOrDefault("FOUND", 0L) + counts.getOrDefault("GENERIC", 0L)
					+ ("CHECKS".equals(step) ? counts.getOrDefault("DONE", 0L) : 0L);
			long ran = total - skipped;
			steps.add(new StepStats(step, ran, found, skipped, counts.getOrDefault("BLOCKED", 0L),
					counts.getOrDefault("FAILED", 0L), ran == 0 ? 0 : Math.round(found * 1000.0 / ran) / 1000.0));
		}
		return new Stats(window, number(totals.get("runs")), number(totals.get("found")), number(totals.get("generic")),
				number(totals.get("needs_user")), number(totals.get("p50")), number(totals.get("p95")), steps);
	}

	/** Public listings of employers whose name contains the text, for the admin contact finder. */
	public List<JobPostingFacts.Brief> listings(String company) {
		if (company == null || company.strip().length() < 2 || company.length() > 200) {
			throw new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid company", "Enter at least two characters.");
		}
		return postings.publicListings(company, 20);
	}

	/** Sets or clears (null) the employer's domain as an operator. */
	public CompanyDomain setDomain(UUID companyId, String value) {
		String domain = null;
		if (value != null) {
			domain = CompanyDomains.parse(value).orElseThrow(() -> new ApiException(400, ErrorCodes.VALIDATION_FAILED,
					"Invalid domain", "Enter the employer's own domain, such as acme.com. Job boards and mail providers aren't accepted."));
		}
		domains.setByOperator(companyId, domain);
		return domains.get(companyId).orElseThrow();
	}

	/**
	 * Asks the first enabled provider with quota left for the employer's addresses, then keeps only those Lumio finds
	 * itself on the page the provider names, on the employer's own domain. The trace names the provider and counts;
	 * it never holds an address.
	 */
	private Step finder(Posting posting, String companyName, String domain, ContactRanking.Candidate leading, Checks checks,
			long at) {
		if (!finderEnabled || finders.isEmpty()) return step("FINDER", "SKIPPED", 0, "No address finder provider is enabled.", at);
		if (ContactRanking.enough(leading)) return step("FINDER", "SKIPPED", 0, "A hiring contact is already known.", at);
		if (domain == null) return step("FINDER", "SKIPPED", 0, "The employer's domain isn't known.", at);
		if (posting.privateListing()) return step("FINDER", "SKIPPED", 0, "Not used for privately saved listings.", at);
		Optional<Instant> asked = store.finderCheckedAt(posting.companyId());
		if (asked.isPresent() && asked.get().isAfter(Instant.now().minus(siteEmpty))) {
			long days = Duration.between(asked.get(), Instant.now()).toDays();
			return step("FINDER", "SKIPPED", 0, "Asked " + (days == 0 ? "today" : days + (days == 1 ? " day" : " days") + " ago")
					+ "; not asked again yet.", at);
		}
		List<String> notes = new ArrayList<>();
		for (EmailFinder provider : finders) {
			if (!store.useFinderCall(provider.name(), provider.monthlyQuota())) {
				notes.add(provider.name() + ": monthly quota used");
				continue;
			}
			List<EmailFinder.Lead> leads;
			try {
				leads = provider.find(domain, companyName);
			}
			catch (RuntimeException exception) {
				store.saveFinderCheck(posting.companyId(), provider.name(), "FAILED");
				notes.add(provider.name() + ": no answer (" + exception.getClass().getSimpleName() + ")");
				continue;
			}
			FinderCheck check = confirm(leads == null ? List.of() : leads, domain, provider.name());
			Set<String> kept = save(check.confirmed(), ContactSource.COMPANY_SITE, posting, domain, checks);
			store.saveFinderCheck(posting.companyId(), provider.name(), kept.isEmpty() ? "NONE" : "FOUND");
			String detail = provider.name() + ": " + check.suggested() + " suggested, " + kept.size()
					+ " shown on the employer's own pages and kept" + check.rejections()
					+ (notes.isEmpty() ? "" : "; " + String.join("; ", notes)) + ".";
			return step("FINDER", kept.isEmpty() ? "NONE" : "FOUND", kept.size(), detail, at);
		}
		return step("FINDER", "SKIPPED", 0, String.join("; ", notes) + ".", at);
	}

	/** What a provider suggested and what survived Lumio reading the named pages itself. */
	private record FinderCheck(int suggested, List<FoundAddress> confirmed, int offSite, int unreadable, int notShown,
			int invalid) {

		String rejections() {
			List<String> parts = new ArrayList<>();
			if (offSite > 0) parts.add(offSite + " without a page on the employer's own site");
			if (unreadable > 0) parts.add(unreadable + " on a page Lumio couldn't read");
			if (notShown > 0) parts.add(notShown + " not shown on the named page");
			if (invalid > 0) parts.add(invalid + " not a usable address");
			return parts.isEmpty() ? "" : "; left out: " + String.join(", ", parts);
		}
	}

	private FinderCheck confirm(List<EmailFinder.Lead> leads, String domain, String providerName) {
		Map<String, FoundAddress> confirmed = new LinkedHashMap<>();
		Map<String, SiteReader.Page> pages = new HashMap<>();
		int offSite = 0;
		int unreadable = 0;
		int notShown = 0;
		int invalid = 0;
		for (EmailFinder.Lead lead : leads.stream().limit(finderMaxLeads).toList()) {
			Optional<String> email = EmailRules.normalize(lead.email());
			if (email.isEmpty()) {
				invalid++;
				continue;
			}
			java.net.URI uri;
			try {
				uri = java.net.URI.create(lead.sourceUrl() == null ? "" : lead.sourceUrl().strip());
			}
			catch (IllegalArgumentException exception) {
				offSite++;
				continue;
			}
			String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
			if (!List.of("http", "https").contains(scheme) || !CompanyDomains.sameSite(uri.getHost(), domain)) {
				offSite++;
				continue;
			}
			SiteReader.Page page = pages.computeIfAbsent(uri.toString(), key -> site.read(uri));
			if (!page.ok() || !CompanyDomains.sameSite(page.uri().getHost(), domain)) {
				unreadable++;
				continue;
			}
			Optional<FoundAddress> shown = SiteContactExtractor.extract(page.html(), page.uri()).addresses().stream()
					.filter(address -> address.email().equals(email.get())).findFirst();
			if (shown.isEmpty()) {
				notShown++;
				continue;
			}
			// What the page shows is kept, never the provider's name or role for the address.
			FoundAddress found = shown.get();
			String evidence = clip("Suggested by " + providerName + "; shown on this page"
					+ (found.evidence() == null || found.evidence().isBlank() ? "." : ": " + found.evidence()), 300);
			confirmed.putIfAbsent(email.get(), new FoundAddress(found.email(), found.name(), found.role(), found.type(),
					evidence, found.sourceUrl(), found.how()));
		}
		return new FinderCheck(Math.min(leads.size(), finderMaxLeads), List.copyOf(confirmed.values()), offSite, unreadable,
				notShown, invalid);
	}

	private int mirrorOperatorContacts(UUID companyId, String domain, Checks checks) {
		List<UUID> mirrored = new ArrayList<>();
		for (PublicHiringContactService.Contact record : operators.withEmail(companyId)) {
			Optional<String> email = EmailRules.normalize(record.publicEmail());
			if (email.isEmpty()) continue;
			MailDomain mailDomain = mailDomain(EmailRules.domain(email.get()), checks);
			if (mailDomain.disposable() || Boolean.FALSE.equals(mailDomain.acceptsMail())) continue;
			ContactType type = operatorType(email.get(), record.role());
			double confidence = Math.max(0, Math.min(1, record.confidence()));
			store.upsert(new NewContact(companyId, null, null, record.id(), email.get(), EmailHash.of(email.get()),
					clip(record.displayName(), 160), clip(record.role(), 160), type, ContactSource.OPERATOR, record.sourceUrl(),
					clip(record.evidenceNote(), 300), confidence, "OPERATOR_CHECKED",
					flags(EmailRules.domain(email.get()), domain, mailDomain.acceptsMail())));
			mirrored.add(record.id());
		}
		store.keepOnlyOperator(companyId, mirrored);
		return mirrored.size();
	}

	/** Saves addresses, leaving out suppressed ones, throwaway domains and domains that receive no mail. */
	private Set<String> save(List<FoundAddress> found, ContactSource source, Posting posting, String domain, Checks checks) {
		long at = System.nanoTime();
		Map<String, FoundAddress> byHash = new LinkedHashMap<>();
		found.forEach(address -> byHash.putIfAbsent(EmailHash.of(address.email()), address));
		Set<String> suppressed = store.suppressedAmong(byHash.keySet());
		Set<String> kept = new LinkedHashSet<>();
		for (var entry : byHash.entrySet()) {
			FoundAddress address = entry.getValue();
			if (suppressed.contains(entry.getKey())) {
				checks.suppressed++;
				continue;
			}
			MailDomain mailDomain = mailDomain(address.domain(), checks);
			if (mailDomain.disposable()) {
				checks.disposable++;
				continue;
			}
			if (Boolean.FALSE.equals(mailDomain.acceptsMail())) {
				checks.noMail++;
				continue;
			}
			Set<Flag> flags = flags(address.domain(), domain, mailDomain.acceptsMail());
			double confidence = ContactRanking.confidence(source, address.type(), address.named(), flags);
			boolean fromPost = source == ContactSource.JOB_POSTING;
			store.upsert(new NewContact(posting.companyId(), fromPost ? posting.ownerUserId() : null,
					fromPost ? posting.jobId() : null, null, address.email(), entry.getKey(), clip(address.name(), 160),
					clip(address.role(), 160), address.type(), source, address.sourceUrl(), address.evidence(), confidence,
					"PUBLISHED", flags));
			kept.add(entry.getKey());
		}
		checks.nanos += System.nanoTime() - at;
		return kept;
	}

	private MailDomain mailDomain(String domain, Checks checks) {
		MailDomain known = checks.domains.get(domain);
		if (known != null) return known;
		MailDomain result = store.mailDomain(domain, MAIL_DOMAIN_FRESH).orElseGet(() -> {
			boolean disposable = EmailRules.disposable(domain);
			Boolean accepts = disposable ? null : mail.acceptsMail(domain);
			store.saveMailDomain(domain, accepts, disposable);
			checks.lookedUp++;
			return new MailDomain(accepts, disposable, Instant.now());
		});
		checks.domains.put(domain, result);
		if (Boolean.TRUE.equals(result.acceptsMail())) checks.accepting.add(domain);
		if (result.acceptsMail() == null && !result.disposable()) checks.unknown.add(domain);
		return result;
	}

	private static Set<Flag> flags(String addressDomain, String companyDomain, Boolean acceptsMail) {
		Set<Flag> flags = EnumSet.noneOf(Flag.class);
		if (EmailRules.freeMail(addressDomain)) flags.add(Flag.PERSONAL_MAILBOX);
		else if (companyDomain != null && !CompanyDomains.sameSite(addressDomain, companyDomain)) flags.add(Flag.DIFFERENT_DOMAIN);
		if (acceptsMail == null) flags.add(Flag.MAIL_UNCHECKED);
		return flags;
	}

	private boolean recentlyRead(Optional<SiteCheck> check, String domain) {
		if (check.isEmpty() || !check.get().domain().equals(domain)) return false;
		Duration wait = switch (check.get().outcome()) {
			case "FOUND" -> siteFresh;
			case "FAILED" -> FAILED_SITE_RETRY;
			default -> siteEmpty;
		};
		return check.get().checkedAt().plus(wait).isAfter(Instant.now());
	}

	/** One row per address, best reading first, best address first. */
	private static List<StoredContact> rank(List<StoredContact> contacts, UUID jobId) {
		Comparator<StoredContact> order = Comparator.comparing(contact -> candidate(contact, jobId), ContactRanking.BEST_FIRST);
		Map<String, StoredContact> best = new LinkedHashMap<>();
		contacts.stream().filter(StoredContact::usable).sorted(order).forEach(contact -> best.putIfAbsent(contact.emailHash(), contact));
		return List.copyOf(best.values());
	}

	private static ContactRanking.Candidate candidate(StoredContact contact, UUID jobId) {
		return new ContactRanking.Candidate(contact.email(), contact.type(), contact.source(),
				contact.source() == ContactSource.JOB_POSTING && jobId.equals(contact.jobId()), contact.name() != null,
				contact.confidence());
	}

	private static ContactView view(StoredContact contact, UUID jobId) {
		List<String> badges = new ArrayList<>();
		badges.add(contact.source() == ContactSource.OPERATOR ? "CHECKED_BY_LUMIO" : "PUBLISHED_BY_EMPLOYER");
		if (contact.type().inbox()) badges.add("GENERIC_INBOX");
		return new ContactView(contact.id(), contact.email(), contact.name(), contact.role(), contact.type().name(),
				contact.source().name(), contact.sourceUrl(), contact.evidence(), contact.confidence(), contact.verification(),
				badges, contact.flags(), contact.checkedAt(),
				contact.source() == ContactSource.JOB_POSTING && jobId.equals(contact.jobId()));
	}

	private static Optional<FoundAddress> applyLinkAddress(Posting posting) {
		String apply = posting.applyUrl() == null ? "" : posting.applyUrl().strip();
		if (!apply.toLowerCase(Locale.ROOT).startsWith("mailto:")) return Optional.empty();
		String raw = java.net.URLDecoder.decode(apply.substring(7).split("[?]")[0], java.nio.charset.StandardCharsets.UTF_8);
		return EmailRules.normalize(raw).flatMap(email -> {
			ContactType type = switch (EmailRules.mailbox(email)) {
				case EXCLUDED -> null;
				case HIRING -> ContactType.GENERIC_INBOX;
				case GENERAL -> ContactType.GENERAL_INBOX;
				case PERSONAL -> ContactType.RECRUITER;
			};
			return type == null ? Optional.empty() : Optional.of(new FoundAddress(email, null, null, type,
					"The listing's apply link is this address.", posting.sourceUrl(), FoundAddress.How.MAILTO));
		});
	}

	private static ContactType operatorType(String email, String role) {
		return switch (EmailRules.mailbox(email)) {
			case HIRING -> ContactType.GENERIC_INBOX;
			case GENERAL -> ContactType.GENERAL_INBOX;
			default -> role != null && role.matches("(?i).*(manager|lead|head|founder|director).*")
					&& !role.matches("(?i).*(recruit|talent|\\bhr\\b|people).*") ? ContactType.HIRING_MANAGER : ContactType.RECRUITER;
		};
	}

	private static Step step(String name, String status, int count, String detail, long startedNanos) {
		return new Step(name, status, count, detail, (System.nanoTime() - startedNanos) / 1_000_000);
	}

	private static String domainSourceText(String source) {
		return switch (source == null ? "" : source) {
			case "OPERATOR" -> "set by an operator";
			case "WEBSITE" -> "the website on the employer's job board or record";
			case "CAREERS_PAGE" -> "its careers page source";
			case "APPLY_URL" -> "its apply links";
			case "POSTING_EMAIL" -> "addresses its listings give";
			case "POSTING_LINK" -> "links in its listings";
			default -> "stored earlier";
		};
	}

	private static String cacheDetail(long known, int checked, Optional<SiteCheck> siteCheck) {
		String stored = known == 0 ? "Nothing stored for this employer yet"
				: known + (known == 1 ? " stored address" : " stored addresses")
						+ (checked > 0 ? ", " + checked + " checked by the Lumio team" : "");
		String site = siteCheck.map(check -> "; site last read " + Duration.between(check.checkedAt(), Instant.now()).toDays()
				+ " days ago").orElse("; site never read");
		return stored + site + ".";
	}

	private static String postDetail(List<FoundAddress> found, int kept) {
		if (found.isEmpty()) return "The listing gives no address.";
		StringBuilder detail = new StringBuilder("Found ").append(found.size()).append(": ");
		detail.append(String.join(", ", found.stream().map(address -> (address.named() ? "named " : "")
				+ typeText(address.type()) + (address.how() == FoundAddress.How.SPELLED_OUT ? " (spelled out)" : "")).toList()));
		if (kept < found.size()) detail.append("; ").append(found.size() - kept).append(" left out by the checks");
		return detail.append('.').toString();
	}

	private static String choiceDetail(StoredContact best, UUID jobId) {
		if (best == null) return "No published address. The candidate can add one they found themselves.";
		String where = switch (best.source()) {
			case JOB_POSTING -> jobId.equals(best.jobId()) ? "from this listing" : "from another of the employer's listings";
			case COMPANY_SITE -> "from the employer's site";
			case OPERATOR -> "checked by the Lumio team";
		};
		String type = typeText(best.type());
		return Character.toUpperCase(type.charAt(0)) + type.substring(1) + (best.name() != null ? ", named, " : " ") + where
				+ ", confidence " + Math.round(best.confidence() * 100) + "%.";
	}

	private static String typeText(ContactType type) {
		return switch (type) {
			case RECRUITER -> "recruiter";
			case HIRING_MANAGER -> "hiring manager";
			case EMPLOYEE -> "person at the employer";
			case GENERIC_INBOX -> "hiring inbox";
			case GENERAL_INBOX -> "general inbox";
		};
	}

	private static String clip(String value, int max) {
		if (value == null || value.isBlank()) return null;
		String clean = value.strip();
		return clean.length() <= max ? clean : clean.substring(0, max);
	}

	private static long number(Object value) {
		return value instanceof Number number ? Math.round(number.doubleValue()) : 0;
	}

	/** What the checks did during one run, for its trace. */
	private static final class Checks {
		private final Map<String, MailDomain> domains = new HashMap<>();
		private final Set<String> accepting = new LinkedHashSet<>();
		private final Set<String> unknown = new LinkedHashSet<>();
		private int lookedUp;
		private int suppressed;
		private int disposable;
		private int noMail;
		private long nanos;

		String detail() {
			if (domains.isEmpty()) return "No new addresses to check.";
			StringBuilder detail = new StringBuilder().append(domains.size()).append(domains.size() == 1 ? " mail domain" : " mail domains")
					.append(" checked (").append(lookedUp).append(" looked up now): ").append(accepting.size()).append(" receive mail");
			if (!unknown.isEmpty()) detail.append(", ").append(unknown.size()).append(" couldn't be checked");
			if (noMail > 0) detail.append("; ").append(noMail).append(noMail == 1 ? " address" : " addresses").append(" on a domain with no mail server left out");
			if (disposable > 0) detail.append("; ").append(disposable).append(" throwaway left out");
			if (suppressed > 0) detail.append("; ").append(suppressed).append(" opted out and left out");
			return detail.append('.').toString();
		}
	}
}
