# Environment & Secrets Setup Guide (Windows 11 + VS Code)

FamCura AI **never stores passwords, JWT secrets, or Gemini API keys in source code**.
Every secret uses **OS environment variables first**, and falls back to the gitignored `application-local.properties` file for convenient local development.

## Precedence Order (Highest → Lowest)

1. **OS Environment Variables** (`DB_PASSWORD`, `JWT_SECRET`, `GEMINI_API_KEY`, etc.)
2. **`application-local.properties`** (gitignored local fallback)
3. **Defaults in `application.properties`** (safe non-secret defaults only)

---

## Option A: Local Fallback File (Quickest for Local Development)

1. Go to:
   `J:\CareVault AI\backend\carevault\src\main\resources\`
2. Copy `application-local.properties.example` to `application-local.properties`.
3. Fill in your local MySQL password, JWT secret, and Gemini API key.
4. Confirm `application-local.properties` is ignored by Git (already listed in both `.gitignore` files).

---

## Option B: Windows 11 Environment Variables (Recommended)

### Temporary (current PowerShell window only)

```powershell
$env:DB_URL="jdbc:mysql://localhost:3306/famcura_db"
$env:DB_USERNAME="root"
$env:DB_PASSWORD="your_mysql_password"
$env:JWT_SECRET="your_base64_256bit_secret"
$env:GEMINI_API_KEY="your_gemini_api_key"
```

### Permanent (Windows 11 GUI)

1. Press **Win + S** and search for **Edit the system environment variables**.
2. Click **Environment Variables...**
3. Under **User variables**, click **New...** and add:
   - `DB_URL` → `jdbc:mysql://localhost:3306/famcura_db` *(if upgrading from `carevault_db`, follow `docs/DATABASE_MIGRATION_TO_FAMCURA.sql` first)*
   - `DB_USERNAME` → `root`
   - `DB_PASSWORD` → *(your MySQL password)*
   - `JWT_SECRET` → *(a strong Base64 256-bit key)*
   - `GEMINI_API_KEY` → *(your Google AI Studio key)*
4. Click **OK** and **restart VS Code / Antigravity / terminal** so the new values are loaded.

### Generating a Strong JWT Secret (PowerShell)

```powershell
$bytes = New-Object byte[] 32
[System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
[Convert]::ToBase64String($bytes)
```

---

## Option C: VS Code Launch Configuration

If you run Spring Boot from VS Code's **Run and Debug** panel, add an entry in `.vscode/launch.json` (which is already gitignored):

```json
{
  "version": "0.2.0",
  "configurations": [
    {
      "type": "java",
      "name": "FamCura AI Backend",
      "request": "launch",
      "mainClass": "com.famcura.FamCuraApplication",
      "projectName": "famcura",
      "env": {
        "DB_URL": "jdbc:mysql://localhost:3306/famcura_db",
        "DB_USERNAME": "root",
        "DB_PASSWORD": "your_mysql_password",
        "JWT_SECRET": "your_base64_256bit_secret",
        "GEMINI_API_KEY": "your_gemini_api_key"
      }
    }
  ]
}
```

> **Tip:** Never commit `.vscode/launch.json` or `application-local.properties` to GitHub.

---

## Verifying Your Configuration Safely

Start the backend from `J:\CareVault AI\backend\carevault`:

```powershell
.\mvnw.cmd spring-boot:run
```

Then visit or request:

```
GET http://localhost:8080/api/v1/health
```

You should see safe readiness flags (`jwtConfigured: true/false`, `geminiConfigured: true/false`) without any actual secret values exposed.
