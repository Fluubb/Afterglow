package dev.afterglow.core;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The preprocessor's view of macros while it walks a file: what is defined, with its replacement text, and
 * which names are in an unknown state because they were defined or undefined inside a block that could not
 * be evaluated.
 */
public final class MacroTable {
    private final Map<String, String> defined = new HashMap<>();
    private final Set<String> unknown = new HashSet<>();

    public MacroTable() {}

    public MacroTable(Map<String, String> initial) {
        defined.putAll(initial);
    }

    public void define(String name, String text) {
        unknown.remove(name);
        defined.put(name, text);
    }

    public void undefine(String name) {
        unknown.remove(name);
        defined.remove(name);
    }

    public void markUnknown(String name) {
        defined.remove(name);
        unknown.add(name);
    }

    public boolean isDefined(String name) {
        return defined.containsKey(name);
    }

    public boolean isUnknown(String name) {
        return unknown.contains(name);
    }

    /** The replacement text, or null when the name is not defined. */
    public String textOf(String name) {
        return defined.get(name);
    }

    public Map<String, String> defined() {
        return new HashMap<>(defined);
    }
}
