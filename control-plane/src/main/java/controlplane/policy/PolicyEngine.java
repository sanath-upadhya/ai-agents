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

    /**
     * What admission resolved: the grants and budget this run actually gets.
     * {@code approvalTools} are granted tools that must pause for operator
     * approval (manifest flag, external/destructive risk, or — for a child —
     * an approval-gated parent grant, which spawning may never weaken).
     */
    public record Admission(List<String> grants, List<String> grantedTools, Run.Budget budget,
                            List<AgentManifest.Tool> grantedToolDefs, Set<String> approvalTools) {
        public Admission(List<String> grants, List<String> grantedTools, Run.Budget budget) {
            this(grants, grantedTools, budget, List.of(), Set.of());
        }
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
        return admission(granted, budget, Set.of());
    }

    private static Admission admission(List<AgentManifest.Tool> granted, Run.Budget budget,
                                       Set<String> extraApprovalTools) {
        Set<String> approval = new java.util.HashSet<>(extraApprovalTools);
        for (AgentManifest.Tool tool : granted) {
            if (tool.approval()
                    || tool.risk() == AgentManifest.Tool.Risk.EXTERNAL
                    || tool.risk() == AgentManifest.Tool.Risk.DESTRUCTIVE) {
                approval.add(tool.name());
            }
        }
        return new Admission(
                granted.stream().map(AgentManifest.Tool::grant).toList(),
                granted.stream().map(AgentManifest.Tool::name).toList(),
                budget, List.copyOf(granted), Set.copyOf(approval));
    }

    /**
     * Admit a child run spawned by a parent (M4). Attenuation is the whole
     * rule: every child grant must be declared in the child manifest AND
     * covered by one of the parent's effective grants (same tool, parent
     * scope covering the child scope). A requested grant outside either is
     * rejected, never silently trimmed — the parent asked for authority it
     * does not hold. With no explicit request the child gets the attenuated
     * intersection. Approval gating is inherited: a tool the parent may use
     * only with approval stays approval-gated for the child. The child
     * budget is the tightest of child-manifest caps, the request, and the
     * parent's caps (the tree additionally shares the root budget at
     * metering time).
     */
    public Admission admitChild(List<String> parentGrants, Set<String> parentApprovalTools,
                                Run.Budget parentBudget, AgentManifest childManifest,
                                List<String> requestedGrants, Run.Budget requested) {
        List<AgentManifest.Tool> covered = childManifest.tools().stream()
                .filter(tool -> coveringParentGrant(parentGrants, tool) != null)
                .toList();
        List<AgentManifest.Tool> granted = new ArrayList<>();
        if (requestedGrants == null || requestedGrants.isEmpty()) {
            granted.addAll(covered);
        } else {
            for (String want : requestedGrants) {
                AgentManifest.Tool declared = childManifest.tools().stream()
                        .filter(t -> t.name().equals(want) || t.grant().equals(want))
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException(
                                "grant '" + want + "' is not declared for child agent " + childManifest.id()
                                        + " (default-deny)"));
                if (coveringParentGrant(parentGrants, declared) == null) {
                    throw new IllegalArgumentException(
                            "grant '" + declared.grant() + "' exceeds the parent run's grants " + parentGrants
                                    + " (attenuation: a child cannot hold authority its parent does not)");
                }
                if (!granted.contains(declared)) {
                    granted.add(declared);
                }
            }
        }
        Admission base = admit(childManifest, granted.stream().map(AgentManifest.Tool::name).toList(), requested);
        Run.Budget budget = new Run.Budget(
                minCap(base.budget().maxTurns(), parentBudget.maxTurns()),
                minCap(base.budget().maxWallClockSeconds(), parentBudget.maxWallClockSeconds()),
                minCap(base.budget().maxTokens(), parentBudget.maxTokens()),
                minCap(base.budget().maxToolCalls(), parentBudget.maxToolCalls()),
                minCapUsd(base.budget().maxEstimatedUsd(), parentBudget.maxEstimatedUsd()));
        Set<String> inheritedApproval = new java.util.HashSet<>();
        for (AgentManifest.Tool tool : granted) {
            if (parentApprovalTools.contains(tool.name())) {
                inheritedApproval.add(tool.name());
            }
        }
        return admission(granted, budget, inheritedApproval);
    }

    /** The parent grant covering this child tool, or null when none does. */
    private static String coveringParentGrant(List<String> parentGrants, AgentManifest.Tool childTool) {
        for (String grant : parentGrants) {
            int colon = grant.indexOf(':');
            String name = colon < 0 ? grant : grant.substring(0, colon);
            String scope = colon < 0 ? "**" : grant.substring(colon + 1);
            if (name.equals(childTool.name()) && scopeMatches(scope, childTool.scope())) {
                return grant;
            }
        }
        return null;
    }

    private static Integer minCap(Integer a, Integer b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return Math.min(a, b);
    }

    private static Long minCap(Long a, Long b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return Math.min(a, b);
    }

    private static Double minCapUsd(Double a, Double b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return Math.min(a, b);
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
