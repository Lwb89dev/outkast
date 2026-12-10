# Security testing

Only synthetic data: made-up keys, example domains, harmless payloads. Never a real account, key,
wallet or money.

## Run

```bash
# every unit test, security regressions included
./gradlew testDebugUnitTest allTests

# known vulnerabilities in what the release ships (asks osv.dev about library names and versions)
./gradlew :app:dependencies --configuration altReleaseRuntimeClasspath -q > dependencies.txt
python3 -I scripts/security/check-dependencies.py dependencies.txt --sbom sbom.cdx.json

# secrets in tracked files
python3 -I scripts/security/check-secrets.py
```

## What each guarantee is checked by

| Guarantee | Test | Coverage |
|---|---|---|
| Viewing a note runs no code | `RemoteContentCannotRunCodeTest` | yes |
| An article runs no untrusted JavaScript | `RemoteContentCannotRunCodeTest` | yes |
| Media cannot run code through the renderer | `RemoteContentCannotRunCodeTest` | the app's code; not bugs inside Android's decoders |
| Dangerous URI schemes are never followed | `UriPolicyTest` | yes |
| A redirect cannot get around the address rules | `LightningPayHelperSecurityTest`, `LocalNetworkGuardTest` | yes |
| A received event cannot make the app sign something | `BundledPermissionsTest`, `NostrNotarySignerResponseTest` | partial: no single end-to-end test |
| A received event cannot make the app publish something | `PrivateReplyStaysPrivateTest` | partial, as above |
| A received event cannot start a payment | `PaymentsStartFromTheUserTest` | yes, by who may call the payment function |
| A tampered signer answer is rejected | `NostrNotarySignerResponseTest` | yes |
| An answer for the wrong account is rejected | `NostrNotarySignerResponseTest`, `BunkerResponseAuthorTest` | yes |
| A repeated request does not pay twice | `InvoicePaymentViewModelTest` | yes |
| An invoice swapped after confirmation is not paid | `InvoicePaymentViewModelTest` | yes |
| An event with a bad signature is not accepted | `ForgedEventsAreDroppedTest`, `RelayPoolTest` | yes |
| A huge or deeply nested event does not crash | `HostileRelayMessageTest` | yes |
| A reply loop does not loop forever | `ReplyTreeTest` | yes |
| Malformed content does not freeze the app | `HostileContentTest` | time bound on the text parsers |
| Remote content cannot reach the local network | `LocalNetworkGuardTest`, `OutboxRelayCoordinatorTest`, `Nip17RemoteInboxTest` | yes; relay names are not resolved |
| Credentials do not reach the logs | `SecretsStayOutOfLogsTest` | the types that carry secrets |
| Private messages are not published by accident | `PrivateReplyStaysPrivateTest` | yes |
| Switching account does not expose the other's data | none | **not covered** |
| Logging out revokes sessions | `AuthRepositoryLogoutTest` | yes |
| Updating keeps the account | manual, below | manual |

## Manual checks done for 2.10.0, on an emulator

- Installed 2.9.0, signed in with a throwaway key, updated over it: still signed in, no crash over
  three restarts.
- On 2.9.0, an intent from another app opened the editor with the app's own account file attached and
  tried to upload it. With the fixes, it does not.
- After the update to the build without `nsec` sign-in, the account that had used one is still signed
  in. On a fresh install the sign-in screen offers Amber, bunker and read-only; a typed `nsec` is
  discarded with an explanation; an `npub` signs in read-only.

## In CI

`.github/workflows/security.yml` runs on pushes and pull requests to `main`, and weekly: secret scan,
dependency check with SBOM, Gradle wrapper validation, and the tests on pushes.
