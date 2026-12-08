# Changelog - Unified Automated Release Script (`2026-12-08`)

## Summary
Added a turnkey `deploy/release.ps1` automation script for `client-agent` and fixed multi-level ancestor PKI CA auto-discovery so zero-argument releases build, test, obfuscate, sign, and verify end-to-end.

## Changes
- **Added [`deploy/release.ps1`](../deploy/release.ps1):** Automates tool preflight (`mvn`, `java`, `jlink`, `jpackage`, `jarsigner`, `signtool`), dynamic `qms-front/deploy/ca/` discovery, optional SemVer bumps (`-Bump patch|minor|major` or `-Version X.Y.Z`), `mvn test`, hardened signed packaging (`build-signed-release.ps1`), post-build `SHA256SUMS` + `signtool verify /pa` + `jarsigner -verify`, and opt-in `-CommitTag` / `-Push`.
- **Fixed CA Ancestor Lookup ([`deploy/harden-release.ps1`](../deploy/harden-release.ps1), [`deploy/build-signed-release.ps1`](../deploy/build-signed-release.ps1)):** Replaced hardcoded 4-level `..` relative paths with dynamic parent traversal so CA assets resolve without `-CaDir`.
- **Updated Docs:** Highlighted `.\deploy\release.ps1` in [`supporting-docs/build-manual.md`](../supporting-docs/build-manual.md).
