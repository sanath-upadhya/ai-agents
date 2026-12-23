package docsync.find;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.AnnotationMemberDeclaration;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.EnumConstantDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.comments.JavadocComment;
import com.github.javaparser.ast.nodeTypes.NodeWithJavadoc;
import com.github.javaparser.javadoc.Javadoc;
import com.github.javaparser.javadoc.JavadocBlockTag;
import com.github.javaparser.printer.DefaultPrettyPrinter;
import com.github.javaparser.printer.configuration.DefaultConfigurationOption;
import com.github.javaparser.printer.configuration.DefaultPrinterConfiguration;
import com.github.javaparser.printer.configuration.DefaultPrinterConfiguration.ConfigOption;
import com.github.javaparser.printer.configuration.PrinterConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * One Java file, read with JavaParser: its classes, methods, constructors and fields, each
 * with its Javadoc and where it sits in the file.
 *
 * It also answers the question the edit guard relies on: is this file's code the same as
 * another version's, comments aside? That's how the agent proves a Javadoc fix didn't touch code.
 */
public final class JavaSource {

    public enum Kind { TYPE, METHOD, CONSTRUCTOR, FIELD, ENUM_CONSTANT }

    /**
     * A Javadoc comment and where it is.
     *
     * @param text      the comment as written, from slash-star-star to star-slash
     * @param startLine first line (1-based)
     * @param endLine   last line
     */
    public record Doc(String text, int startLine, int endLine, List<String> paramTags, boolean hasReturnTag) {
    }

    /**
     * A class, method, constructor or field.
     *
     * @param owner      the enclosing class names, for example "InvoiceSender" or "Outer.Inner"
     * @param name       its own name
     * @param signature  for methods and constructors "name(Type, Type)", else just the name
     * @param params     parameter names, in order (methods and constructors only)
     * @param isVoid     a method that returns nothing
     * @param code       its code with every comment removed, used to tell whether it changed
     * @param startLine  first line of the declaration, Javadoc not included
     * @param endLine    last line
     * @param doc        its Javadoc, if it has one
     */
    public record Member(Kind kind, String owner, String name, String signature, List<String> params,
                         boolean isVoid, String code, int startLine, int endLine, Optional<Doc> doc) {

        /** "InvoiceSender.send(String, boolean)": how it's named in the report and to the model. */
        public String displayName() {
            if (kind == Kind.TYPE) {
                return owner.isEmpty() ? name : owner + "." + name;
            }
            return (owner.isEmpty() ? "" : owner + ".") + signature;
        }

        /** Key that matches the same member across two versions when its signature is unchanged. */
        public String exactKey() {
            return kind + ":" + owner + "#" + signature;
        }

        /** Looser key: same name in the same class, whatever the parameters. */
        public String nameKey() {
            return kind + ":" + owner + "#" + name;
        }

        public int docStart() {
            return doc.map(Doc::startLine).orElse(startLine);
        }
    }

    private static final PrinterConfiguration NO_COMMENTS = new DefaultPrinterConfiguration()
            .removeOption(new DefaultConfigurationOption(ConfigOption.PRINT_COMMENTS))
            .removeOption(new DefaultConfigurationOption(ConfigOption.PRINT_JAVADOC));

    private final CompilationUnit unit;
    private final List<Member> members;

    private JavaSource(CompilationUnit unit) {
        this.unit = unit;
        this.members = readMembers(unit);
    }

    /** Reads the file, or returns empty if it doesn't parse (half-written code, newer syntax). */
    public static Optional<JavaSource> parse(String source) {
        ParseResult<CompilationUnit> result = parser().parse(source);
        if (!result.isSuccessful() || result.getResult().isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new JavaSource(result.getResult().get()));
    }

    private static JavaParser parser() {
        return new JavaParser(new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21)
                .setAttributeComments(true));
    }

    public List<Member> members() {
        return members;
    }

    /** The whole file's code with comments removed. Two versions with the same string differ only in comments and layout. */
    public String codeWithoutComments() {
        return print(unit);
    }

    /** True if both sources parse and their code is the same once comments and layout are ignored. */
    public static boolean sameCode(String a, String b) {
        Optional<JavaSource> x = parse(a);
        Optional<JavaSource> y = parse(b);
        return x.isPresent() && y.isPresent() && x.get().codeWithoutComments().equals(y.get().codeWithoutComments());
    }

    private static String print(Node node) {
        return new DefaultPrettyPrinter(NO_COMMENTS).print(node);
    }

    private static List<Member> readMembers(CompilationUnit unit) {
        List<Member> out = new ArrayList<>();
        for (BodyDeclaration<?> bd : unit.findAll(BodyDeclaration.class)) {
            Optional<Member> m = toMember(bd);
            m.ifPresent(out::add);
        }
        return List.copyOf(out);
    }

    private static Optional<Member> toMember(BodyDeclaration<?> bd) {
        if (bd.getRange().isEmpty()) {
            return Optional.empty();
        }
        int start = bd.getRange().get().begin.line;
        int end = bd.getRange().get().end.line;
        String owner = ownerOf(bd);
        Optional<Doc> doc = docOf(bd);
        if (bd instanceof TypeDeclaration<?> t) {
            // A class's "code" for change detection is its own header, not every member inside it.
            String header = t.getNameAsString() + " " + t.getModifiers() + " " + kindWord(t);
            return Optional.of(new Member(Kind.TYPE, owner, t.getNameAsString(), t.getNameAsString(), List.of(),
                    false, header, start, end, doc));
        }
        if (bd instanceof CallableDeclaration<?> c) {
            List<String> params = c.getParameters().stream().map(Parameter::getNameAsString).toList();
            String signature = c.getNameAsString() + "(" + c.getParameters().stream()
                    .map(p -> p.getType().asString() + (p.isVarArgs() ? "..." : ""))
                    .collect(Collectors.joining(", ")) + ")";
            boolean isVoid = c instanceof MethodDeclaration md && md.getType().isVoidType();
            Kind kind = c instanceof MethodDeclaration ? Kind.METHOD : Kind.CONSTRUCTOR;
            return Optional.of(new Member(kind, owner, c.getNameAsString(), signature, params, isVoid, print(c),
                    start, end, doc));
        }
        if (bd instanceof FieldDeclaration f && !f.getVariables().isEmpty()) {
            String name = f.getVariables().get(0).getNameAsString();
            return Optional.of(new Member(Kind.FIELD, owner, name, name, List.of(), false, print(f), start, end, doc));
        }
        if (bd instanceof EnumConstantDeclaration e) {
            return Optional.of(new Member(Kind.ENUM_CONSTANT, owner, e.getNameAsString(), e.getNameAsString(),
                    List.of(), false, print(e), start, end, doc));
        }
        if (bd instanceof AnnotationMemberDeclaration a) {
            return Optional.of(new Member(Kind.METHOD, owner, a.getNameAsString(), a.getNameAsString() + "()",
                    List.of(), false, print(a), start, end, doc));
        }
        return Optional.empty();
    }

    private static String kindWord(TypeDeclaration<?> t) {
        return t.getClass().getSimpleName();
    }

    private static String ownerOf(Node node) {
        List<String> names = new ArrayList<>();
        Optional<Node> parent = node.getParentNode();
        while (parent.isPresent()) {
            if (parent.get() instanceof TypeDeclaration<?> t) {
                names.add(0, t.getNameAsString());
            }
            parent = parent.get().getParentNode();
        }
        return String.join(".", names);
    }

    private static Optional<Doc> docOf(BodyDeclaration<?> bd) {
        if (!(bd instanceof NodeWithJavadoc<?> withDoc)) {
            return Optional.empty();
        }
        Optional<JavadocComment> comment = withDoc.getJavadocComment();
        if (comment.isEmpty() || comment.get().getRange().isEmpty()) {
            return Optional.empty();
        }
        JavadocComment c = comment.get();
        List<String> params = new ArrayList<>();
        boolean hasReturn = false;
        try {
            Javadoc parsed = c.parse();
            for (JavadocBlockTag tag : parsed.getBlockTags()) {
                if (tag.getType() == JavadocBlockTag.Type.PARAM) {
                    tag.getName().ifPresent(params::add);
                } else if (tag.getType() == JavadocBlockTag.Type.RETURN) {
                    hasReturn = true;
                }
            }
        } catch (RuntimeException e) {
            // A Javadoc JavaParser can't read: keep the comment, skip the tag checks.
        }
        String text = "/**" + c.getContent() + "*/";
        return Optional.of(new Doc(text, c.getRange().get().begin.line, c.getRange().get().end.line,
                List.copyOf(params), hasReturn));
    }
}
