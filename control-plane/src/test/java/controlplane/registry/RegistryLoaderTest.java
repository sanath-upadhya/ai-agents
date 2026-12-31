package controlplane.registry;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegistryLoaderTest {

    private final RegistryLoader loader = new RegistryLoader();

    @Test
    void shippedRegistryLabelsShapesHonestly() {
        // Surefire runs with the module directory as the working directory.
        Map<String, AgentManifest> registry = loader.load(Path.of("registry"));

        assertEquals(16, registry.size(), "11 modules plus 5 M4 child-only swarm agents");
        AgentManifest testWriter = registry.get("test-writer");
        assertEquals(AgentManifest.Shape.LOOP, testWriter.shape());
        assertTrue(testWriter.enabled());
        assertEquals(7, testWriter.tools().size(), "6 model tools plus the keep_generated_tests gate");
        assertEquals(1, testWriter.tier(), "Tier-1 events from M2");
        assertTrue(testWriter.tools().stream()
                .anyMatch(t -> t.name().equals("keep_generated_tests") && t.approval()));

        AgentManifest docsSync = registry.get("docs-sync");
        assertEquals(AgentManifest.Shape.PIPELINE, docsSync.shape(),
                "docs-sync is a pipeline, not an agent, and the registry says so");
        assertTrue(docsSync.enabled());
        assertEquals(1, docsSync.tier());
        assertTrue(docsSync.tools().stream()
                        .anyMatch(t -> t.name().equals("apply_edits") && t.approval()),
                "pipeline stages are granted; applying edits is approval-gated");

        long enabled = registry.values().stream().filter(AgentManifest::enabled).count();
        assertEquals(10, enabled, "M4 enables both swarm parents and their 5 child-only agents"
                + " on top of test-writer, docs-sync and model-eval");
        assertEquals(AgentManifest.Shape.SWARM, registry.get("pr-review-swarm").shape());
        assertEquals(AgentManifest.Shape.SWARM, registry.get("company-research-swarm").shape());
        assertTrue(registry.get("pr-review-specialist").command().isEmpty(),
                "specialists are child-only: spawned by the parent, never launched directly");
        assertTrue(registry.get("pr-review-swarm").tools().stream()
                .anyMatch(t -> t.name().equals("post_comment") && t.approval()),
                "posting to GitHub stays approval-gated");
        assertTrue(registry.get("model-eval").enabled());
        assertEquals(AgentManifest.Shape.EVAL, registry.get("model-eval").shape());
        assertEquals("TEST_WRITER_MODEL", testWriter.modelEnv());
        assertEquals("DOCS_SYNC_MODEL", docsSync.modelEnv());
        assertFalse(registry.get("mongo-mcp-server").enabled());
        assertEquals(AgentManifest.Shape.MCP_SERVER, registry.get("mongo-mcp-server").shape());
    }

    @Test
    void commandForSubstitutesArgs() {
        Map<String, AgentManifest> registry = loader.load(Path.of("registry"));
        List<String> command = registry.get("docs-sync").commandFor(List.of("--sample"));
        assertEquals("-Dexec.args=--sample", command.get(command.size() - 1));
    }

    @Test
    void enabledAgentWithoutCommandIsRejected(@TempDir Path dir) throws IOException {
        write(dir, "broken.yaml", """
                id: broken
                shape: loop
                tier: 0
                enabled: true
                workingDirectory: broken
                command: []
                """);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> loader.load(dir));
        assertTrue(e.getMessage().contains("needs a command"), e.getMessage());
    }

    @Test
    void duplicateIdsAreRejected(@TempDir Path dir) throws IOException {
        String manifest = """
                id: same
                shape: pipeline
                tier: 0
                enabled: false
                workingDirectory: same
                command: []
                """;
        write(dir, "a.yaml", manifest);
        write(dir, "b.yaml", manifest);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> loader.load(dir));
        assertTrue(e.getMessage().contains("duplicate"), e.getMessage());
    }

    @Test
    void unknownShapeAndBadEnvNameAreRejected(@TempDir Path dir) throws IOException {
        write(dir, "x.yaml", """
                id: x
                shape: chatbot
                tier: 0
                enabled: false
                workingDirectory: x
                command: []
                """);
        assertThrows(IllegalStateException.class, () -> loader.load(dir));

        write(dir, "x.yaml", """
                id: x
                shape: loop
                tier: 0
                enabled: true
                workingDirectory: x
                command: ["run"]
                envAllowlist: ["not a var"]
                """);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> loader.load(dir));
        assertTrue(e.getMessage().contains("envAllowlist"), e.getMessage());
    }

    @Test
    void missingRegistryDirectoryFailsFast(@TempDir Path dir) {
        assertThrows(IllegalStateException.class, () -> loader.load(dir.resolve("nope")));
    }

    private static void write(Path dir, String name, String content) throws IOException {
        Files.writeString(dir.resolve(name), content);
    }
}
