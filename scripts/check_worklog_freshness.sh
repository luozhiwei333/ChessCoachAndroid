#!/usr/bin/env bash
set -euo pipefail

# The latest commit that touched WORKLOG.md is the checkpoint for project continuity.
# Any later repository change means the log may be stale and must be updated.
worklog_commit="$(git log -1 --format='%H' HEAD -- WORKLOG.md)"

if [[ -z "${worklog_commit}" ]]; then
  echo "::error::WORKLOG.md has no commit history. Create and commit the project work log."
  exit 1
fi

stale_files="$(git diff --name-only "${worklog_commit}" HEAD -- . ':!WORKLOG.md' || true)"

if [[ -n "${stale_files}" ]]; then
  echo "::error::Project files changed after the latest WORKLOG.md update."
  echo "Update WORKLOG.md with the changes, commit SHA, tests, CI/APK status, blockers, and next action."
  echo "Unrecorded paths:"
  while IFS= read -r path; do
    [[ -n "${path}" ]] && echo "  - ${path}"
  done <<< "${stale_files}"
  exit 1
fi

echo "WORKLOG.md is current relative to all repository changes."
echo "Latest WORKLOG.md commit: ${worklog_commit}"
