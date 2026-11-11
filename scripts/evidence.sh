#!/bin/sh
# soc2.2 (fleet SOC2.md): make evidence packages what an auditor samples for this commit into
#   $EVIDENCE_DIR/<UTC date>-<short sha>/   (default reports/evidence; gitignored, never committed)
#     ci-summary.json      commit, CI provider run id, who triggered it, the gates that ran
#     security/            reports/security/ (gitleaks/osv/semgrep/trivy/zap output)
#     <app>.nfr.json       the NFR report, when one exists
#     restore.json         the latest restore-drill output (reports/nfr/restore.json)
#     releases/            the prod release records (approver, time, commit) written by deploy.sh
#     MANIFEST.sha256      sha256 of every file above
# CI runs it after `make ci` and keeps the directory as an artifact for at least 400 days.
set -eu
APP=workflow-engine
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
SHA="$(git rev-parse --short HEAD)"
OUT="${EVIDENCE_DIR:-reports/evidence}/$(date -u +%Y-%m-%d)-$SHA"
rm -rf "$OUT"; mkdir -p "$OUT"

printf '{\n  "app": "%s",\n  "commit": "%s",\n  "generatedAt": "%s",\n  "ciProvider": "%s",\n  "ciRunId": "%s",\n  "ciRunUrl": "%s",\n  "triggeredBy": "%s",\n  "gates": ["make ci: security (gitleaks, osv-scanner, Semgrep), Gradle check, web static, api-breaking, Cypress"]\n}\n' \
  "$APP" "$(git rev-parse HEAD)" "$(date -u +%Y-%m-%dT%H:%M:%SZ)" \
  "$([ -n "${GITHUB_RUN_ID:-}" ] && echo github-actions || echo local)" "${GITHUB_RUN_ID:-local}" \
  "${GITHUB_SERVER_URL:-}${GITHUB_REPOSITORY:+/$GITHUB_REPOSITORY}${GITHUB_RUN_ID:+/actions/runs/$GITHUB_RUN_ID}" \
  "${GITHUB_ACTOR:-$(git config user.name 2>/dev/null || echo unknown)}" > "$OUT/ci-summary.json"

if [ -d reports/security ]; then
  mkdir -p "$OUT/security"
  cp -R reports/security/. "$OUT/security/"
else
  echo "evidence: no reports/security (run make security-report first)" >&2
fi
NFR="${NFR_REPORT:-$HOME/.claude/coding-dashboard/status/$APP.nfr.json}"
[ -f "$NFR" ] && cp "$NFR" "$OUT/$APP.nfr.json" || echo "evidence: no $APP.nfr.json (make nfr writes it); skipped" >&2
[ -f reports/nfr/restore.json ] && cp reports/nfr/restore.json "$OUT/restore.json" || echo "evidence: no restore-drill output (make restore-drill); skipped" >&2
[ -d releases ] && { mkdir -p "$OUT/releases"; cp releases/*.json "$OUT/releases/" 2>/dev/null || true; }

(cd "$OUT" && find . -type f ! -name MANIFEST.sha256 | LC_ALL=C sort | while read -r f; do shasum -a 256 "$f"; done > MANIFEST.sha256)
echo "evidence: $OUT ($(wc -l < "$OUT/MANIFEST.sha256" | tr -d ' ') files, manifest $OUT/MANIFEST.sha256)"
