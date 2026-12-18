import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";

const css = readFileSync(new URL("../app/globals.css", import.meta.url), "utf8");

/** The hex color tokens of one theme block. */
function tokens(selector: string): Record<string, string> {
  const start = css.indexOf(`\n${selector} {`);
  const block = css.slice(start, css.indexOf("\n}", start));
  return Object.fromEntries([...block.matchAll(/--([\w-]+): (#[0-9a-f]{6});/g)].map((match) => [match[1], match[2]]));
}

const channels = (hex: string) => [1, 3, 5].map((at) => parseInt(hex.slice(at, at + 2), 16));

function luminance(rgb: number[]): number {
  const [r, g, b] = rgb.map((value) => {
    const part = value / 255;
    return part <= 0.04045 ? part / 12.92 : ((part + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

function contrast(text: number[], behind: number[]): number {
  const [light, dark] = [luminance(text), luminance(behind)].sort((a, b) => b - a);
  return (light + 0.05) / (dark + 0.05);
}

const tint = (hex: string, behind: string, amount: number) =>
  channels(hex).map((value, index) => value * amount + channels(behind)[index] * (1 - amount));

for (const [name, selector] of [["light", ":root"], ["dark", ".dark"]] as const) {
  test(`${name} theme text meets WCAG AA contrast`, () => {
    const color = tokens(selector);
    const check = (text: string, behind: number[], where: string) => {
      const ratio = contrast(channels(color[text]), behind);
      assert.ok(ratio >= 4.5, `--${text} on ${where} is ${ratio.toFixed(2)}:1, below 4.5:1`);
    };
    for (const surface of ["background", "card", "popover"]) {
      for (const text of ["foreground", "muted-foreground", "success", "warning", "info", "destructive"]) {
        check(text, channels(color[surface]), `--${surface}`);
      }
    }
    check("muted-foreground", channels(color.muted), "--muted");
    // Pumpkin is bright enough for text only on black.
    if (name === "dark") check("brand", channels(color.card), "--card");
    for (const pair of ["primary", "brand", "secondary", "accent"]) check(`${pair}-foreground`, channels(color[pair]), `--${pair}`);
    check("primary-foreground", channels(color["primary-hover"]), "--primary-hover");
    // Status labels sit on a 10% tint of their own color.
    for (const status of ["success", "warning", "info", "destructive"]) check(status, tint(color[status], color.card, 0.1), "its own tint");
  });
}

test("black text is readable on every accent, and labels on their tints in both themes", () => {
  const accents = tokens(":root");
  for (const accent of ["pumpkin", "amber", "salmon"]) {
    assert.ok(contrast(channels("#0a0a0a"), channels(accents[accent])) >= 4.5, accent);
    for (const selector of [":root", ".dark"]) {
      const color = tokens(selector);
      assert.ok(contrast(channels(color.foreground), tint(accents[accent], color.card, 0.3)) >= 4.5, `${accent} tint in ${selector}`);
    }
  }
});
