package controlplane;

import controlplane.evals.EvalService;
import controlplane.observability.ObservabilityStore;
import controlplane.observability.OtlpExporter;
import controlplane.registry.AgentManifest;
import controlplane.registry.RegistryLoader;
import controlplane.runs.RunManager;
import controlplane.runs.RunStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.nio.file.Path;
import java.util.Map;

/**
 * Agent control plane: registry, durable run state, policy, approvals,
 * budgets, audit, traces, metrics and the eval gate.
 *
 * <p>Local-first and single-operator: binds localhost, stores runs in SQLite
 * under the data directory, and wraps the existing CLI agents as subprocesses.
 * It is not a chatbot, not a new agent framework, and not a hosted service —
 * orchestration is M4, public replay M5.
 */
@SpringBootApplication
public class ControlPlane {

    public static void main(String[] args) {
        SpringApplication.run(ControlPlane.class, args);
    }

    @Bean
    Map<String, AgentManifest> registry(
            @Value("${controlplane.registry-dir:registry}") String registryDir) {
        return new RegistryLoader().load(Path.of(registryDir));
    }

    @Bean(destroyMethod = "close")
    RunStore runStore(@Value("${controlplane.data-dir:data}") String dataDir) {
        return new RunStore(Path.of(dataDir).resolve("control-plane.db"));
    }

    @Bean(destroyMethod = "close")
    ObservabilityStore observabilityStore(
            @Value("${controlplane.data-dir:data}") String dataDir) {
        return new ObservabilityStore(Path.of(dataDir).resolve("control-plane.db"));
    }

    @Bean
    OtlpExporter otlpExporter(
            @Value("${controlplane.otlp-endpoint:}") String endpoint) {
        OtlpExporter exporter = new OtlpExporter(endpoint);
        System.out.println("control-plane: OTLP trace export "
                + (exporter.enabled() ? "enabled -> " + endpoint : "disabled (default)"));
        return exporter;
    }

    @Bean(destroyMethod = "close")
    RunManager runManager(Map<String, AgentManifest> registry, RunStore runStore,
                          ObservabilityStore observabilityStore, OtlpExporter otlpExporter,
                          @Value("${controlplane.repo-root:..}") String repoRoot,
                          @Value("${controlplane.data-dir:data}") String dataDir) {
        RunManager manager = new RunManager(registry, runStore, Path.of(repoRoot), Path.of(dataDir),
                observabilityStore, otlpExporter);
        int orphans = manager.recoverOrphans();
        if (orphans > 0) {
            System.out.println("control-plane: recovered " + orphans
                    + " orphaned run(s) as FAILED (previous process left them active)");
        }
        long enabled = registry.values().stream().filter(AgentManifest::enabled).count();
        System.out.println("control-plane: " + registry.size() + " agents registered, "
                + enabled + " enabled; UI and API on http://127.0.0.1:8090");
        return manager;
    }

    @Bean
    EvalService evalService(RunManager runManager, RunStore runStore,
                            ObservabilityStore observabilityStore,
                            @Value("${controlplane.repo-root:..}") String repoRoot,
                            @Value("${controlplane.data-dir:data}") String dataDir,
                            @Value("${controlplane.eval-max-f1-drop:0.05}") double maxF1Drop) {
        return new EvalService(runManager, runStore, observabilityStore,
                Path.of(repoRoot), Path.of(dataDir), maxF1Drop);
    }
}
