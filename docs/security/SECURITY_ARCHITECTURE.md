# OUTKAST security architecture

How the app defends what [the threat model](THREAT_MODEL.md) lists, and the rules a change must not
break. Each rule names the test that notices when it is broken.

## Keys and signing

- Signing in is done with Amber (NIP-55) or a bunker (NIP-46), which keep the key outside the app.
  Reading with an `npub` needs no key. Private keys are not accepted at sign-in.
  (`LoginViewModelTest`)
- The app does not create accounts. Do not add that back without a way to take the key out.
- Accounts created in the app before 2.10.1 keep their key in an encrypted file; the encryption key
  lives in the Android Keystore. So do accounts imported with an `nsec` before 2.10.0.
- `NostrNotary` is the one place events are signed. What an external or remote signer returns must be
  the event that was asked for, signed by the active account. (`NostrNotarySignerResponseTest`,
  `BunkerResponseAuthorTest`)
- Failing to sign in never removes credentials that were already there. (`LoginHandlerTest`)

## OUTKAST as a signer for other apps

- Permissions are per app and per kind of request. Their list and names ship inside the app; no
  server can add to what is approved without asking. (`BundledPermissionsTest`)
- Logging out revokes them. (`AuthRepositoryLogoutTest`)
- A request that cannot be understood is refused without stopping the service.
  (`SecretsStayOutOfLogsTest`)

## Incoming events

In order: size and nesting limits (`HostileRelayMessageTest`), id and signature
(`ForgedEventsAreDroppedTest`), match with the subscription that asked for it (`RelayPoolTest`).
Thread building is iterative and survives reply loops (`ReplyTreeTest`).

## Showing content

- Notes and articles are drawn with native views. No HTML or JavaScript from content is ever run.
- The single web view shows YouTube, Spotify and Tidal players. It loads only addresses the app
  builds itself from a validated identifier, over HTTPS on an exact host, after a tap, with no
  JavaScript bridge, no file or content access and no mixed content.
  (`RemoteContentCannotRunCodeTest`)
- Do not add a second web view, a JavaScript bridge, or an HTML renderer for content.

## Addresses

`UriPolicy` answers three questions: may this link be handed to another app, may the app send a web
request there, may it open a relay there. Use it; do not write a new check. (`UriPolicyTest`,
`LightningPayHelperSecurityTest`, `OutboxRelayCoordinatorTest`, `Nip17RemoteInboxTest`)

Image, video and download clients refuse the local network, including by redirect and by name
resolution, except the user's own media servers. (`LocalNetworkGuardTest`)

## Network route

Every client that talks to the network goes through `applyNetworkRoute()`, which is what makes Tor
apply. A new HTTP client or image loader must do the same.
(`NetworkClientConstructionGuardTest`, `NetworkRouteLeakTest`, `ImageLoadersFollowNetworkRouteTest`)

Cleartext is allowed only to onion services, this device and `.local` names.

## Private conversations

Direct messages and private replies are NIP-17/59 gift wraps. Their contents are encrypted in the
local database. The signer refuses any public event that refers to a private reply, so a new screen
cannot leak one by offering the usual buttons. (`PrivateReplyStaysPrivateTest`)

## Money

- Only Nostr Wallet Connect. The custodial wallet inherited from Primal is not reachable.
- A payment starts from the zap button or the invoice dialog and nowhere else.
  (`PaymentsStartFromTheUserTest`)
- The invoice confirmed is the invoice paid; it is checked again for expiry; a second tap does not
  pay twice. (`InvoicePaymentViewModelTest`)

## Other apps on the device

The main activity is exported, so its intents are treated as hostile: navigation commands are removed,
and a shared file must come from another app's content provider. (`ExternalIntentSanitizerTest`) Any
new exported component needs the same treatment.

## Storage and logs

- Credentials and accounts: AES-GCM, key in the Android Keystore.
- Cloud backup is disabled.
- Classes holding keys or secrets print redacted. Keep it that way for new ones.
  (`SecretsStayOutOfLogsTest`)
- Photos are stripped of metadata before upload. (`ImageMetadataScrubberTest`)

## Build and release

Dependencies are checked against OSV and an SBOM is produced; the tracked files are scanned for
secrets; GitHub actions are pinned to commits; the Gradle distribution is checked against its
checksum. See `.github/workflows/security.yml`.

An advisory may be accepted only by adding it, with the reason, to
`scripts/security/dependency-exceptions.txt`.
