import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * STREAMS
 *
 *   A STREAM is a pipeline that takes data from a source (a List, an array,
 *   a range of numbers...), passes it through a series of steps, and produces
 *   a result. You describe WHAT you want, not HOW to loop.
 *
 * Real-world picture: a factory conveyor belt.
 *   SOURCE           the boxes put on the belt          list.stream()
 *   INTERMEDIATE     stations that inspect/change them  .filter(...).map(...)
 *   TERMINAL         the packing station at the end     .collect(...) / .count()
 *
 * Loop vs stream, same task: "names of adults, uppercased"
 *
 *   List<String> result = new ArrayList<>();          people.stream()
 *   for (Person p : people) {                             .filter(p -> p.age() >= 18)
 *       if (p.age() >= 18) {                              .map(p -> p.name().toUpperCase())
 *           result.add(p.name().toUpperCase());           .toList();
 *       }
 *   }
 *
 * KEY FACTS
 *   1. LAZY:       intermediate steps do nothing until a terminal step runs.
 *   2. ONE-SHOT:   a stream can be consumed only once; make a new one to reuse.
 *   3. NON-DESTRUCTIVE: the source list is NOT modified; you get a new result.
 *   4. BUILT ON LAMBDAS: every step takes a lambda (see LambdasDemo).
 *
 * COMMON OPERATIONS
 *   Intermediate (return a Stream):  filter, map, flatMap, sorted, distinct, limit, skip, peek
 *   Terminal (return a result):      collect, toList, forEach, count, reduce, sum,
 *                                    min, max, anyMatch, allMatch, noneMatch, findFirst
 */
public class StreamsDemo {

    // A small data class to work with (a record is a compact immutable class)
    record Employee(String name, String department, double salary, int age) {}

    static final List<Employee> EMPLOYEES = List.of(
            new Employee("Alice",   "Engineering", 120_000, 30),
            new Employee("Bob",     "Engineering",  95_000, 45),
            new Employee("Charlie", "Sales",        60_000, 28),
            new Employee("Diana",   "Sales",        75_000, 35),
            new Employee("Eve",     "HR",           55_000, 50),
            new Employee("Frank",   "Engineering", 105_000, 25)
    );

    // =================================================================
    // 1. Creating streams
    // =================================================================
    static void creatingStreams() {
        System.out.println("--- 1. Creating streams ---");

        List<String> list = List.of("a", "b", "c");
        list.stream().forEach(s -> System.out.print(s + " "));              // from a collection
        System.out.println();

        Arrays.stream(new int[]{1, 2, 3}).forEach(n -> System.out.print(n + " ")); // from an array
        System.out.println();

        Stream.of("x", "y", "z").forEach(s -> System.out.print(s + " "));   // from values
        System.out.println();

        IntStream.rangeClosed(1, 5).forEach(n -> System.out.print(n + " ")); // a range: 1..5
        System.out.println();

        Stream.iterate(1, n -> n * 2).limit(6)                              // generated: 1,2,4,8,...
              .forEach(n -> System.out.print(n + " "));
        System.out.println();
    }

    // =================================================================
    // 2. filter / map / sorted / distinct / limit / skip
    // =================================================================
    static void basicOperations() {
        System.out.println("\n--- 2. filter, map, sorted, distinct, limit, skip ---");
        List<Integer> numbers = List.of(5, 3, 8, 1, 9, 3, 2, 8, 7);

        // filter: keep only elements that pass the test
        System.out.println("Evens:            " + numbers.stream().filter(n -> n % 2 == 0).toList());

        // map: transform each element
        System.out.println("Squared:          " + numbers.stream().map(n -> n * n).toList());

        // distinct + sorted
        System.out.println("Distinct, sorted: " + numbers.stream().distinct().sorted().toList());

        // sorted with a comparator (descending)
        System.out.println("Descending:       " + numbers.stream().sorted(Comparator.reverseOrder()).toList());

        // skip + limit: like paging ("skip 2, take 3")
        System.out.println("Skip 2, take 3:   " + numbers.stream().skip(2).limit(3).toList());

        // Chaining several steps together
        List<String> names = EMPLOYEES.stream()
                .filter(e -> e.salary() > 70_000)     // keep high earners
                .map(Employee::name)                  // Employee -> String
                .sorted()                             // alphabetical
                .toList();
        System.out.println("Earn > 70k:       " + names);

        System.out.println("Original list unchanged: " + numbers);
    }

    // =================================================================
    // 3. Terminal operations: count, sum, average, min, max, match, find
    // =================================================================
    static void terminalOperations() {
        System.out.println("\n--- 3. Terminal operations ---");

        long engineers = EMPLOYEES.stream().filter(e -> e.department().equals("Engineering")).count();
        System.out.println("Number of engineers: " + engineers);

        // mapToDouble gives a DoubleStream, which has sum() and average()
        double totalSalary = EMPLOYEES.stream().mapToDouble(Employee::salary).sum();
        double avgAge      = EMPLOYEES.stream().mapToInt(Employee::age).average().orElse(0);
        System.out.println("Total salary: " + totalSalary);
        System.out.println("Average age:  " + avgAge);

        // min / max return an Optional, because the stream might be empty
        Optional<Employee> topEarner = EMPLOYEES.stream().max(Comparator.comparingDouble(Employee::salary));
        topEarner.ifPresent(e -> System.out.println("Top earner:   " + e.name()));

        // Matching: answer yes/no questions about the whole stream
        System.out.println("Anyone over 45?     " + EMPLOYEES.stream().anyMatch(e -> e.age() > 45));
        System.out.println("Everyone over 20?   " + EMPLOYEES.stream().allMatch(e -> e.age() > 20));
        System.out.println("Nobody in Finance?  " + EMPLOYEES.stream().noneMatch(e -> e.department().equals("Finance")));

        // findFirst: the first element that survives the pipeline
        String firstSales = EMPLOYEES.stream()
                .filter(e -> e.department().equals("Sales"))
                .map(Employee::name)
                .findFirst()
                .orElse("nobody");
        System.out.println("First in Sales:     " + firstSales);
    }

    // =================================================================
    // 4. reduce: combine all elements into ONE value
    // =================================================================
    static void reduceExamples() {
        System.out.println("\n--- 4. reduce ---");
        List<Integer> numbers = List.of(1, 2, 3, 4, 5);

        // reduce(startValue, howToCombine)
        //   0 + 1 = 1 -> 1 + 2 = 3 -> 3 + 3 = 6 -> 6 + 4 = 10 -> 10 + 5 = 15
        int sum     = numbers.stream().reduce(0, (a, b) -> a + b);
        int product = numbers.stream().reduce(1, (a, b) -> a * b);
        String joined = Stream.of("Java", "is", "fun").reduce("", (a, b) -> a + b + " ").trim();

        System.out.println("Sum:     " + sum);
        System.out.println("Product: " + product);
        System.out.println("Joined:  " + joined);
    }

    // =================================================================
    // 5. Collectors: turning a stream into a List, Set, Map, String...
    // =================================================================
    static void collectors() {
        System.out.println("\n--- 5. Collectors ---");

        // joining: build one String
        String allNames = EMPLOYEES.stream().map(Employee::name).collect(Collectors.joining(", ", "[", "]"));
        System.out.println("All names: " + allNames);

        // toMap: name -> salary
        Map<String, Double> salaryByName = EMPLOYEES.stream()
                .collect(Collectors.toMap(Employee::name, Employee::salary));
        System.out.println("Bob's salary: " + salaryByName.get("Bob"));

        // groupingBy: like SQL "GROUP BY department"
        Map<String, List<String>> namesByDept = EMPLOYEES.stream()
                .collect(Collectors.groupingBy(
                        Employee::department,
                        Collectors.mapping(Employee::name, Collectors.toList())));
        System.out.println("Names by department: " + namesByDept);

        // groupingBy + counting
        Map<String, Long> countByDept = EMPLOYEES.stream()
                .collect(Collectors.groupingBy(Employee::department, Collectors.counting()));
        System.out.println("Count by department: " + countByDept);

        // groupingBy + averaging
        Map<String, Double> avgSalaryByDept = EMPLOYEES.stream()
                .collect(Collectors.groupingBy(Employee::department, Collectors.averagingDouble(Employee::salary)));
        System.out.println("Avg salary by dept:  " + avgSalaryByDept);

        // partitioningBy: split into exactly two groups, true and false
        Map<Boolean, List<String>> under35 = EMPLOYEES.stream()
                .collect(Collectors.partitioningBy(
                        e -> e.age() < 35,
                        Collectors.mapping(Employee::name, Collectors.toList())));
        System.out.println("Under 35: " + under35.get(true) + "  |  35+: " + under35.get(false));
    }

    // =================================================================
    // 6. flatMap: flatten "lists of lists" into one stream
    // =================================================================
    static void flatMapExample() {
        System.out.println("\n--- 6. flatMap ---");

        List<List<String>> teams = List.of(
                List.of("Alice", "Bob"),
                List.of("Charlie"),
                List.of("Diana", "Eve", "Frank"));

        // map would give Stream<List<String>>; flatMap gives Stream<String>
        List<String> everyone = teams.stream().flatMap(List::stream).toList();
        System.out.println("Everyone: " + everyone);

        // Another common use: split sentences into words
        List<String> words = Stream.of("streams are lazy", "lambdas are short")
                .flatMap(sentence -> Arrays.stream(sentence.split(" ")))
                .distinct()
                .toList();
        System.out.println("Unique words: " + words);
    }

    // =================================================================
    // 7. GOTCHAS: laziness and one-time use
    // =================================================================
    static void gotchas() {
        System.out.println("\n--- 7. Gotchas ---");

        // LAZINESS: nothing prints here, because there's no terminal operation yet
        Stream<Integer> lazy = Stream.of(1, 2, 3)
                .peek(n -> System.out.println("  processing " + n))
                .map(n -> n * 10);
        System.out.println("Pipeline built, nothing processed yet...");
        System.out.println("Result: " + lazy.toList());   // NOW the steps actually run

        // ONE-TIME USE: a stream can't be consumed twice
        Stream<String> once = Stream.of("a", "b");
        once.count();
        try {
            once.count();
        } catch (IllegalStateException ex) {
            System.out.println("Reusing a stream fails: " + ex.getMessage());
        }

        // SHORT-CIRCUITING: findFirst stops as soon as it finds a match,
        // so only 1, 2, 3 are checked even though the range goes to 1000.
        int firstOver2 = IntStream.rangeClosed(1, 1000)
                .peek(n -> System.out.println("  checking " + n))
                .filter(n -> n > 2)
                .findFirst()
                .getAsInt();
        System.out.println("First number > 2: " + firstOver2);
    }

    public static void main(String[] args) {
        creatingStreams();
        basicOperations();
        terminalOperations();
        reduceExamples();
        collectors();
        flatMapExample();
        gotchas();
    }
}
