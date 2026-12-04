package SOLID_Principles;

/**
 * S: SINGLE RESPONSIBILITY PRINCIPLE (SRP)
 *
 *   "A class should have only ONE reason to change."
 *
 * In plain words: one class = one job.
 *
 * Real-world picture: in a restaurant, the chef cooks, the waiter serves and
 * the cashier takes payment. If one person did all three, a change to the menu,
 * the seating OR the payment system would all land on that one person.
 *
 * Example: an Invoice that calculates its total, prints itself and saves itself.
 */
public class S_SingleResponsibility {

    // =================================================================
    // ❌ BAD: one class with THREE jobs
    // =================================================================
    static class InvoiceDoesEverything {
        private final String customer;
        private final double amount;

        InvoiceDoesEverything(String customer, double amount) {
            this.customer = customer;
            this.amount = amount;
        }

        // Job 1: business math. Changes when tax rules change.
        double totalWithTax() {
            return amount * 1.18;
        }

        // Job 2: formatting. Changes when the print layout changes.
        void print() {
            System.out.println("   Invoice for " + customer + ": $" + String.format("%.2f", totalWithTax()));
        }

        // Job 3: storage. Changes when we move from files to a database.
        void save() {
            System.out.println("   Saving invoice for " + customer + " to file...");
        }
    }
    // Problem: THREE different reasons to change this one class.
    // Someone fixing the print layout could accidentally break the tax math,
    // and you can't reuse the tax math without dragging printing and saving along.

    // =================================================================
    // ✅ GOOD: three classes, one job each
    // =================================================================

    // Holds the data only.
    static class Invoice {
        final String customer;
        final double amount;

        Invoice(String customer, double amount) {
            this.customer = customer;
            this.amount = amount;
        }
    }

    // Only reason to change: tax rules.
    static class InvoiceCalculator {
        double totalWithTax(Invoice invoice) {
            return invoice.amount * 1.18;
        }
    }

    // Only reason to change: how invoices look.
    static class InvoicePrinter {
        private final InvoiceCalculator calculator = new InvoiceCalculator();

        void print(Invoice invoice) {
            System.out.println("   Invoice for " + invoice.customer + ": $"
                    + String.format("%.2f", calculator.totalWithTax(invoice)));
        }
    }

    // Only reason to change: where invoices are stored.
    static class InvoiceRepository {
        void save(Invoice invoice) {
            System.out.println("   Saving invoice for " + invoice.customer + " to file...");
        }
    }

    public static void main(String[] args) {
        System.out.println("=== ❌ One class does everything ===");
        InvoiceDoesEverything bad = new InvoiceDoesEverything("Alice", 100);
        bad.print();
        bad.save();

        System.out.println();
        System.out.println("=== ✅ One class per job ===");
        Invoice invoice = new Invoice("Alice", 100);
        new InvoicePrinter().print(invoice);
        new InvoiceRepository().save(invoice);

        System.out.println();
        System.out.println("   -> Same output. But now a tax change touches ONLY InvoiceCalculator,");
        System.out.println("      a layout change touches ONLY InvoicePrinter, and so on.");
    }
}
