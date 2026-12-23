# A small model for referral emails

An experiment: Qwen2.5-1.5B-Instruct (Apache 2.0) fine-tuned with QLoRA to write the referral requests described in
[referral-emails.md](referral-emails.md). **The app doesn't use it.** The scripts are in `scripts/referral-model/`; data
and weights are not in Git.

## Second version, 2026-12-23

Both versions in Ollama (8-bit, temperature 0.2) on 40 new cases (`referral-cases-2.json`), two runs each. No posting,
person, college or result in them is in the training data.

| | First version | Second version |
|---|---|---|
| Passed every check | 34 and 33 | 38 and 37 |
| Passed the stricter check too | 33 and 30 | 38 and 36 |
| Of the 12 thin or tricky cases | 7 and 6 | 10 and 9 |

The stricter check (`ReferralEvalTest#missedByTheFactCheck`) also counts skills the listing is wrongly said to ask for and
jobs the candidate is wrongly said to have. On the first 64 cases the second version passes 62 in one run.

The first version made things up when it was told little: "At Marrowbone Insights, I worked with Power BI", to Marrowbone
Insights. Only 4% of its training emails came from people with almost nothing confirmed. Now 20% do, and they stay short. The second
version carries on from the first adapter (`--start-from`, `--lr 1e-4`) for 48 steps in 33 minutes, on 1,984 emails. Loss
on held-out emails went from 0.23 to 0.17.

What is still wrong:

- The training emails were changed after seeing the first version fail on these 40 cases. No case was copied, but the
  next version needs new cases.
- It signs "[Your name]" when it has no name. `Grounding` refuses that.
- Read by hand, one run of 40 still held claims that every check missed: "in my own projects" for someone with none, "In
  my role at" a college the candidate only studied at, and "As a tutor" for someone with a reading project. One closing
  sentence made no sense.
- The emails still sound alike: 31 of 40 say "Thank you either way."
- No person has rated the emails, and the templates still pass every case.

## First version, 2026-12-22

The 64 test cases, 4-bit weights, always the likeliest word, one attempt each:

| | Before | After |
|---|---|---|
| Passed every check | 0 | 62 |
| Passed the fact check alone | 50 | 62 |
| Also free of false "the listing asks for" claims (checked separately) | 0 | 59 |

What the numbers don't say:

- `ReferralTemplates`, which needs no model, passes all 64. The model hasn't been shown to be better than it.
- The training emails were filtered by the same rules that give the score, so "before" is judged by a style it was never
  taught. No person has rated the emails.
- The emails sound alike: most use the same request and closing sentences.
- It invents things when it has few facts: "I also work with R and React", for someone with only Python and SQL.
- `Grounding` doesn't notice a listing said to ask for a skill it doesn't ask for (5 of 64).

These cases have now been looked at, so the second version was compared on new ones.

## Training data

`make_data.py` joins made-up people, real postings (the NextGig snapshot, CC BY 4.0) and phrases written with an AI model
into 2,143 emails with random figures. `ReferralTrainingDataTest` keeps those that pass Lumio's checks (1,976 for the
first version, 1,984 for the second), with the prompts the app sends. Postings, employers, people and results of the test set are left out.

Email datasets on the web were checked and not used: `stindardlogic/email-writing-sft-100k` holds 25 different emails in
100,000 rows, Kaggle's "E-mail Dataset For Generation" has 4 wordings in 1,150 job networking emails, and neither has a
referral request. Cover letter sets found had no licence, or were few and full of stock phrases.

## Steps

On an NVIDIA card with 4 GB, with `pip install torch transformers peft bitsandbytes accelerate psutil pyarrow`:

```bash
python scripts/referral-model/make_data.py nextgig.parquet out/raw.jsonl 80
cd backend && ./mvnw test -Dtest=ReferralTrainingDataTest -Dlumio.training.raw=<abs>/raw.jsonl -Dlumio.training.out=<abs>/chat.jsonl
python scripts/referral-model/train.py --base <model dir> --data out/chat.jsonl --out out/adapter --epochs 1 --minutes 150
python scripts/referral-model/merge.py --base <model dir> --adapter out/adapter --out out/merged
```

The first version's run was stopped after about 70 of 244 steps, when the PC ran out of memory; the weights are from step 50, 31
minutes in (loss on held-out emails 1.49, then 0.17). Expect about 36 seconds a step on a GTX 1650 with the charger in.

To score without a server: `ReferralEvalTest#writesThePrompts` (`-Dlumio.eval.prompts`), `write.py`, then
`ReferralEvalTest#scoresAnswersFromAFile` (`-Dlumio.eval.answers`). To score a model in Ollama:
`-Dlumio.eval=true -Dlumio.eval.ollama-model=<name>`, which calls no hosted provider. Add `-Dlumio.eval.set=2` for the 40
newer cases when writing prompts or scoring a live model.

## In Ollama

Ollama 0.40.25 doesn't import this model's safetensors, so convert them first with llama.cpp (its converter also needs
`pip install sentencepiece`). `merge.py` has already written the `Modelfile`:

```bash
python convert_hf_to_gguf.py out/merged --outtype q8_0 --outfile out/merged/referral.gguf
cd out/merged && ollama create referral-email -f Modelfile
```

The first version on the 64 cases through Ollama (8-bit, temperature 0.2, one attempt each, 2026-12-22): 59 pass every check, 63 pass the
fact check, and 57 are also free of false "the listing asks for" claims. Three of the five failures gave no way to say no,
one didn't name the role and one left a placeholder. This run picks words with some chance, so scores will move a little
between runs. The untrained model wasn't run in Ollama.

On the GTX 1650 the model takes 1.8 GB and about 2.5 seconds an email once warm. The first load took 20 to 118 seconds, and
the first email after it about 45.
