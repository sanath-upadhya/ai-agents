package triage;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import triage.agent.Tools;
import triage.logs.LogStore;

import static org.junit.jupiter.api.Assertions.*;

class ToolsTest {

    private final ObjectMapper json = new ObjectMapper();

    private Tools tools(int maxChars) throws Exception {
        LogStore store = TriageLoopTest.sample();
        return new Tools(store, maxChars);
    }

    @Test
    void everyToolIsReadOnlyAndNamed() throws Exception {
        var defs = tools(6000).definitions();
        var names = new java.util.ArrayList<String>();
        defs.forEach(d -> names.add(d.path("function").path("name").asText()));
        assertEquals(java.util.List.of("list_services", "error_summary", "search_logs", "get_context", "timeline", "submit_report"), names);
    }

    @Test
    void mistakesComeBackAsTextTheModelCanFix() throws Exception {
        Tools t = tools(6000);
        assertTrue(t.run("run_shell", json.readTree("{\"cmd\":\"rm -rf /\"}")).startsWith("Error: there is no tool named"));
        assertTrue(t.run("search_logs", json.readTree("{}")).contains("needs a \"pattern\""));
        assertTrue(t.run("get_context", json.readTree("{\"line\":424242}")).contains("There is no line #424242"));
        assertTrue(t.run("search_logs", json.readTree("{\"pattern\":\"x\",\"from\":\"yesterday\"}")).contains("should be a time"));
    }

    @Test
    void acceptsLineNumbersWrittenAsText() throws Exception {
        Tools t = tools(6000);
        String out = t.run("get_context", json.readTree("{\"line\":\"#94\",\"before\":2,\"after\":2}"));
        assertTrue(out.contains("#94 "), out);
        assertTrue(t.seenLineIds().contains(94));
    }

    @Test
    void searchesByTimeAndService() throws Exception {
        String out = tools(6000).run("search_logs", json.readTree(
                "{\"pattern\":\"No space\",\"service\":\"postgres\",\"from\":\"2026-12-21T03:05:00Z\"}"));
        assertTrue(out.startsWith("5 lines match"), out);
        assertFalse(out.contains("#94 "));
    }

    @Test
    void capsLongAnswers() throws Exception {
        String out = tools(500).run("search_logs", json.readTree("{\"pattern\":\".\",\"limit\":100}"));
        assertTrue(out.length() < 600);
        assertTrue(out.endsWith("Narrow the request to see more.]"));
    }

    @Test
    void overviewShowsServicesTopErrorsAndTheFirstError() throws Exception {
        String out = tools(8000).overview("holdem 5xx", null, null);
        assertTrue(out.startsWith("Alert: holdem 5xx"));
        assertTrue(out.contains("- postgres:"));
        assertTrue(out.contains("Earliest ERROR-or-worse lines:\n#94 "), out);
        assertFalse(out.contains("S3cretPass"));
    }
}
