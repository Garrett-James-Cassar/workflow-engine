#!/bin/sh
# soc2.1 proof (make test-approval, part of make fast): deploy.sh refuses a prod deploy without a named APPROVER,
# refuses a bot name, accepts a person, and the release record carries the five required fields.
set -u
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
fail=0
check() { if [ "$2" = "$3" ]; then echo "ok   $1"; else echo "FAIL $1 (got $2, want $3)"; fail=1; fi; }

for target in local compose-ssh; do
  # DEPLOY_HOST is set for compose-ssh so the refusal under test is the only reason to stop.
  out=$(env -u APPROVER DEPLOY_HOST=nobody@127.0.0.1 "$ROOT/deploy/$target/deploy.sh" prod t0 2>&1); rc=$?
  check "$target: prod without APPROVER exits 1" "$rc" 1
  case "$out" in *"needs APPROVER"*) check "$target: says why" yes yes ;; *) check "$target: says why" no yes ;; esac
  out=$(APPROVER=github-actions DEPLOY_HOST=nobody@127.0.0.1 "$ROOT/deploy/$target/deploy.sh" production t0 2>&1); rc=$?
  check "$target: a bot is not an approver" "$rc" 1
done

tmp=$(mktemp -d)
( . "$ROOT/deploy/approval.sh"
  APPROVER="A. Person" GITHUB_RUN_ID=42 RELEASES_DIR="$tmp" record_release prod abc123 >/dev/null )
for f in approver approvedAt commit ciRunId securityReportSha256; do
  grep -q "\"$f\": \"[^\"]\+\"" "$tmp/abc123.json" && r=yes || r=no
  check "release record has $f" "$r" yes
done
grep -q '"approver": "A. Person"' "$tmp/abc123.json" && r=yes || r=no
check "release record names the approver" "$r" yes
( . "$ROOT/deploy/approval.sh"; APPROVER="A. Person"; require_approval prod ) && r=yes || r=no
check "a named person may deploy prod" "$r" yes
( . "$ROOT/deploy/approval.sh"; env -u APPROVER sh -c ". $ROOT/deploy/approval.sh; require_approval staging" ) && r=yes || r=no
check "staging needs no approver" "$r" yes
rm -rf "$tmp"
exit $fail
