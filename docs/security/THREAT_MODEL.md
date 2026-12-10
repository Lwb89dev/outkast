# OUTKAST threat model

Starting assumption: **everything that comes from the network is hostile**, including events with a
valid signature. A signature says who wrote something, not that it is safe or true.

## What is worth protecting

| Asset | Where it lives | What losing it means |
|---|---|---|
| Private key (accounts created in the app before 2.10.1, or imported before 2.10.0) | Encrypted file, key in the Android Keystore | The identity, for good |
| Signer sessions (Amber, bunker) | Encrypted account files | Somebody can ask the signer to sign |
| Wallet connection (NWC) | Encrypted | Money, up to the wallet's own limits |
| Private messages and private replies | Local database, contents encrypted | Private conversations read or made public |
| What gets signed and published | The app's signing path | Words, follows or deletions the user never meant |
| Follow, relay and mute lists | Nostr events and local copy | The user's network hijacked or wiped |
| IP address | Network | Location and identity linked, especially for Tor users |
| Files in the app's private storage | Device | Any of the above leaving the phone |

## Who might attack, and what stands in the way

| Actor | What they control | What they might try | What stops it | What remains |
|---|---|---|---|---|
| A Nostr user | Note and profile text, links, media addresses, invoices | Run code, phish, crash the app, reach the local network, get a payment | No HTML or script engine for content; links and addresses filtered; payments need a tap and a confirmation; input size and depth limits | Social engineering. A link opened in the browser is the browser's business. Spam. |
| A relay | Which events it sends, and when | Forge events, substitute other people's, flood, crash, learn who reads what | Signature and id checked; events must match the question asked; depth limit | It can hide or delay events, and sees the requests and the IP address |
| A Blossom or media server | Bytes served, redirects | Redirect into the local network, serve a hostile file, learn the IP address | Local addresses refused after redirects too; Tor applies to every loader; downloads checked | A decoder bug in Android or a media library. Content is not checked against its hash. |
| A NIP-05 or LNURL server | JSON answers, redirects, invoices | Request forgery into the LAN, huge answers, an invoice for another amount | Public HTTPS only, size limit, amount compared with what was asked | It chooses who gets paid for its own lightning address. That is what the address means. |
| Another app on the phone | Intents to the exported activity | Make OUTKAST upload private files, open screens, trigger signing | Intents are stripped; only other apps' content can be shared in; signing needs permission | Deep links the app declares |
| A remote signer (bunker), or an external one (Amber) | What it returns | Return an event different from the one asked for, or by another key | The answer must be the requested event, signed by the active account | A signer holds the key: a malicious one can do anything with it |
| An app using OUTKAST as its signer (NIP-46) | Requests | Sign or decrypt without consent | Permissions per app, decided inside OUTKAST; nothing approved in advance | Whatever the user chooses to allow |
| A website the app used to consult | Files it serves | Change what is allowed without asking | The app no longer fetches such files | — |
| A compromised library or build step | Code in the APK | Anything | Known advisories block the build; actions pinned; Gradle and tool checksums; secret scan | A library that is malicious and not yet known to be |
| Someone on the network | Traffic | Read or change it | HTTPS and WSS required, except onion and the user's own machine; signatures on events | Sees which servers are contacted unless Tor is on |
| Someone holding the phone | The device | Read keys and messages | Keystore encryption, no cloud backup, screenshots blocked on key screens | An unlocked or rooted phone is not defended against |

## Trust boundaries

```
 other apps ──intents──▶ MainActivity ──sanitized──▶ app
 relays ──events──▶ parse (size, depth) ─▶ id + signature ─▶ matches the filter? ─▶ database ─▶ screen
 servers ──media, JSON──▶ network route (direct / Tor) ─▶ address policy ─▶ decoder
 app ──request──▶ signer (local key | Amber | bunker) ──answer──▶ verified against the request ─▶ relays
 tap ──▶ confirmation ──▶ wallet (NWC)
 apps using OUTKAST to sign ──▶ per-app permissions ─▶ signer
```

## Data flows that matter

1. **Reading.** A relay's event is parsed, verified, matched against what was asked, stored and drawn
   with native views. Nothing in it is executed.
2. **Showing media.** An address from a note goes through the user's network route. Addresses on the
   local network are refused, unless they are the user's own media server.
3. **Publishing.** Only a user action builds an event. The signer's answer is checked before it is
   sent anywhere. An event that refers to a private reply is never signed for public relays.
4. **Paying.** A zap or an invoice tap. The amount in the invoice is compared with what was asked or
   shown. Nothing is paid automatically.
5. **Writing in private.** Messages and private replies are gift-wrapped (NIP-17/59) and sent to the
   recipient's chosen relays.

## Deliberately allowed

Local relays, onion services and self-hosted media servers are legitimate. The limits on local
addresses apply to addresses **other people** put in front of the app, never to what the user types
into settings.

## Out of scope

A compromised or rooted device; the security of the user's relays, signer, wallet and media server;
hiding metadata from relays beyond what Tor and NIP-17 provide.
