package testwriter.run;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads JaCoCo's coverage report (target/site/jacoco/jacoco.xml) for one class: how many
 * lines and branches the tests ran, and which lines they never reached.
 */
public final class JacocoReport {

    private JacocoReport() {
    }

    /** Coverage of {@code className}, or null if there's no report or the class isn't in it. */
    public static Coverage read(Path projectDir, String className) throws Exception {
        Path file = projectDir.resolve("target/site/jacoco/jacoco.xml");
        if (!Files.isRegularFile(file)) {
            return null;
        }
        Document doc = SurefireReport.Xml.builder().parse(file.toFile());
        String internal = className.replace('.', '/');
        String pkg = internal.contains("/") ? internal.substring(0, internal.lastIndexOf('/')) : "";
        String simple = internal.substring(internal.lastIndexOf('/') + 1);

        NodeList packages = doc.getElementsByTagName("package");
        for (int i = 0; i < packages.getLength(); i++) {
            Element p = (Element) packages.item(i);
            if (!p.getAttribute("name").equals(pkg)) {
                continue;
            }
            Element cls = null;
            Element source = null;
            for (Node n = p.getFirstChild(); n != null; n = n.getNextSibling()) {
                if (!(n instanceof Element e)) {
                    continue;
                }
                if (e.getTagName().equals("class") && e.getAttribute("name").equals(internal)) {
                    cls = e;
                }
                if (e.getTagName().equals("sourcefile") && e.getAttribute("name").equals(simple + ".java")) {
                    source = e;
                }
            }
            if (cls == null) {
                return null;
            }
            int[] lines = counter(cls, "LINE");
            int[] branches = counter(cls, "BRANCH");
            List<Integer> missed = new ArrayList<>();
            List<Integer> partly = new ArrayList<>();
            if (source != null) {
                for (Node n = source.getFirstChild(); n != null; n = n.getNextSibling()) {
                    if (n instanceof Element line && line.getTagName().equals("line")) {
                        int nr = Integer.parseInt(line.getAttribute("nr"));
                        int mi = Integer.parseInt(line.getAttribute("mi"));
                        int ci = Integer.parseInt(line.getAttribute("ci"));
                        int mb = Integer.parseInt(line.getAttribute("mb"));
                        int cb = Integer.parseInt(line.getAttribute("cb"));
                        if (ci == 0 && mi > 0) {
                            missed.add(nr);
                        } else if (mb > 0 && cb > 0) {
                            partly.add(nr);
                        }
                    }
                }
            }
            return new Coverage(lines[1], lines[0] + lines[1], branches[1], branches[0] + branches[1], missed, partly);
        }
        return null;
    }

    /** The class-level counter of one type, as {missed, covered}. */
    private static int[] counter(Element cls, String type) {
        for (Node n = cls.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && e.getTagName().equals("counter") && e.getAttribute("type").equals(type)) {
                return new int[]{Integer.parseInt(e.getAttribute("missed")), Integer.parseInt(e.getAttribute("covered"))};
            }
        }
        return new int[]{0, 0};
    }
}
