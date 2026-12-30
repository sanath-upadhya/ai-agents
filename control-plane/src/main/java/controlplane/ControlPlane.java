package controlplane;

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
 * Agent control plane, M1: registry + durable run state.
 *
 * <p>Local-first and single-operator: binds localhost, stores runs in SQLite
 * under the data directory, and wraps the existing CLI agents as subprocesses.
 * It is not a chatbot, not a new agent framework, and not a hosted service —
 * approvals, policy and budgets are M2, observability and evals M3.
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
    RunManager runManager(Map<String, AgentManifest> registry, RunStore runStore,
                          @Value("${controlplane.repo-root:..}") String repoRoot,
                          @Value("${controlplane.data-dir:data}") String dataDir) {
        RunManager manager = new RunManager(registry, runStore, Path.of(repoRoot), Path.of(dataDir));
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
}
