package testwriter.run;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads the XML report Maven's test runner (Surefire) writes for a test class, at
 * target/surefire-reports/TEST-&lt;class&gt;.xml. It lists every test method and, for the
 * ones that failed, the message and stack trace.
 */
public final class SurefireReport {

    private SurefireReport() {
    }

    /** The test results in the report, or null if there's no report (the tests never ran). */
    public static List<TestCaseResult> read(Path projectDir, String testClass) throws Exception {
        Path file = projectDir.resolve("target/surefire-reports/TEST-" + testClass + ".xml");
        if (!Files.isRegularFile(file)) {
            return null;
        }
        Document doc = Xml.builder().parse(file.toFile());
        List<TestCaseResult> results = new ArrayList<>();
        NodeList cases = doc.getElementsByTagName("testcase");
        for (int i = 0; i < cases.getLength(); i++) {
            Element tc = (Element) cases.item(i);
            String name = tc.getAttribute("name").replaceAll("\\(\\)$", "");
            Element failure = child(tc, "failure");
            Element error = child(tc, "error");
            if (failure != null) {
                results.add(new TestCaseResult(name, TestCaseResult.Outcome.FAILED, message(failure), trace(failure, testClass)));
            } else if (error != null) {
                results.add(new TestCaseResult(name, TestCaseResult.Outcome.ERROR, message(error), trace(error, testClass)));
            } else if (child(tc, "skipped") != null) {
                results.add(TestCaseResult.skipped(name));
            } else {
                results.add(TestCaseResult.passed(name));
            }
        }
        return results;
    }

    private static Element child(Element parent, String tag) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && e.getTagName().equals(tag)) {
                return e;
            }
        }
        return null;
    }

    private static String message(Element e) {
        String type = e.getAttribute("type");
        String msg = e.getAttribute("message");
        String shortType = type.substring(type.lastIndexOf('.') + 1);
        if (msg.isBlank()) {
            return shortType;
        }
        // Assertion failures speak for themselves; for other exceptions the type matters.
        return shortType.equals("AssertionFailedError") ? msg.strip() : shortType + ": " + msg.strip();
    }

    /**
     * The useful part of a stack trace: the frames in the test class and in the code under
     * test, not JUnit's and Java's own. At most 8 lines.
     */
    static String trace(Element e, String testClass) {
        String pkg = testClass.contains(".") ? testClass.substring(0, testClass.lastIndexOf('.')) : "";
        List<String> kept = new ArrayList<>();
        for (String line : e.getTextContent().split("\\R")) {
            String t = line.strip();
            if (!t.startsWith("at ")) {
                continue;
            }
            boolean ours = t.startsWith("at " + testClass) || (!pkg.isEmpty() && t.startsWith("at " + pkg + "."));
            if (ours) {
                kept.add(t);
            }
            if (kept.size() == 8) {
                break;
            }
        }
        return String.join("\n", kept);
    }

    /** Shared, safe XML parser settings: no outside files or DTDs are ever fetched. */
    static final class Xml {
        static DocumentBuilder builder() throws Exception {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            f.setExpandEntityReferences(false);
            f.setNamespaceAware(false);
            return f.newDocumentBuilder();
        }
    }
}
