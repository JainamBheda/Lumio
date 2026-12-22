"""Builds the job bank of the referral email test set from an openly licensed snapshot.

    pip install pyarrow
    curl -L -o nextgig.parquet https://huggingface.co/datasets/NextGig-Rocks/global-job-postings-multi-ats/resolve/main/nextgig_jobs_2026-06.parquet
    python scripts/outreach-eval/build_jobs.py nextgig.parquet

Source: "Multi-ATS Job Postings Snapshot (June 2026)" by NextGig (https://www.nextgig.rocks), CC BY 4.0. Its summaries
are written by a model, not copied from employers. Test data only: never import it into the jobs table.
"""
import hashlib
import json
import pathlib
import re
import sys

import pyarrow.parquet as pq

SHA256 = "b80c4d541eec3649c5b8d0143a11ddbc9a60691e1c27f6d574b501d4c9ff3f14"
PER_FIELD = 20
OUT = pathlib.Path(__file__).resolve().parents[2] / "backend/src/test/resources/outreach-eval/jobs.jsonl"

# Matched on the title; the first match wins, so narrower fields come before broader ones.
FIELDS = [(name, re.compile(pattern, re.I)) for name, pattern in [
    ('nursing', r'\b(nurse|nursing|RN|LPN)\b'),
    ('pharmacy', r'\bpharma(cy|cist)\b'),
    ('healthcare-allied', r'\b(physical therapist|physiotherap|occupational therap|radiolog|medical (assistant|technologist|lab)|phlebotom|dietit|lab(oratory)? technician|speech)'),
    ('teaching', r'\b(teacher|tutor|lecturer|instructor|faculty|professor)\b'),
    ('legal', r'\b(legal|paralegal|attorney|lawyer|counsel)\b'),
    ('human-resources', r'\b(human resources?|HR|recruiter|talent acquisition|recruitment)\b'),
    ('data-analytics', r'\b(data analyst|business intelligence|BI (analyst|developer)|analytics|reporting analyst)\b'),
    ('machine-learning', r'\b(machine learning|ML engineer|data scien|AI engineer|artificial intelligence)'),
    ('cybersecurity', r'\b(cyber|information security|security analyst|SOC analyst|security engineer)'),
    ('devops-cloud', r'\b(devops|site reliability|cloud engineer|platform engineer|infrastructure engineer)\b'),
    ('quality-testing', r'\b(QA (engineer|analyst|tester)|test engineer|software test|automation test|SDET)'),
    ('ui-ux-design', r'\b(UX|UI|product designer|graphic design|visual design)'),
    ('software-engineering', r'\b(software (engineer|develop)|full.?stack|back.?end|front.?end|java developer|web developer|mobile developer|application developer|programmer)'),
    ('it-support', r'\b(IT support|help ?desk|service desk|desktop support|technical support|system administrator)\b'),
    ('mechanical-engineering', r'\b(mechanical|automotive engineer|manufacturing engineer|design engineer)\b'),
    ('civil-construction', r'\b(civil|structural engineer|site engineer|quantity surveyor|construction)\b'),
    ('electrical-electronics', r'\b(electrical engineer|electronics|embedded|VLSI|hardware engineer|firmware)\b'),
    ('accounting-finance', r'\b(accountant|accounting|accounts (payable|receivable)|financial analyst|finance (analyst|associate|intern)|audit(or)?|tax)\b'),
    ('banking-insurance', r'\b(banker|teller|loan|credit analyst|underwrit|claims|insurance|KYC|AML)\b'),
    ('digital-marketing', r'\b(marketing|SEO|social media)\b'),
    ('content-media', r'\b(content|copywriter|editor|journalist|writer|communications|video)\b'),
    ('product-business-analysis', r'\b(business analyst|product (manager|analyst|owner)|associate product)\b'),
    ('supply-chain-logistics', r'\b(supply chain|logistics|procurement|warehouse|inventory|buyer|demand plan)'),
    ('life-sciences-research', r'\b(research (associate|assistant|scientist)|scientist|clinical research|biolog|chemist|microbiolog)'),
    ('hospitality', r'\b(hotel|front office|chef|cook|housekeep|guest|food and beverage|restaurant|barista)'),
    ('customer-support', r'\b(customer (service|support|success|care)|call cent)'),
    ('sales', r'\b(sales|business development|account executive|inside sales)\b'),
    ('operations-administration', r'\b(operations (associate|analyst|executive)|administrative|office (assistant|administrator)|executive assistant|receptionist|coordinator)\b'),
]]
JUNIOR = {"Entry", "Intern", "Junior", "Entry-level", "Entry Level"}
SENIOR_TITLE = re.compile(r"\b(senior|sr|lead|principal|staff|head|director|chief|manager|vp|president|architect)\b", re.I)
# Titles whose words point at the wrong field: a "back end clerk" stocks shelves.
MISLEADING = re.compile(r"clerk|driver|security (flex )?officer|account management|greeter|warehouse iq|werkstudent|"
                        r"clearance|"
                        r"\b(stage|alternan\w*|ing[ée]nieur|praktikum|m/w/d|h/f)\b", re.I)
# Company fields that hold a department, a requisition number or a note instead of an employer.
NOT_A_COMPANY = re.compile(r"\||do not use|job posting|recruiting portal|^\d|special education|vendor operations", re.I)
COUNTRIES = {"India": "India", "IN": "India", "USA": "United States", "US": "United States",
             "United States": "United States", "United States of America": "United States", "UK": "United Kingdom",
             "GB": "United Kingdom", "United Kingdom": "United Kingdom", "Canada": "Canada", "Australia": "Australia",
             "Singapore": "Singapore", "Malaysia": "Malaysia", "Philippines": "Philippines", "Ireland": "Ireland",
             "United Arab Emirates": "United Arab Emirates"}
CONTACT = re.compile(r"[\w.+-]+@[\w-]+\.\w|https?://|www\.|\+?\d[\d ()-]{8,}\d")


def items(value, limit):
    try:
        parsed = json.loads(value) if value else []
    except json.JSONDecodeError:
        return []
    return [str(v).strip() for v in parsed if v and str(v).strip()][:limit] if isinstance(parsed, list) else []


def field_of(title):
    return next((name for name, pattern in FIELDS if pattern.search(title)), None)


def english(text):
    return sum(c.isascii() for c in text) / len(text) > 0.97 and re.search(r"\b(the|and|with|for)\b", text) is not None


def job(row):
    title, company = (row["title"] or "").strip(), (row["company_name"] or "").strip()
    summary, skills = (row["job_description"] or "").strip(), items(row["skills_required"], 12)
    field = field_of(title)
    if not (field and company and len(summary) >= 120 and len(skills) >= 3) or len(title) > 90 \
            or SENIOR_TITLE.search(title) or MISLEADING.search(title) or NOT_A_COMPANY.search(company):
        return None
    result = {
        "field": field, "title": title, "company": company,
        "country": COUNTRIES.get(row["country"]),
        "level": "junior" if row["experience_level"] in JUNIOR else "other",
        "skills": skills, "qualifications": items(row["minimum_qualifications"], 6),
        "responsibilities": items(row["responsibilities"], 6), "summary": summary,
    }
    text = json.dumps(result, ensure_ascii=False)
    if CONTACT.search(text) or not english(text):
        return None
    # The id depends only on the content, so the same snapshot always gives the same bank.
    result = {"id": f"{field}-{hashlib.sha256(text.encode()).hexdigest()[:8]}", **result}
    return result


def main(path):
    data = pathlib.Path(path).read_bytes()
    if hashlib.sha256(data).hexdigest() != SHA256:
        sys.exit("This isn't the snapshot the job bank was built from.")
    columns = ["title", "company_name", "country", "experience_level", "skills_required", "minimum_qualifications",
               "responsibilities", "job_description"]
    found = {name: [] for name, _ in FIELDS}
    for row in pq.read_table(path, columns=columns).to_pylist():
        made = job(row)
        if made:
            found[made["field"]].append(made)
    lines = []
    for name, jobs in found.items():
        jobs.sort(key=lambda j: (j["level"] != "junior", j["country"] != "India", j["id"]))
        companies, kept = set(), []
        for candidate in jobs:
            if candidate["company"].lower() not in companies and len(kept) < PER_FIELD:
                companies.add(candidate["company"].lower())
                kept.append(candidate)
        print(f"{name:28} {len(kept):3} of {len(jobs)}, junior {sum(j['level'] == 'junior' for j in kept)}, "
              f"India {sum(j['country'] == 'India' for j in kept)}")
        lines += [json.dumps(j, ensure_ascii=False) for j in kept]
    OUT.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    print(len(lines), "jobs,", OUT.stat().st_size // 1024, "KB")


if __name__ == "__main__":
    main(sys.argv[1])
