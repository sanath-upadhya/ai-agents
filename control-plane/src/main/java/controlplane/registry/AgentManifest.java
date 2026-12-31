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
 * <p>M2 enforces what M1 declared: {@code tools} are the agent's grants
 * (tool + scope + risk, default-deny), {@code limits} are its budget caps,
 * and {@code secretEnv} names the only secret variables a run may request
 * for scoped injection. Secret <em>values</em> never appear in a manifest.
 *
 * <p>M3 adds {@code modelEnv}: the environment variable this agent reads its
 * model name from (e.g. {@code TEST_WRITER_MODEL}). When a model version has
 * been promoted for the agent through the eval gate, the plane sets this
 * variable for the run unless the operator's environment already sets it.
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
        List<String> secretEnv,
        List<Tool> tools,
        String termination,
        Limits limits,
        String modelEnv,
        boolean childOnly) {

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

    /**
     * A grant: one tool the agent may use, the scope it may use it on, and
     * its risk class. Anything not declared here is denied by default.
     * {@code approval} marks consequential actions that must pause for the
     * operator even though they are in grant; external/destructive risk
     * always requires approval regardless of this flag.
     */
    @JsonIgnoreProperties(ignoreUnknown = false)
    public record Tool(String name, Risk risk, String scope, boolean approval) {

        public Tool(String name, Risk risk) {
            this(name, risk, null, false);
        }

        public Tool {
            scope = scope == null || scope.isBlank() ? "**" : scope;
        }

        /** Grant identity as recorded on a run, e.g. {@code read_file:src/**}. */
        public String grant() {
            return name + ":" + scope;
        }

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

    /** Budget caps. A run may request tighter caps, never looser than these. */
    @JsonIgnoreProperties(ignoreUnknown = false)
    public record Limits(Integer maxTurns, Integer maxWallClockSeconds, Long maxTokens,
                         Integer maxToolCalls, Double maxEstimatedUsd) {

        public Limits(Integer maxTurns, Integer maxWallClockSeconds, Long maxTokens) {
            this(maxTurns, maxWallClockSeconds, maxTokens, null, null);
        }
    }

    public AgentManifest {
        command = command == null ? List.of() : List.copyOf(command);
        envAllowlist = envAllowlist == null ? List.of() : List.copyOf(envAllowlist);
        secretEnv = secretEnv == null ? List.of() : List.copyOf(secretEnv);
        tools = tools == null ? List.of() : List.copyOf(tools);
        limits = limits == null ? new Limits(null, null, null) : limits;
    }

    /** M1 constructor, kept for tests and stub manifests. */
    public AgentManifest(String id, String displayName, String description, Shape shape, int tier,
                         boolean enabled, String workingDirectory, List<String> command,
                         List<String> envAllowlist, List<Tool> tools, String termination, Limits limits) {
        this(id, displayName, description, shape, tier, enabled, workingDirectory, command,
                envAllowlist, List.of(), tools, termination, limits, null, false);
    }

    /** M2 constructor (with secretEnv, before modelEnv). */
    public AgentManifest(String id, String displayName, String description, Shape shape, int tier,
                         boolean enabled, String workingDirectory, List<String> command,
                         List<String> envAllowlist, List<String> secretEnv, List<Tool> tools,
                         String termination, Limits limits) {
        this(id, displayName, description, shape, tier, enabled, workingDirectory, command,
                envAllowlist, secretEnv, tools, termination, limits, null, false);
    }

    /** M3 constructor (with modelEnv, before childOnly). */
    public AgentManifest(String id, String displayName, String description, Shape shape, int tier,
                         boolean enabled, String workingDirectory, List<String> command,
                         List<String> envAllowlist, List<String> secretEnv, List<Tool> tools,
                         String termination, Limits limits, String modelEnv) {
        this(id, displayName, description, shape, tier, enabled, workingDirectory, command,
                envAllowlist, secretEnv, tools, termination, limits, modelEnv, false);
    }

    /** The principal this agent runs as; each run gets its own run identity under it. */
    public String principal() {
        return "agent:" + id;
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
