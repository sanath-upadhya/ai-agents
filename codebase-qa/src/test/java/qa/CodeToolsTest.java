package qa;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import qa.agent.CodeTools;
import qa.index.CodeIndex;
import qa.index.IndexStore;
import qa.index.Indexer;
import qa.llm.ToolCall;
import qa.search.HybridSearch;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CodeToolsTest {

    private final ObjectMapper json = new ObjectMapper();
    @TempDir
    Path repo;
    @TempDir
    Path indexDir;
    @TempDir
    Path outside;
    private CodeTools tools;

    @BeforeEach
    void setUp() throws Exception {
        StringBuilder big = new StringBuilder("class Big {\n");
        for (int i = 2; i <= 400; i++) {
            big.append("    int f").append(i).append(";\n");
        }
        FileScannerTest.write(repo, "src/main/java/app/Big.java", big.append("}\n").toString());
        FileScannerTest.write(repo, "src/main/java/app/Login.java",
                "class Login {\n    void handle() {\n        validateToken(\"t\");\n    }\n}\n");
        FileScannerTest.write(repo, "src/test/java/app/LoginTest.java", "class LoginTest {\n    // validateToken is tested here\n}\n");
        FileScannerTest.write(repo, ".env", "SECRET=1");
        FileScannerTest.write(outside, "private.txt", "not yours");
        CodeIndex index = new Indexer(new IndexStore(indexDir), null, "none", "", 8, 512, l -> { }).refresh(repo, false).index();
        tools = new CodeTools(index, new HybridSearch(index, null, "", w -> { }));
    }

    private String run(String name, String args) throws Exception {
        return tools.run(new ToolCall(name, json.readTree(args)));
    }

    @Test
    void readFileNumbersLinesAndCapsTheRange() throws Exception {
        String out = run("read_file", "{\"path\":\"src/main/java/app/Login.java\",\"start_line\":2,\"end_line\":3}");
        assertEquals("### src/main/java/app/Login.java:2-3 (of 5 lines)\n2 |     void handle() {\n3 |         validateToken(\"t\");\n(more below: read from line 4)", out);

        String big = run("read_file", "{\"path\":\"src/main/java/app/Big.java\",\"start_line\":1,\"end_line\":999}");
        assertTrue(big.startsWith("### src/main/java/app/Big.java:1-200 (of 401 lines)"), big.substring(0, 80));
    }

    @Test
    void readFileAcceptsAShortenedPathWhenOnlyOneFileFits() throws Exception {
        assertTrue(run("read_file", "{\"path\":\"app/Login.java\"}").startsWith("### src/main/java/app/Login.java:1-5"));
        assertTrue(run("read_file", "{\"path\":\"./src/main/java/app/Login.java\"}").startsWith("### src/main/java/app/Login.java"));
    }

    @Test
    void readFileRefusesAnythingOutsideTheIndex() throws Exception {
        assertTrue(run("read_file", "{\"path\":\".env\"}").startsWith("Error: '.env' isn't an indexed file"));
        String rel = repo.relativize(outside.resolve("private.txt")).toString();
        assertTrue(run("read_file", "{\"path\":\"" + rel + "\"}").startsWith("Error:"));
        assertTrue(run("read_file", "{\"path\":\"/etc/passwd\"}").startsWith("Error:"));
    }

    @Test
    void findTextListsEveryMatchingLine() throws Exception {
        assertEquals("src/main/java/app/Login.java:3: validateToken(\"t\");\n"
                        + "src/test/java/app/LoginTest.java:2: // validateToken is tested here",
                run("find_text", "{\"text\":\"VALIDATETOKEN\"}"));
        assertTrue(run("find_text", "{\"text\":\"nope\"}").contains("doesn't appear"));
    }

    @Test
    void listFilesFiltersByPattern() throws Exception {
        assertEquals("src/test/java/app/LoginTest.java  (3 lines)", run("list_files", "{\"pattern\":\"**/*Test.java\"}"));
        assertEquals(3, run("list_files", "{}").lines().count());
    }

    @Test
    void searchCodeAndUnknownTools() throws Exception {
        assertTrue(run("search_code", "{\"query\":\"login handle\"}").startsWith("### src/main/java/app/Login.java:1-5"));
        assertTrue(run("delete_everything", "{}").startsWith("Unknown tool"));
        assertTrue(run("search_code", "{}").startsWith("Error"));
    }

    @Test
    void describesToolsInOllamasFormat() {
        var defs = tools.definitions();
        assertEquals(4, defs.size());
        assertEquals("read_file", defs.get(2).path("function").path("name").asText());
        assertEquals("path", defs.get(2).path("function").path("parameters").path("required").get(0).asText());
        assertTrue(defs.get(2).path("function").path("parameters").path("properties").has("start_line"));
    }
}
