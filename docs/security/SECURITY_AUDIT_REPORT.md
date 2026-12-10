# OUTKAST security audit, December 2026

Audited: OUTKAST 2.9.0 (`a71385232`). Fixes shipped in 2.10.0.

This is a review of the source code, with regression tests and some checks on an emulator. It is not
a proof that OUTKAST is secure. What was not examined is listed at the end.

## Summary

| Severity | Confirmed | Fixed |
|---|---|---|
| Critical | 0 | 0 |
| High | 8 | 8 |
| Medium | 6 | 6 |
| Low | 7 | 7 |
| Informational | 1 | 1 |

The most serious ones:

- Another app on the phone could open the post editor with one of OUTKAST's private files attached,
  and the editor uploaded it (F01, F02). Reproduced on an emulator against 2.9.0.
- One malicious relay could hand over a validly signed event by somebody else and have it adopted as
  the user's own follow list or relay list (F14).
- What an external or remote signer sent back was used without checking it (F11).
- A private reply could be liked, reposted, zapped or answered in public (F19).
- Which requests a connected app was allowed without asking could be set by a third-party website
  (F21).
- Some images were fetched outside Tor while Tor was selected (F03, F04).

## The Primal Web vulnerability (primal-web-app#253)

**OUTKAST was not found to be vulnerable.**

In Primal Web, a pattern meant to recognise Twitch links matched anywhere in a word, so a whole
`javascript:` address ended up as the source of a frame and ran inside the site, where the wallet
connection was reachable.

OUTKAST is a native app. Note text and articles are drawn with Android views, with no HTML engine
that runs scripts. There is one web view, used for YouTube, Spotify and Tidal players. It never loads
an address taken from a note: it loads one rebuilt from a validated identifier, over HTTPS, on an
exact host, only after a tap, with no bridge into the app and no file access. There is no Twitch
player. `RemoteContentCannotRunCodeTest` keeps it that way, including with a payload of the same
shape.

Muting the payload's text now works too: muted words were stored but never applied.

## Findings

CVSS scores are not given. "Confirmed" means the faulty path was established in the code, and where
it says so, by a test that failed before the fix or by reproduction.

### F01 — Another app could have OUTKAST upload its own private files

- Severity: **High** · CWE-73, CWE-926 · Confirmed, reproduced · Reachable: any installed app
- Where: `app/.../navigation/PrimalAppNavigation.kt` (shared media parsing), `app/.../MainActivity.kt`
- Root cause: the exported activity accepted any URI as a "shared file", including `file://` paths
  and URIs of OUTKAST's own provider, and the editor uploads attachments as soon as it opens.
- Boundary: other apps → exported activity. Prerequisite: a malicious app installed, user signed in.
- Impact: confidentiality of app-private files, published to a media server. Identity: the encrypted
  account files could leave the device. Funds: none directly.
- Fix: only `content://` URIs served by another app are accepted. Commit `cf7468235`.
- Test: `ExternalIntentSanitizerTest`. Residual: another app can still share its own content in,
  which is what sharing is.

### F02 — Another app could open any screen with any arguments

- Severity: **High** · CWE-926 · Confirmed, reproduced (as the way into F01)
- Where: `app/.../MainActivity.kt`
- Root cause: androidx Navigation obeys extras and `android-app://` links in any intent, and the
  activity is exported.
- Impact: integrity of what the user sees; delivery of F01.
- Fix: both are stripped from incoming intents. Commit `cf7468235`. Test: `ExternalIntentSanitizerTest`.
- Residual: the app's declared deep links still work, by design.

### F03, F04, F05 — Images fetched outside Tor

- Severity: F03, F04 **High** (privacy), F05 **Medium** · CWE-359 · Confirmed
- Where: `core/images/AvatarCoilImageLoader.kt` (avatars, app icons), the image loader used by
  article markdown, `core/service/PrimalRemoteSignerService.kt` (notification icons)
- Root cause: image loaders created without the routed network client fall back to a direct one.
- Prerequisite: Tor selected. Anyone who can make the user see their avatar, article or connected-app
  icon.
- Impact: the user's IP address revealed to a server chosen by someone else.
- Fix: every loader uses the routed client. Commit `f300a535b`. Test:
  `ImageLoadersFollowNetworkRouteTest`.

### F06 — A media player page could open another app on its own

- Severity: **Low** · CWE-939 · Confirmed
- Where: `notes/feed/note/ui/NoteEmbeddedWebPagePreview.kt`
- Root cause: navigation out of the web view was handed to Android without requiring a tap.
- Impact: a page could trigger `lightning:`, `bitcoin:` or `nostr:` handlers.
- Fix: only a tapped link in the main frame leaves, and only through the central URI policy.
  Commit `97168a02b`. Test: `RemoteContentCannotRunCodeTest`, `UriPolicyTest`.

### F07 — A Tidal link could choose the path loaded by the player

- Severity: **Low** · CWE-20 · Confirmed
- Where: `notes/feed/note/ui/NoteAudioTidalLinkPreview.kt`
- Fix: the content type must be one of the known ones. Commit `97168a02b`.
  Test: `RemoteContentCannotRunCodeTest`.

### F08 — Lightning and NIP-05 servers could point the app at the local network

- Severity: **Low** · CWE-918, CWE-400 · Confirmed by test
- Where: `core/networking-lightning/.../LightningPayHelper.kt`, `.../nip05/Nip05VerificationServiceImpl.kt`
- Root cause: redirects and callback addresses were followed anywhere, over any scheme, and answers
  were read without a size limit.
- Prerequisite: the user zaps, or views, a profile controlled by the attacker.
- Impact: requests to the user's router or other local devices; memory exhaustion.
- Fix: public HTTPS (or onion) only, redirects checked one by one, 64 KiB limit, amount in the
  invoice compared exactly. Commit `b69ff21be`. Test: `LightningPayHelperSecurityTest`.

### F09 — Pictures and video in a note could send requests into the local network

- Severity: **Low** · CWE-918 · Confirmed by test
- Where: `core/images/ImageHttpClient.kt`, `core/video/MediaOkHttpClientProvider.kt`,
  `core/files/MediaDownloader.kt`
- Fix: local hosts, redirects to them and names resolving to them are refused. The user's own
  Blossom servers are exempt. Commit `0995f24ba`. Test: `LocalNetworkGuardTest`.
- Residual: the TCP connection is opened before the request is refused.

### F10 — Downloads saved error pages and took any file extension

- Severity: **Low** · CWE-20 · Confirmed
- Where: `core/files/MediaDownloader.kt`
- Fix: error answers fail the download; only a short alphanumeric extension is used.
  Commit `0995f24ba`.

### F11 — Signer answers were not verified

- Severity: **High** · CWE-347 · Confirmed by test
- Where: `nostr/notary/NostrNotary.kt`
- Root cause: the event returned by Amber or a bunker was used as it came. A shared channel could
  also deliver a late answer to the next request.
- Boundary: external signer app, or bunker over relays → app.
- Impact: integrity of identity. An event with different content, kind or author than the one the
  user approved could be published as the result.
- Fix: the signature is checked against the exact request and the active account, and the event is
  rebuilt from the request. Commit `f908a54bb`. Test: `NostrNotarySignerResponseTest`.

### F12 — Bunker answers accepted from anyone

- Severity: **Low** · CWE-346 · Confirmed by test
- Where: `data/account/signer/.../BunkerSignerClient.kt`
- Fix: only answers authored by the bunker are read. Commit `d3d2b7ce3`.
  Test: `BunkerResponseAuthorTest`.

### F13 — Invoice confirmation: race, expiry, amount, destination

- Severity: **Medium** · CWE-367, CWE-190 · Confirmed
- Where: `wallet/ui/InvoicePaymentViewModel.kt`, `wallet/ui/InvoicePaymentHost.kt`
- Root cause: a second invoice could replace the one being shown; expiry was not checked again when
  confirming; very large amounts were not bounded; the destination was not shown.
- Prerequisite: the user taps a malicious invoice.
- Financial impact: paying something other than what was read, within what the wallet allows.
- Fix: all four. Commit `c287b4403`. Test: `InvoicePaymentViewModelTest`.

### F14 — Relays could answer with events nobody asked for

- Severity: **High** · CWE-345 · Confirmed by test
- Where: `networking/relays/RelayPool.kt`
- Root cause: signatures were verified, but not that an event matched the subscription's authors,
  kinds, ids and tags.
- Prerequisite: one malicious or compromised relay among those the app asks.
- Impact: another person's follow list, relay list or message inbox taken as the user's or a
  contact's. A newer forged-context list could then be republished, and private messages sent to the
  wrong relays.
- Fix: events that do not match the filter are dropped. Commit `5ca0456fd`. Test: `RelayPoolTest`.

### F15 — Other people's relay lists could name local addresses

- Severity: **Medium** · CWE-918 · Confirmed by test
- Where: `networking/relays/OutboxRelayCoordinator.kt`, `messages/security/Nip17TransportImpl.kt`
- Fix: relays learned from others must be public `wss://` or onion. The user's own may be anything.
  Commit `1d89b35cf`. Test: `OutboxRelayCoordinatorTest`, `Nip17RemoteInboxTest`.
- Residual: names are checked, not what they resolve to.

### F16 — One unreadable signer request stopped the signer

- Severity: **Low** · CWE-755 · Confirmed by test
- Where: `data/account/signer/.../RemoteSignerMethodParser.kt`
- Impact: availability of OUTKAST as a signer for other apps.
- Fix: the request is refused and the others keep being served. Commit `3d5e91e16`.
  Test: `SecretsStayOutOfLogsTest`.

### F17 — A failed login deleted a key already saved

- Severity: **Medium** · CWE-404 · Confirmed by test
- Where: `auth/repository/LoginHandler.kt`, `user/credentials/CredentialsStore.kt`
- Impact: availability. Signing in again to an account already present, with a failure on the way,
  removed the stored key.
- Fix: only what the failed attempt added is removed. Commit `c15cb6ca7`. Test: `LoginHandlerTest`.

### F18 — Logging out kept permissions given to other apps

- Severity: **Informational** (the local signer is not exported, so nothing could use them) ·
  CWE-613 · Confirmed
- Where: `auth/repository/AuthRepository.kt`
- Fix: logout revokes them. Commit `1181ee3b4`. Test: `AuthRepositoryLogoutTest`.

### F19 — A private reply could be acted on in public

- Severity: **High** · CWE-359 · Confirmed
- Where: `notifications/list/ui/NotificationListItem.kt`, `events/gallery/EventMediaGalleryScreen.kt`,
  `nostr/notary/NostrNotary.kt`
- Root cause: notifications and the gallery showed the normal action bar on private replies. Reply
  opened the public composer; like, repost and zap published the private reply's id and its author.
- Impact: confidentiality of a private conversation, permanently, on public relays.
- Fix: the actions are hidden, and the signer refuses any public event that refers to a private
  reply, whatever screen asks. Commit `18354ff19`. Test: `PrivateReplyStaysPrivateTest`.

### F20 — One message from a relay could crash the app

- Severity: **Medium** · CWE-674 · Confirmed by test
- Where: `core/utils/.../serialization/SerializationUtils.kt`
- Root cause: the JSON decoder recurses once per level, and a stack overflow is not caught.
- Prerequisite: any relay the app is connected to.
- Fix: anything nested deeper than 64 levels is rejected before decoding. Commit `2383397e1`.
  Test: `HostileRelayMessageTest`.

### F21 — A website decided what connected apps could do without asking

- Severity: **High** · CWE-829 · Confirmed in code; not exploitable on the audit date, because the
  files did not exist
- Where: `data/account/signer/.../WellKnownApi.kt` and its callers
- Root cause: the list of permissions approved in advance, and their names on screen, were downloaded
  from `nostrich.org`, a domain the project does not run.
- Prerequisite: control of that domain.
- Impact: identity and confidentiality. New connections at medium trust could sign events and decrypt
  messages without a prompt.
- Fix: both lists ship with the app; nothing is approved in advance. Commit `dc5c6cccd`.
  Test: `BundledPermissionsTest`.
- The missing files had also broken the permissions screen, so permissions could not be reviewed.

### F22 — Keys and secrets could reach the log

- Severity: **Medium** · CWE-532 · Confirmed by test
- Where: `toString()` of credentials, key pairs, bunker connections and signer requests
- Prerequisite: the user turned log recording on and shared the log.
- Impact: disclosure of private keys or connection secrets to whoever received it.
- Fix: those classes print redacted. Commit `3d5e91e16`. Test: `SecretsStayOutOfLogsTest`.

## Hardening that is not a finding

- Signing in with a private key (`nsec`) was removed. Amber or a bunker instead. Existing accounts
  are untouched. Commit `037b8fabf`.
- The storage key is created under a lock, so two first uses cannot replace each other's key.
  Commit `c5a0cd67d`.
- Jackson 2.20.1 → 2.21.7 (reads JSON written by others, through Quartz) and Bouncy Castle 1.83 →
  1.85. Commit `f473e6293`.
- CI: dependency and secret checks, SBOM, actions pinned to commits, least permissions, checksums for
  Gradle and the publishing tool. Commit `9e2431c82`.

## Checked and found in order

- Event ids and signatures are verified on what relays send (`ForgedEventsAreDroppedTest`).
- Private messages (NIP-17/59): wrapper and seal signatures, seal author against message author,
  message id, recipient.
- Wallet (NWC): replies are checked for author, signature and request; the secret is stored encrypted
  and masked on screen. Payments start only from the zap button and the invoice dialog.
- The custodial Primal wallet cannot be reached: the API client in use never opens a connection.
  Breez/Spark are no longer in the build.
- Photos are stripped of EXIF and similar metadata before upload.
- The only exported component of the release app is the main activity.
- Cloud backup is off. Cleartext traffic is allowed only to onion, loopback and `.local` names.
- Screens showing a private key block screenshots; copied keys are marked sensitive and cleared.
- No database schema changed.
- No secret in the tracked files.

## Dependencies with an advisory and no change

| Library | Advisory | Why it stays |
|---|---|---|
| Guava 33.4.0 | GHSA-xxph-c9ww-hj94 (high) | Needs Java deserialization of untrusted data, which the app does not do. |
| commons-lang3 3.3.1 | GHSA-j288-q9x7-2f5v (moderate) | Recursion in a class-name helper that is not given outside input. |

## Not fixed, and limits

- Accounts created in the app, or signed in with an `nsec` before 2.10.0, keep their key on the
  device, encrypted with an Android Keystore key. A compromised or rooted phone can get at it.
- The app does not show that key: the screen that would is not linked from Settings. An account
  created in the app therefore cannot be backed up. Since 2.10.1 the app no longer creates accounts;
  the ones created earlier are in this position still.
- Relays see the user's IP address unless Tor is on, and always see what is asked of them.
- Answering a relay's authentication request on a contact's message relay tells that relay who is
  writing. This is how NIP-42 works.
- Relay lists from others are filtered by name; a public name resolving to a local address is not
  caught.
- Media is not checked against its Blossom hash after download.
- When a file is copied to the user's other media servers, the app authorizes the hash that the first
  server reports, because a server may legitimately re-encode what it stores. The authorization lasts
  an hour and only allows uploading that one file.
- The worst possible 256 KB note takes a few seconds of background processing to find its links.
- Release builds keep the app's class names, so the APK is easy to read. The source is public anyway.
- If the database of relays and recent searches ever needs a schema change that has no migration, it
  is rebuilt empty (existing behaviour, unchanged). Accounts and keys are stored elsewhere.
- The name of the storage key depends on `config.properties` being present at build time. A build
  made without it cannot read accounts saved by one made with it. CI always writes the file.
- Downloaded Gradle artifacts are not pinned by checksum (no Gradle dependency verification).
- Not security, found along the way: muted hashtags are not applied; sharing a photo from another app
  into OUTKAST does not open the editor; deletion requests from others (NIP-09) are not processed.

## Not examined

- No test on a physical device.
- No end-to-end run against a real Amber, a real bunker or a real wallet in this audit.
- No fuzzing, and no review of the source of third-party libraries or of the built Tor library
  (`libnostr_arti.so`).
- Upstream changes made after the fork point were not reviewed.
