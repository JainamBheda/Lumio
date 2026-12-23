# Referral emails: how to write them, and the test set

Lumio writes a request a candidate can send to someone at an employer (`ReferralRequestWriter`, `ReferralTemplates`).
This page says what a good one contains, where that comes from, and how drafts are measured before a new prompt or
model is used.

## How to write one

1. **Name the exact role and employer.** "Any openings?" gives the reader nothing to act on.
2. **Say who you are in one sentence:** degree, college, year or current job.
3. **Ask plainly, near the top.** "Would you be open to referring me?"
4. **Give one or two pieces of evidence** that fit the listing: a result with its figure, and the skills asked for.
5. **Do the work for them.** Offer the CV and a few lines they can paste into a referral form.
6. **Make "no" easy.** A referral carries the employee's name, and some employers don't let staff refer strangers.
7. **Thank them and stop.** One follow-up after about a week, then no more.

Keep it to 90-150 words. Leave out:

- anything untrue or stretched, including a connection you don't have;
- pressure ("urgently", "any job", "waiting for your positive reply");
- flattery and stock phrases ("esteemed company", "passionate", "perfect fit");
- salary, Aadhaar, PAN or bank details. Never pay for a referral.

### Who to ask

Ask people who know your work first: a former mentor, teammate or senior. Career guides disagree with asking a complete
stranger for a referral in the first message, and suggest asking for advice instead. Lumio doesn't know whom the
candidate will write to, so its request never claims a connection and always offers a way out. It doesn't offer an
"ask for advice first" message yet.

### Example

> **Subject:** Referral request: Junior Backend Developer
>
> Hi [Name],
>
> I'm Asha Rao, a B.Tech graduate in Computer Science from Kaveri Institute of Technology. I'm applying for the Junior
> Backend Developer role at Northwind Labs, and I'm writing to ask whether you would be open to referring me.
>
> During my internship at Bluepeak Software I reduced API response time by 40% by adding Redis caching. I also built a
> campus placement portal used by 1,200 students. Most of my work is in Java and Spring Boot, which the listing asks for.
>
> I can send you my CV and a short summary to paste into a referral form. If you'd rather not refer me, that's
> completely fine, and thank you for reading this.
>
> Best regards,
> Asha Rao

There is one for each of the 28 fields in `referral-examples.json`.

### Sources

- [How to ask for a referral on LinkedIn](https://www.masaischool.com/resources/how-to-ask-for-a-referral-on-linkedin)
  (Masai School, for Indian freshers): the order of the parts, the way out, one follow-up, advice first with strangers.
- [Networking outreach templates](https://careerdesign.dartmouth.edu/resources/networking-outreach-templates-sample-questions/)
  (Dartmouth): name a shared contact only with their permission; follow up after 5 to 7 days.
- [Building AI Agents to Improve Job Referral Requests to Strangers](https://arxiv.org/abs/2601.10726) (Chu and Huang):
  54% of referral requests on Blind got no offer. Rewriting by a model raised the predicted success of weak requests
  and lowered it for strong ones, unless the model was shown good examples. Success there is predicted, not observed,
  and Blind is mostly experienced US tech staff.

The word limit and the list of phrases to avoid are Lumio's own choices, not findings from these sources.

## The test set

Everything is in `backend/src/test/resources/outreach-eval/`.

| File | What it holds |
|---|---|
| `jobs.jsonl` | 560 real postings, 20 in each of 28 fields: title, employer, skills, qualifications, duties, a summary |
| `referral-cases.json` | 64 cases: a made-up candidate for each field against two postings, and 8 edge cases |
| `referral-cases-2.json` | 40 more: a new candidate and posting for each field, and 12 with few or tricky details |
| `referral-examples.json` | 28 reference emails, and 19 faults that each make one of them wrong in one way |

Candidates, colleges and their employers are made up. The reference emails were written with an AI model for this set
and checked by the tests; **no recruiter or employee has rated them**.

`ReferralEvalTest` checks each draft twice: `Grounding` (nothing untrue) and `ReferralRubric` (role, employer, ask,
evidence if there is any, CV, way out, tone). It runs on templates and reference emails in every build, and checks that all 19 faults
are caught. To score the configured models on all 64 cases (this calls the provider and uses its quota):

```bash
./mvnw test -Dtest=ReferralEvalTest -Dlumio.eval=true
```

**Never use these cases or emails to train or prompt a model.** Training data has to be written separately, or the
score means nothing. `Grounding` can also miss two figures swapped within one sentence. The rubric can say a draft is sound, not that a person would say yes; that needs human ratings.

### Where the postings come from

[Multi-ATS Job Postings Snapshot (June 2026)](https://huggingface.co/datasets/NextGig-Rocks/global-job-postings-multi-ats)
by [NextGig](https://www.nextgig.rocks), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Changed by Lumio:
filtered, sorted into fields by title, shortened. `scripts/outreach-eval/build_jobs.py` rebuilds the file from the
snapshot. These are test data and must never be shown as listings.

Limits: summaries are model-written and may hold mistakes; fields are guessed from titles, so a few are misplaced; most
postings are from the US, as the snapshot has few junior roles in India.

Looked at and not used:

| Dataset | Why not |
|---|---|
| `stapply/job-postings` (Hugging Face, 8.7 million) | Full posting text, which belongs to the employers whatever the CC0 label says |
| `rsher60/resume-gen-benchmark` (Hugging Face, MIT) | Only 5 referral messages, from one experienced person |
| `weloSai/ColdEmailOutreach` (Hugging Face) | Sales emails; no licence |
| Naukri and LinkedIn job dumps (Kaggle) | Scraped from sites whose listings Lumio doesn't scrape |
| Blind referral requests (the paper above) | No public download found; they are people's own posts |

No public dataset of referral request emails was found on Hugging Face or Kaggle on 2026-12-22.

### What it showed first

- `Grounding` turned down true emails that said "we haven't worked together", "At Infosys I built" or listed a confirmed
  "Embedded C". Fixed, with tests in `GroundingTest`.
- **Open: `SkillCatalog` is mostly software skills.** It finds a skill in 235 of the 560 postings: nearly all in data,
  machine learning, cloud and security, and none of the 20 each in nursing, pharmacy, hospitality and banking. In the
  app, "which the listing asks for" can't be written for those fields. The cases supply matched skills from the
  snapshot instead, so scores there are better than the app would do today.
