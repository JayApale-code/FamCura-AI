# Web Push Setup for Background Medication Reminders

FamCura AI ships with a full RFC 8291 (`aes128gcm`) + VAPID (RFC 8292) Web Push architecture built with pure Java 21 crypto (no external dependencies) and a browser Service Worker (`frontend/sw.js`).

## Delivery Modes

| Mode | Works When App Tab Is Open | Works When Browser Is Closed | Extra Setup Required |
| :--- | :---: | :---: | :--- |
| In-App Banner & Alert Chime | Yes | No | None |
| Browser Notification API | Yes (with permission) | No | Click **Enable Browser Notifications** |
| Web Push (Service Worker + VAPID) | Yes | Yes (when host runs continuously) | Set `VAPID_PUBLIC_KEY`, `VAPID_PRIVATE_KEY`, `VAPID_SUBJECT` |

## Generating VAPID Keys (One-Time)

Using Node.js (or any VAPID key generator):

```bash
npx web-push generate-vapid-keys
```

Set these **environment variables** on your backend (Render → `famcura-api` → Environment, or in your local gitignored `application-local.properties`):

```properties
VAPID_PUBLIC_KEY=<65-byte uncompressed P-256 public key in Base64URL>
VAPID_PRIVATE_KEY=<32-byte P-256 private scalar in Base64URL>
VAPID_SUBJECT=mailto:your-email@example.com
```

> **Security Note:** Never commit `VAPID_PRIVATE_KEY` to Git.
> **Hosting Note:** On Render's free tier, the backend sleeps after inactivity. Reliable closed-browser reminders require either keeping the backend awake or using an always-on instance.
