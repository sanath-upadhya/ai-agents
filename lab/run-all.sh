#!/usr/bin/env bash
# Runs the agents in this repo on local models, one agent and one model at a time, and saves
# everything each run produces (answers, thinking, traces, timings) under lab-runs/<date>/.
# See lab/README.md. Written for the bash 3.2 that ships with macOS.
#
#   ./lab/run-all.sh --check                  setup check + a few-second smoke test per model
#   ./lab/run-all.sh --stage eval             sitting 1: model-eval
#   ./lab/run-all.sh --stage agents           sitting 2: the other agents
#   ./lab/run-all.sh --only incident-triage   one run name from agents.conf (every model)
#   ./lab/run-all.sh --models a,b             only these models
#   ./lab/run-all.sh --redo                   run again even what already finished
#   ./lab/run-all.sh --new                    start a new results folder instead of reusing
#
# Runs that already finished in the current results folder are skipped, so running the same
# command again (or with --resume, which means the same) picks up where it stopped.

set -u

DEFAULT_MODELS="qwen3.8:27b,nemotron-cascade3,qwen3.5:9b,lfm2.5:8b"

LAB_DIR="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$LAB_DIR/.." && pwd)"
CONF="${LAB_CONF:-$LAB_DIR/agents.conf}"
MVN="${LAB_MVN:-mvn}"
OLLAMA_URL="${OLLAMA_URL:-http://localhost:11434}"
SEARXNG_URL="${SEARXNG_URL:-http://localhost:8080}"
QA_REPO="${CODEBASE_QA_REPO:-$HOME/code/churn-of-ages}"
RUNS_ROOT="${LAB_RUNS_ROOT:-$REPO/lab-runs}"

STAGE=""
ONLY=""
MODELS="${LAB_MODELS:-$DEFAULT_MODELS}"
CHECK=0
REDO=0
NEW=0

usage() { sed -n '2,17p' "$0" | sed 's/^# \{0,1\}//'; }

while [ $# -gt 0 ]; do
  case "$1" in
    --check) CHECK=1 ;;
    --stage) STAGE="${2:-}"; shift ;;
    --only) ONLY="${2:-}"; shift ;;
    --models) MODELS="${2:-}"; shift ;;
    --resume) ;;
    --redo) REDO=1 ;;
    --new) NEW=1 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage >&2; exit 2 ;;
  esac
  shift
done

if [ "$CHECK" = 0 ] && [ -z "$STAGE" ] && [ -z "$ONLY" ]; then
  echo "Say what to run: --check, --stage eval, --stage agents or --only <name>." >&2
  usage >&2
  exit 2
fi
case "$STAGE" in ""|eval|agents) ;; *) echo "--stage is eval or agents" >&2; exit 2 ;; esac

# Keep the Mac awake for the whole run: start again under caffeinate unless it's already there.
if [ "$CHECK" = 0 ] && [ -z "${LAB_CAFFEINATED:-}" ] && command -v caffeinate >/dev/null 2>&1; then
  export LAB_CAFFEINATED=1
  exec caffeinate -i "$0" ${STAGE:+--stage "$STAGE"} ${ONLY:+--only "$ONLY"} --models "$MODELS" \
    $( [ "$REDO" = 1 ] && echo --redo ) $( [ "$NEW" = 1 ] && echo --new )
fi

say()  { printf '%s  %s\n' "$(date '+%H:%M:%S')" "$*"; }
warn() { printf '%s  WARNING: %s\n' "$(date '+%H:%M:%S')" "$*" >&2; }
safe() { printf '%s' "$1" | tr ':/' '__'; }                  # qwen3.8:27b -> qwen3.8_27b
trim() { printf '%s' "$1" | sed 's/^[[:space:]]*//;s/[[:space:]]*$//'; }
json() { printf '%s' "$1" | sed 's/\\/\\\\/g;s/"/\\"/g' | tr '\n\t' '  '; }   # a JSON string body
now()  { date -u '+%Y-%m-%dT%H:%M:%SZ'; }
epoch() { perl -MTime::HiRes=time -e 'printf "%.3f", time'; }
# Put a millisecond timestamp in front of every line (the graph replay uses these).
stamp() { perl -MTime::HiRes=time -MPOSIX=strftime -ne 'BEGIN{$|=1} $t=time; printf "%s.%03d %s", strftime("%Y-%m-%dT%H:%M:%S", localtime $t), ($t-int $t)*1000, $_'; }

in_list() { case ",$2," in *",$1,"*) return 0 ;; *) return 1 ;; esac; }

conf_lines() { grep -v '^[[:space:]]*#' "$CONF" | grep -v '^[[:space:]]*$'; }
field() { trim "$(printf '%s' "$1" | cut -d'|' -f"$2")"; }
args_of() { trim "$(printf '%s' "$1" | cut -d'|' -f7-)"; }

ollama_up() { curl -sf -m 5 "$OLLAMA_URL/api/tags" >/dev/null 2>&1; }
model_present() { curl -sf -m 10 "$OLLAMA_URL/api/tags" 2>/dev/null | grep -q "\"name\":\"$1\(:latest\)\{0,1\}\""; }

# ---------------------------------------------------------------- smoke test
# Two tiny requests: one must come back as a tool call, one as JSON. Prints "tools json",
# "json" or "none". Thinking is off here so it takes seconds; the first call may also load the
# model, which can take a minute for a 19 GB one.
smoke() {
  local model="$1" r tools=0 jsonok=0
  r=$(curl -s -m 600 "$OLLAMA_URL/api/chat" -d "{\"model\":\"$model\",\"stream\":false,\"think\":false,
    \"messages\":[{\"role\":\"user\",\"content\":\"What time is it in Tokyo? Use the get_time tool.\"}],
    \"tools\":[{\"type\":\"function\",\"function\":{\"name\":\"get_time\",\"description\":\"Current time in a city\",
      \"parameters\":{\"type\":\"object\",\"properties\":{\"city\":{\"type\":\"string\"}},\"required\":[\"city\"]}}}],
    \"options\":{\"num_predict\":256}}" 2>/dev/null)
  if printf '%s' "$r" | grep -q '"think".*not support\|does not support thinking'; then
    r=$(curl -s -m 600 "$OLLAMA_URL/api/chat" -d "{\"model\":\"$model\",\"stream\":false,
      \"messages\":[{\"role\":\"user\",\"content\":\"What time is it in Tokyo? Use the get_time tool.\"}],
      \"tools\":[{\"type\":\"function\",\"function\":{\"name\":\"get_time\",\"description\":\"Current time in a city\",
        \"parameters\":{\"type\":\"object\",\"properties\":{\"city\":{\"type\":\"string\"}},\"required\":[\"city\"]}}}],
      \"options\":{\"num_predict\":256}}" 2>/dev/null)
  fi
  printf '%s' "$r" | grep -q '"tool_calls"' && printf '%s' "$r" | grep -q 'get_time' && tools=1
  r=$(curl -s -m 600 "$OLLAMA_URL/api/chat" -d "{\"model\":\"$model\",\"stream\":false,\"format\":\"json\",
    \"messages\":[{\"role\":\"user\",\"content\":\"Reply with this JSON and nothing else: {\\\"ok\\\": true}\"}],
    \"options\":{\"num_predict\":64}}" 2>/dev/null)
  printf '%s' "$r" | grep -q '\\"ok\\"' && jsonok=1
  if [ $tools = 1 ] && [ $jsonok = 1 ]; then echo "tools json"
  elif [ $jsonok = 1 ]; then echo "json"
  elif [ $tools = 1 ]; then echo "tools"
  else echo "none"; fi
}

unload() { curl -s -m 60 "$OLLAMA_URL/api/generate" -d "{\"model\":\"$1\",\"keep_alive\":0}" >/dev/null 2>&1 || true; }

searxng_ok() { curl -sf -m 10 "$SEARXNG_URL/search?q=test&format=json" 2>/dev/null | grep -q '"results"'; }
searxng_start() {
  searxng_ok && return 0
  command -v docker >/dev/null 2>&1 || return 1
  docker start searxng >/dev/null 2>&1 || return 1
  local i=0; while [ $i -lt 30 ]; do searxng_ok && return 0; sleep 2; i=$((i+1)); done
  return 1
}
searxng_stop() { command -v docker >/dev/null 2>&1 && docker stop searxng >/dev/null 2>&1 || true; }

# ---------------------------------------------------------------- checks
problems=0
need() { if command -v "$1" >/dev/null 2>&1; then say "ok: $1"; else warn "$1 is missing. $2"; problems=$((problems+1)); fi; }

check_setup() {
  say "Checking your setup..."
  need java "Install Java 21+: brew install openjdk@21"
  need "$MVN" "Install Maven: brew install maven"
  need git "Install git: brew install git"
  need curl ""
  need perl ""
  if command -v java >/dev/null 2>&1; then
    local v; v=$(java -version 2>&1 | grep -o 'version "[0-9]*' | grep -o '[0-9]*$')
    if [ -n "$v" ] && [ "$v" -lt 21 ]; then warn "Java is $v; the agents need 21 or newer."; problems=$((problems+1)); fi
  fi
  if ollama_up; then say "ok: Ollama answers at $OLLAMA_URL"
  else warn "Ollama isn't answering at $OLLAMA_URL. Start it (brew services start ollama, or open the app)."; problems=$((problems+1)); fi
  local m
  for m in $(printf '%s' "$MODELS" | tr ',' ' '); do
    if model_present "$m"; then say "ok: model $m"; else warn "model $m isn't in ollama list"; problems=$((problems+1)); fi
  done
  if conf_lines | grep -q 'codebase-qa'; then
    if model_present nomic-embed-text; then say "ok: model nomic-embed-text"; else warn "codebase-qa needs: ollama pull nomic-embed-text"; problems=$((problems+1)); fi
    if [ -d "$QA_REPO/.git" ]; then say "ok: codebase-qa repo at $QA_REPO"
    else warn "codebase-qa needs a clone at $QA_REPO (or set CODEBASE_QA_REPO)"; problems=$((problems+1)); fi
  fi
  if [ "$STAGE" != "eval" ] && conf_lines | grep -q 'company-research-swarm'; then
    if searxng_start; then say "ok: SearXNG answers JSON at $SEARXNG_URL"; searxng_stop
    else warn "SearXNG isn't answering JSON at $SEARXNG_URL (needed by the research swarm, sitting 2). See company-research-swarm/README.md"; problems=$((problems+1)); fi
  fi
  if [ -z "${GITHUB_TOKEN:-}" ]; then warn "GITHUB_TOKEN isn't set. Sitting 2 works without it, but GitHub may limit how much it can read."; fi
  if command -v pmset >/dev/null 2>&1 && ! pmset -g batt | grep -q "AC Power"; then warn "The Mac is on battery. Plug in the charger for the real runs."; fi
  local f
  say "Compiling every agent once, so Maven has its downloads before the night..."
  for f in $(conf_lines | cut -d'|' -f2 | sed 's/[[:space:]]//g' | sort -u); do
    if (cd "$REPO/$f" && "$MVN" -q -DskipTests compile >/dev/null 2>&1); then say "ok: $f compiles"
    else warn "$f didn't compile; run: cd $f && mvn -q compile"; problems=$((problems+1)); fi
  done
}

# ---------------------------------------------------------------- results folder
choose_dir() {
  mkdir -p "$RUNS_ROOT"
  local cur=""
  [ -f "$RUNS_ROOT/.current" ] && cur=$(cat "$RUNS_ROOT/.current")
  if [ "$NEW" = 1 ] || [ -z "$cur" ] || [ ! -d "$RUNS_ROOT/$cur" ]; then
    cur=$(date '+%Y-%m-%d')
    [ -d "$RUNS_ROOT/$cur" ] && [ "$NEW" = 1 ] && cur="$cur-$(date '+%H%M')"
    mkdir -p "$RUNS_ROOT/$cur"
    printf '%s\n' "$cur" > "$RUNS_ROOT/.current"
  fi
  OUTDIR="$RUNS_ROOT/$cur"
}

machine_info() {
  local f="$OUTDIR/machine.json" chip mem os ov
  chip=$(sysctl -n machdep.cpu.brand_string 2>/dev/null || uname -m)
  mem=$(sysctl -n hw.memsize 2>/dev/null || echo 0)
  os=$(sw_vers -productVersion 2>/dev/null || uname -sr)
  ov=$(ollama --version 2>/dev/null | head -1)
  printf '{\n  "recorded": "%s",\n  "chip": "%s",\n  "memory_gb": %s,\n  "os": "%s",\n  "ollama": "%s",\n  "ai_agents_commit": "%s"\n}\n' \
    "$(now)" "$(json "$chip")" "$((mem / 1073741824))" "$(json "$os")" "$(json "$ov")" \
    "$(git -C "$REPO" rev-parse --short HEAD 2>/dev/null)" > "$f"
  mkdir -p "$OUTDIR/models"
  local m
  for m in $(printf '%s' "$MODELS" | tr ',' ' '); do
    ollama show "$m" > "$OUTDIR/models/$(safe "$m").txt" 2>&1 || true
  done
}

# Copy what the agent wrote (only text results; not project copies or build output).
harvest() {
  local src="$1" dest="$2" marker="$3" f rel
  [ -d "$src" ] || return 0
  find "$src" \( -name target -o -name .git -o -name work -o -name project -o -name indexes \) -prune -o \
       -type f -newer "$marker" \( -name '*.md' -o -name '*.json' -o -name '*.patch' -o -name '*.txt' -o -name '*.log' -o -name '*.java' \) -print |
  while IFS= read -r f; do
    rel="${f#$src/}"
    mkdir -p "$dest/$(dirname "$rel")"
    cp "$f" "$dest/$rel"
  done
}

# After a --out run, drop the bulky copies the agent made inside our folder: any copy of a git
# repository (the upgrader's work/ copy, docs-sync's sample repo), project copies and build output.
prune() {
  local g
  find "$1" -type d -name .git -prune -print 2>/dev/null | while IFS= read -r g; do rm -rf "$(dirname "$g")"; done
  find "$1" -depth \( -name target -o -name work -o -name project \) -type d -exec rm -rf {} + 2>/dev/null || true
}

summary_row() { printf '%s\t%s\t%s\t%s\t%s\n' "$1" "$2" "$3" "$4" "$5" >> "$OUTDIR/summary.tsv"; write_summary; }
write_summary() {
  {
    echo "# Lab runs: $(basename "$OUTDIR")"
    echo
    echo "Machine and versions: machine.json. One row per run, newest result last."
    echo
    echo "| Run | Model | Result | Minutes | Note |"
    echo "|---|---|---|---|---|"
    awk -F'\t' '{ last[$1 FS $2] = $0; order[$1 FS $2] = NR } END { n = 0; for (k in last) keys[n++] = k;
      for (i = 0; i < n; i++) for (j = i + 1; j < n; j++) if (order[keys[j]] < order[keys[i]]) { t = keys[i]; keys[i] = keys[j]; keys[j] = t }
      for (i = 0; i < n; i++) { split(last[keys[i]], c, FS); printf "| %s | %s | %s | %s | %s |\n", c[1], c[2], c[3], c[4], c[5] } }' "$OUTDIR/summary.tsv"
  } > "$OUTDIR/SUMMARY.md"
}

done_already() { [ -f "$1/run.json" ] && grep -q '"result": "done"' "$1/run.json"; }

# ---------------------------------------------------------------- one run
run_one() {
  local line="$1" model="$2"
  local name folder harvest args dir start_iso start end secs code result note marker exec_args
  name=$(field "$line" 1); folder=$(field "$line" 2); harvest=$(field "$line" 6); args=$(args_of "$line")
  dir="$OUTDIR/$name/$(safe "$model")"
  if [ "$REDO" = 0 ] && done_already "$dir"; then say "skip: $name on $model (already done)"; return 0; fi
  rm -rf "$dir"; mkdir -p "$dir"

  exec_args=$(printf '%s' "$args" | sed "s#{MODEL}#$model#g; s#{OUT}#'$dir'#g; s#{QA_REPO}#'$QA_REPO'#g")
  printf 'cd %s && %s -q compile exec:java -Dexec.args="%s"\n' "$folder" "$MVN" "$exec_args" \
    | sed "s#$REPO/##g; s#$HOME#~#g" > "$dir/command.txt"

  note=""
  if [ "$folder" = "company-research-swarm" ] && ! searxng_start; then
    note="SearXNG wasn't answering JSON, so the research swarm couldn't search"
    summary_row "$name" "$model" "failed" "0" "$note"
    printf '{\n  "run": "%s",\n  "model": "%s",\n  "result": "failed",\n  "note": "%s"\n}\n' "$name" "$model" "$note" > "$dir/run.json"
    warn "$name on $model: $note"; return 0
  fi

  say "start: $name on $model"
  marker="$dir/.started"; : > "$marker"; sleep 1
  start_iso=$(now); start=$(epoch)
  ( cd "$REPO/$folder" && "$MVN" -q compile exec:java -Dexec.args="$exec_args" 2>&1 1>"$dir/stdout.txt" | stamp > "$dir/progress.log"; exit "${PIPESTATUS[0]}" )
  code=$?
  end=$(epoch)
  secs=$(perl -e "printf '%.1f', $end - $start")

  case "$harvest" in
    flag) prune "$dir" ;;
    none|"") ;;
    *) harvest "$REPO/$folder/$harvest" "$dir" "$marker" ;;
  esac
  rm -f "$marker"
  [ "$folder" = "company-research-swarm" ] && searxng_stop

  if [ $code = 0 ]; then result="done"; else result="failed"; note="exit code $code; see progress.log"; fi
  [ "$name" = "incident-triage" ] && [ $code = 3 ] && note="the model never handed in a report (exit 3)"
  printf '{\n  "run": "%s",\n  "agent": "%s",\n  "model": "%s",\n  "arguments": "%s",\n  "started": "%s",\n  "ended": "%s",\n  "seconds": %s,\n  "exit_code": %s,\n  "result": "%s",\n  "note": "%s",\n  "ai_agents_commit": "%s"\n}\n' \
    "$name" "$folder" "$model" "$(json "$(cat "$dir/command.txt")")" "$start_iso" "$(now)" "$secs" "$code" "$result" "$(json "$note")" \
    "$(git -C "$REPO" rev-parse --short HEAD 2>/dev/null)" > "$dir/run.json"
  summary_row "$name" "$model" "$result" "$(perl -e "printf '%.1f', $secs / 60")" "$note"
  say "$result: $name on $model in $(perl -e "printf '%.1f', $secs / 60") min${note:+ ($note)}"
}

# ---------------------------------------------------------------- main
check_setup
if [ "$CHECK" = 1 ]; then
  if ollama_up; then
    say "Smoke test (a few seconds per model, longer the first time a model loads)..."
    for m in $(printf '%s' "$MODELS" | tr ',' ' '); do
      if model_present "$m"; then
        s=$(smoke "$m"); unload "$m"
        case "$s" in
          "tools json") say "ok: $m calls tools and answers JSON" ;;
          json) warn "$m answers JSON but didn't call the tool: it will skip incident-triage, test-writer and codebase-qa" ;;
          *) warn "$m didn't answer JSON: it will be skipped" ;;
        esac
      fi
    done
  fi
  if [ $problems = 0 ]; then say "All set."; else warn "$problems thing(s) to fix above."; fi
  exit $(( problems > 0 ))
fi

if ! ollama_up; then warn "Ollama isn't answering at $OLLAMA_URL. Start it and run this again."; exit 1; fi
choose_dir
say "Results go to ${OUTDIR#$REPO/}"
machine_info
touch "$OUTDIR/summary.tsv"

for model in $(printf '%s' "$MODELS" | tr ',' ' '); do
  if ! model_present "$model"; then
    summary_row "-" "$model" "skipped" "0" "not in ollama list"
    warn "skipping $model: it isn't in ollama list"; continue
  fi
  lines=$(conf_lines | while IFS= read -r l; do
    n=$(field "$l" 1); st=$(field "$l" 3); ms=$(field "$l" 4)
    [ -n "$ONLY" ] && [ "$n" != "$ONLY" ] && continue
    [ -n "$STAGE" ] && [ "$st" != "$STAGE" ] && continue
    [ "$ms" != "all" ] && ! in_list "$model" "$ms" && continue
    printf '%s\n' "$l"
  done)
  [ -z "$lines" ] && continue

  say "Smoke test for $model..."
  s=$(smoke "$model")
  printf '{\n  "model": "%s",\n  "checked": "%s",\n  "result": "%s"\n}\n' "$model" "$(now)" "$s" > "$OUTDIR/models/$(safe "$model")-smoke.json"
  if [ "$s" = "none" ] || [ "$s" = "tools" ]; then
    summary_row "-" "$model" "skipped" "0" "smoke test: no JSON answer"
    warn "skipping $model: it didn't answer the JSON smoke test"; unload "$model"; continue
  fi
  printf '%s\n' "$lines" | while IFS= read -r line; do
    if [ "$(field "$line" 5)" = "yes" ] && [ "$s" != "tools json" ]; then
      summary_row "$(field "$line" 1)" "$model" "skipped" "0" "smoke test: no tool call"
      say "skip: $(field "$line" 1) on $model (it didn't call the tool in the smoke test)"
      continue
    fi
    run_one "$line" "$model" </dev/null
  done
  unload "$model"
done

say "Finished. See ${OUTDIR#$REPO/}/SUMMARY.md, then run lab/scrub-check.sh before pushing."
