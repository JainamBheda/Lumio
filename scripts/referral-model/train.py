"""QLoRA: trains small adapters on a 4-bit copy of a model, for an NVIDIA card with 4 GB or more.

    python scripts/referral-model/train.py --base DIR --data out/chat.jsonl --out out/adapter

The base model stays frozen in 4 bits (NF4). Only the LoRA adapters, about 1% of its size, are trained, and only on the
email, not on the prompt. Stops after --minutes and keeps the adapter with the lowest loss on postings held out of
training, so more steps can't quietly make it worse.
"""
import argparse
import json
import math
import os
import pathlib
import random
import time

# Transformers would otherwise download optional code from the Hub while loading the model.
os.environ["USE_HUB_KERNELS"] = "NO"

import bitsandbytes as bnb
import psutil
import torch
from peft import LoraConfig, PeftModel, get_peft_model, prepare_model_for_kbit_training
from transformers import AutoModelForCausalLM, AutoTokenizer, BitsAndBytesConfig
from transformers.utils import logging

logging.disable_progress_bar()


def encode(tokenizer, messages, limit):
    prompt = tokenizer.apply_chat_template(messages[:-1], tokenize=False, add_generation_prompt=True)
    ids = tokenizer(prompt, add_special_tokens=False)["input_ids"]
    reply = tokenizer(messages[-1]["content"] + "<|im_end|>", add_special_tokens=False)["input_ids"]
    return (ids, reply) if len(ids) + len(reply) <= limit else None


def compute():
    """bfloat16 where the card has it. Not float16: a GTX 16-series card runs it five times slower than float32."""
    return torch.bfloat16 if torch.cuda.is_bf16_supported(including_emulation=False) else torch.float32


def battery_low():
    battery = psutil.sensors_battery()
    return battery is not None and not battery.power_plugged and battery.percent < 30


def loss_of(model, example):
    prompt, reply = example
    ids = torch.tensor([prompt + reply], device="cuda")
    # Scores for the reply only: scoring the prompt too would need several times the memory.
    with torch.autocast("cuda", dtype=torch.bfloat16, enabled=compute() == torch.bfloat16):
        logits = model(input_ids=ids, logits_to_keep=len(reply) + 1, use_cache=False).logits[0, :-1]
    return torch.nn.functional.cross_entropy(logits.float(), ids[0, -len(reply):])


@torch.no_grad()
def held_out_loss(model, examples):
    model.eval()
    value = sum(loss_of(model, e).item() for e in examples) / len(examples)
    model.train()
    return value


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--base", required=True)
    p.add_argument("--data", required=True)
    p.add_argument("--start-from", help="an adapter to train further, instead of a new one")
    p.add_argument("--out", required=True)
    p.add_argument("--epochs", type=float, default=2)
    p.add_argument("--minutes", type=float, default=60)
    p.add_argument("--rank", type=int, default=16)
    p.add_argument("--lr", type=float, default=2e-4)
    p.add_argument("--accumulate", type=int, default=8)
    p.add_argument("--held-out", type=int, default=40)
    p.add_argument("--limit", type=int, default=1400)
    p.add_argument("--max-steps", type=int, default=0, help="stop early, to check that it runs")
    a = p.parse_args()
    random.seed(1)
    torch.manual_seed(1)

    tokenizer = AutoTokenizer.from_pretrained(a.base)
    rows = [json.loads(line) for line in open(a.data, encoding="utf-8")]
    examples = [e for e in (encode(tokenizer, r["messages"], a.limit) for r in rows) if e]
    held, train = examples[:a.held_out], examples[a.held_out:]
    print(f"{len(train)} to train on, {len(held)} held out, {len(rows) - len(examples)} too long", flush=True)

    model = AutoModelForCausalLM.from_pretrained(
        a.base, device_map={"": 0}, dtype=compute(), attn_implementation="sdpa",
        quantization_config=BitsAndBytesConfig(load_in_4bit=True, bnb_4bit_quant_type="nf4",
                                               bnb_4bit_use_double_quant=True, bnb_4bit_compute_dtype=compute()))
    # Not peft's default, which copies the large embedding table to 32 bits and fills a 4 GB card.
    embeddings = model.get_input_embeddings().weight
    kept = embeddings.data
    embeddings.data = kept[:1]
    model = prepare_model_for_kbit_training(model, activation_checkpointing_kwargs={"use_reentrant": False})
    embeddings.data = kept
    if a.start_from:
        model = PeftModel.from_pretrained(model, a.start_from, is_trainable=True)
    else:
        model = get_peft_model(model, LoraConfig(
            r=a.rank, lora_alpha=2 * a.rank, lora_dropout=0.05, task_type="CAUSAL_LM",
            target_modules=["q_proj", "k_proj", "v_proj", "o_proj", "gate_proj", "up_proj", "down_proj"]))
    model.print_trainable_parameters()
    weights = [w for w in model.parameters() if w.requires_grad]
    optimizer = bnb.optim.AdamW8bit(weights, lr=a.lr, weight_decay=0.01)

    total = a.max_steps or math.ceil(len(train) * a.epochs / a.accumulate)
    out = pathlib.Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    history, best = [], float("inf")

    def check(step):
        nonlocal best
        value = held_out_loss(model, held)
        history.append({"step": step, "held_out_loss": round(value, 4), "minutes": round((time.time() - start) / 60, 1)})
        print(history[-1], f"memory {torch.cuda.max_memory_allocated() / 1e9:.2f} GB", flush=True)
        if value < best:
            best = value
            model.save_pretrained(out)
        (out / "history.json").write_text(json.dumps(history, indent=1), encoding="utf-8")

    start = time.time()
    model.train()
    check(0)
    order, step = [], 0
    while step < total and time.time() - start < a.minutes * 60:
        # The rate rises over the first steps, then falls towards the end: by time or by steps, whichever is nearer.
        done = max(step / total, (time.time() - start) / (a.minutes * 60))
        for group in optimizer.param_groups:
            group["lr"] = a.lr * min(1, (step + 1) / 5) * max(0.05, 0.5 * (1 + math.cos(math.pi * min(1, done))))
        if battery_low():
            print("Stopping: on battery with under 30% left", flush=True)
            break
        running = 0.0
        for _ in range(a.accumulate):
            if not order:
                order = random.sample(train, len(train))
            loss = loss_of(model, order.pop()) / a.accumulate
            loss.backward()
            running += loss.item()
        torch.nn.utils.clip_grad_norm_(weights, 1.0)
        optimizer.step()
        optimizer.zero_grad(set_to_none=True)
        step += 1
        if step % 5 == 0 or step == 1:
            print(f"step {step}/{total} loss {running:.3f} at {(time.time() - start) / 60:.1f} min", flush=True)
        if step % 25 == 0:
            check(step)
    if step % 25:
        check(step)
    print("best held-out loss", round(best, 4), flush=True)


if __name__ == "__main__":
    main()
