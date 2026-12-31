package controlplane.policy;

import controlplane.registry.AgentManifest;
import controlplane.runs.Run;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The policy matrix: admission, tool calls, egress, budgets. Default-deny throughout. */
class PolicyEngineTest {

    private final PolicyEngine policy = new PolicyEngine();

    private static AgentManifest manifest() {
        return new AgentManifest("fake", "fake", "test", AgentManifest.Shape.LOOP, 1, true,
                "fake", List.of("run"), List.of(), List.of("FAKE_SECRET"),
                List.of(
                        new AgentManifest.Tool("read_file", AgentManifest.Tool.Risk.READ, "src/**", false),
                        new AgentManifest.Tool("write_file", AgentManifest.Tool.Risk.WRITE, "sandbox/**", false),
                        new AgentManifest.Tool("apply_edits", AgentManifest.Tool.Risk.WRITE, "repo/**", true),
                        new AgentManifest.Tool("post_comment", AgentManifest.Tool.Risk.EXTERNAL, "github/**", false),
                        new AgentManifest.Tool("delete_repo", AgentManifest.Tool.Risk.DESTRUCTIVE, "github/**", false)),
                "done", new AgentManifest.Limits(10, 60, 1000L, 20, 1.0));
    }

    @Test
    void admissionDefaultsToManifestGrantsAndCaps() {
        PolicyEngine.Admission admission = policy.admit(manifest(), null, null);
        assertEquals(5, admission.grants().size());
        assertTrue(admission.grants().contains("read_file:src/**"));
        assertEquals(10, admission.budget().maxTurns());
        assertEquals(60, admission.budget().maxWallClockSeconds());
    }

    @Test
    void admissionAcceptsGrantSubsetAndTighterBudget() {
        PolicyEngine.Admission admission = policy.admit(manifest(),
                List.of("read_file"), new Run.Budget(3, null, null, null, null));
        assertEquals(List.of("read_file:src/**"), admission.grants());
        assertEquals(3, admission.budget().maxTurns());
        assertEquals(60, admission.budget().maxWallClockSeconds(), "unset axes keep the manifest cap");
    }

    @Test
    void admissionDeniesUndeclaredGrantsAndLooserBudgets() {
        assertThrows(IllegalArgumentException.class,
                () -> policy.admit(manifest(), List.of("shell"), null));
        assertThrows(IllegalArgumentException.class,
                () -> policy.admit(manifest(), null, new Run.Budget(11, null, null, null, null)));
        assertThrows(IllegalArgumentException.class,
                () -> policy.admit(manifest(), null, new Run.Budget(null, 0, null, null, null)));
        assertThrows(IllegalArgumentException.class,
                () -> policy.admit(manifest(), null, new Run.Budget(null, null, -1L, null, null)));
    }

    @Test
    void toolCallMatrix() {
        AgentManifest m = manifest();
        Set<String> all = Set.of("read_file", "write_file", "apply_edits", "post_comment", "delete_repo");
        assertEquals(PolicyEngine.Decision.ALLOW, policy.toolCall(m, all, "read_file", "src/Main.java").decision());
        assertEquals(PolicyEngine.Decision.ALLOW, policy.toolCall(m, all, "write_file", "sandbox/x").decision());
        assertEquals(PolicyEngine.Decision.NEEDS_APPROVAL, policy.toolCall(m, all, "apply_edits", null).decision(),
                "approval-flagged write gates");
        assertEquals(PolicyEngine.Decision.NEEDS_APPROVAL, policy.toolCall(m, all, "post_comment", null).decision(),
                "external egress always gates");
        assertEquals(PolicyEngine.Decision.NEEDS_APPROVAL, policy.toolCall(m, all, "delete_repo", null).decision(),
                "destructive always gates");
        assertEquals(PolicyEngine.Decision.DENY, policy.toolCall(m, all, "shell", null).decision(),
                "undeclared tool is default-denied");
        assertEquals(PolicyEngine.Decision.DENY,
                policy.toolCall(m, Set.of("read_file"), "write_file", null).decision(),
                "declared but not granted to this run is denied");
        assertEquals(PolicyEngine.Decision.DENY,
                policy.toolCall(m, all, "read_file", "etc/passwd").decision(),
                "scope outside the grant is denied");
    }

    @Test
    void budgetBreachNamesTheAxis() {
        Run.Budget budget = new Run.Budget(2, 5, 100L, 3, 0.5);
        assertNull(policy.budgetBreach(budget, new Run.Usage(2, 100, 3, 0.5), 5));
        assertNotNull(policy.budgetBreach(budget, new Run.Usage(3, 0, 0, 0), 0));
        assertTrue(policy.budgetBreach(budget, new Run.Usage(0, 101, 0, 0), 0).contains("tokens"));
        assertTrue(policy.budgetBreach(budget, new Run.Usage(0, 0, 4, 0), 0).contains("tool calls"));
        assertTrue(policy.budgetBreach(budget, new Run.Usage(0, 0, 0, 0.6), 0).contains("USD"));
        assertTrue(policy.budgetBreach(budget, Run.Usage.ZERO, 6).contains("wall clock"));
    }

    @Test
    void redactorRemovesValuesAndSecretShapes() {
        Redactor redactor = new Redactor(List.of("planted-secret-value"));
        String out = redactor.redact("token=planted-secret-value and ghp_1234567890abcdefghijklmnopqrstuv");
        assertTrue(!out.contains("planted-secret-value"), out);
        assertTrue(!out.contains("ghp_"), out);
        assertEquals("plain log line", redactor.redact("plain log line"));
    }
}
