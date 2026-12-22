package reviewer;

import org.junit.jupiter.api.Test;
import reviewer.diff.NumberedPatch;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class NumberedPatchTest {

    static final String PATCH = String.join("\n",
            "@@ -10,4 +10,5 @@ public class OrderService {",
            "     public Order place(Order o) {",
            "-        repo.save(o);",
            "+        validate(o);",
            "+        repo.insert(o);",
            "         return o;",
            "@@ -40,2 +41,3 @@ public class OrderService {",
            "     void validate(Order o) {",
            "+        Objects.requireNonNull(o);",
            "     }");

    @Test
    void numbersEveryLineWithItsLineInTheNewFile() {
        List<NumberedPatch.Hunk> hunks = NumberedPatch.hunks(PATCH);
        assertEquals(2, hunks.size());

        String first = hunks.get(0).text();
        assertTrue(first.contains("   10       public Order place(Order o) {"), first);
        assertTrue(first.contains("      -         repo.save(o);"), "removed lines get no number:\n" + first);
        assertTrue(first.contains("   11 +         validate(o);"), first);
        assertTrue(first.contains("   12 +         repo.insert(o);"), first);
        assertTrue(first.contains("   13           return o;"), first);
        assertEquals(3, hunks.get(0).changedLines());
        assertEquals(Set.of(10, 11, 12, 13), hunks.get(0).newLines());

        assertTrue(hunks.get(1).text().contains("   42 +         Objects.requireNonNull(o);"));
        assertEquals(1, hunks.get(1).changedLines());
    }

    @Test
    void handlesNewFilesAndEmptyInput() {
        List<NumberedPatch.Hunk> hunks = NumberedPatch.hunks("@@ -0,0 +1,2 @@\n+line one\n+line two");
        assertEquals(Set.of(1, 2), hunks.get(0).newLines());
        assertTrue(NumberedPatch.hunks(null).isEmpty());
        assertTrue(NumberedPatch.hunks("").isEmpty());
    }

    @Test
    void ignoresATrailingNewline() {
        List<NumberedPatch.Hunk> hunks = NumberedPatch.hunks("@@ -1,1 +1,1 @@\n-a\n+b\n");
        assertEquals(Set.of(1), hunks.get(0).newLines());
    }
}
