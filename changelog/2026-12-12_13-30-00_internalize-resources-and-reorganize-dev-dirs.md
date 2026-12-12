# Changelog: Internalize Deliverable Resources & Separate Dev/Build Folders

**Date:** 2026-12-12
**Scope:** `client-agent` directory layout, `pom.xml`, `ClientAgentApplication`, `deploy/{harden-release.ps1, set-agent-credentials.ps1}`, and docs

## Summary of Changes
1. **Separated Non-Deliverable Folders from `config/`:**
   - Moved `logback-spring-dev.xml` to `dev-config/logback-spring-dev.xml` (excluded from `-Phardened` via `qms.dev.config.exclude`).
   - Moved `proguard-client-agent.pro` to `deploy/proguard/proguard-client-agent.pro` and branding assets (`human_queue.ico`, `splash.png`) to `deploy/branding/`.
   - Removed empty `config/images/` and unused root `config/*.ttf` files, removing the empty `config/` directory from the repository.
2. **Internalized Deliverable Resources Inside Code-Signed JAR (`src/main/resources/`):**
   - Moved `application.yml`, `logback-spring.xml`, `logback-spring-prod.xml`, `banner.txt`, and PNG UI/splash assets into `src/main/resources/`.
   - Removed external `file:config/application.yml` / `file:app/config/application.yml` `@PropertySources` from `ClientAgentApplication`.
3. **Hardened Packaging & Provisioning Pipeline (`pom.xml`, `deploy/harden-release.ps1`, `deploy/set-agent-credentials.ps1`):**
   - Replaced `copy-config-to-jpackage-input` with `copy-branding-to-jpackage-input` staging only `splash.png` at `app/splash.png`, enabled `$CheckDevConfigs = $true`, injected `-Dspring.profiles.active=prod` in Stage 1 `jpackage`, enforced zero `installer-input/config/` leaks in `Assert-HardenedIntegrity`, and updated `LocalMachine` vault detection in `set-agent-credentials.ps1`.
4. **Docs:**
   - Updated `GEMINI.md` and `supporting-docs/{agent-configuration-manual.md, deployment-manual.md, hardened-build-and-release-manual.md}`.
