/**
 * COMPOSITION OVER INHERITANCE
 *
 *   Inheritance  = "IS-A"  relationship:  class Phone extends Camera
 *   Composition  = "HAS-A" relationship:  class Phone { private Camera camera; }
 *
 * Real-world picture: a phone is NOT a camera. A phone HAS a camera inside it,
 * as one of its parts. If a better camera comes out, you swap the part and
 * the phone is still the same phone.
 *
 * The principle: when you want to REUSE behaviour, prefer holding an object
 * (composition) over extending a class (inheritance).
 *
 * Goal of this example: a Phone that can take photos, make calls AND charge.
 */
public class CompositionOverInheritanceDemo {

    // =================================================================
    // THE PARTS: small, independent classes that each do ONE job.
    // =================================================================

    // CameraPart is an INTERFACE: it describes WHAT a camera can do
    // ("take a photo") without saying HOW. Any class that implements it
    // can be plugged into a phone, just like a real replaceable part.
    interface CameraPart {
        String takePhoto();
    }

    static class BasicCamera implements CameraPart {
        public String takePhoto() { return "Click! 12 MP photo taken."; }
    }

    static class ProCamera implements CameraPart {
        public String takePhoto() { return "Click! 48 MP photo with night mode taken."; }
    }

    static class Radio {
        String call(String person) { return "Calling " + person + "..."; }
    }

    // A third part. Adding it changed NOTHING in BasicCamera, ProCamera or Radio.
    // Each part is independent.
    static class Battery {
        private int level = 20;   // percent

        String charge() {
            level = 100;
            return "Charging... battery now at " + level + "%.";
        }

        int getLevel() { return level; }
    }

    // =================================================================
    // ATTEMPT A: INHERITANCE. "A Phone IS-A Camera."
    // =================================================================
    static class PhoneInherited extends BasicCamera {
        // We get takePhoto() for free by BEING a BasicCamera. Sounds easy, but:
        //
        //   1. It's simply untrue: a phone is not a camera. Java now believes it,
        //      so a PhoneInherited can be passed anywhere a camera is expected.
        //
        //   2. We also need calling and charging. Can we extend Radio and Battery too?
        //        class PhoneInherited extends BasicCamera, Radio, Battery   // ❌ COMPILE ERROR
        //      Java allows only ONE parent class, so there's no room for them.
        //
        //   3. The camera is fixed forever. This phone will ALWAYS be a
        //      BasicCamera. There is no way to upgrade it to a ProCamera later.
    }

    // =================================================================
    // ATTEMPT B: COMPOSITION. "A Phone HAS-A Camera, a Radio and a Battery."
    // =================================================================
    static class Phone {
        // The parts live INSIDE the phone as private fields.
        // The camera field's type is the interface CameraPart, so ANY camera fits.
        // It's not final, so it can be replaced later.
        private CameraPart camera;
        private final Radio radio;      // part #2, which inheritance couldn't give us
        private final Battery battery;  // part #3: just one more field

        Phone(CameraPart camera) {
            this.camera = camera;       // the camera is handed in from outside
            this.radio = new Radio();
            this.battery = new Battery();
        }

        // DELEGATION: the phone doesn't know HOW to take a photo.
        // It just asks its camera part to do it.
        String takePhoto() {
            return camera.takePhoto();
        }

        // Same idea: the phone asks its radio part to make the call.
        String call(String person) {
            return radio.call(person);
        }

        // Adding the Battery ability = one field above + this one delegating method.
        String charge() {
            return battery.charge();
        }

        int batteryLevel() {
            return battery.getLevel();
        }

        // Swap a part while the program runs.
        // Impossible with inheritance, because the parent class is fixed at compile time.
        void upgradeCamera(CameraPart newCamera) {
            this.camera = newCamera;
        }
    }

    public static void main(String[] args) {
        section("A: Inheritance (Phone extends BasicCamera)");
        PhoneInherited oldPhone = new PhoneInherited();
        show("takePhoto()", oldPhone.takePhoto());
        show("is it a camera?", (oldPhone instanceof CameraPart));
        System.out.println("   -> Works, but Java now thinks a phone IS a camera.");
        System.out.println("   -> It can't make calls or charge (no room to extend Radio or Battery).");
        System.out.println("   -> Its camera can never be upgraded.");

        section("B: Composition (Phone has a Camera, Radio and Battery)");
        Phone phone = new Phone(new BasicCamera());
        show("takePhoto()", phone.takePhoto());
        show("call(\"Mom\")", phone.call("Mom"));
        show("batteryLevel()", phone.batteryLevel() + "%");
        show("charge()", phone.charge());
        System.out.println("   -> Three parts, three abilities. No limit on how many parts.");

        section("B: Swap a part at runtime");
        System.out.println("   Upgrading the camera to a ProCamera...");
        phone.upgradeCamera(new ProCamera());
        show("takePhoto()", phone.takePhoto());
        show("call(\"Mom\")", phone.call("Mom"));
        show("batteryLevel()", phone.batteryLevel() + "%");
        System.out.println("   -> SAME phone object, better camera. The other parts are untouched.");
        System.out.println("   -> Inheritance can't do this: a parent class can't be swapped.");
    }

    private static void section(String title) {
        System.out.println();
        System.out.println("=== " + title + " ===");
    }

    private static void show(String label, Object value) {
        System.out.printf("   %-22s %s%n", label, value);
    }
}
