package SOLID_Principles;

/**
 * I: INTERFACE SEGREGATION PRINCIPLE (ISP)
 *
 *   "No class should be forced to implement methods it does not use."
 *
 * In plain words: prefer several SMALL, focused interfaces over one BIG one.
 *
 * Real-world picture: a TV remote with 80 buttons when you only ever use 5.
 * Better to give each device a remote with only the buttons it actually needs.
 *
 * Example: printers. Some only print; some also scan and fax.
 */
public class I_InterfaceSegregation {

    // =================================================================
    // ❌ BAD: one FAT interface that forces every printer to do everything
    // =================================================================
    interface Machine {
        void print(String doc);
        void scan(String doc);
        void fax(String doc);
    }

    static class OfficeMachine implements Machine {
        public void print(String doc) { System.out.println("   Printing " + doc); }
        public void scan(String doc)  { System.out.println("   Scanning " + doc); }
        public void fax(String doc)   { System.out.println("   Faxing " + doc); }
    }

    // A cheap printer that can ONLY print, but the interface forces scan() and fax() on it.
    static class CheapPrinterBad implements Machine {
        public void print(String doc) { System.out.println("   Printing " + doc); }

        // Forced to write methods that make no sense for this device:
        public void scan(String doc) { throw new UnsupportedOperationException("Can't scan!"); }
        public void fax(String doc)  { throw new UnsupportedOperationException("Can't fax!"); }
    }
    // Problem: code that receives a Machine thinks it can scan, then crashes at runtime.

    // =================================================================
    // ✅ GOOD: small interfaces, each with ONE ability
    // =================================================================
    interface Printer { void print(String doc); }
    interface Scanner { void scan(String doc); }
    interface Fax     { void fax(String doc); }

    // The cheap printer implements ONLY what it can do. No fake methods.
    static class CheapPrinter implements Printer {
        public void print(String doc) { System.out.println("   Printing " + doc); }
    }

    // The office machine combines several small interfaces. A class can implement many.
    static class AllInOnePrinter implements Printer, Scanner, Fax {
        public void print(String doc) { System.out.println("   Printing " + doc); }
        public void scan(String doc)  { System.out.println("   Scanning " + doc); }
        public void fax(String doc)   { System.out.println("   Faxing " + doc); }
    }

    // Methods now ask for EXACTLY the ability they need.
    static void scanDocument(Scanner s, String doc) {
        s.scan(doc);
    }

    public static void main(String[] args) {
        System.out.println("=== ❌ One fat interface ===");
        Machine cheap = new CheapPrinterBad();
        cheap.print("report.pdf");
        try {
            cheap.scan("report.pdf");   // compiles fine, because Machine "promises" scan()
        } catch (UnsupportedOperationException e) {
            System.out.println("   💥 CRASH: " + e.getMessage());
        }
        new OfficeMachine().fax("report.pdf");

        System.out.println();
        System.out.println("=== ✅ Small interfaces ===");
        new CheapPrinter().print("report.pdf");
        AllInOnePrinter office = new AllInOnePrinter();
        scanDocument(office, "report.pdf");
        office.fax("report.pdf");
        // scanDocument(new CheapPrinter(), "x");   // ❌ won't COMPILE: CheapPrinter isn't a Scanner
        System.out.println("   -> No fake methods, no crashes. The compiler stops the mistake early.");
    }
}
