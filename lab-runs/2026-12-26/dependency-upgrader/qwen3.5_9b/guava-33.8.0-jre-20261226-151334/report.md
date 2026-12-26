# Upgrade com.google.guava:guava from 17.0 to 33.8.0-jre

**Result: builds and tests pass after 4 fix rounds**

The project builds and its tests pass on 33.8.0-jre.

## What changed

- Fixed build failures caused by removed `Objects.firstNonNull()` method in Guava 31.x+ by switching to Java ternary operators in `Order.java` and `OrderBookTest.java`.
- Resolved compatibility issue with `Objects.toStringHelper(this)` constructor in `Order.java` by using `MoreObjects.toStringHelper("Order")` factory method.
- Updated `com.google.guava:guava` version property in `pom.xml` from 17.0 to 33.8.0-jre.

## Version changed in

- `pom.xml: property <guava.version>`: 17.0 → 33.8.0-jre

## Check by hand

- src/test/java/com/example/orders/OrderBookTest.java is a test and was changed: make sure it still checks what it used to.

## How the agent got there

| Round | What the model changed | Build after | Model time |
|---|---|---|---|
| 1 | 2 edits | failed while compiling the main code (1 error) | 30 s |
| 2 | 1 edit | failed while compiling the main code (1 error) | 44 s |
| 3 | 2 edits | failed while compiling the tests (1 error) | 23 s |
| 4 | 1 edit | build passed | 21 s |

### Round 1

**Diagnosis:** The code uses deprecated/removed methods from older Guava versions: Objects.firstNonNull() was removed (replaced by Java's ternary/null coalescing) and Objects.toStringHelper(Order) constructor was changed - it now requires an instance, not a class type argument.

- `src/main/java/com/example/orders/Order.java`: firstNonNull was removed in Guava 33.x; use Java ternary operator instead
- `src/main/java/com/example/orders/Order.java`: toStringHelper constructor signature changed - needs to create instance, not call static method

### Round 2

**Diagnosis:** The code uses `new com.google.common.base.MoreObjects.ToStringHelper(this)` which expects a class type argument, not an instance, in Guava 33.x. The ToStringHelper constructor now takes the class as the first parameter rather than an instance.

- `src/main/java/com/example/orders/Order.java`: Guava 33.x changed ToStringHelper constructor to take class type, not instance

### Round 3

**Diagnosis:** The error is at line 54 where MoreObjects.ToStringHelper was incorrectly constructed with a Class parameter. In Guava 33.x, toStringHelper() is now a static factory method that takes a String name argument, not a constructor that accepts Class.

- `src/main/java/com/example/orders/Order.java`: Need to import MoreObjects for the static toStringHelper() method
- `src/main/java/com/example/orders/Order.java`: Guava 33.x changed toStringHelper from constructor to static factory method accepting String name

### Round 4

**Diagnosis:** The build fails because Objects.firstNonNull() was removed in Guava 31.x. The test file at line 32 still uses this deprecated method.

- `src/test/java/com/example/orders/OrderBookTest.java`: Objects.firstNonNull was removed in Guava 31.x; replaced with Java ternary operator

## Release notes

From GitHub releases of github.com/google/guava (62 releases).

## The full change

```
 dependency-upgrader/sample-project/pom.xml                           | 2 +-
 .../sample-project/src/main/java/com/example/orders/Order.java       | 5 +++--
 .../src/test/java/com/example/orders/OrderBookTest.java              | 2 +-
 3 files changed, 5 insertions(+), 4 deletions(-)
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
index dc426c2..50c246c 100644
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
+        this.desk = desk != null ? desk : "UNASSIGNED";
     }
 
     public String id() {
@@ -51,7 +52,7 @@ public final class Order {
 
     @Override
     public String toString() {
-        return Objects.toStringHelper(this)
+        return MoreObjects.toStringHelper("Order")
                 .add("id", id)
                 .add("instrument", instrument)
                 .add("quantity", quantity)
diff --git a/dependency-upgrader/sample-project/src/test/java/com/example/orders/OrderBookTest.java b/dependency-upgrader/sample-project/src/test/java/com/example/orders/OrderBookTest.java
index 6fe99ca..0af178d 100644
--- a/dependency-upgrader/sample-project/src/test/java/com/example/orders/OrderBookTest.java
+++ b/dependency-upgrader/sample-project/src/test/java/com/example/orders/OrderBookTest.java
@@ -29,7 +29,7 @@ class OrderBookTest {
 
     @Test
     void testDataFallsBackToADefaultInstrument() {
-        String instrument = Objects.firstNonNull(System.getProperty("sample.instrument"), "PE-FUND-7");
+        String instrument = System.getProperty("sample.instrument") != null ? System.getProperty("sample.instrument") : "PE-FUND-7";
         Order order = new Order("A9", instrument, BigDecimal.ONE, "credit");
         assertEquals("PE-FUND-7", order.instrument());
     }
```

</details>

---
Made by [dependency-upgrader](https://github.com/sanath-upadhya/ai-agents/tree/main/dependency-upgrader) with `qwen3.5:9b` running locally through Ollama.
