import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { mkdtempSync, readFileSync, writeFileSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import { test } from "node:test";
import { checkConfiguration, parsePrivateEnv, RUNTIME_REVISION } from "../membership-runtime.mjs";

const archive = Buffer.from("synthetic fixture, not a supplied starter or live acceptance");
const hash = createHash("sha256").update(archive).digest("hex");
function fixture() {
  const manifest = { schemaVersion: 1, sourceRevision: RUNTIME_REVISION, starterSha256: hash,
    issuerImageId: "sha256:" + "1".repeat(64), verifierImageId: "sha256:" + "2".repeat(64),
    issuerOrigin: "https://membership-issuer.team.test", verifierOrigin: "https://membership-verifier.team.test",
    educationIssuerOrigin: "https://education-issuer.team.test", educationVerifierOrigin: "https://education-verifier.team.test",
    issuerConfigurationId: "membership_issue", verifierConfigurationId: "membership_verify", profile: "membership_check", definitionId: "https://membership-issuer.team.test/definitions/membership",
    definitionVersion: "1", credentialType: "SocietyMembershipCredential" };
  const env = { VC_MODE: "credworks", MEMBERSHIP_ISSUANCE_ENABLED: "true", MEMBERSHIP_PROOF_MODE: "credworks",
    MEMBERSHIP_RENEWAL_MODE: "credworks", VC_MANAGEMENT_URL: "http://127.0.0.1:3081",
    MEMBERSHIP_ISSUANCE_MANAGEMENT_URL: "http://127.0.0.1:4081", MEMBERSHIP_PROOF_MANAGEMENT_URL: "http://127.0.0.1:5081",
    MEMBERSHIP_RENEWAL_MANAGEMENT_URL: "http://127.0.0.1:4081", MEMBERSHIP_ISSUER_ORIGIN: manifest.issuerOrigin,
    MEMBERSHIP_RENEWAL_ISSUER_ORIGIN: manifest.issuerOrigin, MEMBERSHIP_RENEWAL_RUNTIME_REVISION: RUNTIME_REVISION,
    VC_MANAGEMENT_TOKEN: "education-private-" + "t".repeat(32), MEMBERSHIP_ISSUANCE_MANAGEMENT_TOKEN: "issuer-private-" + "t".repeat(32),
    MEMBERSHIP_PROOF_MANAGEMENT_TOKEN: "verifier-private-" + "t".repeat(32), MEMBERSHIP_RENEWAL_MANAGEMENT_TOKEN: "issuer-private-" + "t".repeat(32),
    MEMBERSHIP_CONFIGURATION_ID: manifest.issuerConfigurationId, MEMBERSHIP_PROOF_CONFIGURATION_ID: manifest.verifierConfigurationId, MEMBERSHIP_RENEWAL_CONFIGURATION_ID: manifest.issuerConfigurationId,
    MEMBERSHIP_PROOF_PROFILE: manifest.profile, MEMBERSHIP_PROOF_DEFINITION_ID: manifest.definitionId,
    MEMBERSHIP_PROOF_DEFINITION_VERSION: "1", MEMBERSHIP_PROOF_CREDENTIAL_TYPE: manifest.credentialType,
    MEMBERSHIP_PROOF_ISSUER_KEY_THUMBPRINT: "i".repeat(43), MEMBERSHIP_PROOF_VERIFIER_KEY_THUMBPRINT: "v".repeat(43),
    VC_ISSUER_KEY_THUMBPRINT: "e".repeat(43), VC_VERIFIER_KEY_THUMBPRINT: "f".repeat(43),
    MEMBERSHIP_PROOF_ISSUER_DID: "did:web:membership-issuer.team.test", MEMBERSHIP_PROOF_VERIFIER_DID: "did:web:membership-verifier.team.test",
    VC_ISSUER_DID: "did:web:education-issuer.team.test", VC_VERIFIER_DID: "did:web:education-verifier.team.test" };
  return { manifest, env };
}

test("validates separated configuration without claiming runtime, wallet or peer acceptance", () => {
  const { manifest, env } = fixture();
  const result = checkConfiguration(manifest, env, hash);
  assert.equal(result.capacity, 80);
  assert.equal(result.liveRuntimeVerified, false);
  assert.equal(result.walletAcceptanceVerified, false);
  assert.equal(result.teammateReproductionVerified, false);
  assert.equal(JSON.stringify(result).includes("private-"), false);
  assert.equal(JSON.stringify(result).includes("127.0.0.1"), false);
});

for (const [name, mutate] of [
  ["origin reuse", (m) => { m.verifierOrigin = m.educationVerifierOrigin; }],
  ["unexpected secret field", (m) => { m.managementToken = "DO_NOT_ECHO"; }],
  ["unreviewed revision", (m) => { m.sourceRevision = "0".repeat(40); }],
  ["wrong archive", (m) => { m.starterSha256 = "0".repeat(64); }],
  ["unrecorded image", (m) => { m.issuerImageId = "latest"; }],
  ["simulated mode", (m, e) => { e.MEMBERSHIP_PROOF_MODE = "simulated"; }],
  ["Education management reuse", (m, e) => { e.MEMBERSHIP_PROOF_MANAGEMENT_URL = e.VC_MANAGEMENT_URL; }],
  ["Education token reuse", (m, e) => { e.MEMBERSHIP_PROOF_MANAGEMENT_TOKEN = e.VC_MANAGEMENT_TOKEN; }],
  ["capacity beyond provider maximum", (m, e) => { e.MEMBERSHIP_PROOF_MAX_OUTSTANDING = "101"; }],
  ["invalid trust pin", (m, e) => { e.MEMBERSHIP_PROOF_VERIFIER_KEY_THUMBPRINT = "invalid"; }],
  ["wrong renewal scope", (m, e) => { e.MEMBERSHIP_RENEWAL_CONFIGURATION_ID = "education"; }],
  ["mismatched DID", (m, e) => { e.MEMBERSHIP_PROOF_VERIFIER_DID = e.VC_VERIFIER_DID; }],
]) {
  test(`refuses ${name}`, () => {
    const { manifest, env } = fixture();
    mutate(manifest, env);
    assert.throws(() => checkConfiguration(manifest, env, hash));
  });
}

test("parses quoted values and refuses ambiguous duplicate environment keys", () => {
  assert.deepEqual(parsePrivateEnv("# comment\r\nA='value'\r\nB=plain\n"), { A: "value", B: "plain" });
  assert.throws(() => parsePrivateEnv("A=first\nA=second"), /ENV_KEY_DUPLICATED/);
});

test("CLI validates real files, writes only a new sanitized report and redacts malformed input", () => {
  const directory = mkdtempSync(join(tmpdir(), "unswsoc-runtime-"));
  try {
    const { manifest, env } = fixture();
    const path = name => join(directory, name);
    writeFileSync(path("starter.zip"), archive);
    writeFileSync(path("manifest.json"), JSON.stringify(manifest));
    writeFileSync(path(".env"), Object.entries(env).map(([key, value]) => `${key}=${value}`).join("\n"));
    const script = fileURLToPath(new URL("../membership-runtime.mjs", import.meta.url));
    const args = [script, "check", "--env-file", path(".env"), "--manifest", path("manifest.json"),
      "--starter-archive", path("starter.zip"), "--out", path("report.json")];
    const result = spawnSync(process.execPath, args, { encoding: "utf8" });
    assert.equal(result.status, 0, result.stderr);
    assert.equal(JSON.parse(readFileSync(path("report.json"), "utf8")).starterSha256, hash);
    assert.equal(result.stdout.includes(env.VC_MANAGEMENT_TOKEN), false);
    assert.equal(spawnSync(process.execPath, args, { encoding: "utf8" }).status, 1);
    writeFileSync(path("manifest.json"), '{"DO_NOT_ECHO":');
    const bad = spawnSync(process.execPath, args, { encoding: "utf8" });
    assert.equal(bad.status, 1);
    assert.equal(bad.stderr.includes("DO_NOT_ECHO"), false);
    assert.equal(bad.stderr.includes(directory), false);
  } finally {
    rmSync(directory, { recursive: true, force: true });
  }
});
