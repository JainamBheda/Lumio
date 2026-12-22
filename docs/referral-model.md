# A small model for referral emails

An experiment: Qwen2.5-1.5B-Instruct (Apache 2.0) fine-tuned with QLoRA to write the referral requests described in
[referral-emails.md](referral-emails.md). **The app doesn't use it.** The scripts are in `scripts/referral-model/`; data
and weights are not in Git.

## Result, 2026-12-22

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

These cases have now been looked at. Improve the model using new cases, or the score will stop meaning anything.

## Training data

`make_data.py` joins made-up people, real postings (the NextGig snapshot, CC BY 4.0) and phrases written with an AI model
into 2,143 emails with random figures. `ReferralTrainingDataTest` keeps the 1,976 that pass Lumio's checks, with the
prompts the app sends. Postings, employers, people and results of the test set are left out.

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

The run above was stopped after about 70 of 244 steps, when the PC ran out of memory; the weights are from step 50, 31
minutes in (loss on held-out emails 1.49, then 0.17). Expect about 36 seconds a step on a GTX 1650 with the charger in.

To score without a server: `ReferralEvalTest#writesThePrompts` (`-Dlumio.eval.prompts`), `write.py`, then
`ReferralEvalTest#scoresAnswersFromAFile` (`-Dlumio.eval.answers`). To score a model in Ollama:
`-Dlumio.eval=true -Dlumio.eval.ollama-model=<name>`, which calls no hosted provider.

## In Ollama

Ollama 0.40.25 doesn't import this model's safetensors, so convert them first with llama.cpp (its converter also needs
`pip install sentencepiece`). `merge.py` has already written the `Modelfile`:

```bash
python convert_hf_to_gguf.py out/merged --outtype q8_0 --outfile out/merged/referral.gguf
cd out/merged && ollama create referral-email -f Modelfile
```

The same 64 cases through Ollama (8-bit, temperature 0.2, one attempt each, 2026-12-22): 59 pass every check, 63 pass the
fact check, and 57 are also free of false "the listing asks for" claims. Three of the five failures gave no way to say no,
one didn't name the role and one left a placeholder. This run picks words with some chance, so scores will move a little
between runs. The untrained model wasn't run in Ollama.

On the GTX 1650 the model takes 1.8 GB and about 2.5 seconds an email once warm. The first load took 20 to 118 seconds, and
the first email after it about 45.
