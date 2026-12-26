# Upgrade com.google.guava:guava from 17.0 to 33.8.0-jre

**Result: builds and tests pass after 2 fix rounds**

The project builds and its tests pass on 33.8.0-jre.

## What changed

- `com.google.common.base.Objects.firstNonNull` and `Objects.toStringHelper` were removed in modern Guava; both now live on `com.google.common.base.MoreObjects`.
- In `Order` constructor and `toString()`, swapped the two `Objects.*` calls to `MoreObjects.firstNonNull` / `MoreObjects.toStringHelper` and added the `MoreObjects` import.
- In `OrderBookTest.testDataFallsBackToADefaultInstrument`, replaced the lingering `Objects.firstNonNull` call with `MoreObjects.firstNonNull` and updated the import accordingly.
- Bumped `<guava.version>` in `pom.xml` from `17.0` to `33.8.0-jre`.
- No API changes were needed in `Order`'s public surface; the build and full test suite pass on 33.8.0-jre with these call-site updates.
</think>

- `com.google.common.base.Objects.firstNonNull` and `Objects.toStringHelper` were removed in modern Guava; both moved to `com.google.common.base.MoreObjects`.
- In `Order`'s constructor and `toString()`, replaced `Objects.firstNonNull` → `MoreObjects.firstNonNull` and `Objects.toStringHelper` → `MoreObjects.toStringHelper`, adding the `MoreObjects` import.
- In `OrderBookTest.testDataFallsBackToADefaultInstrument`, replaced the remaining `Objects.firstNonNull` call with `MoreObjects.firstNonNull` and swapped the import.
- Bumped `<guava.version>` in `pom.xml` from `17.0` to `33.8.0-jre`.
- No changes to `Order`'s public API; build and tests pass on 33.8.0-jre after the call-site updates.

## Version changed in

- `pom.xml: property <guava.version>`: 17.0 → 33.8.0-jre

## Check by hand

- src/test/java/com/example/orders/OrderBookTest.java is a test and was changed: make sure it still checks what it used to.

## How the agent got there

| Round | What the model changed | Build after | Model time |
|---|---|---|---|
| 1 | 3 edits | failed while compiling the tests (1 error) | 57 s |
| 2 | 2 edits | build passed | 32 s |

### Round 1

**Diagnosis:** Objects.firstNonNull and Objects.toStringHelper were removed from com.google.common.base.Objects. Their replacements are MoreObjects.firstNonNull and MoreObjects.toStringHelper respectively.

- `src/main/java/com/example/orders/Order.java`: Add import for MoreObjects which now hosts firstNonNull and toStringHelper
- `src/main/java/com/example/orders/Order.java`: Objects.firstNonNull was removed; MoreObjects.firstNonNull is the designated replacement
- `src/main/java/com/example/orders/Order.java`: Objects.toStringHelper was removed; MoreObjects.toStringHelper is the designated replacement

### Round 2

**Diagnosis:** The test file still calls Objects.firstNonNull which was removed from com.google.common.base.Objects; its replacement is MoreObjects.firstNonNull in com.google.common.base.MoreObjects.

- `src/test/java/com/example/orders/OrderBookTest.java`: Objects.firstNonNull was moved to MoreObjects in newer Guava; update the import to match.
- `src/test/java/com/example/orders/OrderBookTest.java`: Objects.firstNonNull was removed; MoreObjects.firstNonNull is the designated replacement.

## Release notes

From GitHub releases of github.com/google/guava (62 releases).

## The full change

```
 dependency-upgrader/sample-project/pom.xml                           | 2 +-
 .../sample-project/src/main/java/com/example/orders/Order.java       | 5 +++--
 .../src/test/java/com/example/orders/OrderBookTest.java              | 4 ++--
 3 files changed, 6 insertions(+), 5 deletions(-)
```

<details><summary>Diff</summary>

```diff
diff --git a/dependency-upgrader/sample-project/pom.xml b/dependency-upgrader/sample-project/pom.xml
index b5ab16c..11d70dd 100644
--- a/dependency-upgrader/sample-project/pom.xml
+++ b/dependency-upgrader/sample-project/pom.xml
@@ -13,7 +13,7 @@
     <properties>
         <maven.compiler.release>21</maven.compiler.release>
         <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
-        <guava.version>17.0</guava.version>
+        <guava.version>33.8.0-jre</guava.version>
     </properties>
 
     <dependencies>
diff --git a/dependency-upgrader/sample-project/src/main/java/com/example/orders/Order.java b/dependency-upgrader/sample-project/src/main/java/com/example/orders/Order.java
index dc426c2..f83afe1 100644
--- a/dependency-upgrader/sample-project/src/main/java/com/example/orders/Order.java
+++ b/dependency-upgrader/sample-project/src/main/java/com/example/orders/Order.java
@@ -1,5 +1,6 @@
 package com.example.orders;
 
+import com.google.common.base.MoreObjects;
 import com.google.common.base.Objects;
 
 import java.math.BigDecimal;
@@ -17,7 +18,7 @@ public final class Order {
         this.instrument = instrument;
         this.quantity = quantity;
         // Orders booked without a desk go to the default one.
-        this.desk = Objects.firstNonNull(desk, "UNASSIGNED");
+        this.desk = MoreObjects.firstNonNull(desk, "UNASSIGNED");
     }
 
     public String id() {
@@ -51,7 +52,7 @@ public final class Order {
 
     @Override
     public String toString() {
-        return Objects.toStringHelper(this)
+        return MoreObjects.toStringHelper(this)
                 .add("id", id)
                 .add("instrument", instrument)
                 .add("quantity", quantity)
diff --git a/dependency-upgrader/sample-project/src/test/java/com/example/orders/OrderBookTest.java b/dependency-upgrader/sample-project/src/test/java/com/example/orders/OrderBookTest.java
index 6fe99ca..c21e100 100644
--- a/dependency-upgrader/sample-project/src/test/java/com/example/orders/OrderBookTest.java
+++ b/dependency-upgrader/sample-project/src/test/java/com/example/orders/OrderBookTest.java
@@ -1,6 +1,6 @@
 package com.example.orders;
 
-import com.google.common.base.Objects;
+import com.google.common.base.MoreObjects;
 import org.junit.jupiter.api.Test;
 
 import java.math.BigDecimal;
@@ -29,7 +29,7 @@ class OrderBookTest {
 
     @Test
     void testDataFallsBackToADefaultInstrument() {
-        String instrument = Objects.firstNonNull(System.getProperty("sample.instrument"), "PE-FUND-7");
+        String instrument = MoreObjects.firstNonNull(System.getProperty("sample.instrument"), "PE-FUND-7");
         Order order = new Order("A9", instrument, BigDecimal.ONE, "credit");
         assertEquals("PE-FUND-7", order.instrument());
     }
```

</details>

---
Made by [dependency-upgrader](https://github.com/sanath-upadhya/ai-agents/tree/main/dependency-upgrader) with `qwen3.8:27b` running locally through Ollama.
