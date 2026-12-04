import java.util.ArrayList;
import java.util.List;

/**
 * IMMUTABILITY
 *
 *   An IMMUTABLE object is one whose state can NEVER change after it is created.
 *   To "change" it, you create a NEW object with the new values.
 *
 * Real-world picture: a printed birth certificate. You can't edit it with a pen.
 * If a detail is wrong, the office issues a NEW certificate. Anyone holding the
 * old one can trust that it never changes behind their back.
 *
 * You already use an immutable class every day: String.
 *   String s = "hello";
 *   s.toUpperCase();      // does NOT change s; it returns a NEW String "HELLO"
 *
 * Why bother?
 *   1. SAFETY:   nobody can change your object behind your back.
 *   2. THREADS:  immutable objects are automatically thread-safe (nothing to change = nothing to lock).
 *   3. HASHING:  safe to use as HashMap keys / HashSet elements (the hashCode never changes).
 *   4. SIMPLE:   an object is in exactly one state for its whole life, which is easy to reason about.
 *
 * THE 5 RULES FOR AN IMMUTABLE CLASS
 *   1. Make the class `final`              so no subclass can add mutable behaviour.
 *   2. Make every field `private final`    so fields are assigned once and hidden.
 *   3. Provide NO setters                  so nothing can change a field after construction.
 *   4. Defensive-copy mutable inputs       so the caller can't change our list after passing it in.
 *   5. Never hand out mutable internals    so the caller can't change our list through a getter.
 */
public class ImmutabilityDemo {

    // =================================================================
    // BAD: a MUTABLE class
    // =================================================================
    static class MutableStudent {
        private String name;
        private List<String> courses;

        MutableStudent(String name, List<String> courses) {
            this.name = name;
            this.courses = courses;        // stores the CALLER'S list, not a copy
        }

        void setName(String name) { this.name = name; }   // anyone can change it

        String getName()          { return name; }
        List<String> getCourses() { return courses; }     // hands out our REAL list
    }

    // =================================================================
    // GOOD: an IMMUTABLE class, following all 5 rules
    // =================================================================
    static final class Student {                    // Rule 1: final class
        private final String name;                  // Rule 2: private final fields
        private final List<String> courses;

        Student(String name, List<String> courses) {
            this.name = name;
            // Rule 4: DEFENSIVE COPY. List.copyOf makes our OWN unmodifiable copy,
            // so later changes to the caller's list don't affect us.
            this.courses = List.copyOf(courses);
        }

        // Rule 3: NO setters. Only getters.
        String getName() { return name; }

        // Rule 5: our list is already unmodifiable (from List.copyOf),
        // so it's safe to return. Any attempt to change it throws an exception.
        List<String> getCourses() { return courses; }

        // Want a "changed" student? Return a NEW object, like String.toUpperCase() does.
        // The original stays exactly as it was.
        Student withName(String newName) {
            return new Student(newName, courses);
        }

        @Override
        public String toString() { return name + " " + courses; }
    }

    // =================================================================
    // SHORTCUT: a record (Java 16+)
    // A record automatically makes the class final, its fields private final,
    // gives it no setters, and generates the constructor, getters, equals(),
    // hashCode() and toString(). You still need rule 4 for mutable fields like List.
    // =================================================================
    record StudentRecord(String name, List<String> courses) {
        StudentRecord {                              // "compact constructor": runs before fields are set
            courses = List.copyOf(courses);          // Rule 4: defensive copy
        }
    }

    public static void main(String[] args) {

        // -------------------------------------------------------------
        section("1. String is immutable");
        String greeting = "hello";
        String upper = greeting.toUpperCase();
        show("greeting", greeting);
        show("upper", upper);
        System.out.println("   -> toUpperCase() returned a NEW String. The original is unchanged.");

        // -------------------------------------------------------------
        section("2. MUTABLE class: changes leak in from outside");
        List<String> myCourses = new ArrayList<>(List.of("Math", "Physics"));
        MutableStudent m = new MutableStudent("Alice", myCourses);
        show("before", m.getName() + " " + m.getCourses());

        m.setName("Bob");                      // problem 1: setter changes it
        myCourses.add("Hacking 101");          // problem 2: caller's list is the SAME list
        m.getCourses().clear();                // problem 3: getter hands out the real list
        m.getCourses().add("Nothing left");
        show("after", m.getName() + " " + m.getCourses());
        System.out.println("   -> Name, courses: everything was changed from outside the class.");

        // -------------------------------------------------------------
        section("3. IMMUTABLE class: nothing can change it");
        List<String> courses = new ArrayList<>(List.of("Math", "Physics"));
        Student s = new Student("Alice", courses);
        show("before", s);

        // s.setName("Bob");                   // won't COMPILE: there is no setter
        courses.add("Hacking 101");            // changes the caller's list only (we kept a copy)
        try {
            s.getCourses().add("Hacking 101"); // the list we hand out is unmodifiable
        } catch (UnsupportedOperationException e) {
            System.out.println("   getCourses().add(...)  -> UnsupportedOperationException");
        }
        show("after", s);
        System.out.println("   -> Still Alice [Math, Physics]. Nothing leaked in.");

        // -------------------------------------------------------------
        section("4. \"Changing\" an immutable object = making a NEW one");
        Student renamed = s.withName("Bob");
        show("original", s);
        show("renamed", renamed);
        show("same object?", s == renamed);
        System.out.println("   -> withName() returned a new Student. The original is untouched.");

        // -------------------------------------------------------------
        section("5. final is NOT the same as immutable");
        final List<String> finalList = new ArrayList<>(List.of("A"));
        // finalList = new ArrayList<>();      // won't COMPILE: the VARIABLE can't point elsewhere
        finalList.add("B");                    // ...but the OBJECT it points to can still change
        show("finalList", finalList);
        System.out.println("   -> final locks the REFERENCE, not the OBJECT. That's why rule 4 exists.");

        // -------------------------------------------------------------
        section("6. record: the short way");
        List<String> recCourses = new ArrayList<>(List.of("Math"));
        StudentRecord r = new StudentRecord("Alice", recCourses);
        recCourses.add("Hacking 101");         // doesn't affect r (defensive copy)
        show("record", r);
        show("r.name()", r.name());            // record getters have no "get" prefix
    }

    private static void section(String title) {
        System.out.println();
        System.out.println("=== " + title + " ===");
    }

    private static void show(String label, Object value) {
        System.out.printf("   %-14s %s%n", label, value);
    }
}
