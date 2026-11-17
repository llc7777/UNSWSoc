# Prepare the membership definition handoff (H18CBANANA-44)

The portal needs a generic membership credential with three required claims:
string `membership_id`, string `society_id` and boolean `member`. Its membership
check must disclose those exact three paths directly below `credentialSubject`.
The demo profile that discloses only `member` cannot bind a proof to a society.
No name, student number or email belongs in this definition.

Use the offline helper to prepare a reviewable registry request for the operator:

```sh
node scripts/membership-definition.mjs create \
  --issuer-origin https://issuer.example \
  --max-validity-seconds 31536000 \
  --file /absolute/private/definition-request.json
```

Replace the example origin with the operator-selected issuer origin and confirm
the maximum validity before using it. `--profile` defaults to `membership_check`
and `--version` to `1`; both are proposed selectors, not approved configuration.
The definition ID is under that issuer's `/definitions/unswsoc-membership` path.
The output is exactly the registry request wrapper `{ "definition": { ... } }`.
It is a local proposal: the command makes no network requests, creates no issuer
identity, changes no application settings, registers no authority and enables no
real verification. It refuses to overwrite an existing handoff file.

Host Node.js is optional. Run the same helper with the project's Node image from
the repository root if needed, using a relative output path inside this checkout:

```sh
docker run --rm --user "$(id -u):$(id -g)" \
  -v "$PWD:/work" -w /work node:24-bookworm-slim \
  node scripts/membership-definition.mjs create \
  --issuer-origin https://issuer.example \
  --max-validity-seconds 31536000 --file .local-tools/definition-request.json
```

Create the ignored `.local-tools` directory first. Git Bash/Windows users with
Node can use the first command; follow the team's private starter instructions
for their Docker path mapping. Do not alter security settings to make it work.

## Check the operator's proposed definition

After the operator returns the actual definition, save its `definition` object
inside the same wrapper and check the app-specific contract:

```sh
node scripts/membership-definition.mjs check \
  --file /absolute/private/definition-request.json \
  --profile membership_check \
  --minimum-validity-seconds 31536000
```

Set the minimum to the longest remaining membership term that will be issued,
in seconds, rather than copying the example blindly. The portal currently sends
the approved membership term as its credential validity. A one-hour demo
definition can therefore reject a months-long membership offer. CredWorks bounds
the definition maximum at 31,536,000 seconds; resolve any longer term with the
operator before enabling issuance.

The check rejects missing/extra claims, wrong scalar types, nested or incomplete
disclosure paths, a mismatched profile, unsupported lifetime and unexpected
request fields. It reads at most 64 KiB and reports fixed diagnostic text rather
than file contents or arbitrary parser errors. A pass means only that this local
definition matches the portal's claim contract. It does not validate namespace
ownership, registry signatures, adoption, grants, runtime configuration or wallet
compatibility. Use the upstream Rust-backed validator and `./setup doctor` for
their supported checks, not this helper as a substitute.

The protected registry registration request uses only the generated wrapper.
The upstream guided `./setup prepare --definition` format additionally requires
synthetic `claims`; it is a different input. Follow the private starter/operator
instructions instead of feeding this request to a different endpoint.

## Remaining operator and device work

The merged [membership proof guide](membership-proof.md#modes-and-operator-configuration)
describes the verifier settings already provided in `.env.example`, Compose and
the backend configuration. Keep `MEMBERSHIP_PROOF_MODE=disabled` until those
authenticated operator values are available. Preparing this proposal does not
populate or enable that configuration.

Obtain Joseph's private starter from Agam, establish the real issuer and verifier
identities, then have the operator approve/register the immutable definition,
issuer adoption and exact verifier grant. Keep the returned configuration,
definition/version/type/profile, issuer/verifier DIDs and key thumbprints together.
Use separate protected management settings for Education, membership issuance
and membership proof. H18CBANANA-74 requires Membership to run separately from
Education. Initial issuance and renewal share the dedicated issuer; proof uses
the dedicated verifier. Follow [runtime setup](membership-runtime.md) to record
authenticated starter provenance, actual image IDs and allocated origins.

No credentials, publication IDs, keys or trust pins are supplied by this helper.
Keep real settings in protected local files and set the application values only
after matching the authenticated runtime. Run real issuance and proof checks on
the supported Android wallet. Software-holder or simulated success does not
complete #44/#45 or #20 acceptance.

Contract source: [CredWorks generic definitions](https://github.com/TDS-Digital-ID/credworks-integration/blob/239edc2278835685da1c7bbae64a2cbd50885ed6/docs/partner/definitions.md)
and [operator setup](https://github.com/TDS-Digital-ID/credworks-integration/blob/239edc2278835685da1c7bbae64a2cbd50885ed6/docs/partner/quickstart.md).

Run the two focused helper checks with:

```sh
node --test scripts/tests/membership-definition.test.mjs scripts/tests/membership-runtime.test.mjs
```
