# FamCura AI

**AI-Powered Family Health Management**

*Every Family. Every Health Record. Every Care.*

FamCura AI is a full-stack healthcare management platform built with Java 21, Spring Boot 4.2.1, MySQL 8, Spring Security (JWT), HTML5/CSS3/JavaScript, and the Google Gemini multimodal API.

## Project Structure

- `backend/carevault/` — Active Spring Boot 4.2.1 Maven project (`com.famcura:famcura`)
- `frontend/` — Classic Premium animated & interactive HTML5 / CSS3 / JavaScript UI
- `docs/ENVIRONMENT_SETUP.md` — Windows 11 & VS Code secrets setup guide
- `docs/DATABASE_MIGRATION_TO_FAMCURA.sql` — Safe, non-destructive migration guide from `carevault_db` to `famcura_db`
- `docs/DEPLOYMENT_TIDB_RENDER.md` — Production deployment guide for **TiDB Cloud + Render**
- `render.yaml` & `backend/carevault/Dockerfile` — Render deployment configuration

## Quick Start

1. Configure your database and secrets following [docs/ENVIRONMENT_SETUP.md](docs/ENVIRONMENT_SETUP.md).
2. Run the backend:
   ```powershell
   cd "J:\CareVault AI\backend\carevault"
   .\mvnw.cmd spring-boot:run
   ```
3. Verify health endpoint: `GET http://localhost:8080/api/v1/health`
4. Serve `frontend/` (for example via VS Code Live Server on `http://localhost:5500`) and open `index.html`.

## Development Status

- **Phase 1 — Foundation, Secure Configuration & Core Infrastructure:** Complete
- **Phase 2 — Authentication, JWT & Refresh Tokens:** Complete
- **Phase 3 — Family Member Profiles, User Settings & FamCura Branding:** Complete (controllers, tests, splash screen, reusable loader, Dashboard, Family Members, and Settings UI)
