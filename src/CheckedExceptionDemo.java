import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;

/**
 * CHECKED EXCEPTIONS
 *
 * WHERE THEY SIT IN THE HIERARCHY
 *
 *                  Throwable
 *                 /         \
 *            Error           Exception            <- CHECKED (except the RuntimeException branch)
 *     (JVM problems,        /         \
 *      e.g. OutOfMemory)  IOException   RuntimeException   <- UNCHECKED (see UncheckedExceptionDemo)
 *                         SQLException
 *                         your own "extends Exception"
 *
 * WHAT "CHECKED" MEANS
 *   The COMPILER checks that you deal with it. If a method can throw a checked
 *   exception, every caller MUST do one of two things, or the code won't compile:
 *     1. CATCH it:    try { ... } catch (IOException e) { ... }
 *     2. DECLARE it:  void myMethod() throws IOException { ... }   (pass it up to the caller)
 *
 * WHEN THEY'RE USED
 *   For problems OUTSIDE your program's control that a careful program should
 *   expect and recover from:
 *     - a file that doesn't exist
 *     - a network that is down
 *     - a bank account without enough money
 *   Your code isn't "wrong" when these happen. The world just didn't cooperate.
 *
 * Real-world picture: a flight booking. "The flight might be full" is something
 * every booking system MUST plan for. Java forces you to plan for checked exceptions.
 */
public class CheckedExceptionDemo {

    // =================================================================
    // 1. A BUILT-IN checked exception: IOException (reading a file)
    // =================================================================

    // This method DECLARES "throws IOException" (option 2).
    // It doesn't handle the problem itself; it passes it up to whoever calls it.
    static String readFirstLine(String path) throws IOException {
        // try-with-resources: the reader is closed automatically, even if an exception happens.
        try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
            return reader.readLine();
        }
    }
    // If you deleted "throws IOException" above, this line would NOT compile:
    //   error: unreported exception IOException; must be caught or declared to be thrown

    // =================================================================
    // 2. Your OWN checked exception: extend Exception
    // =================================================================
    static class InsufficientFundsException extends Exception {
        private final double shortBy;

        InsufficientFundsException(double shortBy) {
            super("Not enough money. Short by $" + shortBy);  // the message, shown by getMessage()
            this.shortBy = shortBy;
        }

        double getShortBy() { return shortBy; }
    }

    static class BankAccount {
        private double balance;

        BankAccount(double balance) { this.balance = balance; }

        // "throws" warns every caller: "this can fail, and you MUST plan for it."
        void withdraw(double amount) throws InsufficientFundsException {
            if (amount > balance) {
                throw new InsufficientFundsException(amount - balance);
            }
            balance -= amount;
        }

        double getBalance() { return balance; }
    }

    public static void main(String[] args) {

        // -------------------------------------------------------------
        section("1. Built-in checked exception (IOException)");
        // Option 1: CATCH it. The compiler forces this try/catch (or a "throws" on main).
        try {
            String line = readFirstLine("does-not-exist.txt");
            System.out.println("   First line: " + line);
        } catch (IOException e) {
            System.out.println("   Caught: " + e.getClass().getSimpleName());
            System.out.println("   Message: " + e.getMessage());
            System.out.println("   -> Recovered: we could ask the user for a different file.");
        }

        // -------------------------------------------------------------
        section("2. Custom checked exception (InsufficientFundsException)");
        BankAccount account = new BankAccount(100);

        try {
            account.withdraw(30);
            System.out.println("   Withdrew $30. Balance: $" + account.getBalance());

            account.withdraw(500);          // this one fails
            System.out.println("   (never printed: the line above jumped to catch)");
        } catch (InsufficientFundsException e) {
            System.out.println("   Caught: " + e.getMessage());
            System.out.println("   Short by: $" + e.getShortBy());
            System.out.println("   -> Recovered: show the user a friendly message. Balance still $"
                    + account.getBalance());
        }

        // -------------------------------------------------------------
        section("3. finally: runs whether or not an exception happened");
        try {
            account.withdraw(1000);
        } catch (InsufficientFundsException e) {
            System.out.println("   catch:   " + e.getMessage());
        } finally {
            System.out.println("   finally: always runs (good for cleanup, like closing connections)");
        }

        // -------------------------------------------------------------
        section("Summary");
        System.out.println("   Checked = extends Exception (but not RuntimeException).");
        System.out.println("   The COMPILER forces you to catch it or declare it with 'throws'.");
        System.out.println("   Use for expected, recoverable problems outside your control.");
    }

    private static void section(String title) {
        System.out.println();
        System.out.println("=== " + title + " ===");
    }
}
