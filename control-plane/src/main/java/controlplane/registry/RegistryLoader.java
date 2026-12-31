package controlplane.registry;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Loads and validates every {@code *.yaml} manifest in a registry directory.
 * Validation fails fast at startup: a bad manifest is a configuration error
 * the operator fixes, not a run that fails mysteriously later.
 */
public final class RegistryLoader {

    private static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9-]*");
    private static final Pattern ENV_NAME = Pattern.compile("[A-Z][A-Z0-9_]*");

    private final ObjectMapper yaml;

    public RegistryLoader() {
        SimpleModule kebab = new SimpleModule();
        kebab.addDeserializer(AgentManifest.Shape.class, new JsonDeserializer<>() {
            @Override
            public AgentManifest.Shape deserialize(JsonParser p, DeserializationContext ctx) throws IOException {
                return AgentManifest.Shape.fromYaml(p.getValueAsString());
            }
        });
        kebab.addDeserializer(AgentManifest.Tool.Risk.class, new JsonDeserializer<>() {
            @Override
            public AgentManifest.Tool.Risk deserialize(JsonParser p, DeserializationContext ctx) throws IOException {
                return AgentManifest.Tool.Risk.fromYaml(p.getValueAsString());
            }
        });
        this.yaml = new ObjectMapper(new YAMLFactory()).registerModule(kebab);
    }

    /** All manifests in {@code registryDir}, keyed by id, in file-name order. */
    public Map<String, AgentManifest> load(Path registryDir) {
        if (!Files.isDirectory(registryDir)) {
            throw new IllegalStateException("registry directory not found: " + registryDir.toAbsolutePath()
                    + " (run from control-plane/, or set CONTROL_PLANE_REGISTRY_DIR)");
        }
        List<Path> files;
        try (Stream<Path> stream = Files.list(registryDir)) {
            files = stream
                    .filter(p -> p.getFileName().toString().endsWith(".yaml"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("cannot list registry directory " + registryDir, e);
        }
        if (files.isEmpty()) {
            throw new IllegalStateException("no agent manifests (*.yaml) in " + registryDir.toAbsolutePath());
        }
        Map<String, AgentManifest> byId = new LinkedHashMap<>();
        for (Path file : files) {
            AgentManifest manifest = read(file);
            validate(file, manifest);
            AgentManifest previous = byId.putIfAbsent(manifest.id(), manifest);
            if (previous != null) {
                throw new IllegalStateException(file + ": duplicate agent id '" + manifest.id() + "'");
            }
        }
        return Map.copyOf(byId);
    }

    private AgentManifest read(Path file) {
        try {
            AgentManifest manifest = yaml.readValue(file.toFile(), AgentManifest.class);
            if (manifest == null) {
                throw new IllegalStateException(file + ": empty manifest");
            }
            return manifest;
        } catch (IOException e) {
            throw new IllegalStateException(file + ": cannot parse manifest: " + e.getMessage(), e);
        }
    }

    private void validate(Path file, AgentManifest m) {
        String where = file.getFileName() + ": ";
        if (m.id() == null || !ID.matcher(m.id()).matches()) {
            throw new IllegalStateException(where + "id must match " + ID.pattern() + ", was '" + m.id() + "'");
        }
        if (m.shape() == null) {
            throw new IllegalStateException(where + "shape is required (loop|pipeline|swarm|mcp-server|eval)");
        }
        if (m.tier() != 0 && m.tier() != 1) {
            throw new IllegalStateException(where + "tier must be 0 or 1, was " + m.tier());
        }
        if (m.childOnly() && !m.command().isEmpty()) {
            throw new IllegalStateException(where + "childOnly agent must not declare a command"
                    + " (it runs only as a spawned child)");
        }
        if (m.enabled()) {
            if (m.command().isEmpty() && !m.childOnly()) {
                throw new IllegalStateException(where + "enabled agent needs a command"
                        + " (or childOnly: true for a spawned child agent)");
            }
            if (m.workingDirectory() == null || m.workingDirectory().isBlank()) {
                throw new IllegalStateException(where + "enabled agent needs a workingDirectory");
            }
        }
        for (String env : m.secretEnv()) {
            if (!ENV_NAME.matcher(env).matches()) {
                throw new IllegalStateException(where + "secretEnv entry is not an environment variable name: '" + env + "'");
            }
            if (m.envAllowlist().contains(env)) {
                throw new IllegalStateException(where + "secretEnv entry '" + env
                        + "' must not also be in envAllowlist (secrets are injected per run, never ambient)");
            }
        }
        java.util.Set<String> toolNames = new java.util.HashSet<>();
        for (String env : m.envAllowlist()) {
            if (!ENV_NAME.matcher(env).matches()) {
                throw new IllegalStateException(where + "envAllowlist entry is not an environment variable name: '" + env + "'");
            }
        }
        for (AgentManifest.Tool tool : m.tools()) {
            if (tool.name() == null || tool.name().isBlank() || tool.risk() == null) {
                throw new IllegalStateException(where + "every tool needs a name and a risk class");
            }
            if (!toolNames.add(tool.name())) {
                throw new IllegalStateException(where + "duplicate tool grant '" + tool.name() + "'");
            }
        }
        AgentManifest.Limits limits = m.limits();
        if (limits.maxTurns() != null && limits.maxTurns() <= 0
                || limits.maxWallClockSeconds() != null && limits.maxWallClockSeconds() <= 0
                || limits.maxTokens() != null && limits.maxTokens() <= 0
                || limits.maxToolCalls() != null && limits.maxToolCalls() <= 0
                || limits.maxEstimatedUsd() != null && limits.maxEstimatedUsd() < 0) {
            throw new IllegalStateException(where + "limits must be positive when set");
        }
    }
}
