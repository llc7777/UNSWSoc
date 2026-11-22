import assert from "node:assert/strict";
import { mkdtempSync, readFileSync, rmSync, statSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { resolve } from "node:path";
import { spawnSync } from "node:child_process";
import { test } from "node:test";

const script = resolve(import.meta.dirname, "../membership-definition.mjs");
const run = (...args) => spawnSync(process.execPath, [script, ...args], { encoding: "utf8" });
const create = (file, ...args) => run("create", "--file", file,
  "--issuer-origin", "https://issuer.example", "--max-validity-seconds", "31536000", ...args);

test("prepares the three-claim registry request, checks it and preserves an existing handoff", () => {
  const directory = mkdtempSync(`${tmpdir()}/membership-definition-`);
  try {
    const file = `${directory}/request.json`;
    const result = create(file);
    assert.equal(result.status, 0, result.stderr);
    assert.match(result.stdout, /not registered or approved/);
    const request = JSON.parse(readFileSync(file, "utf8"));
    assert.equal(request.definition.id, "https://issuer.example/definitions/unswsoc-membership");
    assert.deepEqual(request.definition.claims.map(({ name, value_type }) => [name, value_type]),
      [["membership_id", "string"], ["society_id", "string"], ["member", "boolean"]]);
    assert.deepEqual(request.definition.profiles[0].claim_paths,
      request.definition.claims.map(({ name }) => ["credentialSubject", name]));
    // Windows uses ACLs rather than POSIX permission bits.
    if (process.platform !== "win32") assert.equal(statSync(file).mode & 0o777, 0o600);
    assert.equal(run("check", "--file", file, "--minimum-validity-seconds", "31536000").status, 0);
    const previous = readFileSync(file, "utf8");
    assert.equal(create(file).status, 1);
    assert.equal(readFileSync(file, "utf8"), previous);
    assert.equal(run("check", "--file", file, "--profile", "wrong_profile").status, 1);
  } finally { rmSync(directory, { recursive: true }); }
});

test("refuses incompatible or oversized inputs without printing arbitrary file contents or credentials", () => {
  const directory = mkdtempSync(`${tmpdir()}/membership-definition-`);
  const sentinel = "private-token-sentinel";
  try {
    const file = `${directory}/request.json`;
    assert.equal(create(file).status, 0);
    const template = JSON.parse(readFileSync(file, "utf8"));
    const cases = [
      (r) => { r.definition.claims.pop(); },
      (r) => { r.definition.claims[0].value_type = "number"; },
      (r) => { r.definition.claims[2].required = false; },
      (r) => { r.definition.profiles[0].claim_paths = [["credentialSubject", "member"]]; },
      (r) => { r.definition.profiles[0].claim_paths[0] = ["credentialSubject", "society_id"]; },
      (r) => { r.definition.claims[0].path = ["credentialSubject", "nested", "membership_id"]; },
      (r) => { r.definition.max_validity_seconds = 31536001; },
      (r) => { r.definition.max_validity_seconds = 0; },
      (r) => { r.definition.credential_type = "UniversityEducationCredential"; },
      (r) => { r.definition.credential_type = "UniversityStaffCredential"; },
      (r) => { r.definition.label = "\u00e9".repeat(65); },
      (r) => { r.definition.id = `https://user:${sentinel}@issuer.example/definition`; },
      (r) => { r.management_token = sentinel; },
    ];
    for (const mutate of cases) {
      const request = structuredClone(template);
      mutate(request);
      writeFileSync(file, JSON.stringify(request));
      const result = run("check", "--file", file);
      assert.equal(result.status, 1);
      assert.doesNotMatch(result.stdout + result.stderr, new RegExp(sentinel));
    }
    writeFileSync(file, JSON.stringify({ ...template, padding: sentinel.repeat(7000) }));
    const oversized = run("check", "--file", file);
    assert.equal(oversized.status, 1);
    assert.doesNotMatch(oversized.stdout + oversized.stderr, new RegExp(sentinel));
    writeFileSync(file, `{ "${sentinel}`);
    const malformed = run("check", "--file", file);
    assert.equal(malformed.status, 1);
    assert.doesNotMatch(malformed.stdout + malformed.stderr, new RegExp(sentinel));
    const badArgument = run("create", "--unknown-token", sentinel);
    assert.equal(badArgument.status, 1);
    assert.doesNotMatch(badArgument.stdout + badArgument.stderr, new RegExp(sentinel));
    writeFileSync(file, JSON.stringify(template));
    assert.equal(run("check", "--file", file, "--minimum-validity-seconds", "31536001").status, 1);
    assert.equal(run("check", "--file", file, "--minimum-validity-seconds", "").status, 1);
    template.definition.max_validity_seconds = 3600;
    writeFileSync(file, JSON.stringify(template));
    assert.equal(run("check", "--file", file, "--minimum-validity-seconds", "86400").status, 1);
  } finally { rmSync(directory, { recursive: true }); }
});
