# Upgrade com.google.guava:guava from 17.0 to 33.8.0-jre

**Result: builds and tests pass after 2 fix rounds**

The project builds and its tests pass on 33.8.0-jre.

## What changed

- Replaced the removed `Objects.firstNonNull` and `Objects.toStringHelper` with `MoreObjects.firstNonNull` and `MoreObjects.toStringHelper` in `Order.java`, importing `MoreObjects`.
- Updated `OrderBookTest.java` to import `MoreObjects` and call `MoreObjects.firstNonNull`.
- Changed `guava.version` from `17.0` to `33.8.0-jre` in `pom.xml`.
- `Objects.firstNonNull` and `Objects.toStringHelper` were removed in Guava 33.8.0-jre and moved to `MoreObjects`; the project builds and all tests pass.

## Version changed in

- `pom.xml: property <guava.version>`: 17.0 → 33.8.0-jre

## Check by hand

- src/test/java/com/example/orders/OrderBookTest.java is a test and was changed: make sure it still checks what it used to.

## How the agent got there

| Round | What the model changed | Build after | Model time |
|---|---|---|---|
| 1 | 3 edits | failed while compiling the tests (1 error) | 4 min 2 s |
| 2 | 2 edits | build passed | 2 min 10 s |

### Round 1

**Diagnosis:** The build fails because Guava 33.8.0-jre removed `Objects.firstNonNull` and `Objects.toStringHelper` from the `Objects` class. These methods were moved to the `MoreObjects` class in `com.google.common.base`. The code needs to import `MoreObjects` and use its methods instead.

- `src/main/java/com/example/orders/Order.java`: `Objects` still contains `equal` and `hashCode`, but `firstNonNull` and `toStringHelper` were moved to `MoreObjects`.
- `src/main/java/com/example/orders/Order.java`: `MoreObjects.firstNonNull` returns `Object`, so a cast to `String` is needed to assign it to the `String` field `desk`.
- `src/main/java/com/example/orders/Order.java`: `Objects.toStringHelper` was removed; `MoreObjects.toStringHelper` is the replacement.

### Round 2

**Diagnosis:** Guava 33.8.0-jre removed Objects.firstNonNull and moved it to the MoreObjects class. The test file still imports Objects and calls Objects.firstNonNull, causing a compilation error.

- `src/test/java/com/example/orders/OrderBookTest.java`: Objects.firstNonNull was removed from Objects and relocated to MoreObjects in Guava.
- `src/test/java/com/example/orders/OrderBookTest.java`: The method call needs to use MoreObjects instead of Objects.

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
index dc426c2..dfe39fd 100644
--- a/dependency-upgrader/sample-project/src/main/java/com/example/orders/Order.java
+++ b/dependency-upgrader/sample-project/src/main/java/com/example/orders/Order.java
@@ -1,6 +1,7 @@
 package com.example.orders;
 
 import com.google.common.base.Objects;
+import com.google.common.base.MoreObjects;
 
 import java.math.BigDecimal;
 
@@ -17,7 +18,7 @@ public final class Order {
         this.instrument = instrument;
         this.quantity = quantity;
         // Orders booked without a desk go to the default one.
-        this.desk = Objects.firstNonNull(desk, "UNASSIGNED");
+        this.desk = (String) MoreObjects.firstNonNull(desk, "UNASSIGNED");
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
Made by [dependency-upgrader](https://github.com/sanath-upadhya/ai-agents/tree/main/dependency-upgrader) with `nemotron-cascade3` running locally through Ollama.
