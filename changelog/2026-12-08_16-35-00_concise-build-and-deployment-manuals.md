# Changelog - Concise Build & Deployment Manuals (`2026-12-08`)

## Summary
Added concise, action-oriented Build and Counter Workstation Deployment playbooks for `client-agent` with Mermaid flowcharts, version-bump steps, obfuscation/signing commands, artifact goal tables, and certificate trust setup.

## Changes
- **Added [`supporting-docs/build-manual.md`](../supporting-docs/build-manual.md):** Short step-by-step release playbook covering JDK/Maven/`signtool`/PKI prerequisites, `mvn versions:set` version bumps, `.\deploy\build-signed-release.ps1` commands, Mermaid build diagram, and exact output artifact goals + secret handling rules.
- **Added [`supporting-docs/deployment-manual.md`](../supporting-docs/deployment-manual.md):** Production teller counter deployment playbook (`3. client-agent`) with Mermaid diagram, QMS Web UI agent-client provisioning, pre-install `trust-shared-ca.ps1` / AD GPO registration (`Root`, `CA`, `TrustedPublisher`), `app/config/application.yml` configuration, workstation ACL hardening, and tray token verification.
