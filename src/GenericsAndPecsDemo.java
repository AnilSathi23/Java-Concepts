import java.util.ArrayList;
import java.util.List;

/**
 * GENERICS and PECS
 *
 * ---------------------------------------------------------------------
 * PART 1: GENERICS
 * ---------------------------------------------------------------------
 * Generics let you write a class or method ONCE and use it with many types,
 * while the COMPILER still checks that you use the right type.
 *
 *   List<String> names = new ArrayList<>();
 *        ^^^^^^
 *        the "type parameter": this list holds Strings and ONLY Strings.
 *
 * Real-world picture: a labelled storage box. A box labelled "Shoes" only
 * accepts shoes, so when you open it you KNOW you'll get shoes out.
 * An unlabelled box (no generics) accepts anything, and you find out what's
 * inside only when you open it, which may be a nasty surprise.
 *
 * Common letters for type parameters (just a convention):
 *   T = Type    E = Element    K = Key    V = Value
 *
 * ---------------------------------------------------------------------
 * PART 2: PECS = "Producer Extends, Consumer Super"
 * ---------------------------------------------------------------------
 * A rule for choosing wildcards (?) in method parameters.
 *
 *   PRODUCER: a list you READ / TAKE things FROM      -> use  <? extends T>
 *   CONSUMER: a list you WRITE / PUT things INTO      -> use  <? super T>
 *   BOTH read and write                               -> use  <T> (no wildcard)
 *
 * The question to ask about a parameter: "Does it GIVE me items, or does it TAKE my items?"
 *
 * Real-world picture:
 *   - A fruit VENDING MACHINE produces fruit. If it's an "apple machine" or a
 *     "banana machine", either way what comes out is a fruit. You can TAKE
 *     from it, but you can't stock it (you don't know which fruit it holds).
 *       -> "a machine of something that EXTENDS Fruit"
 *   - A FRUIT BIN consumes fruit. If you have apples, you can drop them into an
 *     "apple bin", a "fruit bin" or a "food bin". Anything that accepts apples
 *     or something MORE general works.
 *       -> "a bin of something that is a SUPER type of Apple"
 *
 * This file uses Java's built-in number types, which form the same shape:
 *
 *            Object
 *              |
 *            Number          (like "Fruit")
 *           /      \
 *      Integer    Double     (like "Apple", "Banana")
 */
public class GenericsAndPecsDemo {

    // =================================================================
    // 1. A GENERIC CLASS: one Box that works for any type T
    // =================================================================
    static class Box<T> {
        private T item;                        // T is whatever type the user picks

        void put(T item) { this.item = item; }
        T get()          { return item; }      // returns a T, so no cast needed
    }

    // =================================================================
    // 2. A GENERIC METHOD: <T> before the return type declares the type parameter
    // =================================================================
    static <T> T firstOf(List<T> list) {
        return list.get(0);                    // works for a List of ANY type
    }

    // =================================================================
    // 3. A BOUNDED type parameter: T must be Number or a subclass of Number
    // =================================================================
    static <T extends Number> double doubleIt(T number) {
        // Because T "extends Number", the compiler knows T has doubleValue().
        return number.doubleValue() * 2;
    }

    // =================================================================
    // 4. PRODUCER EXTENDS: we only READ from the list
    // =================================================================
    // "Give me a list of ANY kind of Number: List<Integer>, List<Double>, List<Number>."
    static double sum(List<? extends Number> numbers) {
        double total = 0;
        for (Number n : numbers) {             // READING is safe: whatever is inside IS a Number
            total += n.doubleValue();
        }

        // numbers.add(5);                     // won't COMPILE.
        // Why? The list might really be a List<Double>. Adding an Integer to it
        // would corrupt it. Java can't know, so it forbids ALL adds (except null).

        return total;
    }

    // =================================================================
    // 5. CONSUMER SUPER: we only WRITE into the list
    // =================================================================
    // "Give me a list that can HOLD Integers: List<Integer>, List<Number>, List<Object>."
    static void addOneToThree(List<? super Integer> bin) {
        bin.add(1);                            // WRITING Integers is safe: every allowed list accepts them
        bin.add(2);
        bin.add(3);

        Object first = bin.get(0);             // reading only gives you Object.
        // Integer x = bin.get(0);             // won't COMPILE: it might be a List<Object> holding a String.
    }

    // =================================================================
    // 6. BOTH TOGETHER: copy from a PRODUCER into a CONSUMER
    // (This is exactly how java.util.Collections.copy is declared.)
    // =================================================================
    static <T> void copy(List<? extends T> source,    // PRODUCER: we take items out  -> extends
                         List<? super T> destination) // CONSUMER: we put items in    -> super
    {
        for (T item : source) {
            destination.add(item);
        }
    }

    public static void main(String[] args) {

        // -------------------------------------------------------------
        section("1. WITHOUT generics: the compiler can't help you");
        List rawList = new ArrayList();        // a "raw" list: holds Object, anything goes
        rawList.add("hello");
        rawList.add(42);                       // oops, an Integer sneaks in. No error.
        try {
            for (Object o : rawList) {
                String s = (String) o;         // you must CAST, and the cast can fail
                System.out.println("   Got: " + s);
            }
        } catch (ClassCastException e) {
            System.out.println("   CRASH at RUNTIME: ClassCastException (42 is not a String)");
        }

        // -------------------------------------------------------------
        section("2. WITH generics: mistakes are caught at COMPILE time");
        List<String> names = new ArrayList<>();
        names.add("hello");
        // names.add(42);                      // won't COMPILE: 42 is not a String
        String first = names.get(0);           // no cast needed
        System.out.println("   Got: " + first + " (no cast, no crash)");

        // -------------------------------------------------------------
        section("3. Generic class Box<T>");
        Box<String> stringBox = new Box<>();
        stringBox.put("Shoes");
        Box<Integer> intBox = new Box<>();
        intBox.put(7);
        System.out.println("   Box<String>  holds: " + stringBox.get());
        System.out.println("   Box<Integer> holds: " + intBox.get());
        // stringBox.put(99);                  // won't COMPILE: this box only takes Strings

        // -------------------------------------------------------------
        section("4. Generic method and bounded type");
        System.out.println("   firstOf([a, b, c])   = " + firstOf(List.of("a", "b", "c")));
        System.out.println("   firstOf([10, 20])    = " + firstOf(List.of(10, 20)));
        System.out.println("   doubleIt(5)          = " + doubleIt(5));
        System.out.println("   doubleIt(2.5)        = " + doubleIt(2.5));
        // doubleIt("hi");                     // won't COMPILE: String is not a Number

        // -------------------------------------------------------------
        section("5. The surprise that makes PECS necessary");
        List<Integer> ints = new ArrayList<>(List.of(1, 2, 3));
        // List<Number> nums = ints;           // won't COMPILE, even though Integer IS-A Number!
        //
        // Why? If it were allowed, you could then do:
        //     nums.add(3.14);                 // a Double...
        // ...and now `ints`, a List<Integer>, secretly contains a Double. Broken.
        //
        // So: Integer IS-A Number, but List<Integer> is NOT a List<Number>.
        // Wildcards (? extends / ? super) are how we say "a list of SOME related type".
        System.out.println("   List<Integer> is NOT a List<Number> (see comments in code).");
        System.out.println("   Wildcards solve this. That's what PECS is about.");

        // -------------------------------------------------------------
        section("6. PRODUCER EXTENDS: sum(List<? extends Number>)");
        List<Integer> integers = List.of(1, 2, 3);
        List<Double> doubles   = List.of(1.5, 2.5);
        System.out.println("   sum(List<Integer>) = " + sum(integers));
        System.out.println("   sum(List<Double>)  = " + sum(doubles));
        System.out.println("   -> One method reads from BOTH lists. The lists PRODUCE numbers for us.");

        // -------------------------------------------------------------
        section("7. CONSUMER SUPER: addOneToThree(List<? super Integer>)");
        List<Integer> intBin    = new ArrayList<>();
        List<Number>  numberBin = new ArrayList<>();
        List<Object>  objectBin = new ArrayList<>(List.of("already here"));
        addOneToThree(intBin);
        addOneToThree(numberBin);
        addOneToThree(objectBin);
        System.out.println("   List<Integer> = " + intBin);
        System.out.println("   List<Number>  = " + numberBin);
        System.out.println("   List<Object>  = " + objectBin);
        // addOneToThree(doubles);             // won't COMPILE: a List<Double> can't hold Integers
        System.out.println("   -> One method writes into all three. The lists CONSUME our Integers.");

        // -------------------------------------------------------------
        section("8. BOTH: copy(producer, consumer)");
        List<Integer> from = List.of(10, 20, 30);      // produces Integers
        List<Number>  to   = new ArrayList<>(List.of(0.5));  // consumes them (a Number list holds Integers fine)
        copy(from, to);
        System.out.println("   copied " + from + " into List<Number> -> " + to);

        // -------------------------------------------------------------
        section("Summary");
        System.out.println("   Generics:  List<String> = compiler-checked types, no casts, no surprises.");
        System.out.println("   PECS:      ask \"does this parameter GIVE me items or TAKE my items?\"");
        System.out.println("              GIVES (producer, I read)  -> ? extends T");
        System.out.println("              TAKES (consumer, I write) -> ? super T");
        System.out.println("              BOTH                      -> T");
    }

    private static void section(String title) {
        System.out.println();
        System.out.println("=== " + title + " ===");
    }
}
