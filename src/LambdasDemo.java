import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * LAMBDAS
 *
 *   A LAMBDA is a short, unnamed function that you can store in a variable
 *   and pass around like any other value.
 *
 * Real-world picture: a sticky note with instructions ("double this number")
 * that you hand to someone else. They decide WHEN to follow it; you only
 * decided WHAT to do.
 *
 * SYNTAX
 *   (parameters) -> expression
 *   (parameters) -> { statements; return value; }
 *
 *   x -> x * 2                     one parameter, no brackets needed
 *   (a, b) -> a + b                two parameters
 *   () -> "hello"                  no parameters
 *   (String s) -> s.length()       explicit type (usually optional)
 *
 * WHERE CAN A LAMBDA GO?
 *   Anywhere Java expects a FUNCTIONAL INTERFACE: an interface with exactly
 *   ONE abstract method. The lambda becomes the body of that one method.
 *   Examples: Runnable, Comparator, and everything in java.util.function.
 *
 * THE BUILT-IN FUNCTIONAL INTERFACES YOU'LL USE MOST
 *   Predicate<T>       T -> boolean     "test something"     (filtering)
 *   Function<T, R>     T -> R           "turn T into R"      (mapping)
 *   Consumer<T>        T -> void        "do something with T"(printing, saving)
 *   Supplier<T>        () -> T          "give me a T"        (factories, defaults)
 *   UnaryOperator<T>   T -> T           same type in and out
 *   BiFunction<T,U,R>  (T, U) -> R      two inputs, one output
 *
 * WHY BOTHER?
 *   1. LESS CODE:   no more 6-line anonymous classes for one line of logic.
 *   2. BEHAVIOUR AS DATA: pass "what to do" into a method (sort by X, filter by Y).
 *   3. STREAMS:     the Streams API (see StreamsDemo) is built on lambdas.
 */
public class LambdasDemo {

    // =================================================================
    // 1. BEFORE vs AFTER: anonymous class vs lambda
    // =================================================================
    static void beforeAndAfter() {
        System.out.println("--- 1. Anonymous class vs lambda ---");

        // BEFORE Java 8: an anonymous class just to say "print hello"
        Runnable oldWay = new Runnable() {
            @Override
            public void run() {
                System.out.println("Hello from an anonymous class");
            }
        };

        // AFTER: the same thing as a lambda. Java knows Runnable has one
        // method, run(), so the lambda simply IS that method's body.
        Runnable newWay = () -> System.out.println("Hello from a lambda");

        oldWay.run();
        newWay.run();
    }

    // =================================================================
    // 2. The core built-in functional interfaces
    // =================================================================
    static void builtInInterfaces() {
        System.out.println("\n--- 2. Built-in functional interfaces ---");

        // Predicate: takes a value, answers yes/no
        Predicate<Integer> isEven = n -> n % 2 == 0;
        System.out.println("Is 4 even? " + isEven.test(4));        // true

        // Function: takes a value, returns a (possibly different) type
        Function<String, Integer> length = s -> s.length();
        System.out.println("Length of 'lambda': " + length.apply("lambda")); // 6

        // Consumer: takes a value, returns nothing (a side effect)
        Consumer<String> greeter = name -> System.out.println("Hi, " + name + "!");
        greeter.accept("Alex");

        // Supplier: takes nothing, returns a value
        Supplier<List<String>> newList = () -> new ArrayList<>();
        System.out.println("Fresh list from supplier: " + newList.get());

        // UnaryOperator: same type in and out
        UnaryOperator<String> shout = s -> s.toUpperCase() + "!";
        System.out.println(shout.apply("hello"));                  // HELLO!

        // BiFunction: two inputs, one output
        BiFunction<Integer, Integer, Integer> add = (a, b) -> a + b;
        System.out.println("3 + 5 = " + add.apply(3, 5));

        // Multi-line lambda: use braces and an explicit return
        Function<Integer, String> grade = score -> {
            if (score >= 90) return "A";
            if (score >= 75) return "B";
            return "C";
        };
        System.out.println("Score 82 -> grade " + grade.apply(82));
    }

    // =================================================================
    // 3. Your OWN functional interface
    // =================================================================
    @FunctionalInterface            // optional, but the compiler then checks "exactly one abstract method"
    interface Calculator {
        int calculate(int a, int b);
    }

    static void customFunctionalInterface() {
        System.out.println("\n--- 3. Custom functional interface ---");

        Calculator plus     = (a, b) -> a + b;
        Calculator multiply = (a, b) -> a * b;
        Calculator max      = (a, b) -> a > b ? a : b;

        System.out.println("plus(6, 3)     = " + plus.calculate(6, 3));
        System.out.println("multiply(6, 3) = " + multiply.calculate(6, 3));
        System.out.println("max(6, 3)      = " + max.calculate(6, 3));
    }

    // =================================================================
    // 4. Passing BEHAVIOUR into a method
    // =================================================================
    // One method, many behaviours: the caller decides what "keep" means.
    static List<String> filter(List<String> items, Predicate<String> keep) {
        List<String> result = new ArrayList<>();
        for (String item : items) {
            if (keep.test(item)) result.add(item);
        }
        return result;
    }

    static void passingBehaviour() {
        System.out.println("\n--- 4. Passing behaviour as an argument ---");
        List<String> fruits = List.of("apple", "banana", "cherry", "avocado", "kiwi");

        System.out.println("Starts with 'a': " + filter(fruits, f -> f.startsWith("a")));
        System.out.println("Longer than 5:   " + filter(fruits, f -> f.length() > 5));
        System.out.println("Contains 'i':    " + filter(fruits, f -> f.contains("i")));
    }

    // =================================================================
    // 5. Lambdas with Comparator (sorting)
    // =================================================================
    static void sortingWithLambdas() {
        System.out.println("\n--- 5. Sorting with lambdas ---");
        List<String> names = new ArrayList<>(List.of("Charlie", "bob", "Alice", "Dave"));

        names.sort((a, b) -> a.compareToIgnoreCase(b));
        System.out.println("Alphabetical (ignore case): " + names);

        names.sort((a, b) -> a.length() - b.length());
        System.out.println("By length:                  " + names);

        // Comparator helper methods read even better
        names.sort(Comparator.comparing(String::length).reversed());
        System.out.println("By length, longest first:   " + names);
    }

    // =================================================================
    // 6. METHOD REFERENCES: an even shorter lambda
    // =================================================================
    // When a lambda only calls one existing method, you can name the method
    // directly with ::
    //
    //   s -> s.toUpperCase()          ==  String::toUpperCase     (instance method of the argument)
    //   s -> System.out.println(s)    ==  System.out::println     (method on a specific object)
    //   s -> Integer.parseInt(s)      ==  Integer::parseInt       (static method)
    //   () -> new ArrayList<>()       ==  ArrayList::new          (constructor)
    static void methodReferences() {
        System.out.println("\n--- 6. Method references ---");

        Function<String, String> upper = String::toUpperCase;
        Function<String, Integer> parse = Integer::parseInt;
        Consumer<String> printer = System.out::println;
        Supplier<List<String>> listMaker = ArrayList::new;

        printer.accept(upper.apply("method references are neat"));
        System.out.println("parse(\"42\") + 1 = " + (parse.apply("42") + 1));
        System.out.println("New list: " + listMaker.get());
    }

    // =================================================================
    // 7. Combining lambdas: and / or / negate / andThen / compose
    // =================================================================
    static void combiningLambdas() {
        System.out.println("\n--- 7. Combining lambdas ---");

        Predicate<Integer> isPositive = n -> n > 0;
        Predicate<Integer> isEven     = n -> n % 2 == 0;

        Predicate<Integer> positiveAndEven = isPositive.and(isEven);
        Predicate<Integer> positiveOrEven  = isPositive.or(isEven);
        Predicate<Integer> isOdd           = isEven.negate();

        System.out.println("4 positive AND even? " + positiveAndEven.test(4));   // true
        System.out.println("-4 positive OR even? " + positiveOrEven.test(-4));   // true
        System.out.println("7 odd?               " + isOdd.test(7));             // true

        Function<Integer, Integer> plusTwo = n -> n + 2;
        Function<Integer, Integer> square  = n -> n * n;

        // andThen: do THIS, then THAT.    compose: do THAT first, then THIS.
        System.out.println("plusTwo.andThen(square)(3) = " + plusTwo.andThen(square).apply(3)); // (3+2)^2 = 25
        System.out.println("plusTwo.compose(square)(3) = " + plusTwo.compose(square).apply(3)); // 3^2+2  = 11
    }

    // =================================================================
    // 8. GOTCHA: captured variables must be "effectively final"
    // =================================================================
    static void effectivelyFinal() {
        System.out.println("\n--- 8. Effectively final variables ---");

        String greeting = "Welcome";   // never reassigned, so it's "effectively final"
        Consumer<String> welcome = name -> System.out.println(greeting + ", " + name);
        welcome.accept("Sam");

        // int counter = 0;
        // Runnable r = () -> counter++;   // COMPILE ERROR: counter is modified, so it isn't effectively final
        //
        // Why? A lambda may run later (even on another thread). Java copies
        // the variable's value into the lambda, so letting it change would
        // mean the lambda and the method see different values.
        System.out.println("(Uncomment the lines above to see the compile error.)");
    }

    public static void main(String[] args) {
        beforeAndAfter();
        builtInInterfaces();
        customFunctionalInterface();
        passingBehaviour();
        sortingWithLambdas();
        methodReferences();
        combiningLambdas();
        effectivelyFinal();
    }
}
