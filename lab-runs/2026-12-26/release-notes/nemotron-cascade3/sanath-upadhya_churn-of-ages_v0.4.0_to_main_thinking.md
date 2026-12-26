# Model thinking

A working draft: it can include ideas the model later dropped. Never published.

## Lines for all 1 PRs

The user wants me to write a release note entry for PR #92 in a project called "churn-of-ages".
The PR is about moving Caddy's site file to a server-edge repo.

Let me analyze the PR description:
- Before: `scripts/deploy.sh` wrote `/etc/caddy-sites/churn.caddy` from `deploy/caddy/churn.caddy` and reloaded Caddy.
- After: Caddy has its own repo `sanath-upadhya/server-edge`, with this site in `caddy/sites/churn.caddy`.
- A deploy no longer touches Caddy, and `deploy/caddy/` is gone.

Group: The program guesses "improved", but I need to evaluate if it should be something else.
- Is this a new feature? No, it's a restructure.
- Is this breaking? It says "Safe to merge and release before or after the Caddy cutover: until the cutover, the old Caddy keeps reading the `churn.caddy` that's already in `/etc/caddy-sites`, and after it the new Caddy has its own copy." So users don't need to change anything immediately. But wait, it says "Merging alone changes nothing on the server." This suggests it's not breaking because the transition is gradual. However, the `deploy/caddy/` folder is gone. If someone was using that folder directly, they might be affected, but the description says the docs point to the new repo. Is this breaking? The description says merging alone changes nothing, and there's a gradual rollout. So probably `breaking: false`.

Text: Needs to be one sentence, plain language, at most about 25 words.
What changed for users? The Caddy site configuration is now managed in a separate repository (`sanath-upadhya/server-edge`) instead of being deployed from this repository's `deploy/caddy/` folder. Caddy's configuration files now live in that external repo, and this project no longer maintains them here.

Let me draft:
- "Caddy site configuration now lives in the `server-edge` repository instead of this repo's `deploy/caddy/` folder."
- Word count: 17 words. Good.
- Plain language, uses known name `server-edge`, `deploy/caddy/`.
- Group: "improved" or maybe "under-the-hood"? The PR is about infrastructure/deployment structure, but users are affected because Caddy files moved. The program guess is "improved". Let's stick with that unless it's clearly under-the-hood. Since it says "A deploy here no longer touches Caddy", this affects deploy users. But the guess is "improved". The instructions say "Keep the guess unless the PR plainly belongs somewhere else." The PR changes deployment behavior, but it's not a feature, not a bug fix (no bug mentioned), not docs (README and docs updated but that's not the primary change). "Improved" seems okay as the program guessed.

Actually, looking at the program's guess instructions: "Pick one group for each PR... Only say what the PR's title and description support." The title is "Caddy's site file moves to the server-edge repo". This is a change to how things are deployed. "Improved" fits a change that works better or is more clearly structured. "Under-the-hood" might fit if nothing a user would notice, but here users who deploy might notice the new repo structure. However, the description says merging alone changes nothing on the server. So maybe "under-the-hood"? But the text says "Caddy has its own repo...". The PR changes the deployment mechanism. Is this a user-facing change? Users who run `scripts/deploy.sh` might now need to update their understanding, but the script still works. The actual site file is in another repo. This might be under-the-hood because the user doesn't need to do anything differently; the deploy script still works the same way. But the program's guess is "improved". I should probably keep "improved" to match the guess unless it's clearly wrong. The instructions say "Keep the guess unless the PR plainly belongs somewhere else." The PR doesn't clearly belong elsewhere; it's a deployment improvement.

Let's check breaking: false.

Text: "Caddy's site configuration now lives in the `server-edge` repository instead of this repo's `deploy/caddy/` folder."
- 17 words.
- Plain language.
- Uses `server-edge` and `deploy/caddy/`.
- Says what changed for them.

Alternative: "Caddy site files are now managed in the `server-edge` repository, removing them from this project's `deploy/caddy/` folder."
- 16 words.

Another option: "The Caddy site file for churn.caddy now lives in the `server-edge` repository; this repo no longer ships it in `deploy/caddy/`."
- 20 words.

I think the first one is clearest.

Let me verify: The PR description says "Before: `scripts/deploy.sh` writes `/etc/caddy-sites/churn.caddy` from `deploy/caddy/churn.caddy`...". So the file was written to /etc/caddy-sites. After, Caddy has its own repo with the site file. So users of this project might see that the deploy script still works but the source is now external. The text should reflect that the configuration moved to the other repo.

Let's go with:
{"entries": [{"pr": 92, "group": "improved", "breaking": false, "text": "Caddy's site configuration now lives in the `server-edge` repository instead of this repo's `deploy/caddy/` folder."}]}

Wait, is `group` correct? The program's guess is "improved". The text should match the group. "Improved" means something that already existed works better, faster or more clearly. Does moving to another repo make it work better? It makes deployment not touch Caddy, which might be clearer or safer. So yes.

One more check: The user says "One PRs: <pr number=92>". So only one entry.

Final check on constraints:
- JSON only, exact shape.
- One entry for every PR.
- One line per PR (one sentence, max 25 words).
- Plain language.
- Names people know.
- No PR number in text.
- Group based on guess unless plainly otherwise.
- breaking false.

Looks good.

## Summary

*   Task: Write a summary of project release notes based on a list of changes.
    *   Constraint 1: One or two plain sentences.
    *   Constraint 2: At most 40 words.
    *   Constraint 3: Explain what the release is mostly about for someone deciding whether to upgrade.
    *   Constraint 4: Mention breaking changes.
    *   Constraint 5: Only use what is in the provided lines.
    *   Constraint 6: Output format: JSON `{"summary": "..."}`.
    *   Input: A repository path `sanath-upadhya/churn-of-ages` and one specific change: "Caddy's site configuration now lives in the `server-edge` repository instead of this repo's `deploy/caddy/` folder."

    *   Change: Caddy's site configuration moved from `deploy/caddy/` in this repo to the `server-edge` repository.

    *   Draft 1: This release migrates Caddy's site configuration to a separate `server-edge` repository, removing the `deploy/caddy/` folder. This is a breaking change. (29 words)
    *   Draft 2: Configuration for Caddy now resides in the `server-edge` repository instead of the local `deploy/caddy/` folder. (23 words)

    *   Does it summarize the change? Yes.
    *   Is it under 40 words? Yes.
    *   Does it mention it's a breaking change/migration? Yes ("migrates", "now resides... instead of").
    *   Is it JSON? Yes.
