package controlplane.web;

import controlplane.registry.AgentManifest;
import controlplane.runs.Run;
import controlplane.runs.RunManager;
import controlplane.runs.RunState;
import controlplane.runs.RunStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The API over a real RunManager with a fake agent script — no Spring context
 * needed, so the test stays fast and the wiring under test is the real one.
 */
class ApiControllerTest {

    @TempDir
    Path temp;

    private RunStore store;
    private RunManager manager;
    private MockMvc mvc;

    @BeforeEach
    void setUp() throws Exception {
        Path repoRoot = Files.createDirectories(temp.resolve("repo"));
        Path agentDir = Files.createDirectories(repoRoot.resolve("fake-agent"));
        Path script = agentDir.resolve("fake.sh");
        Files.writeString(script, "#!/bin/sh\necho api-hello\n");
        AgentManifest fake = new AgentManifest(
                "fake-agent", "fake-agent", "test double", AgentManifest.Shape.LOOP,
                0, true, "fake-agent", List.of("sh", script.toString()),
                List.of(), List.of(), "exits", new AgentManifest.Limits(null, null, null));
        AgentManifest stub = new AgentManifest(
                "stub-agent", "stub-agent", "not yet", AgentManifest.Shape.PIPELINE,
                0, false, "stub-agent", List.of(),
                List.of(), List.of(), "n/a", new AgentManifest.Limits(null, null, null));
        Path dataDir = temp.resolve("data");
        store = new RunStore(dataDir.resolve("control-plane.db"));
        manager = new RunManager(Map.of("fake-agent", fake, "stub-agent", stub),
                store, repoRoot, dataDir);
        mvc = MockMvcBuilders.standaloneSetup(new ApiController(manager)).build();
    }

    @AfterEach
    void tearDown() {
        manager.close();
        store.close();
    }

    @Test
    void agentsAreListedWithHonestShapes() throws Exception {
        mvc.perform(get("/api/agents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("fake-agent"))
                .andExpect(jsonPath("$[0].shape").value("loop"))
                .andExpect(jsonPath("$[0].enabled").value(true))
                .andExpect(jsonPath("$[1].id").value("stub-agent"))
                .andExpect(jsonPath("$[1].enabled").value(false));
    }

    @Test
    void launchListGetLogAndKillFlow() throws Exception {
        String body = mvc.perform(post("/api/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agentId\":\"fake-agent\",\"args\":[]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.agentId").value("fake-agent"))
                .andReturn().getResponse().getContentAsString();
        String runId = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(body).get("id").asText();

        Run done = awaitTerminal(runId);
        assertEquals(RunState.SUCCEEDED, done.state());

        mvc.perform(get("/api/runs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(runId))
                .andExpect(jsonPath("$[0].state").value("SUCCEEDED"));
        mvc.perform(get("/api/runs/" + runId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exitCode").value(0));
        mvc.perform(get("/api/runs/" + runId + "/log"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("api-hello")));
        // Killing a finished run returns it unchanged.
        mvc.perform(post("/api/runs/" + runId + "/kill"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("SUCCEEDED"));
    }

    @Test
    void unknownRunIs404AndDisabledAgentIs400() throws Exception {
        mvc.perform(get("/api/runs/nope")).andExpect(status().isNotFound());
        mvc.perform(post("/api/runs/nope/kill")).andExpect(status().isNotFound());
        mvc.perform(post("/api/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agentId\":\"stub-agent\",\"args\":[]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agentId\":\"ghost\",\"args\":[]}"))
                .andExpect(status().isNotFound());
    }

    private Run awaitTerminal(String runId) throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
        while (Instant.now().isBefore(deadline)) {
            Run run = manager.find(runId).orElseThrow();
            if (run.state().isTerminal()) {
                return run;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("run never finished");
    }
}
