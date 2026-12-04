package SOLID_Principles;

/**
 * D: DEPENDENCY INVERSION PRINCIPLE (DIP)
 *
 *   "High-level code should not depend on low-level details.
 *    Both should depend on ABSTRACTIONS (interfaces)."
 *
 * In plain words: don't hard-wire a class to one specific helper with `new`.
 * Depend on an interface and let someone HAND you the helper (usually via the constructor).
 *
 * Real-world picture: a lamp has a standard plug, not wires soldered into the wall.
 * The lamp (high-level) and the power grid (low-level) both agree on the socket
 * (the abstraction), so either side can change without the other caring.
 *
 * This is the same idea as the Phone that HAS-A CameraPart in
 * CompositionOverInheritanceDemo: the phone depended on the CameraPart
 * interface, so any camera could be plugged in.
 *
 * Example: an OrderService that notifies customers when an order is placed.
 */
public class D_DependencyInversion {

    // =================================================================
    // ❌ BAD: OrderService is hard-wired to email
    // =================================================================
    static class EmailSender {
        void sendEmail(String msg) { System.out.println("   📧 Email: " + msg); }
    }

    static class OrderServiceBad {
        // `new EmailSender()` welds this class to email forever.
        private final EmailSender sender = new EmailSender();

        void placeOrder(String item) {
            System.out.println("   Order placed: " + item);
            sender.sendEmail("Your order for " + item + " is confirmed.");
        }
    }
    // Problems:
    //   - Want SMS instead? You must EDIT OrderServiceBad.
    //   - In a unit test, it would send a real email every time.

    // =================================================================
    // ✅ GOOD: both sides depend on an interface
    // =================================================================

    // The ABSTRACTION ("the socket"). OrderService only knows about this.
    interface MessageSender {
        void send(String msg);
    }

    // Low-level details: each one plugs into the socket.
    static class EmailMessageSender implements MessageSender {
        public void send(String msg) { System.out.println("   📧 Email: " + msg); }
    }

    static class SmsMessageSender implements MessageSender {
        public void send(String msg) { System.out.println("   📱 SMS: " + msg); }
    }

    // A fake for tests: sends nothing, just remembers the last message.
    static class FakeMessageSender implements MessageSender {
        String lastMessage;
        public void send(String msg) { lastMessage = msg; }
    }

    // High-level business logic. It has NO idea whether it's email, SMS or a fake.
    static class OrderService {
        private final MessageSender sender;

        // DEPENDENCY INJECTION: the helper is handed in from outside.
        OrderService(MessageSender sender) {
            this.sender = sender;
        }

        void placeOrder(String item) {
            System.out.println("   Order placed: " + item);
            sender.send("Your order for " + item + " is confirmed.");
        }
    }

    public static void main(String[] args) {
        System.out.println("=== ❌ Hard-wired to email ===");
        new OrderServiceBad().placeOrder("Headphones");
        System.out.println("   -> Switching to SMS means editing OrderServiceBad.");

        System.out.println();
        System.out.println("=== ✅ Depends on an interface; helper is injected ===");
        new OrderService(new EmailMessageSender()).placeOrder("Headphones");
        new OrderService(new SmsMessageSender()).placeOrder("Headphones");

        FakeMessageSender fake = new FakeMessageSender();
        new OrderService(fake).placeOrder("Headphones");
        System.out.println("   (test) fake captured: \"" + fake.lastMessage + "\"");
        System.out.println("   -> Email, SMS or a test fake, and OrderService never changed.");
    }
}
