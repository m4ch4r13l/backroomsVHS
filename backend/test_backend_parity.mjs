import { describe, it } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(__dirname, "..");

const tsConstants = fs.readFileSync(path.join(__dirname, "src", "constants.ts"), "utf8");
const ktInventory = fs.readFileSync(
  path.join(repoRoot, "app/src/main/java/com/backrooms/vhs/game/Inventory.kt"),
  "utf8"
);
const ktHowler = fs.readFileSync(
  path.join(repoRoot, "app/src/main/java/com/backrooms/vhs/game/HowlerAI.kt"),
  "utf8"
);

describe("Backend / Android parity", () => {
  it("matches MAX_STACK between Inventory.kt and backend/src/constants.ts", () => {
    const tsBlock = tsConstants.split("MAX_STACK")[1].split("};")[0];
    const tsStacks = Object.fromEntries(
      [...tsBlock.matchAll(/^\s*([A-Z0-9_]+):\s*(\d+),/gm)].map((m) => [m[1], Number(m[2])])
    );

    const ktStacks = Object.fromEntries(
      [
        ...ktInventory.matchAll(
          /^\s*([A-Z0-9_]+)\(\s*"[^"]+",\s*"[^"]+",\s*"[^"]+",\s*ItemCategory\.[A-Z_]+,\s*CreativeCategory\.[A-Z_]+,\s*(\d+)/gm
        ),
      ].map((m) => [m[1], Number(m[2])])
    );

    assert.equal(Object.keys(tsStacks).length, Object.keys(ktStacks).length);
    for (const [k, v] of Object.entries(ktStacks)) {
      assert.equal(tsStacks[k], v, `Mismatch in maxStack for ${k}`);
    }
  });

  it("matches core HOWLER_CONFIG speeds and ranges", () => {
    const keys = [
      "PATROL_SPEED",
      "INVESTIGATE_SPEED",
      "CHASE_SPEED",
      "BLINDED_SPEED",
      "LOS_LIT_RANGE",
      "LOS_STEALTH_RANGE",
      "ATTACK_RANGE",
      "ATTACK_COOLDOWN_SEC",
    ];
    for (const key of keys) {
      const ktMatch = ktHowler.match(new RegExp(`const val ${key} = ([0-9.]+)f`));
      const tsMatch = tsConstants.match(new RegExp(`${key}:\\s*([0-9.]+)`));
      assert.ok(ktMatch, `Missing ${key} in HowlerAI.kt`);
      assert.ok(tsMatch, `Missing ${key} in backend/src/constants.ts`);
      assert.equal(Number(tsMatch[1]), Number(ktMatch[1]), `Mismatch in HOWLER_CONFIG.${key}`);
    }
  });
});
