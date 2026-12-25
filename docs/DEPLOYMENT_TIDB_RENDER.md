# Deploying FamCura AI — TiDB Cloud + Render

This guide walks through deploying **FamCura AI** using:
- **Database:** [TiDB Cloud Serverless](https://tidbcloud.com/) (MySQL-compatible, TLS/SSL enabled)
- **Backend API:** [Render Web Service (Docker)](https://render.com/) running `backend/carevault/`
- **Frontend UI:** Render Static Site serving `frontend/`

No secrets are stored in Git. All credentials are entered directly in Render's **Environment Variables** dashboard.

---

## Step 1: Set Up TiDB Cloud Serverless

1. Sign in to **TiDB Cloud** → **Create Cluster** → choose **Serverless** (Free tier) and a region close to your Render region (e.g., **Singapore**).
2. Set a strong root password and save it safely (you will paste it into Render only).
3. Once the cluster is ready, open **SQL Editor** (or click **Connect**) and create the database:
   ```sql
   CREATE DATABASE IF NOT EXISTS famcura_db
     CHARACTER SET utf8mb4
     COLLATE utf8mb4_unicode_ci;
   ```
4. Click **Connect** → choose **JDBC** to copy your exact **Host**, **Port** (usually `4000`), and **Username** (usually `<prefix>.root`).
5. Build your Render `DB_URL` using TLS verification (the Docker image already installs `ca-certificates`):
   ```
   jdbc:mysql://<YOUR_TIDB_HOST>:4000/famcura_db?sslMode=VERIFY_IDENTITY&enabledTLSProtocols=TLSv1.2,TLSv1.3
   ```

> **Migrating existing local data?** Run `mysqldump` on your local `carevault_db` and import it into TiDB Cloud's `famcura_db` before going live. Hibernate (`JPA_DDL_AUTO=update`) will automatically create missing tables on an empty `famcura_db`.

---

## Step 2: Generate a Strong Production `JWT_SECRET`

Run in PowerShell on your PC and copy the generated Base64 string:

```powershell
$bytes = New-Object byte[] 32
[System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
[Convert]::ToBase64String($bytes)
```

---

## Step 3: Deploy Backend & Frontend on Render

### Option A — Blueprint (Recommended, deploys both services together)
1. Push your updated repo (including `render.yaml`, `backend/carevault/Dockerfile`, and `backend/carevault/.dockerignore`) to `https://github.com/JayApale-code/FamCura-AI.git`.
2. In **Render Dashboard** → **New +** → **Blueprint** → select `JayApale-code/FamCura-AI`.
3. Fill in the prompted `sync: false` environment variables for **`famcura-api`**:

| Environment Variable | Value |
|---|---|
| `DB_URL` | `jdbc:mysql://<HOST>:4000/famcura_db?sslMode=VERIFY_IDENTITY&enabledTLSProtocols=TLSv1.2,TLSv1.3` |
| `DB_USERNAME` | Your TiDB Cloud username (e.g., `xxxx.root`) |
| `DB_PASSWORD` | Your TiDB Cloud password |
| `JWT_SECRET` | The 32-byte Base64 string from Step 2 |
| `GEMINI_API_KEY` | Your Google AI Studio key (optional until AI phase) |
| `CORS_ALLOWED_ORIGINS` | Your Render frontend URL, **no trailing slash** (e.g., `https://famcura-web.onrender.com`) |
| `MAIL_HOST` | SMTP host (e.g., `smtp.gmail.com` or Brevo/Resend SMTP) |
| `MAIL_PORT` | SMTP port (usually `587`) |
| `MAIL_USERNAME` | SMTP username / email address |
| `MAIL_PASSWORD` | SMTP app password (never your personal login password) |
| `MAIL_FROM` | Sender address shown in verification emails |
| `AUTH_COOKIE_SECURE` | `true` (required for HTTPS cookies on Render) |
| `AUTH_COOKIE_SAMESITE` | `None` (required when `famcura-web` and `famcura-api` are on separate subdomains) |

4. Wait for both **`famcura-api`** and **`famcura-web`** to show **Live**.

### Option B — Manual Services
- **Backend Web Service:**
  - **Runtime:** Docker
  - **Root Directory:** `backend/carevault`
  - **Dockerfile Path:** `./Dockerfile`
  - **Health Check Path:** `/api/v1/health`
  - Add the environment variables from the table above, plus `JPA_DDL_AUTO=update`, `JPA_SHOW_SQL=false`, `STORAGE_PROVIDER=local`, `STORAGE_LOCAL_DIR=/app/uploads`.
- **Frontend Static Site:**
  - **Publish Directory:** `frontend`
  - No build command needed.

---

## Step 4: Connect Live Frontend ↔ Backend URLs

1. Open your backend URL directly to confirm it is live:
   ```
   https://<YOUR-BACKEND>.onrender.com/api/v1/health
   ```
   Expected JSON: `"status": "UP"`, `"service": "FamCura AI"`, `"jwtConfigured": true`.
2. If Render assigned a different backend URL than `https://famcura-api.onrender.com`, update `PROD_API_BASE` in `frontend/js/api.js`, commit, and push—Render will auto-redeploy `famcura-web`.
3. Confirm `CORS_ALLOWED_ORIGINS` on `famcura-api` matches your exact `https://<YOUR-FRONTEND>.onrender.com` URL (no trailing `/`).

---

## Step 5: Smoke-Test Live Application
1. Visit `https://<YOUR-FRONTEND>.onrender.com/index.html` — confirm the **FamCura** animated splash screen renders smoothly.
2. Create a new account via **Create Account** and verify it redirects to **Dashboard**.
3. Add, edit, set primary, search, and delete a **Family Member**.
4. Switch themes (**Light / Dark / System**) and toggle notification/privacy preferences on **Settings**; refresh to confirm persistence in TiDB Cloud.
5. Sign out and sign back in.

---

## Important Free-Tier Notes
- **Cold starts:** Render free Web Services sleep after ~15 minutes of inactivity and take ~30–50 seconds to wake on the first request. `splash.js` and `dashboard.js` automatically use a longer timeout on hosted domains so cold starts complete smoothly.
- **Ephemeral disk:** Local uploads stored in `/app/uploads` reset when a Render free container redeploys or restarts. Before launching document uploads (Phase 4+), switch `STORAGE_PROVIDER` to durable object storage (Cloudflare R2, AWS S3, or Google Cloud Storage).
- **Never commit secrets:** Keep `DB_PASSWORD`, `JWT_SECRET`, and `GEMINI_API_KEY` solely inside Render Environment Variables (and local `application-local.properties`).
