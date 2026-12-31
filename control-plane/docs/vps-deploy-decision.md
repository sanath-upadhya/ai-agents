# VPS deploy decision (M5)

**Decision: do not deploy the control plane to the VPS yet. The public
surface is the static, scrubbed replay page only; execution stays on the
Mac.** Revisit after (a) hosted provider adapters exist and (b) the live
Mac verification of M2–M4 (approval samples, eval launch, swarm runs) has
actually been exercised end to end.

## Why not yet

- **No hosted model path exists.** Every agent is Ollama-only today, and
  the 8 GB VPS already runs the website, Texas Hold'em Poker, Churn of
  Ages, the cricket predictor and Mind Palace. It has no spare capacity
  for local inference, so a VPS control plane could launch nothing useful
  until the provider-adapter milestone (OpenRouter/Claude/OpenAI/Gemini
  toggle, keys via env, egress grants, real USD budgets) lands. Deploying
  the console before the thing it controls can run there is theatre.
- **The local version has not finished proving itself.** M1–M4 are merged
  and CI-green with fake-agent smoke tests, but the live Ollama runs
  (approval pause/resume, eval gate, swarm child tree) are still
  unexercised on the Mac. The plan's condition was "only if the local
  version proves itself" — that evidence doesn't exist yet.
- **Blast radius.** The plane can launch processes with scoped secrets.
  On localhost with no network exposure that needs no authentication;
  on a VPS it becomes the highest-value target on the box, next to four
  public apps. That trade is only worth it for a capability the Mac
  cannot provide (always-on scheduled runs, hosted-model runs while the
  Mac sleeps) — neither is needed today.
- **The showcase goal is already met without it.** M5's public replay is
  a static JSON bundle rendered by the website: no backend, no execution,
  no chatbot, nothing to attack, and it fits the site's existing
  Caddy/static deployment with zero new server surface.

## If/when it does move

Preconditions, in order: provider adapters merged; live Mac verification
done; then a VPS deploy with **no public execution**:

- authenticated console only (the localhost no-auth posture ends before
  the move, not after), bound behind the existing Caddy with auth;
- hosted model API only, keys in server env via scoped secret injection,
  never in the repo, DB, audit or traces;
- strict caps: per-run and per-day USD budgets, egress grants default-deny,
  approval gates unchanged, kill switch reachable;
- resource fit proven against the 8 GB box alongside the existing apps
  (the plane itself is light, ~200–500 MB; inference stays hosted);
- Mac remains the execution home for Ollama agents either way.

Until those hold, "deploy" means publishing replay bundles, and this
document is the record that the decision was made deliberately, not
deferred by default.
