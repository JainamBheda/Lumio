"""Adds trained adapters to the base model's weights and writes a folder Ollama can import.

    python scripts/referral-model/merge.py --base DIR --adapter out/adapter --out out/merged

Reads and writes a part at a time, so it needs well under 2 GB of memory rather than the whole model.
"""
import argparse
import json
import pathlib
import shutil

import torch
from safetensors import safe_open
from safetensors.torch import save_file

PART = 400_000_000
MODELFILE = """FROM ./referral.gguf
PARAMETER temperature 0.2
PARAMETER num_ctx 2048
PARAMETER num_predict 400
PARAMETER stop <|im_end|>
TEMPLATE \"\"\"{{- range .Messages }}<|im_start|>{{ .Role }}
{{ .Content }}<|im_end|>
{{ end }}<|im_start|>assistant
\"\"\"
"""


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--base", required=True)
    p.add_argument("--adapter", required=True)
    p.add_argument("--out", required=True)
    a = p.parse_args()
    base, adapter, out = pathlib.Path(a.base), pathlib.Path(a.adapter), pathlib.Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    config = json.loads((adapter / "adapter_config.json").read_text())
    scale = config["lora_alpha"] / config["r"]
    index, part, size, number, used = {}, {}, 0, 0, 0

    def write():
        nonlocal part, size, number
        number += 1
        name = f"model-{number:05d}.safetensors"
        save_file(part, out / name, metadata={"format": "pt"})
        index.update({key: name for key in part})
        part, size = {}, 0

    with safe_open(adapter / "adapter_model.safetensors", "pt") as lora:
        names = set(lora.keys())
        for file in sorted(base.glob("*.safetensors")):
            with safe_open(file, "pt") as weights:
                for key in weights.keys():
                    tensor = weights.get_tensor(key)
                    down = f"base_model.model.{key.removesuffix('.weight')}.lora_A.weight"
                    if down in names:
                        up = down.replace("lora_A", "lora_B")
                        change = lora.get_tensor(up).float() @ lora.get_tensor(down).float() * scale
                        tensor = tensor.float() + change
                        used += 2
                    part[key] = tensor.to(torch.float16).contiguous()
                    size += part[key].numel() * 2
                    if size > PART:
                        write()
        if part:
            write()
        if used != len(names):
            raise SystemExit(f"Only {used} of {len(names)} adapter weights fit this base model.")
    (out / "model.safetensors.index.json").write_text(json.dumps({"metadata": {}, "weight_map": index}))
    settings = json.loads((base / "config.json").read_text())
    settings["torch_dtype"] = "float16"
    (out / "config.json").write_text(json.dumps(settings, indent=1))
    for name in ("generation_config.json", "tokenizer.json", "tokenizer_config.json", "vocab.json", "merges.txt", "LICENSE"):
        shutil.copy(base / name, out / name)
    (out / "Modelfile").write_text(MODELFILE, newline="\n")
    print("merged", used // 2, "layers into", out)


if __name__ == "__main__":
    main()
