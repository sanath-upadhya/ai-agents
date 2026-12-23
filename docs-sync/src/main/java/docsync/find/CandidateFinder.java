package docsync.find;

import docsync.Settings;
import docsync.find.ChangeAnalysis.Added;
import docsync.find.ChangeAnalysis.Gone;
import docsync.find.ChangeAnalysis.MemberChange;
import docsync.find.ChangeAnalysis.NewMember;
import docsync.find.JavaSource.Doc;
import docsync.find.JavaSource.Kind;
import docsync.find.JavaSource.Member;
import docsync.find.MarkdownSections.Section;
import docsync.git.ChangeSet;
import docsync.git.FileDiff;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Picks the doc blocks worth asking the model about. This is the program's half of the
 * work, and it's all plain code: no model is involved in deciding where to look.
 *
 * <ol>
 *   <li>Javadoc on a method, constructor, field or class whose code changed.</li>
 *   <li>Javadoc anywhere in the repo that mentions a name the change removed.</li>
 *   <li>Markdown sections that mention a removed name, anywhere in the repo.</li>
 *   <li>Markdown sections near the change (same folder or above) that mention a method whose
 *       signature changed or a constant whose value changed, or that list options from a file
 *       where the change added a new option.</li>
 * </ol>
 * Alongside, it checks each changed method's {@code @param} tags against its parameters,
 * which needs no model at all.
 */
public final class CandidateFinder {

    private static final Pattern JAVADOC = Pattern.compile("(?s)/\\*\\*.*?\\*/");
    private static final int MAX_HUNK_LINES = 60;

    /** What came out: the blocks to ask about, in order, and the ones over the cap. */
    public record Found(List<Candidate> toCheck, List<Candidate> skipped) {
    }

    private final ChangeSet changes;
    private final ChangeAnalysis analysis;
    private final CodeIndex index;
    private final Settings settings;
    private final Map<String, Candidate> byKey = new LinkedHashMap<>();

    public CandidateFinder(ChangeSet changes, ChangeAnalysis analysis, CodeIndex index, Settings settings) {
        this.changes = changes;
        this.analysis = analysis;
        this.index = index;
        this.settings = settings;
    }

    public Found find() {
        javadocOfChangedCode();
        javadocMentioningGone();
        markdown();
        List<Candidate> all = new ArrayList<>(byKey.values());
        all.sort(Comparator.comparingInt(Candidate::priority)
                .thenComparing(Candidate::path)
                .thenComparingInt(Candidate::startLine));
        int cap = Math.min(all.size(), settings.maxCandidates());
        return new Found(List.copyOf(all.subList(0, cap)), List.copyOf(all.subList(cap, all.size())));
    }

    // ---- Javadoc ----

    private void javadocOfChangedCode() {
        for (MemberChange c : analysis.changed()) {
            Member after = c.after();
            if (after.doc().isEmpty()) {
                continue;
            }
            Doc doc = after.doc().get();
            List<String> reasons = new ArrayList<>();
            if (c.signatureChanged()) {
                reasons.add("The signature changed from `" + c.before().signature() + "` to `" + after.signature() + "`.");
            } else if (after.kind() == Kind.TYPE) {
                continue; // a class's own header rarely changes; its members are checked one by one
            } else {
                reasons.add("The code of " + describe(after) + " changed.");
            }
            String oldDoc = c.before().doc().map(Doc::text).orElse("");
            if (!oldDoc.equals(doc.text())) {
                reasons.add("This Javadoc was also edited in the same change, so it may already be up to date.");
            }
            List<String> facts = tagFacts(after, doc);
            String evidence = "Before the change (code only):\n```java\n" + cap(c.before().code(), 4000)
                    + "\n```\nAfter the change (code only):\n```java\n" + cap(after.code(), 4000) + "\n```";
            add(new Candidate(Candidate.Kind.JAVADOC, c.path(), doc.startLine(), doc.endLine(), after.displayName(),
                    reasons, facts, evidence, facts.isEmpty() ? 2 : 0));
        }
        for (NewMember n : analysis.newMembers()) {
            Member m = n.member();
            if (m.doc().isEmpty()) {
                continue;
            }
            List<String> facts = tagFacts(m, m.doc().get());
            if (facts.isEmpty()) {
                continue; // new code with new docs: the author just wrote them
            }
            add(new Candidate(Candidate.Kind.JAVADOC, n.path(), m.doc().get().startLine(), m.doc().get().endLine(),
                    m.displayName(), List.of("This is new in the change, and its tags don't match its parameters."),
                    facts, "The code (no comments):\n```java\n" + cap(m.code(), 4000) + "\n```", 0));
        }
    }

    /** Mistakes in @param and @return that the program can prove by comparing with the code. */
    static List<String> tagFacts(Member m, Doc doc) {
        List<String> facts = new ArrayList<>();
        if (m.kind() != Kind.METHOD && m.kind() != Kind.CONSTRUCTOR) {
            return facts;
        }
        for (String tag : doc.paramTags()) {
            if (tag.startsWith("<")) {
                continue; // @param <T> documents a type parameter
            }
            if (!m.params().contains(tag)) {
                facts.add("`@param " + tag + "` names a parameter that " + m.signature() + " doesn't have.");
            }
        }
        if (doc.paramTags().stream().anyMatch(t -> !t.startsWith("<"))) {
            for (String p : m.params()) {
                if (!doc.paramTags().contains(p)) {
                    facts.add("Parameter `" + p + "` has no `@param` tag, though the others do.");
                }
            }
        }
        if (m.isVoid() && doc.hasReturnTag()) {
            facts.add("`@return` on a method that returns nothing.");
        }
        return facts;
    }

    private void javadocMentioningGone() {
        if (analysis.gone().isEmpty()) {
            return;
        }
        for (var file : index.javaFiles().entrySet()) {
            String text = file.getValue();
            Matcher m = JAVADOC.matcher(text);
            while (m.find()) {
                String comment = m.group();
                List<Gone> hits = analysis.gone().stream().filter(g -> Mentions.mentions(comment, g.name())).toList();
                if (hits.isEmpty()) {
                    continue;
                }
                int start = lineOf(text, m.start());
                int end = lineOf(text, m.end() - 1);
                List<String> reasons = new ArrayList<>();
                StringBuilder evidence = new StringBuilder();
                for (Gone g : hits) {
                    reasons.add(goneReason(g));
                    evidence.append(evidenceFor(g.path(), g.name()));
                }
                add(new Candidate(Candidate.Kind.JAVADOC, file.getKey(), start, end,
                        "Javadoc in " + file.getKey() + " at line " + start, reasons, List.of(),
                        evidence.toString().strip(), 1));
            }
        }
    }

    // ---- Markdown ----

    private void markdown() {
        for (var file : index.docs().entrySet()) {
            String path = file.getKey();
            String text = file.getValue();
            for (Section s : MarkdownSections.split(text)) {
                String body = MarkdownSections.slice(text, s.startLine(), s.endLine());
                List<String> reasons = new ArrayList<>();
                StringBuilder evidence = new StringBuilder();
                int priority = 9;
                for (Gone g : analysis.gone()) {
                    if (Mentions.mentions(body, g.name())) {
                        reasons.add(goneReason(g));
                        evidence.append(evidenceFor(g.path(), g.name()));
                        priority = Math.min(priority, 1);
                    }
                }
                for (MemberChange c : analysis.apiChanges()) {
                    if (near(path, c.path()) && Mentions.mentions(body, c.after().name())) {
                        reasons.add(c.signatureChanged()
                                ? "Mentions `" + c.after().name() + "`, whose signature changed from `"
                                + c.before().signature() + "` to `" + c.after().signature() + "`."
                                : "Mentions `" + c.after().name() + "`, whose definition changed.");
                        evidence.append("In ").append(c.path()).append(", before:\n```java\n")
                                .append(cap(c.before().code(), 2000)).append("\n```\nafter:\n```java\n")
                                .append(cap(c.after().code(), 2000)).append("\n```\n\n");
                        priority = Math.min(priority, 3);
                    }
                }
                for (Added a : analysis.added()) {
                    if (!near(path, a.path()) || Mentions.mentions(body, a.name())) {
                        continue;
                    }
                    Set<String> siblings = siblings(a, body);
                    if (!siblings.isEmpty()) {
                        reasons.add("Lists other " + a.what() + "s from " + a.path() + " (" + String.join(", ", siblings)
                                + "), and the change adds `" + a.name() + "`, which it doesn't mention.");
                        evidence.append(evidenceFor(a.path(), a.name()));
                        priority = Math.min(priority, 3);
                    }
                }
                if (reasons.isEmpty()) {
                    continue;
                }
                String where = path + (s.heading().isEmpty() ? " (top)" : ", \"" + s.heading() + "\"")
                        + " (lines " + s.startLine() + "-" + s.endLine() + ")";
                add(new Candidate(Candidate.Kind.MARKDOWN, path, s.startLine(), s.endLine(), where, reasons, List.of(),
                        cap(evidence.toString().strip(), settings.maxEvidenceChars()), priority));
            }
        }
    }

    /** Flags (or settings) in the same source file that this section already lists. */
    private Set<String> siblings(Added a, String body) {
        String source = analysis.newSource(a.path());
        Set<String> inSource = a.what().equals("flag") ? Symbols.flags(source) : Symbols.settings(source);
        Set<String> out = new LinkedHashSet<>();
        for (String s : inSource) {
            if (!s.equals(a.name()) && Symbols.mentions(body, s)) {
                out.add("`" + s + "`");
                if (out.size() == 3) {
                    break;
                }
            }
        }
        return out;
    }

    /** A doc is "near" a code file when it sits in the same folder or a folder above it. */
    static boolean near(String docPath, String codePath) {
        int slash = docPath.lastIndexOf('/');
        String docDir = slash < 0 ? "" : docPath.substring(0, slash + 1);
        return docDir.isEmpty() || codePath.startsWith(docDir);
    }

    private static String goneReason(Gone g) {
        return "Mentions `" + g.name() + "`, a " + g.what() + " the change removed from " + g.path()
                + " (no code mentions it any more).";
    }

    /** The hunks of a changed file that contain a name, so the model sees what replaced it. */
    private String evidenceFor(String path, String name) {
        StringBuilder sb = new StringBuilder();
        for (FileDiff f : changes.files()) {
            if (!f.path().equals(path)) {
                continue;
            }
            for (String hunk : f.hunks()) {
                if (hunk.contains(name)) {
                    sb.append(capLines(hunk, MAX_HUNK_LINES));
                    if (!hunk.endsWith("\n")) {
                        sb.append('\n');
                    }
                }
            }
            if (!sb.isEmpty()) {
                return "The change to " + path + ":\n```diff\n" + sb + "```\n\n";
            }
        }
        return "";
    }

    private void add(Candidate c) {
        byKey.merge(c.key(), c, Candidate::mergedWith);
    }

    private static String describe(Member m) {
        return switch (m.kind()) {
            case FIELD, ENUM_CONSTANT -> "`" + m.name() + "`";
            default -> "`" + m.signature() + "`";
        };
    }

    static int lineOf(String text, int offset) {
        int line = 1;
        for (int i = 0; i < offset && i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }

    static String cap(String text, int chars) {
        return text.length() <= chars ? text : text.substring(0, chars) + "\n... (cut)";
    }

    static String capLines(String text, int maxLines) {
        String[] lines = text.split("\n", -1);
        if (lines.length <= maxLines) {
            return text;
        }
        return String.join("\n", java.util.Arrays.copyOf(lines, maxLines)) + "\n... (" + (lines.length - maxLines)
                + " more lines)\n";
    }
}
