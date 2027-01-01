# Workout over Bluetooth Classic

The Vuzix route is opt-in. The application stores one selected bonded address in private preferences. It does not scan or initiate pairing. Secure RFCOMM uses service UUID `93cb085f-eac6-49ff-bbc7-c7c4728d67c8`. Select a trusted phone. Bluetooth authenticates the paired device. The sender string inside an OBJECT frame is compatibility metadata.

The client uses the existing 25,600-byte OBJECT envelope and 20,000-byte result limit. It serializes socket writes and matches receipts on the active connection by request, sender, action, ID and digest. A fresh capability exchange precedes every dynamic delivery. Routine frames pass through the same TemplateService, profile store and replacement policy as Recon. The exported Recon routine receiver ignores broadcasts on Vuzix.

Connection attempts have an eight-second timeout. A failure retries after two seconds, doubling to a maximum of thirty seconds. Pausing an activity closes its link. Reopening the HUD or account screen starts another attempt. Offline results use the existing queue. The original account-aware web fallback still handles missing phone receipts and unavailable bridges. An available phone suppresses automatic direct routine fetches.

Run `checks/run.ps1` with JDK 8. BladeChecks covers device selection, session versions, stale and missing replies, sender and hash mismatches, cancellation and connection replacement. CloudChecks uses synthetic HTTP responses. The handheld test used a paired Vuzix Blade and Android phone with isolated example payloads. Validate live uploads, idle behavior and Recon hardware separately before release.
