import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * equals() and hashCode(): the same "Book" class written three ways.
 *
 *   equals()   answers: "Do these two objects MEAN the same thing?"
 *   hashCode() answers: "Which bucket should a HashSet/HashMap look in?"
 *
 * THE CONTRACT: if a.equals(b) is true, then a.hashCode() MUST equal b.hashCode().
 * (The reverse is not required. Two different objects may share a hash code; that's a "collision".)
 */
public class EqualsHashCodeDemo {

    // ---------------------------------------------------------------
    // Version 1: overrides nothing. Uses Object's defaults.
    //   Object.equals()   -> same as ==  (is it the SAME object in memory?)
    //   Object.hashCode() -> based on object identity (different for every new object)
    // ---------------------------------------------------------------
    static class BookPlain {
        private final String isbn;
        private final String title;

        BookPlain(String isbn, String title) {
            this.isbn = isbn;
            this.title = title;
        }

        @Override public String toString() { return title + " (" + isbn + ")"; }
    }

    // ---------------------------------------------------------------
    // Version 2: overrides equals() ONLY. This breaks the contract.
    // ---------------------------------------------------------------
    static class BookEqualsOnly {
        private final String isbn;
        private final String title;

        BookEqualsOnly(String isbn, String title) {
            this.isbn = isbn;
            this.title = title;
        }

        // Two books are "equal" if they have the same ISBN.
        @Override
        public boolean equals(Object o) {
            if (this == o) return true;                       // same object, so trivially equal
            if (!(o instanceof BookEqualsOnly other)) return false; // null or a different type
            return isbn.equals(other.isbn);                   // compare the fields that define identity
        }
        // hashCode() NOT overridden: equal books still get different hash codes.

        @Override public String toString() { return title + " (" + isbn + ")"; }
    }

    // ---------------------------------------------------------------
    // Version 3: overrides BOTH, using the SAME fields. This is correct.
    // ---------------------------------------------------------------
    static class Book {
        private final String isbn;
        private final String title;

        Book(String isbn, String title) {
            this.isbn = isbn;
            this.title = title;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Book other)) return false;
            return isbn.equals(other.isbn);
        }

        // Rule of thumb: hash exactly the fields you compare in equals().
        @Override
        public int hashCode() {
            return Objects.hash(isbn);
        }

        @Override public String toString() { return title + " (" + isbn + ")"; }
    }

    public static void main(String[] args) {
        // Note: same ISBN, different title text. We decided ISBN alone defines a book.
        section("1. No overrides (Object defaults)");
        BookPlain p1 = new BookPlain("978-0134685991", "Effective Java");
        BookPlain p2 = new BookPlain("978-0134685991", "Effective Java, 3rd ed.");

        show("p1 == p2", p1 == p2);
        show("p1.equals(p2)", p1.equals(p2));
        show("p1.hashCode()", p1.hashCode());
        show("p2.hashCode()", p2.hashCode());

        Set<BookPlain> plainSet = new HashSet<>();
        plainSet.add(p1);
        plainSet.add(p2);
        show("set size after adding both", plainSet.size());
        System.out.println("   -> Java thinks these are two different books.");

        section("2. equals() only (contract broken)");
        BookEqualsOnly e1 = new BookEqualsOnly("978-0134685991", "Effective Java");
        BookEqualsOnly e2 = new BookEqualsOnly("978-0134685991", "Effective Java, 3rd ed.");
        show("e1 == e2", e1 == e2);
        show("e1.equals(e2)", e1.equals(e2));
        show("e1.hashCode()", e1.hashCode());
        show("e2.hashCode()", e2.hashCode());
        Set<BookEqualsOnly> brokenSet = new HashSet<>();
        brokenSet.add(e1);
        show("set.contains(e2)", brokenSet.contains(e2));
        brokenSet.add(e2);
        show("set size after adding both", brokenSet.size());
        System.out.println("   -> equals() says they're equal, but HashSet never calls it:");
        System.out.println("      the different hash codes send it to a different bucket first.");

        section("3. equals() + hashCode() (correct)");
        Book b1 = new Book("978-0134685991", "Effective Java");
        Book b2 = new Book("978-0134685991", "Effective Java, 3rd ed.");
        show("b1 == b2", b1 == b2);
        show("b1.equals(b2)", b1.equals(b2));
        show("b1.hashCode()", b1.hashCode());
        show("b2.hashCode()", b2.hashCode());
        Set<Book> goodSet = new HashSet<>();
        goodSet.add(b1);
        show("set.contains(b2)", goodSet.contains(b2));
        goodSet.add(b2);
        show("set size after adding both", goodSet.size());

        // The same thing matters for HashMap KEYS.
        Map<Book, Integer> stock = new HashMap<>();
        stock.put(b1, 5);
        show("stock.get(b2)", stock.get(b2));
        System.out.println("   -> Same hash, same bucket, then equals() confirms the match.");

        section("4. How HashSet.contains(x) actually works");
        System.out.println("   step 1: h = x.hashCode()           -> pick a bucket");
        System.out.println("   step 2: for each item in that bucket:");
        System.out.println("             if item.hashCode() == h && item.equals(x) -> found");
        System.out.println("   Wrong hashCode -> wrong bucket -> equals() is never even called.");

        section("5. A collision is allowed (equal hash does NOT mean equal objects)");
        // "Aa" and "BB" are a famous pair of different Strings with the same hash code.
        show("\"Aa\".hashCode()", "Aa".hashCode());
        show("\"BB\".hashCode()", "BB".hashCode());
        show("\"Aa\".equals(\"BB\")", "Aa".equals("BB"));
        System.out.println("   -> Same bucket, but equals() tells them apart. Still correct, just slower.");
    }

    private static void section(String title) {
        System.out.println();
        System.out.println("=== " + title + " ===");
    }

    private static void show(String label, Object value) {
        System.out.printf("   %-30s %s%n", label, value);
    }
}
