# Model thinking

A working draft: it can include ideas the model later dropped. Never published.

## Lines for all 1 PRs

We need to produce release notes for each PR based on the given description. The user wants us to write one line per PR, with constraints:

- Plain language, one sentence, at most about 25 words.
- Lead with the change, not "This PR".
- Use names people know (folder, command, flag, setting). No class names, method names, file paths unless that's how users would know it. So we can mention things like `scripts/deploy.sh`, `Caddy`, `sanath-upadhya/server-edge`, `CHURN_PORT`, etc.

- Only say what the PR's title and description support. Do not guess numbers or reasons not stated.
- "breaking" true only if users must change something on their side when upgrading (i.e., removed/renamed command, flag, setting, API; changed default they rely on). The given PR description says that merging alone changes nothing on the server. So it's safe to merge and release before or after cutover. No requirement for users to change anything. So breaking = false.

Thus we have one PR (number 92). We need to produce an entry with "pr": "92", group? The program guess: "improved". Let's read the title: "Caddy's site file moves to the server-edge repo". That suggests a new feature where Caddy's site files are moved to a separate repo. The description: before, scripts/deploy.sh writes from deploy/caddy/churn.caddy to /etc/caddy-sites/churn.caddy and reloads Caddy; after, Caddy has its own repo with site file in caddy/sites/churn.caddy, no longer touches Caddy. So this is a change that moves the site configuration out of the app and into a separate repo (a "new" feature). According to group list: "new": something users couldn't do before (a new feature, command, agent or option). That matches: moving site files to a separate repo is new. However, there's also "improved": existing works better/faster/clearer. But the description says it's a move to a different repo; that seems like a new capability rather than an improvement of something already existing. The PR changed architecture, not improved something else. So group should be "new". Also note that the description mentions "safe to merge and release before or after cutover: until the cutover, the old Caddy keeps reading the churn.caddy that's already in /etc/caddy-sites, and after it the new Caddy has its own copy." That indicates that the site file changes from being served by the app (Caddy) to being served directly from server-edge repo. The description also mentions docs point to new repo; CHURN_PORT or CHURN_DOMAIN env vars change the config.

Thus group: "new", breaking false, text: something like "The Caddy site configuration has been moved to a separate server-edge repository." That's one sentence, 15 words? Let's count: "The" (1) "Caddy" (2) "site" (3) "configuration" (4) "has" (5) "been" (6) "moved" (7) "to" (8) "a" (9) "separate" (10) "server-edge" (11) "repository." (12). That's 12 words, within limit.

But we need to ensure it is exactly what the PR's title and description support. Title says "Caddy's site file moves to the server-edge repo". So that matches: changed location of Caddy's site file. The description also includes details about removal of deploy scripts, new repo; but the core is a move.

Thus final entry:

{
  "pr": "92",
  "group": "new",
  "breaking": false,
  "text": "The Caddy site file has been moved to a separate server-edge repository."
}

Check all constraints: No extra instructions. Good.

We must output JSON only, with exactly one entry. So:

{
  "entries": [
    {
      "pr": "92",
      "group": "new",
      "breaking": false,
      "text": "The Caddy site file has been moved to a separate server-edge repository."
    }
  ]
}

Make sure no trailing commas. That should be fine.

## Summary

We need to produce an opening of a project's release notes. The user provided a repository name and a new line: "- The Caddy site file has been moved to a separate server-edge repository."

Goal: Write one or two plain sentences, at most about 40 words, summarizing what this release is mostly about for someone deciding whether to upgrade. Mention breaking changes if any. Only use what the lines say. Not list every change.

Thus we have just that single bullet point. It says "The Caddy site file has been moved to a separate server-edge repository." So it's basically an announcement that the Caddy site file is now in a separate repository. Possibly breaking changes if other tools rely on that location? But no mention of any specifics, only that it has moved.

We need one or two sentences (i.e., either one sentence or two). At most 40 words total. We must not give instructions, just summarize materially.

Possible summary: "This release moves the Caddy site file to a new server‑edge repository." That's a single sentence, maybe about 9 words. Could add mention of breaking changes if we want, but we have no info; we could say "The change may introduce breaking updates for dependent components." But that would be speculation. It says "only use what the lines say", so we cannot mention any other assumptions? The instruction: "Only use what the lines say." That means we should not add commentary beyond what's in the line. We just state the fact.

Thus: "The Caddy site file has been moved to a separate server‑edge repository." That's one sentence, within limit. That's probably enough for the opening of release notes. The user might want to mention that it's material and maybe note breaking changes. But there's no mention of breaking changes in the line, so we cannot add.

Thus answer: {"summary": "The Caddy site file has been moved to a separate server-edge repository."} That is one sentence, about 7 words? Actually "The" (1) "Caddy" (2) "site" (3) "file" (4) "has" (5) "been" (6) "moved" (7) "to" (8) "a" (9) "separate" (10) "server-edge" (11) "repository." (12). That's 12 words, under 40.

Thus final output must be JSON with summary field. Use plain sentences: one sentence is fine.

Thus:

{"summary": "The Caddy site file has been moved to a separate server-edge repository."}

Make sure no extra text.
