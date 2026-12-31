package controlplane.policy;

import controlplane.registry.AgentManifest;
import controlplane.runs.Run;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Policy at the three points the plan names: admission (may this agent run
 * with these grants and this budget?), tool call (in grant? needs approval?),
 * and egress (external/destructive always gates). Default-deny throughout:
 * a tool the manifest does not declare, or that this run was not granted,
 * is denied and audited; the run continues with the denial as the tool
 * result, because a model asking for something it may not have is normal
 * loop behaviour, not a reason to kill the run.
 */
public final class PolicyEngine {

    public enum Decision { ALLOW, NEEDS_APPROVAL, DENY }

    public record Verdict(Decision decision, String reason) {
    }

    /** What admission resolved: the grants and budget this run actually gets. */
    public record Admission(List<String> grants, List<String> grantedTools, Run.Budget budget) {
    }

    /**
     * Resolve a launch request against the manifest. Requested grants must
     * be a subset of the manifest's tools (by name or tool:scope); requested
     * budget caps may tighten the manifest caps, never loosen them.
     */
    public Admission admit(AgentManifest manifest, List<String> requestedGrants, Run.Budget requested) {
        List<AgentManifest.Tool> granted = new ArrayList<>();
        if (requestedGrants == null || requestedGrants.isEmpty()) {
            granted.addAll(manifest.tools());
        } else {
            for (String want : requestedGrants) {
                AgentManifest.Tool match = manifest.tools().stream()
                        .filter(t -> t.name().equals(want) || t.grant().equals(want))
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException(
                                "grant '" + want + "' is not declared for agent " + manifest.id()
                                        + " (default-deny: a run cannot be granted what the manifest does not declare)"));
                if (!granted.contains(match)) {
                    granted.add(match);
                }
            }
        }
        AgentManifest.Limits cap = manifest.limits();
        Run.Budget want = requested == null ? Run.Budget.NONE : requested;
        Run.Budget budget = new Run.Budget(
                tighter("maxTurns", want.maxTurns(), cap.maxTurns()),
                tighter("maxWallClockSeconds", want.maxWallClockSeconds(), cap.maxWallClockSeconds()),
                tighter("maxTokens", want.maxTokens(), cap.maxTokens()),
                tighter("maxToolCalls", want.maxToolCalls(), cap.maxToolCalls()),
                tighterUsd(want.maxEstimatedUsd(), cap.maxEstimatedUsd()));
        if (budget.maxWallClockSeconds() != null && budget.maxWallClockSeconds() <= 0) {
            throw new IllegalArgumentException("maxWallClockSeconds must be positive");
        }
        return new Admission(
                granted.stream().map(AgentManifest.Tool::grant).toList(),
                granted.stream().map(AgentManifest.Tool::name).toList(),
                budget);
    }

    private static Integer tighter(String name, Integer want, Integer cap) {
        if (want != null && want < 0) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
        if (want != null && cap != null && want > cap) {
            throw new IllegalArgumentException(name + " " + want + " exceeds the manifest cap " + cap
                    + " for this agent (a run may tighten its budget, never loosen it)");
        }
        return want != null ? want : cap;
    }

    private static Long tighter(String name, Long want, Long cap) {
        if (want != null && want < 0) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
        if (want != null && cap != null && want > cap) {
            throw new IllegalArgumentException(name + " " + want + " exceeds the manifest cap " + cap);
        }
        return want != null ? want : cap;
    }

    private static Double tighterUsd(Double want, Double cap) {
        if (want != null && want < 0) {
            throw new IllegalArgumentException("maxEstimatedUsd must not be negative");
        }
        if (want != null && cap != null && want > cap) {
            throw new IllegalArgumentException("maxEstimatedUsd " + want + " exceeds the manifest cap " + cap);
        }
        return want != null ? want : cap;
    }

    /** Policy for one tool call (or consequential action) by a running agent. */
    public Verdict toolCall(AgentManifest manifest, Set<String> grantedTools, String tool, String scope) {
        AgentManifest.Tool declared = manifest.tools().stream()
                .filter(t -> t.name().equals(tool)).findFirst().orElse(null);
        if (declared == null) {
            return new Verdict(Decision.DENY,
                    "tool '" + tool + "' is not declared in the " + manifest.id() + " manifest (default-deny)");
        }
        if (!grantedTools.contains(tool)) {
            return new Verdict(Decision.DENY,
                    "tool '" + tool + "' was not granted to this run (granted: " + grantedTools + ")");
        }
        if (scope != null && !scope.isBlank() && !scopeMatches(declared.scope(), scope)) {
            return new Verdict(Decision.DENY,
                    "scope '" + scope + "' is outside the grant " + declared.grant());
        }
        if (declared.approval()
                || declared.risk() == AgentManifest.Tool.Risk.EXTERNAL
                || declared.risk() == AgentManifest.Tool.Risk.DESTRUCTIVE) {
            return new Verdict(Decision.NEEDS_APPROVAL,
                    "tool '" + tool + "' (" + declared.risk().yamlName() + ", " + declared.grant()
                            + ") requires operator approval");
        }
        return new Verdict(Decision.ALLOW, "in grant " + declared.grant());
    }

    /** Scope patterns: exact, {@code prefix/**}, or {@code **} for anything. */
    static boolean scopeMatches(String grantScope, String scope) {
        if (grantScope == null || grantScope.equals("**") || grantScope.equals(scope)) {
            return true;
        }
        if (grantScope.endsWith("/**")) {
            String prefix = grantScope.substring(0, grantScope.length() - 3);
            return scope.equals(prefix) || scope.startsWith(prefix + "/");
        }
        return false;
    }

    /** Why this usage breaches the budget, or null if it does not. */
    public String budgetBreach(Run.Budget budget, Run.Usage usage, long wallClockSeconds) {
        if (budget.maxTurns() != null && usage.turns() > budget.maxTurns()) {
            return "turns " + usage.turns() + " exceeded cap " + budget.maxTurns();
        }
        if (budget.maxTokens() != null && usage.tokens() > budget.maxTokens()) {
            return "tokens " + usage.tokens() + " exceeded cap " + budget.maxTokens();
        }
        if (budget.maxToolCalls() != null && usage.toolCalls() > budget.maxToolCalls()) {
            return "tool calls " + usage.toolCalls() + " exceeded cap " + budget.maxToolCalls();
        }
        if (budget.maxEstimatedUsd() != null && usage.estimatedUsd() > budget.maxEstimatedUsd()) {
            return "estimated USD " + usage.estimatedUsd() + " exceeded cap " + budget.maxEstimatedUsd();
        }
        if (budget.maxWallClockSeconds() != null && wallClockSeconds > budget.maxWallClockSeconds()) {
            return "wall clock " + wallClockSeconds + "s exceeded cap " + budget.maxWallClockSeconds() + "s";
        }
        return null;
    }
}
