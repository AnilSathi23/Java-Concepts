/**
 * UNCHECKED EXCEPTIONS
 *
 * WHERE THEY SIT IN THE HIERARCHY
 *
 *                  Throwable
 *                 /         \
 *            Error           Exception
 *                                \
 *                            RuntimeException       <- UNCHECKED: this class and all its children
 *                           /    |      |     \
 *          NullPointerException  |  ArithmeticException
 *        ArrayIndexOutOfBounds   |  IllegalArgumentException
 *                                |     \
 *                                |   NumberFormatException
 *                          your own "extends RuntimeException"
 *
 * WHAT "UNCHECKED" MEANS
 *   The COMPILER does NOT check them. You are NOT forced to catch or declare them.
 *   The code compiles fine and the problem only shows up when the program RUNS.
 *
 * WHEN THEY HAPPEN
 *   Usually because of a BUG in the code, i.e. a mistake the programmer could have avoided:
 *     - calling a method on null
 *     - dividing by zero
 *     - using index 5 on an array of size 3
 *     - passing an invalid argument (like a negative age)
 *
 * HOW TO DEAL WITH THEM
 *   Mostly by PREVENTING them (check for null, check the index, validate input),
 *   not by wrapping everything in try/catch. Fix the bug instead of hiding it.
 *
 * Real-world picture: tripping over your own shoelace. Nobody makes you sign a form
 * before walking ("I plan for shoelace trips"). You just tie your shoes properly.
 *
 * CHECKED vs UNCHECKED, IN ONE TABLE
 *   +----------------------+------------------------------+-------------------------------+
 *   |                      | CHECKED                      | UNCHECKED                     |
 *   +----------------------+------------------------------+-------------------------------+
 *   | Extends              | Exception                    | RuntimeException              |
 *   | Compiler forces      | catch OR "throws"            | nothing                       |
 *   | Typical cause        | outside world (file, network)| programming bug               |
 *   | Usual fix            | catch and recover            | prevent it / fix the code     |
 *   | Examples             | IOException, SQLException    | NullPointerException,         |
 *   |                      |                              | ArithmeticException           |
 *   +----------------------+------------------------------+-------------------------------+
 */
public class UncheckedExceptionDemo {

    // =================================================================
    // Your OWN unchecked exception: extend RuntimeException
    // =================================================================
    static class InvalidAgeException extends RuntimeException {
        InvalidAgeException(int age) {
            super("Age must be between 0 and 150, but was " + age);
        }
    }

    // No "throws" needed in the signature, because the exception is unchecked.
    static void setAge(int age) {
        if (age < 0 || age > 150) {
            throw new InvalidAgeException(age);   // reject bad input early ("fail fast")
        }
        System.out.println("   Age set to " + age);
    }

    public static void main(String[] args) {

        // Each example below COMPILES fine. The compiler doesn't warn about any of them.
        // We catch them here only so the demo keeps running and you can see each one.

        // -------------------------------------------------------------
        section("1. NullPointerException: using something that is null");
        String name = null;
        try {
            System.out.println(name.length());          // name points to nothing
        } catch (NullPointerException e) {
            System.out.println("   Caught: " + e.getClass().getSimpleName());
        }
        // PREVENT it instead:
        int length = (name == null) ? 0 : name.length();
        System.out.println("   Prevented with a null check. length = " + length);

        // -------------------------------------------------------------
        section("2. ArithmeticException: dividing an int by zero");
        int total = 10;
        int people = 0;
        try {
            System.out.println(total / people);
        } catch (ArithmeticException e) {
            System.out.println("   Caught: " + e.getClass().getSimpleName() + " (" + e.getMessage() + ")");
        }
        // PREVENT it instead:
        if (people != 0) {
            System.out.println(total / people);
        } else {
            System.out.println("   Prevented: checked people != 0 before dividing.");
        }

        // -------------------------------------------------------------
        section("3. ArrayIndexOutOfBoundsException: index past the end");
        int[] scores = {90, 85, 70};                      // valid indexes: 0, 1, 2
        try {
            System.out.println(scores[3]);
        } catch (ArrayIndexOutOfBoundsException e) {
            System.out.println("   Caught: " + e.getClass().getSimpleName() + " (" + e.getMessage() + ")");
        }
        // PREVENT it instead: loop using the array's real length.
        for (int i = 0; i < scores.length; i++) {
            System.out.print(i == 0 ? "   Prevented, safe loop: " + scores[i] : ", " + scores[i]);
        }
        System.out.println();

        // -------------------------------------------------------------
        section("4. NumberFormatException: text that isn't a number");
        // This one is a common case where catching IS reasonable,
        // because the bad input comes from a user, not from your code.
        String userInput = "12abc";
        try {
            int n = Integer.parseInt(userInput);
            System.out.println("   Parsed " + n);
        } catch (NumberFormatException e) {
            System.out.println("   Caught: " + e.getMessage());
            System.out.println("   -> Ask the user to type a valid number.");
        }

        // -------------------------------------------------------------
        section("5. Custom unchecked exception (InvalidAgeException)");
        setAge(25);
        try {
            setAge(-5);
        } catch (InvalidAgeException e) {
            System.out.println("   Caught: " + e.getMessage());
        }

        // -------------------------------------------------------------
        section("6. What happens if you DON'T catch an unchecked exception");
        System.out.println("   The program stops and prints a stack trace, for example:");
        System.out.println("     Exception in thread \"main\" java.lang.ArithmeticException: / by zero");
        System.out.println("         at UncheckedExceptionDemo.main(UncheckedExceptionDemo.java:42)");
        System.out.println("   The stack trace tells you the exact file and line of the bug.");
        // To see it for real, uncomment the next line and run again:
        // System.out.println(10 / 0);

        // -------------------------------------------------------------
        section("Summary");
        System.out.println("   Unchecked = extends RuntimeException.");
        System.out.println("   The compiler does NOT force you to handle it.");
        System.out.println("   Usually a bug: prevent it with checks rather than catching it.");
    }

    private static void section(String title) {
        System.out.println();
        System.out.println("=== " + title + " ===");
    }
}
