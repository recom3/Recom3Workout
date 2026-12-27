# Direct Wi-Fi fallback

UI follow-up **0.1.17 / code 18**: account inputs use explicit light backgrounds
and dark text with a focus outline, labels and 18sp lettering. Only this activity
uses Holo Light for a compatible cursor and buttons. IME fullscreen extraction is
disabled and the soft keyboard does not open automatically on activity entry.
This follows a Blade test where Android confirmed a focused EditText, a live input
connection and a recognized Bluetooth keyboard, while the user could not see typed
characters. Contrast is a suspected cause, not a proven diagnosis. The 0.1.16 APK
installed and opened on Blade API 22 over Wi-Fi; successful text entry, real login,
TLS and cloud synchronization remain unconfirmed until the user repeats the test.

Workout 0.1.16 / versionCode 17 adds an optional direct client of the existing
Recom3 API. Java 7, min/target API 16, Recon OBJECT, sensor detection, local
calibration, session/CSV formats and ROUTINE_V2 remain in place. No server, ICE3,
Web, dependency, service, workflow or deployment changes are included.

## User flow

1. Connect the glasses to Wi-Fi through the device settings.
2. Pause Workout, open the menu and choose **Sign in to Recom3 Web (Wi-Fi)**.
3. Enter the existing account email/password using a device or paired keyboard.
   **Sign in & enable Wi-Fi** explicitly enables upload of pending local results
   to this account. The native form scrolls and accepts normal DPAD/OK navigation.
4. Workout tries ICE3 first. If it cannot obtain a bridge receipt, it tries HTTPS
   when active connectivity is Wi-Fi. No separate mobile-data route is used.
5. A downloaded routine uses the existing review screen. OK accepts its complete
   snapshot; an active workout retains its goals. Back leaves it for later.
6. **Sync now** retries results and checks the routine; **Sign out** removes the
   token and retains all workout data and historical receipts.

A summary needing credentials displays **Web sign-in required · saved locally**;
its brief notice points to the menu. Login is not opened automatically during a
set. A successful API receipt displays **Stored on Recom3 Web**. A Recon receipt
still means only **Stored in ICE3 · phone local**, not confirmed cloud storage.

Startup, completed sessions, observed connectivity changes and the foreground
one-minute retry schedule initiate work on the existing process worker. There is
no background service/alarm or guarantee of synchronization after process death.
Routine polling is limited to once per minute; Sync now requests a fresh check.
An available bridge suppresses direct routine fetching: ICE3 retains its existing
user-initiated send workflow. On hardware without a Recon service the fresh probe
times out, then the same fallback proceeds.

## Existing HTTP contract

All requests use the fixed origin `https://www.recom3.com/api/`. Redirects are
disabled. There is no configurable server, trust-all manager, custom hostname
verifier, HTTP downgrade, cookie storage or credential in URLs/logs.

| Operation | Existing request | Accepted success |
| --- | --- | --- |
| Login | `POST login`, JSON `username` (email), `password` | HTTP 200, raw JWT returned by the existing JSON login route |
| Routine | `GET me/workout/template/v2`, bearer JWT, `Accept: application/vnd.recom3.workout-routine+json; version=2` | HTTP 200 and that vendor Content-Type, complete `schemaVersion/catalog/routine` bundle |
| Result | `POST me/workout/sessions`, bearer JWT, original JSON body | HTTP 200/201 and validated `sessionId/status/payloadSha256/result/revision` receipt |

Login matches the inspected API's legacy 50-UTF-8-byte password limit. Its token
contains `user_id` and `exp`; those claims scope local state and determine when to
ask for sign-in. This client does not validate JWT signatures itself or authorize
owners from claims: the HTTPS server validates the bearer on every private call.
No owner field is added to result or routine JSON. The existing login provides no
usable refresh token: expiry or HTTP 401 requires another login. A lost login
response does not persist credentials.

The token is stored under app-private `files/web-account/token`, with atomic
write/recovery. The manifest disables backups. Nothing writes credentials to CSV,
external storage, preferences, bundles, intents or logs. Password inputs disable
view-state saving and the account window uses FLAG_SECURE. Temporary password
arrays/request buffers are cleared; Java/UI strings cannot guarantee heap erasure.
**API 16 storage relies on Android UID isolation; the token is not encrypted at
rest by this implementation.** It does not claim hardware-backed credential
protection or protection against a rooted/unlocked device. Logout durably writes
an empty credential record. A damaged credential requires sign-in; workouts are
not cleared. Concurrent logout invalidates an in-progress login response.

## Payloads, receipts and corrections

The existing v1 queue and v2 outbox remain authoritative. Original saved JSON is
sent without reserialization, conversion, clamping, fragmentation or catalog
reconstruction. The HTTP result cap remains **20,000 bytes**. Routine parsing
retains the existing **16,402-byte** bound and all dynamic catalog/reference limits.
Login/receipt responses are bounded to 8,192 bytes; requests have 5-second connect
and read timeouts and a separate 10-second response-read budget. Existing batch
entry limits remain; a final blocking request may extend a batch's elapsed time.

Cloud receipts live separately in `files/web-results/<UUID>.receipt`: owner,
confirmed original-byte hash/revision, and an uncertain in-flight hash. They never
create or reinterpret ICE3 phone receipts. HTTP success alone does not confirm a
result: ID, SHA-256, stored status, revision/result transition and optional ETag
must all match. Original payloads/CSVs are retained on success and failure.

An identical retry after a lost response sends the same body/precondition and
accepts the API's matching `unchanged` receipt. A correction with a known local
server receipt sends `If-Match: "workout-session-N"` and requires revision N+1.
No history query guesses a revision and no old correction adopts a newer revision.
Cancellation or account change prevents confirming a newer local payload using an
older response. A pending result is bound to the direct account on its first
upload attempt; switching accounts cannot appropriate it. Bound results also
avoid later forwarding through a bridge whose account identity is unavailable.
Unbound results retain bridge-first behavior. Already phone-confirmed results
remain the phone's upload responsibility; this does not promote them to cloud.

**Conservative conflict cases remain local and require review:**

- The payload changes after an upload whose receipt was lost or invalid.
- The API returns 409/428, including an independently uploaded/corrected UUID.
- A result was bound to a different direct account.

This release deliberately has no force-overwrite, account-rebinding or automatic
history reconciliation control. Sign back in to the original account and retry
unchanged bytes where possible; otherwise retain the CSV/outbox for a separately
reviewed recovery. No result or server revision is deleted/regenerated to escape
a conflict. HTTP 413/other rejection never displays a stored confirmation.

Direct routine receipt shares TemplateService, TemplateStore, local profiles and
RoutineConsent with Bluetooth. A different direct account needs the existing
**Replace synced routine** confirmation before replacing the saved context. That
confirmation does not switch the active workout. The saved dictionary/routine is
still usable offline. No calibration is downloaded or uploaded by this feature.

## Local validation and outstanding hardware work

`checks/run.ps1` includes production CloudApi, credentials/receipts, DirectWebSync,
worker, bridge probe and template import, substituting only network/server/Android
boundaries. It exercises original Dips bytes, v1, bridge priority, fallback,
restart, login/logout/expiry, account isolation, unchanged retries, corrections,
lost/invalid receipts, preconditions, oversized results, cancellations and routine
consent. Existing sensor, session, dynamic model, broadcast and HUD checks remain.
No synthetic result is submitted to production by these tests.

Executed locally: **423 checks passed** (337 existing and 86 Wi-Fi/account/HTTP
checks). The candidate APK was built using the actual API 16 SDK, with min/target
16, no testOnly/debuggable attribute, and a verified API-16 v1 signature. Its
certificate matches the prior 0.1.15 APK. This is local implementation validation;
it is not a device install or a successful production workout upload.

All app/UI sources must also compile against the actual API 16 android.jar; an
APK signature and manifest check is separate from network/device acceptance.
WorkoutTls enables only platform-supported TLS 1.2/1.3, retaining platform trust
and hostname checks. Old Jet TLS providers, CA stores, device clock, server cipher
compatibility and Wi-Fi stability still need physical testing. There is no bypass
if the original device cannot establish a trusted TLS connection.

Blade is a portability target, **not validated hardware support**. This change
does not implement its launcher, input SDK or sensor adaptation. Readability,
on-device keyboard/pairing, physical controls, Wi-Fi/TLS login, routine preview,
live fallback and independently verified real cloud upload remain acceptance work.
The original 0.1.16 implementation did not update a device. Subsequent explicitly
authorized UI/HTTPS testing installed candidates on a separate Blade API 22.
The previously pending Jet workout is not accessed or marked synchronized.

## Legacy Android HTTPS trust

Version **0.1.18 / code 19** addresses a reproduced Blade TLS failure:
`SSLHandshakeException / CertPathValidatorException: Trust anchor for certification
path not found`. The device was already on Wi-Fi; its clock matched the PC.
An anonymous HTTPS request using the original client failed before receiving HTTP.
No account credentials, bearer or session data were used by this diagnostic.

The server's public chain was independently validated by Windows and led to ISRG
Root X1 through the current Let's Encrypt intermediate/cross-signed chain. The
root was downloaded separately from the [official CA publication](https://letsencrypt.org/certs/isrgrootx1.pem)
and checked against its [published certificate identity](https://letsencrypt.org/certificates/):
SHA-256 `96bcec06264976f37460779acf28c5a7cfe8a3c0aae11a8ffcee05c0bddf08c6`.
Only this public root is bundled in WorkoutTrust; there is no private key, server
leaf pin or downloaded executable trust policy.

Workout's per-connection SSL factory preserves the platform roots and adds the
verified root using the platform X509 TrustManagerFactory/PKIX implementation.
The normal certificate-chain validation is performed by either the platform or
supplementary manager, with explicit certificate validity checks. Unknown chains
still fail. Default hostname verification and TLS 1.2/1.3 restrictions remain.
No global SSL defaults, system CA store, other application or network settings
are modified. The fixed API origin and bearer/redirect rules are unchanged.

With the same corrected trust factory on the physical Blade, the anonymous HTTPS
request returned **401**, as expected without a token. This establishes trusted
HTTPS reachability to the API. It does not establish correct account credentials,
authenticated login, a downloaded routine or a stored real workout. Those remain
separate user tests. The account screen now distinguishes TLS failures from its
generic connection/account error. Original Jet TLS acceptance remains untested.

The final 0.1.18 code passed **439 local checks**: the prior 423 and 16 offline
trust-composition checks, including preservation of global SSL/hostname defaults,
platform trust, rejection of unrelated CA paths, missing chain/auth data and
delegation failures. The APK compiles against API 16, retains its signing
certificate and verifies v1 without testOnly/debuggable. It was installed with
data-preserving replacement on the authorized Blade. Real login is still pending.
