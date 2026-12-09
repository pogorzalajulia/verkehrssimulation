package de.verkehrssimulation.tests;

import java.util.ArrayList;
import java.util.List;

/** Sammelt benannte Testfälle. Jede Testklasse meldet ihre Fälle über eine statische {@code register}-Methode an. */
public final class TestRegistry {

    /** Ein Testfall, der bei Fehlschlag eine Ausnahme wirft. */
    @FunctionalInterface
    public interface TestBody {
        void run() throws Exception;
    }

    record TestCase(String name, TestBody body) {
    }

    private final List<TestCase> cases = new ArrayList<>();
    private String group = "";

    public TestRegistry group(String name) {
        this.group = name;
        return this;
    }

    public void add(String name, TestBody body) {
        cases.add(new TestCase(group.isEmpty() ? name : group + " › " + name, body));
    }

    List<TestCase> cases() {
        return cases;
    }

    /** Namen aller registrierten Fälle („gruppe › Name“), z. B. für den Abgleich der Nachweise in der Dokumentation. */
    public List<String> names() {
        return cases.stream().map(TestCase::name).toList();
    }
}
