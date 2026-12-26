#!/usr/bin/env bash
# Looks through a results folder for anything that shouldn't be pushed to a public repo.
#
#   ./lab/scrub-check.sh lab-runs/2026-12-27            report what it finds
#   ./lab/scrub-check.sh lab-runs/2026-12-27 --fix-paths  also turn /Users/<you>/... into ~/...
#
# Exit code 0: nothing that must be fixed. 1: something must be fixed before pushing.
# Tokens and keys must never be pushed. Email and IP addresses are listed for you to look at:
# most are harmless (public pages the research swarm read, version numbers), but check them.

set -u
dir="${1:-}"
fix=0
[ "${2:-}" = "--fix-paths" ] && fix=1
if [ -z "$dir" ] || [ ! -d "$dir" ]; then
  echo "Usage: $0 <results folder> [--fix-paths]" >&2
  exit 2
fi

must=0
show() {   # label, extended regex, must-fix (1) or look (0)
  local hits count
  hits=$(grep -rInE -- "$2" "$dir" 2>/dev/null | cut -c1-200)
  if [ -n "$hits" ]; then
    count=$(printf '%s\n' "$hits" | wc -l | tr -d ' ')
    if [ "$3" = 1 ]; then echo "MUST FIX: $1 ($count lines)"; must=1; else echo "LOOK AT: $1 ($count lines)"; fi
    printf '%s\n' "$hits" | head -20 | sed 's/^/    /'
    [ "$count" -gt 20 ] && echo "    ... and $((count - 20)) more"
    echo
  fi
}

if [ $fix = 1 ]; then
  grep -rlE '/Users/[^/[:space:]"]+' "$dir" 2>/dev/null | while IFS= read -r f; do
    perl -pi -e 's#/Users/[^/\s"]+#~#g' "$f"
  done
  echo "Replaced /Users/<name> with ~ in the results."
  echo
fi

show "GitHub tokens"         'github_pat_[A-Za-z0-9_]{20,}|gh[pousr]_[A-Za-z0-9]{30,}' 1
show "API keys"              '(BRAVE_API_KEY|OLLAMA_API_KEY|GITHUB_TOKEN)[=:][[:space:]]*[^[:space:]]+|sk-[A-Za-z0-9_-]{20,}|AKIA[0-9A-Z]{16}' 1
show "private key blocks"    'BEGIN [A-Z ]*PRIVATE KEY' 1
show "your home folder path" '/Users/[^/[:space:]"]+' 1
show "email addresses"       '[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}' 0
show "IP addresses"          '(^|[^0-9.])([0-9]{1,3}\.){3}[0-9]{1,3}([^0-9.]|$)' 0

if [ $must = 0 ]; then
  echo "Nothing that must be fixed. Look over anything listed above, then push."
else
  echo "Fix the MUST FIX lines before pushing (--fix-paths handles home folder paths)."
  echo "For a token or key: delete that run's folder, revoke the token or key, and run it again."
fi
exit $must
