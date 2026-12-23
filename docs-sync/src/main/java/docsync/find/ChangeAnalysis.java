package docsync.find;

import docsync.find.JavaSource.Kind;
import docsync.find.JavaSource.Member;
import docsync.git.ChangeSet;
import docsync.git.FileDiff;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * What the code change did, in the terms docs care about:
 * <ul>
 *   <li><b>gone</b>: names that existed before and now appear in no code file at all
 *       (a removed method, a renamed flag, a deleted setting);</li>
 *   <li><b>changed members</b>: methods, constructors, fields and classes that still exist
 *       but whose code or signature changed;</li>
 *   <li><b>new members and names</b>: things the change added, which docs may need to mention.</li>
 * </ul>
 * All of this is worked out by the program from the diff and the files, without the model.
 */
public class ChangeAnalysis {

    /** A name the change removed from all code. */
    public record Gone(String name, String what, String path) {
    }

    /** A flag or setting the change added to a file. */
    public record Added(String name, String what, String path) {
    }

    /** One member, before and after. */
    public record MemberChange(String path, Member before, Member after) {
        public boolean signatureChanged() {
            return !before.signature().equals(after.signature());
        }
    }

    /** A member that only exists after the change. */
    public record NewMember(String path, Member member) {
    }

    private final List<Gone> gone;
    private final List<Added> added;
    private final List<MemberChange> changed;
    private final List<NewMember> newMembers;
    private final Map<String, String> newSources;

    private ChangeAnalysis(List<Gone> gone, List<Added> added, List<MemberChange> changed, List<NewMember> newMembers,
                           Map<String, String> newSources) {
        this.gone = List.copyOf(gone);
        this.added = List.copyOf(added);
        this.changed = List.copyOf(changed);
        this.newMembers = List.copyOf(newMembers);
        this.newSources = Map.copyOf(newSources);
    }

    /** Nothing changed. Handy in tests. */
    public static ChangeAnalysis empty() {
        return new ChangeAnalysis(List.of(), List.of(), List.of(), List.of(), Map.of());
    }

    public static ChangeAnalysis of(ChangeSet changes, CodeIndex index) throws IOException {
        Map<String, Gone> gone = new LinkedHashMap<>();
        List<Added> added = new ArrayList<>();
        List<MemberChange> changed = new ArrayList<>();
        List<NewMember> fresh = new ArrayList<>();
        Map<String, String> newSources = new HashMap<>();

        for (FileDiff f : changes.codeFiles()) {
            String before = f.isNew() ? "" : changes.before(f.oldPath()).orElse("");
            String after = f.isDeleted() ? "" : changes.current(f.newPath()).orElse("");
            String afterCode = Comments.strip(f.path(), after);
            String beforeCode = Comments.strip(f.path(), before);
            if (!f.isDeleted()) {
                newSources.put(f.newPath(), after);
            }

            // Flags and settings: removed from this file and not found in any code now = gone.
            String removedText = String.join("\n", f.removed());
            String addedText = String.join("\n", f.added());
            for (String s : Symbols.flags(removedText)) {
                if (!Symbols.mentions(afterCode, s) && !index.codeMentions(s)) {
                    gone.putIfAbsent(s, new Gone(s, "flag", f.path()));
                }
            }
            for (String s : Symbols.settings(removedText)) {
                if (!Symbols.mentions(afterCode, s) && !index.codeMentions(s)) {
                    gone.putIfAbsent(s, new Gone(s, "setting", f.path()));
                }
            }
            for (String s : Symbols.flags(addedText)) {
                if (!Symbols.mentions(beforeCode, s)) {
                    added.add(new Added(s, "flag", f.path()));
                }
            }
            for (String s : Symbols.settings(addedText)) {
                if (!Symbols.mentions(beforeCode, s)) {
                    added.add(new Added(s, "setting", f.path()));
                }
            }

            if (!FileDiff.isJava(f.path())) {
                continue;
            }
            Optional<JavaSource> oldSrc = before.isEmpty() ? Optional.empty() : JavaSource.parse(before);
            Optional<JavaSource> newSrc = after.isEmpty() ? Optional.empty() : JavaSource.parse(after);
            List<Member> oldMembers = oldSrc.map(JavaSource::members).orElse(List.of());
            List<Member> newMembers = newSrc.map(JavaSource::members).orElse(List.of());
            Matching m = match(oldMembers, newMembers);
            for (var pair : m.pairs.entrySet()) {
                Member b = pair.getKey();
                Member a = pair.getValue();
                if (!b.code().equals(a.code()) || !b.signature().equals(a.signature())) {
                    changed.add(new MemberChange(f.path(), b, a));
                }
            }
            for (Member b : m.unmatchedOld) {
                // A removed member is "gone" only if its name isn't used anywhere any more.
                if (b.name().length() >= 3 && !index.codeMentions(b.name())) {
                    String what = switch (b.kind()) {
                        case TYPE -> "class";
                        case METHOD, CONSTRUCTOR -> "method";
                        case FIELD, ENUM_CONSTANT -> "field";
                    };
                    if (b.kind() != Kind.CONSTRUCTOR) {
                        gone.putIfAbsent(b.name(), new Gone(b.name(), what, f.path()));
                    }
                }
            }
            if (!oldSrc.isEmpty() || before.isEmpty()) {
                for (Member a : m.unmatchedNew) {
                    fresh.add(new NewMember(f.path(), a));
                }
            }
        }
        return new ChangeAnalysis(new ArrayList<>(gone.values()), added, changed, fresh, newSources);
    }

    private record Matching(Map<Member, Member> pairs, List<Member> unmatchedOld, List<Member> unmatchedNew) {
    }

    /** Pairs each old member with its new self: same signature first, then same name if that's unambiguous. */
    static Matching match(List<Member> oldMembers, List<Member> newMembers) {
        Map<Member, Member> pairs = new LinkedHashMap<>();
        List<Member> restOld = new ArrayList<>();
        Set<Member> usedNew = new LinkedHashSet<>();
        Map<String, Member> newByExact = new HashMap<>();
        for (Member n : newMembers) {
            newByExact.putIfAbsent(n.exactKey(), n);
        }
        for (Member o : oldMembers) {
            Member n = newByExact.get(o.exactKey());
            if (n != null && !usedNew.contains(n)) {
                pairs.put(o, n);
                usedNew.add(n);
            } else {
                restOld.add(o);
            }
        }
        List<Member> restNew = newMembers.stream().filter(n -> !usedNew.contains(n)).toList();
        List<Member> unmatchedOld = new ArrayList<>();
        Set<Member> usedByName = new LinkedHashSet<>();
        for (Member o : restOld) {
            List<Member> sameNameOld = restOld.stream().filter(x -> x.nameKey().equals(o.nameKey())).toList();
            List<Member> sameNameNew = restNew.stream().filter(x -> x.nameKey().equals(o.nameKey())).toList();
            if (sameNameOld.size() == 1 && sameNameNew.size() == 1) {
                pairs.put(o, sameNameNew.get(0));
                usedByName.add(sameNameNew.get(0));
            } else {
                unmatchedOld.add(o);
            }
        }
        List<Member> unmatchedNew = restNew.stream().filter(n -> !usedByName.contains(n)).toList();
        return new Matching(pairs, unmatchedOld, unmatchedNew);
    }

    public List<Gone> gone() {
        return gone;
    }

    public List<Added> added() {
        return added;
    }

    public List<MemberChange> changed() {
        return changed;
    }

    public List<NewMember> newMembers() {
        return newMembers;
    }

    /** The current text of a changed code file. */
    public String newSource(String path) {
        return newSources.getOrDefault(path, "");
    }

    /** Names whose signature or value changed but which still exist: weaker hints for docs. */
    public List<MemberChange> apiChanges() {
        return changed.stream()
                .filter(c -> c.after().kind() != Kind.TYPE)
                .filter(c -> c.signatureChanged() || c.after().kind() == Kind.FIELD
                        || c.after().kind() == Kind.ENUM_CONSTANT)
                .toList();
    }

    public boolean isEmpty() {
        return gone.isEmpty() && added.isEmpty() && changed.isEmpty() && newMembers.isEmpty();
    }
}
