package SOLID_Principles;

import java.util.List;

/**
 * L: LISKOV SUBSTITUTION PRINCIPLE (LSP)
 *
 *   "Objects of a subclass must be usable ANYWHERE the parent class is expected,
 *    without breaking the program."
 *
 * In plain words: if B extends A, then B must keep every promise A makes.
 * A child class may ADD behaviour, but must never REFUSE or BREAK the parent's behaviour.
 *
 * Real-world picture: if a recipe says "use any milk", then almond milk, oat milk
 * and cow's milk must all work. A "milk" that explodes when heated breaks the promise.
 *
 * Example: birds. "All birds can fly"... except penguins.
 */
public class L_LiskovSubstitution {

    // =================================================================
    // ❌ BAD: Bird promises fly(), but Penguin can't keep that promise
    // =================================================================
    static class BadBird {
        void fly() { System.out.println("   Flying high!"); }
    }

    static class BadSparrow extends BadBird { }

    static class BadPenguin extends BadBird {
        @Override
        void fly() {
            // The only way out: refuse. This BREAKS the parent's promise.
            throw new UnsupportedOperationException("Penguins can't fly!");
        }
    }

    // This method trusts the parent's promise: "every BadBird can fly".
    static void makeBirdsFly(List<BadBird> birds) {
        for (BadBird b : birds) {
            b.fly();   // crashes when it meets the penguin
        }
    }

    // =================================================================
    // ✅ GOOD: only promise what EVERY child can really do
    // =================================================================

    // Every bird can eat. That's a promise all birds can keep.
    static class Bird {
        void eat() { System.out.println("   " + getClass().getSimpleName() + " is eating."); }
    }

    // Flying is a separate promise, made only by birds that CAN fly.
    static class FlyingBird extends Bird {
        void fly() { System.out.println("   " + getClass().getSimpleName() + " is flying high!"); }
    }

    static class Sparrow extends FlyingBird { }
    static class Eagle   extends FlyingBird { }
    static class Penguin extends Bird {          // NOT a FlyingBird, so it's never asked to fly
        void swim() { System.out.println("   Penguin is swimming."); }
    }

    public static void main(String[] args) {
        System.out.println("=== ❌ Penguin extends a Bird that promises fly() ===");
        try {
            makeBirdsFly(List.of(new BadSparrow(), new BadPenguin()));
        } catch (UnsupportedOperationException e) {
            System.out.println("   💥 CRASH: " + e.getMessage());
            System.out.println("   -> A Penguin could NOT safely replace a Bird. LSP is broken.");
        }

        System.out.println();
        System.out.println("=== ✅ Separate Bird and FlyingBird ===");
        // Any Bird can be used where a Bird is expected:
        for (Bird b : List.of(new Sparrow(), new Eagle(), new Penguin())) {
            b.eat();
        }
        // Any FlyingBird can be used where a FlyingBird is expected:
        for (FlyingBird f : List.of(new Sparrow(), new Eagle())) {
            f.fly();
        }
        // List.of(new Penguin()) as a List<FlyingBird> would not even COMPILE.
        // The compiler now stops the mistake before the program runs.
        System.out.println("   -> No crash. Every subclass keeps every promise of its parent.");
    }
}
