package docsync;

import docsync.find.JavaSource;
import docsync.find.JavaSource.Kind;
import docsync.find.JavaSource.Member;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaSourceTest {

    private static final String SRC = """
            package a;

            /** A class. */
            public class Box<T> {

                /** The size, in cm. */
                public static final int SIZE = 3;

                /**
                 * Puts a thing in.
                 *
                 * @param thing what to put
                 * @param <U> a type
                 * @return true if it fit
                 */
                public boolean put(T thing, int count) {
                    return true;
                }

                /** Inner. */
                static class Lid {
                    void close() {
                    }
                }
            }
            """;

    @Test
    void readsMembersWithJavadocAndLines() {
        List<Member> members = JavaSource.parse(SRC).orElseThrow().members();
        Member type = members.stream().filter(m -> m.kind() == Kind.TYPE && m.name().equals("Box")).findFirst().orElseThrow();
        assertEquals(3, type.doc().orElseThrow().startLine());

        Member put = members.stream().filter(m -> m.name().equals("put")).findFirst().orElseThrow();
        assertEquals("put(T, int)", put.signature());
        assertEquals(List.of("thing", "count"), put.params());
        assertEquals("Box", put.owner());
        assertEquals("Box.put(T, int)", put.displayName());
        assertEquals(9, put.doc().orElseThrow().startLine());
        assertEquals(15, put.doc().orElseThrow().endLine());
        assertEquals(List.of("thing", "<U>"), put.doc().orElseThrow().paramTags());
        assertTrue(put.doc().orElseThrow().hasReturnTag());
        assertFalse(put.isVoid());

        Member size = members.stream().filter(m -> m.name().equals("SIZE")).findFirst().orElseThrow();
        assertEquals(Kind.FIELD, size.kind());
        assertTrue(size.code().contains("= 3"));
        assertFalse(size.code().contains("cm"), "code has no comments");

        Member close = members.stream().filter(m -> m.name().equals("close")).findFirst().orElseThrow();
        assertEquals("Box.Lid", close.owner());
        assertTrue(close.isVoid());
        assertTrue(close.doc().isEmpty());
    }

    @Test
    void sameCodeIgnoresCommentsOnly() {
        String commentEdited = SRC.replace("The size, in cm.", "The size, in metres.").replace("what to put", "the thing");
        assertTrue(JavaSource.sameCode(SRC, commentEdited));
        String codeEdited = SRC.replace("SIZE = 3", "SIZE = 4");
        assertFalse(JavaSource.sameCode(SRC, codeEdited));
        assertFalse(JavaSource.sameCode(SRC, "class {"), "unparseable is never the same");
    }

    @Test
    void unparseableFileIsEmpty() {
        assertTrue(JavaSource.parse("public class { oops").isEmpty());
    }
}
