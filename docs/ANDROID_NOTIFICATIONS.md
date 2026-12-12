# Android system notifications

OUTKAST reads notifications from Nostr relays and delivers them locally to Android. It does not
register with Firebase, Google Play Services, or a centralized push server.

## Why enabled notifications previously produced no Android alerts

`POST_NOTIFICATIONS` and the account/category switches were present, but the relay-only migration
had replaced push-token registration with a no-op without installing a replacement delivery path.
The notifications repository populated the in-app inbox; nothing converted those rows into Android
notifications. Direct-message subscriptions also stopped when the UI paused. The NIP-17 live
filter started at the current second, excluding correctly backdated NIP-59 gift wraps.

The connected Pixel also had `RUN_ANY_IN_BACKGROUND=ignore`: Android demoted the listening
service on Home even with `POST_NOTIFICATIONS` granted and a battery-optimization exemption.
This separate background restriction was cleared for OUTKAST. The settings screen now detects
both restrictions and offers the appropriate Android settings page.

## Delivery

- `RelayNotificationCoordinator` starts `RelayNotificationService` when notifications are enabled.
  The service listens for every enabled local account, continues without a visible Activity, uses
  `START_STICKY`, and restarts after boot/unlock or package replacement. Hilt injects repository
  handles lazily: Android foreground promotion happens before Room/relay initialization on IO,
  including on a cold process start. Repeated start requests also promote an existing service again.
  Its ongoing notification indicates relay listening is active.
- Public interactions use the same validated event derivation/persistence as the inbox. NIP-04
  messages have a live subscription; NIP-17 messages retain their two-day gift-wrap window and
  are decrypted through the existing transport. Profile zaps qualify without an `e` target.
- Inbox rows and incoming decrypted messages are observed separately from network collection.
  A failure in one stream cannot cancel the others. Individual relay connections retry after an
  offline first connection, and streams periodically renew to pick up configuration changes.
- Each notification category has its own Android channel. System switches are independent of
  the in-app inbox filters; follow-only DM/reaction preferences, mutes and stranger filters apply.
  Notification taps select the owning account before opening the inbox or DM conversation.
- `NotificationDeliveryStore` persists per-account event receipts. Restarting, reconnecting,
  re-fetching, or changing the timestamp of an existing follow row does not alert twice. Enabling
  notifications starts at the time of enablement instead of replaying the entire historical inbox.
  An Android permission/channel rejection remains retryable on the next observation.
- Delivery is paced across all accounts to avoid Android's notification enqueue rate limit. At
  most forty event notifications remain in the tray; older tray entries are retired before new
  ones arrive. The complete history remains in the in-app inbox. Receipts are bounded separately.
- Optional NWC-02 payment notifications use the wallet connection's relay and key. Both legacy
  kind 23196 and NIP-44 kind 23197 are accepted, with wallet signature/recipient validation and
  payment-hash deduplication. The wallet must support and authorize these notifications.

Android notification permission and enabled category channels are still required. For prompt
screen-off delivery, Settings → Notifications offers Android's battery exemption request. Force
stop, loss of connectivity, device shutdown, and relay retention can interrupt delivery; a
foreground service does not override an explicit Android force stop. No private message text is
shown on the lock screen.

The `specialUse` foreground-service type describes continuous, user-enabled relay listening. It
avoids misclassifying this as a finite `dataSync` job, which has a runtime limit on recent Android.
See [Android foreground-service types](https://developer.android.com/develop/background-work/services/fgs/service-types)
and [NIP-59](https://github.com/nostr-protocol/nips/blob/master/59.md).

## Verification

Focused app tests cover category preferences, per-account deduplication across store recreation,
failed delivery retries, same-second distinct events, disabled accounts, and relay reconnection.
Repository tests include profile zaps and the existing notification/DM persistence regressions.
NWC tests use real encryption and reject wrong signers, recipients, signatures and payloads.

```bash
./gradlew :app:testDebugUnitTest \
  --tests 'net.primal.android.core.push.*' \
  --tests 'net.primal.android.networking.relays.RelayPoolTest'
./gradlew :data:caching:repository:desktopTest :data:wallet:remote-nwc:desktopTest
```

The opt-in device smoke test runs the real foreground service, Room and Android NotificationManager
with a temporary identity. It injects every supported inbox notification type, imports a signed
reaction and a real encrypted NIP-04 message, imports a validated NIP-17 rumor fixture, checks
channel selection/private visibility, and verifies that a dismissed event is not replayed. It
runs with the Activity in the background and the display off, publishes no test events, and
removes its temporary account/rows/notifications in `finally`.

`-Poutkast.testBuildType=altRelease` builds a signed, non-debuggable, unshrunk instrumentation
target so the installed account encryption format is preserved and JUnit remains available.
This option does not change ordinary production builds.

```bash
./gradlew :app:assembleAltRelease :app:assembleAltReleaseAndroidTest \
  -Poutkast.testBuildType=altRelease
adb install -r app/build/outputs/apk/altRelease/outkast-2.11.0-arm64-v8a.apk
adb install -r app/build/outputs/apk/androidTest/altRelease/app-altRelease-androidTest.apk
adb shell am instrument -w \
  -e class net.primal.android.core.push.SystemNotificationsDeviceTest \
  -e outkast.systemNotificationSmoke true \
  com.librenostr.android.test/androidx.test.runner.AndroidJUnitRunner
```

Restore the normal optimized APK after instrumentation:

```bash
./gradlew :app:assembleAltRelease
adb install -r app/build/outputs/apk/altRelease/outkast-2.11.0-arm64-v8a.apk
```

### Local verification, 2026-12-12

- Pixel 10, Android 17 / API 37; existing notification permission was already granted.
- 43 focused app tests, 417 caching-repository tests, and 13 NWC tests passed.
- Device run: `OK (3 tests)` in 22.834 s. All 20 inbox notification types reached Android while
  the display was asleep, as did NIP-04 and NIP-17 message fixtures. The rerun also asserted that
  Android still classified the service as foreground after Home/screen-off. Signed reaction import,
  dismissal/replay deduplication and gift-wrap privacy passed. Temporary data was removed.
- Normal optimized `altRelease` assembled successfully. Its signing certificate matches the
  installed release, so installation is an in-place update with account storage retained.
- Full app Detekt still reports pre-existing findings in unrelated files (including navigation,
  thread/note UI, algorithm creation and theme shapes); it reports no findings in the new
  notification delivery classes. This pre-existing static-analysis debt was not changed here.

Final optimized-device checks also passed after clearing the separate Android background
restriction: foreground promotion took 1.70 s after installation and 1.79/1.78 s on two fresh
process launches. The same process and foreground service remained stable, including after Home
and display-off. The instrumentation APK was uninstalled; only the normal signed OUTKAST APK
remains installed. Android reports `POST_NOTIFICATIONS` granted and `RUN_ANY_IN_BACKGROUND=allow`.

### Per-category controls

Settings → Notifications lists independent Android delivery switches for Likes, Comments, Zaps,
Direct Messages and New Followers, followed by Reposts, Mentions and Wallet Transactions.
Changes are saved immediately for the account that issued them. Updating a system category does
not rewrite the in-app inbox filters, other categories or future settings. Account updates read
DataStore under the write mutex so rapid changes cannot overwrite a more recent write.
