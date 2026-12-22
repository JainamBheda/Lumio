"""Writes an email for each prompt with the base model, or with trained adapters on top of it.

    python scripts/referral-model/write.py --base DIR [--adapter out/adapter] --prompts prompts.jsonl --out answers.jsonl

Always takes the likeliest word, so the same model gives the same emails. Carries on where an earlier run stopped.
"""
import argparse
import json
import os
import pathlib
import time

os.environ["USE_HUB_KERNELS"] = "NO"

import torch
from transformers import AutoModelForCausalLM, AutoTokenizer, BitsAndBytesConfig
from transformers.utils import logging

from train import compute

logging.disable_progress_bar()


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--base", required=True)
    p.add_argument("--adapter")
    p.add_argument("--prompts", required=True)
    p.add_argument("--out", required=True)
    p.add_argument("--batch", type=int, default=8)
    a = p.parse_args()
    out = pathlib.Path(a.out)
    done = {json.loads(line)["id"] for line in out.read_text(encoding="utf-8").splitlines()} if out.exists() else set()
    prompts = [json.loads(line) for line in open(a.prompts, encoding="utf-8")]
    prompts = [x for x in prompts if x["id"] not in done]
    tokenizer = AutoTokenizer.from_pretrained(a.base, padding_side="left")
    model = AutoModelForCausalLM.from_pretrained(
        a.base, device_map={"": 0}, dtype=compute(),
        quantization_config=BitsAndBytesConfig(load_in_4bit=True, bnb_4bit_quant_type="nf4",
                                               bnb_4bit_use_double_quant=True, bnb_4bit_compute_dtype=compute()))
    if a.adapter:
        from peft import PeftModel
        model = PeftModel.from_pretrained(model, a.adapter)
    model.eval()
    start = time.time()
    with out.open("a", encoding="utf-8", newline="\n") as file, torch.no_grad():
        for i in range(0, len(prompts), a.batch):
            part = prompts[i:i + a.batch]
            texts = [tokenizer.apply_chat_template([{"role": "system", "content": x["system"]},
                                                    {"role": "user", "content": x["user"]}],
                                                   tokenize=False, add_generation_prompt=True) for x in part]
            batch = tokenizer(texts, return_tensors="pt", padding=True, add_special_tokens=False).to("cuda")
            made = model.generate(**batch, max_new_tokens=350, do_sample=False, temperature=None, top_p=None, top_k=None,
                                  repetition_penalty=1.0, pad_token_id=tokenizer.pad_token_id)
            for x, ids in zip(part, made[:, batch["input_ids"].shape[1]:]):
                file.write(json.dumps({"id": x["id"], "text": tokenizer.decode(ids, skip_special_tokens=True)},
                                      ensure_ascii=False) + "\n")
            file.flush()
            print(f"{i + len(part)}/{len(prompts)} after {time.time() - start:.0f} s", flush=True)


if __name__ == "__main__":
    main()
