package controlplane.registry;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.List;

/**
 * One agent as declared in {@code control-plane/registry/<id>.yaml}.
 *
 * <p>The shape is recorded honestly: {@code test-writer} is a {@link Shape#LOOP},
 * {@code docs-sync} is a {@link Shape#PIPELINE} whose model has no tools. The
 * control plane wraps agents as they are; it does not relabel a pipeline an agent.
 *
 * <p>M1 reads {@code command}, {@code workingDirectory} and {@code envAllowlist}
 * to launch a run. {@code tools} and {@code limits} are declared now so the
 * registry is complete, but grants, approvals and budget enforcement are M2.
 */
@JsonIgnoreProperties(ignoreUnknown = false)
public record AgentManifest(
        String id,
        String displayName,
        String description,
        Shape shape,
        int tier,
        boolean enabled,
        String workingDirectory,
        List<String> command,
        List<String> envAllowlist,
        List<Tool> tools,
        String termination,
        Limits limits) {

    /** How the program actually runs, not how it is marketed. */
    public enum Shape {
        LOOP, PIPELINE, SWARM, MCP_SERVER, EVAL;

        /** YAML uses kebab-case ({@code mcp-server}); Jackson maps it via the loader. */
        static Shape fromYaml(String value) {
            return switch (value) {
                case "loop" -> LOOP;
                case "pipeline" -> PIPELINE;
                case "swarm" -> SWARM;
                case "mcp-server" -> MCP_SERVER;
                case "eval" -> EVAL;
                default -> throw new IllegalArgumentException(
                        "unknown shape '" + value + "' (expected loop|pipeline|swarm|mcp-server|eval)");
            };
        }

        @JsonValue
        public String yamlName() {
            return name().toLowerCase().replace('_', '-');
        }
    }

    /** A tool the agent declares, with the risk class policy will use in M2. */
    @JsonIgnoreProperties(ignoreUnknown = false)
    public record Tool(String name, Risk risk) {
        public enum Risk {
            READ, WRITE, EXTERNAL, DESTRUCTIVE;

            @JsonValue
            public String yamlName() {
                return name().toLowerCase();
            }

            static Risk fromYaml(String value) {
                return switch (value) {
                    case "read" -> READ;
                    case "write" -> WRITE;
                    case "external" -> EXTERNAL;
                    case "destructive" -> DESTRUCTIVE;
                    default -> throw new IllegalArgumentException(
                            "unknown tool risk '" + value + "' (expected read|write|external|destructive)");
                };
            }
        }
    }

    /** Declared default limits. Recorded in M1, enforced from M2. */
    @JsonIgnoreProperties(ignoreUnknown = false)
    public record Limits(Integer maxTurns, Integer maxWallClockSeconds, Long maxTokens) {
    }

    public AgentManifest {
        command = command == null ? List.of() : List.copyOf(command);
        envAllowlist = envAllowlist == null ? List.of() : List.copyOf(envAllowlist);
        tools = tools == null ? List.of() : List.copyOf(tools);
        limits = limits == null ? new Limits(null, null, null) : limits;
    }

    /**
     * The command to launch, with {@code {args}} in any element replaced by the
     * run's arguments joined with spaces. That is how the sibling modules take
     * arguments today ({@code -Dexec.args="..."}), so M1 keeps that contract;
     * an argument containing a space is the caller's quoting problem, exactly
     * as on the command line in {@code lab/agents.conf}.
     */
    public List<String> commandFor(List<String> args) {
        String joined = String.join(" ", args == null ? List.of() : args);
        return command.stream().map(part -> part.replace("{args}", joined)).toList();
    }
}
