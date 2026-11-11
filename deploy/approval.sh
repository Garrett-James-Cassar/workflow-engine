# soc2.1 (fleet SOC2.md CC8.1): sourced by every deploy/<target>/deploy.sh.
#   require_approval <env>      refuses a prod deploy unless APPROVER names a human (exit 1, nothing started)
#   record_release <env> <tag>  writes releases/<tag>.json: approver, UTC time, commit, CI run id, security-report digest
# The records are kept with the evidence bundle (make evidence); releases/ is gitignored.
is_prod() { case "$1" in prod|production) return 0 ;; *) return 1 ;; esac; }

require_approval() {
  if ! is_prod "$1"; then return 0; fi
  if [ -z "${APPROVER:-}" ]; then
    echo "deploy: refused: ENV=$1 needs APPROVER=<name of the human approving this release>" >&2
    exit 1
  fi
  case "$(printf '%s' "$APPROVER" | tr '[:upper:]' '[:lower:]')" in
    ci|bot|github-actions|github-actions*|automation|unknown)
      echo "deploy: refused: APPROVER=$APPROVER is not a person; a named human approves a prod deploy" >&2
      exit 1 ;;
  esac
}

# sha256 over every file under reports/security, in name order; "none" when no report exists.
security_digest() {
  dir="${SECURITY_DIR:-reports/security}"
  if [ -d "$dir" ] && [ -n "$(ls -A "$dir" 2>/dev/null)" ]; then
    (cd "$dir" && find . -type f | LC_ALL=C sort | while read -r f; do shasum -a 256 "$f"; done | shasum -a 256 | cut -d' ' -f1)
  else
    echo none
  fi
}

record_release() {
  out="${RELEASES_DIR:-releases}"
  mkdir -p "$out"
  commit="$(git rev-parse HEAD 2>/dev/null || echo unknown)"
  printf '{\n  "tag": "%s",\n  "env": "%s",\n  "approver": "%s",\n  "approvedAt": "%s",\n  "commit": "%s",\n  "ciRunId": "%s",\n  "securityReportSha256": "%s"\n}\n' \
    "$2" "$1" "${APPROVER:-none (non-prod)}" "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$commit" "${GITHUB_RUN_ID:-local}" "$(security_digest)" > "$out/$2.json"
  echo "deploy: release record $out/$2.json"
}
