package SOLID_Principles;

import java.util.List;

/**
 * O: OPEN/CLOSED PRINCIPLE (OCP)
 *
 *   "Software should be OPEN for extension, but CLOSED for modification."
 *
 * In plain words: you should be able to ADD new features by writing NEW code,
 * without EDITING old code that already works.
 *
 * Real-world picture: a phone charger socket. You can plug in new devices
 * (extension) without rewiring the wall (modification).
 *
 * Example: a checkout that accepts different payment methods.
 */
public class O_OpenClosed {

    // =================================================================
    // BAD: every new payment method means EDITING this class
    // =================================================================
    static class CheckoutWithIfElse {
        void pay(String method, double amount) {
            if (method.equals("CARD")) {
                System.out.println("   Paid $" + amount + " by card.");
            } else if (method.equals("UPI")) {
                System.out.println("   Paid $" + amount + " by UPI.");
            }
            // Want PayPal? You must open this class and add another "else if".
            // Every edit risks breaking CARD and UPI, which already worked,
            // and every change means re-testing the whole method.
        }
    }

    // =================================================================
    // GOOD: new payment methods are NEW classes. Checkout never changes.
    // =================================================================

    // The "socket": describes what any payment method must be able to do.
    interface PaymentMethod {
        void pay(double amount);
    }

    static class CardPayment implements PaymentMethod {
        public void pay(double amount) { System.out.println("   Paid $" + amount + " by card."); }
    }

    static class UpiPayment implements PaymentMethod {
        public void pay(double amount) { System.out.println("   Paid $" + amount + " by UPI."); }
    }

    // ADDED LATER: a brand-new class. No existing code was edited.
    static class PayPalPayment implements PaymentMethod {
        public void pay(double amount) { System.out.println("   Paid $" + amount + " by PayPal."); }
    }

    // CLOSED for modification: this class never needs to change again.
    // OPEN for extension: it works with any PaymentMethod, even ones written later.
    static class Checkout {
        void pay(PaymentMethod method, double amount) {
            method.pay(amount);   // no if/else: each method knows how to pay itself
        }
    }

    public static void main(String[] args) {
        System.out.println("=== ❌ if/else checkout ===");
        CheckoutWithIfElse bad = new CheckoutWithIfElse();
        bad.pay("CARD", 50);
        bad.pay("UPI", 50);
        bad.pay("PAYPAL", 50);
        System.out.println("   -> PayPal printed NOTHING. Supporting it means editing the class.");

        System.out.println();
        System.out.println("=== ✅ Plug-in payment methods ===");
        Checkout checkout = new Checkout();
        for (PaymentMethod m : List.of(new CardPayment(), new UpiPayment(), new PayPalPayment())) {
            checkout.pay(m, 50);
        }
        System.out.println("   -> PayPal works, and Checkout was never touched.");
    }
}
