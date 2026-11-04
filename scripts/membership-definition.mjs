#!/usr/bin/env node
// H18CBANANA-44: offline proposal preparation only. This never registers authority.
import { closeSync, openSync, readSync, writeFileSync } from "node:fs";
import { parseArgs } from "node:util";

const fields = [
  ["membership_id", "Membership reference", "string"],
  ["society_id", "Society reference", "string"],
  ["member", "Current membership", "boolean"],
];
const paths = fields.map(([name]) => ["credentialSubject", name]);
const maxLifetime = 31_536_000;
const maxFileBytes = 65_536;
const reservedTypes = new Set([
  "VerifiableCredential", "UniversityEducationCredential", "UniversityStaffCredential",
  "StaffAffiliationCredential", "RoleAuthorityCredential", "VisaWorkRightsCredential",
  "GovernmentIdentityCredential", "WalletInstanceAttestation", "BitstringStatusListCredential",
]);

class InputError extends Error {}
const requireInput = (condition, message) => {
  if (!condition) throw new InputError(message);
};
const object = (value) => value !== null && typeof value === "object" && !Array.isArray(value);
const same = (left, right) => JSON.stringify(left) === JSON.stringify(right);
const exactKeys = (value, keys) => object(value) && Object.keys(value).length === keys.length && keys.every((key) => Object.hasOwn(value, key));
const selector = (value) => typeof value === "string" && /^[A-Za-z0-9_-]{1,64}$/.test(value);
const label = (value) => typeof value === "string" && Buffer.byteLength(value) >= 1 &&
  Buffer.byteLength(value) <= 128 && value.trim() === value && !/\p{Cc}/u.test(value);

function seconds(value) {
  requireInput(typeof value === "string" && /^\d+$/.test(value), "Supply a whole number of validity seconds.");
  const result = Number(value);
  requireInput(Number.isSafeInteger(result) && result >= 1 && result <= maxLifetime,
    "Validity must be between 1 and 31536000 seconds, matching the supported registry bound.");
  return result;
}

function issuerOrigin(value) {
  let url;
  try { url = new URL(value); } catch { throw new InputError("Supply the operator-selected HTTPS issuer origin."); }
  requireInput(url.protocol === "https:" && url.hostname !== "" && !url.username && !url.password &&
    url.pathname === "/" && !url.search && !url.hash,
  "Issuer origin must be HTTPS without credentials, a path, query or fragment.");
  return url.origin;
}

function validate(request, profile, minimum) {
  requireInput(exactKeys(request, ["definition"]), "Expected the registry request wrapper with only definition.");
  const definition = request.definition;
  requireInput(exactKeys(definition, ["id", "version", "credential_type", "label", "max_validity_seconds", "claims", "profiles"]),
    "Definition fields do not match the supported scalar proposal format.");
  requireInput(typeof definition.id === "string" && Buffer.byteLength(definition.id) <= 256 && !/\s/.test(definition.id),
    "Definition needs a namespaced identifier.");
  let id;
  try { id = new URL(definition.id); } catch { throw new InputError("Definition needs a namespaced identifier."); }
  requireInput((id.protocol === "https:" && id.hostname !== "" || id.protocol === "urn:" && /^urn:[A-Za-z0-9-]+:.+/.test(definition.id)) &&
    !/^urn:credworks:/i.test(definition.id) && !id.username && !id.password && !id.search && !id.hash,
  "Definition identifier must use a non-reserved HTTPS or URN namespace without credentials, query or fragment.");
  requireInput(typeof definition.version === "string" && /^[A-Za-z0-9._-]{1,64}$/.test(definition.version), "Definition version is invalid.");
  requireInput(typeof definition.credential_type === "string" && /^[A-Za-z][A-Za-z0-9]{0,127}$/.test(definition.credential_type) &&
    !reservedTypes.has(definition.credential_type), "Use a non-reserved generic membership credential type.");
  requireInput(label(definition.label), "Definition label is invalid.");
  requireInput(Number.isInteger(definition.max_validity_seconds) && definition.max_validity_seconds >= minimum &&
    definition.max_validity_seconds <= maxLifetime, "Definition validity does not cover the requested term or exceeds the registry bound.");
  requireInput(Array.isArray(definition.claims) && definition.claims.length === fields.length,
    "Declare exactly membership_id, society_id and member; no student ID, name or email.");
  for (const [name, , type] of fields) {
    const matching = definition.claims.filter((claim) => object(claim) && claim.name === name);
    requireInput(matching.length === 1, "Membership claim names must occur exactly once.");
    const claim = matching[0];
    requireInput(exactKeys(claim, ["name", "label", "value_type", "required"]) || exactKeys(claim, ["name", "path", "label", "value_type", "required"]),
      "Membership claims contain unsupported fields.");
    requireInput(claim.value_type === type && claim.required === true,
      "Membership references must be required strings and member a required boolean.");
    requireInput(!Object.hasOwn(claim, "path") || same(claim.path, ["credentialSubject", name]),
      "Membership claim paths must be directly below credentialSubject.");
    requireInput(label(claim.label), "Membership claim label is invalid.");
  }
  requireInput(Array.isArray(definition.profiles) && definition.profiles.length === 1,
    "Use one explicit membership-check disclosure profile.");
  const selected = definition.profiles[0];
  requireInput(exactKeys(selected, ["name", "claim_paths"]) && selected.name === profile,
    "Disclosure profile must match the operator-selected membership profile.");
  requireInput(Array.isArray(selected.claim_paths) && selected.claim_paths.length === paths.length &&
    paths.every((path) => selected.claim_paths.filter((candidate) => same(path, candidate)).length === 1),
  "The membership profile must disclose exactly the three complete credentialSubject paths.");
}

function readRequest(path) {
  const descriptor = openSync(path, "r");
  try {
    const buffer = Buffer.alloc(maxFileBytes + 1);
    let total = 0;
    while (total < buffer.length) {
      const read = readSync(descriptor, buffer, total, buffer.length - total, null);
      if (read === 0) break;
      total += read;
    }
    requireInput(total <= maxFileBytes, "Proposal exceeds the 64 KiB input limit.");
    return JSON.parse(buffer.subarray(0, total).toString("utf8"));
  } finally { closeSync(descriptor); }
}

try {
  const { values, positionals } = parseArgs({ allowPositionals: true, options: {
    file: { type: "string" }, "issuer-origin": { type: "string" },
    "max-validity-seconds": { type: "string" }, "minimum-validity-seconds": { type: "string" },
    profile: { type: "string", default: "membership_check" }, version: { type: "string", default: "1" },
  } });
  requireInput(positionals.length === 1 && ["create", "check"].includes(positionals[0]) && values.file,
    "Use create or check with --file. See docs/membership-runtime-handoff.md.");
  requireInput(selector(values.profile), "Profile must use 1 to 64 ASCII letters, digits, underscores or hyphens.");
  const minimum = values["minimum-validity-seconds"] === undefined ? 1 : seconds(values["minimum-validity-seconds"]);
  if (positionals[0] === "create") {
    const origin = issuerOrigin(values["issuer-origin"]);
    const request = { definition: {
      id: `${origin}/definitions/unswsoc-membership`, version: values.version,
      credential_type: "UnswsocMembership", label: "UNSWSoc membership",
      max_validity_seconds: seconds(values["max-validity-seconds"]),
      claims: fields.map(([name, label, value_type]) => ({ name, label, value_type, required: true })),
      profiles: [{ name: values.profile, claim_paths: paths }],
    } };
    validate(request, values.profile, minimum);
    writeFileSync(values.file, JSON.stringify(request, null, 2) + "\n", { flag: "wx", mode: 0o600 });
    console.log("MEMBERSHIP_PROPOSAL_CREATED: local candidate only, not registered or approved.");
  } else {
    validate(readRequest(values.file), values.profile, minimum);
    console.log("MEMBERSHIP_APP_CONTRACT_MATCHES: registration, authority, runtime configuration and wallet acceptance remain unchecked.");
  }
} catch (error) {
  console.error("MEMBERSHIP_PROPOSAL_REFUSED: " + (error instanceof InputError
    ? error.message : error?.code === "EEXIST" ? "Refusing to overwrite an existing file." : "Invalid arguments or unreadable, malformed or unwritable proposal file."));
  process.exitCode = 1;
}
