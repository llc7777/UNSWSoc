#!/usr/bin/env node
import { createHash } from "node:crypto";
import { createReadStream } from "node:fs";
import { readFile, stat, writeFile } from "node:fs/promises";
import { pathToFileURL } from "node:url";

export const RUNTIME_REVISION = "239edc2278835685da1c7bbae64a2cbd50885ed6";
const manifestKeys = ["schemaVersion", "sourceRevision", "starterSha256", "issuerImageId", "verifierImageId",
  "issuerOrigin", "verifierOrigin", "educationIssuerOrigin", "educationVerifierOrigin", "issuerConfigurationId", "verifierConfigurationId",
  "profile", "definitionId", "definitionVersion", "credentialType"];

function requireValue(condition, code) {
  if (!condition) throw new Error(code);
}

export function parsePrivateEnv(text) {
  const values = {};
  for (const raw of text.split(/\r?\n/)) {
    const line = raw.trim();
    if (!line || line.startsWith("#")) continue;
    const match = /^([A-Z][A-Z0-9_]*)=(.*)$/.exec(line);
    requireValue(match, "ENV_FORMAT_INVALID");
    requireValue(!Object.hasOwn(values, match[1]), "ENV_KEY_DUPLICATED");
    let value = match[2].trim();
    if (/^["']/.test(value)) {
      requireValue(value.length >= 2 && value.at(-1) === value[0], "ENV_FORMAT_INVALID");
      value = value.slice(1, -1);
    }
    values[match[1]] = value;
  }
  return values;
}

function origin(value, publicOnly = true) {
  try {
    const url = new URL(value);
    requireValue(!url.username && !url.password && !url.search && !url.hash && url.pathname === "/", "ORIGIN_INVALID");
    requireValue(url.protocol === "https:" || !publicOnly && url.protocol === "http:"
      && ["localhost", "127.0.0.1", "[::1]"].includes(url.hostname), "ORIGIN_INVALID");
    requireValue(!/(^example\.|\.example\.|\.example$|\.invalid$)/i.test(url.hostname), "ORIGIN_IS_PLACEHOLDER");
    return url.origin;
  } catch (error) {
    throw new Error(error.message === "ORIGIN_IS_PLACEHOLDER" ? error.message : "ORIGIN_INVALID");
  }
}

export function checkConfiguration(manifest, env, archiveSha256) {
  requireValue(manifest && typeof manifest === "object" && !Array.isArray(manifest), "MANIFEST_INVALID");
  requireValue(Object.keys(manifest).every(key => manifestKeys.includes(key))
    && manifestKeys.every(key => Object.hasOwn(manifest, key)), "MANIFEST_FIELDS_INVALID");
  requireValue(manifest.schemaVersion === 1 && manifest.sourceRevision === RUNTIME_REVISION, "RUNTIME_REVISION_UNREVIEWED");
  requireValue(/^[a-f0-9]{64}$/.test(manifest.starterSha256) && manifest.starterSha256 === archiveSha256,
    "STARTER_CHECKSUM_MISMATCH");
  for (const key of ["issuerImageId", "verifierImageId"]) {
    requireValue(typeof manifest[key] === "string" && /^sha256:[a-f0-9]{64}$/.test(manifest[key]), "IMAGE_ID_MISSING");
  }
  const origins = ["issuerOrigin", "verifierOrigin", "educationIssuerOrigin", "educationVerifierOrigin"]
    .map(key => origin(manifest[key]));
  requireValue(new Set(origins).size === 4, "MEMBERSHIP_ORIGINS_NOT_SEPARATE");
  requireValue(env.VC_MODE === "credworks" && env.MEMBERSHIP_ISSUANCE_ENABLED === "true"
    && env.MEMBERSHIP_PROOF_MODE === "credworks" && env.MEMBERSHIP_RENEWAL_MODE === "credworks", "REAL_MODES_REQUIRED");
  const education = origin(env.VC_MANAGEMENT_URL, false);
  const issuer = origin(env.MEMBERSHIP_ISSUANCE_MANAGEMENT_URL, false);
  const verifier = origin(env.MEMBERSHIP_PROOF_MANAGEMENT_URL, false);
  requireValue(new Set([education, issuer, verifier]).size === 3, "MANAGEMENT_SCOPES_NOT_SEPARATE");
  requireValue(origin(env.MEMBERSHIP_RENEWAL_MANAGEMENT_URL, false) === issuer, "RENEWAL_ISSUER_MISMATCH");
  requireValue(origin(env.MEMBERSHIP_ISSUER_ORIGIN) === origins[0]
    && origin(env.MEMBERSHIP_RENEWAL_ISSUER_ORIGIN) === origins[0], "ISSUER_ORIGIN_MISMATCH");
  requireValue(env.MEMBERSHIP_RENEWAL_RUNTIME_REVISION === RUNTIME_REVISION, "RENEWAL_REVISION_MISMATCH");
  for (const key of ["VC_MANAGEMENT_TOKEN", "MEMBERSHIP_ISSUANCE_MANAGEMENT_TOKEN",
    "MEMBERSHIP_PROOF_MANAGEMENT_TOKEN", "MEMBERSHIP_RENEWAL_MANAGEMENT_TOKEN"]) {
    requireValue(typeof env[key] === "string" && env[key].length >= 32 && !/\s/.test(env[key]), "MANAGEMENT_TOKEN_MISSING");
  }
  requireValue(env.VC_MANAGEMENT_TOKEN !== env.MEMBERSHIP_ISSUANCE_MANAGEMENT_TOKEN
    && env.VC_MANAGEMENT_TOKEN !== env.MEMBERSHIP_PROOF_MANAGEMENT_TOKEN, "EDUCATION_TOKEN_REUSED");
  requireValue(env.MEMBERSHIP_RENEWAL_MANAGEMENT_TOKEN === env.MEMBERSHIP_ISSUANCE_MANAGEMENT_TOKEN,
    "RENEWAL_ISSUER_TOKEN_MISMATCH");
  for (const key of ["issuerConfigurationId", "verifierConfigurationId", "profile"]) {
    requireValue(typeof manifest[key] === "string" && /^[A-Za-z0-9_-]{1,64}$/.test(manifest[key]), "MEMBERSHIP_SELECTORS_INVALID");
  }
  requireValue(env.MEMBERSHIP_CONFIGURATION_ID === manifest.issuerConfigurationId
    && env.MEMBERSHIP_PROOF_CONFIGURATION_ID === manifest.verifierConfigurationId
    && env.MEMBERSHIP_RENEWAL_CONFIGURATION_ID === manifest.issuerConfigurationId
    && env.MEMBERSHIP_PROOF_PROFILE === manifest.profile, "MEMBERSHIP_SELECTORS_MISMATCH");
  const definition = new URL(manifest.definitionId);
  requireValue(definition.origin === origins[0] && !definition.username && !definition.password
    && !definition.search && !definition.hash && definition.pathname.startsWith("/definitions/"), "DEFINITION_NAMESPACE_INVALID");
  for (const [field, key] of [["definitionId", "MEMBERSHIP_PROOF_DEFINITION_ID"],
    ["definitionVersion", "MEMBERSHIP_PROOF_DEFINITION_VERSION"], ["credentialType", "MEMBERSHIP_PROOF_CREDENTIAL_TYPE"]]) {
    requireValue(typeof manifest[field] === "string" && manifest[field].trim().length > 0
      && env[key] === manifest[field], "MEMBERSHIP_DEFINITION_MISMATCH");
  }
  requireValue(manifest.credentialType !== "UniversityEducationCredential", "EDUCATION_DEFINITION_REUSED");
  for (const key of ["MEMBERSHIP_PROOF_ISSUER_KEY_THUMBPRINT", "MEMBERSHIP_PROOF_VERIFIER_KEY_THUMBPRINT",
    "VC_ISSUER_KEY_THUMBPRINT", "VC_VERIFIER_KEY_THUMBPRINT"]) {
    requireValue(/^[A-Za-z0-9_-]{43}$/.test(env[key] ?? ""), "TRUST_PIN_MISSING");
  }
  for (const [key, expectedOrigin] of [["MEMBERSHIP_PROOF_ISSUER_DID", origins[0]],
    ["MEMBERSHIP_PROOF_VERIFIER_DID", origins[1]], ["VC_ISSUER_DID", origins[2]], ["VC_VERIFIER_DID", origins[3]]]) {
    requireValue(env[key] === `did:web:${new URL(expectedOrigin).host.replaceAll(":", "%3A")}`, "DID_ORIGIN_MISMATCH");
  }
  const capacity = env.MEMBERSHIP_PROOF_MAX_OUTSTANDING ?? "80";
  requireValue(/^\d+$/.test(capacity) && Number(capacity) >= 1 && Number(capacity) <= 100, "SESSION_CAPACITY_INVALID");
  // The whitelist is intentional: no private URLs, management tokens or environment contents leave this function.
  return { evidenceKind: "offline-configuration-preflight", ...Object.fromEntries(manifestKeys.map(key => [key, manifest[key]])),
    capacity: Number(capacity), requestSeconds: 120, retentionSeconds: 120,
    liveRuntimeVerified: false, walletAcceptanceVerified: false, teammateReproductionVerified: false };
}

async function main(args) {
  requireValue(args.shift() === "check", "EXPECTED_CHECK_COMMAND");
  const flags = new Map();
  while (args.length) {
    const key = args.shift();
    requireValue(["--env-file", "--manifest", "--starter-archive", "--out"].includes(key)
      && args.length > 0 && !flags.has(key), "ARGUMENTS_INVALID");
    flags.set(key, args.shift());
  }
  for (const key of ["--env-file", "--manifest", "--starter-archive"]) requireValue(flags.has(key), "ARGUMENTS_MISSING");
  requireValue((await stat(flags.get("--manifest"))).size <= 65_536
    && (await stat(flags.get("--env-file"))).size <= 131_072, "CONFIGURATION_TOO_LARGE");
  const archive = await stat(flags.get("--starter-archive"));
  requireValue(archive.isFile() && archive.size > 0 && archive.size <= 1_073_741_824, "STARTER_ARCHIVE_INVALID");
  const checksum = createHash("sha256");
  for await (const bytes of createReadStream(flags.get("--starter-archive"))) checksum.update(bytes);
  const result = checkConfiguration(JSON.parse(await readFile(flags.get("--manifest"), "utf8")),
    parsePrivateEnv(await readFile(flags.get("--env-file"), "utf8")), checksum.digest("hex"));
  const report = JSON.stringify({ checkedAt: new Date().toISOString(), ...result }, null, 2) + "\n";
  if (flags.has("--out")) await writeFile(flags.get("--out"), report, { flag: "wx", mode: 0o600 });
  process.stdout.write(report);
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  main(process.argv.slice(2)).catch(error => {
    // Parser, filesystem and provider details can contain secrets or private paths.
    const code = /^[A-Z_]+$/.test(error.message) ? error.message : "INPUT_UNREADABLE_OR_INVALID";
    process.stderr.write(`Membership runtime preflight failed: ${code}\n`);
    process.exitCode = 1;
  });
}
