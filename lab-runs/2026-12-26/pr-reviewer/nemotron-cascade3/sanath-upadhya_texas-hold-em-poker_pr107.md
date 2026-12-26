## Review of PR #107: Fix friends shown online after closing the tab, and sit out absent players

### Summary

The pull request introduces an auto sit-out feature (sit out after 2 missed turns) and updates the online/playing presence logic so that closed tabs and practice tables no longer count as playing after 2 minutes. The changes appear logically correct and well-tested, with no obvious bugs or risks introduced in the diff.

### Likely bugs

None found.

### Risky spots

None found.

---
_Reviewed locally by nemotron-cascade3 (246 changed lines, 1 piece). A small model can miss things and get things wrong; treat this as a second pair of eyes._
