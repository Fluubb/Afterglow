package dev.afterglow.mod;

import dev.afterglow.core.GlslRewriter.Stage;
import dev.afterglow.core.PackCompiler;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.Map;
import java.util.Optional;

/**
 * Times a pack's validation, and validates each source once: a program that draws several kinds is often the
 * same text for each of them.
 */
final class TimedValidator implements PackCompiler.Validator {
    private final PackCompiler.Validator inner;
    private final Map<String, Optional<String>> seen = new ConcurrentHashMap<>();
    /** Summed over the threads that validate: more than the time that passed when they run side by side. */
    final AtomicLong nanos = new AtomicLong();
    final AtomicInteger validated = new AtomicInteger();
    final AtomicInteger repeats = new AtomicInteger();

    TimedValidator(PackCompiler.Validator inner) {
        this.inner = inner;
    }

    @Override
    public Optional<String> validate(String source, Stage stage, String name) {
        // The name is in an error's text, so a repeat under another name is validated again.
        String key = stage + "\n" + name + "\n" + source;
        Optional<String> known = seen.get(key);
        if (known != null) {
            repeats.incrementAndGet();
            return known;
        }
        long start = System.nanoTime();
        Optional<String> result = inner.validate(source, stage, name);
        nanos.addAndGet(System.nanoTime() - start);
        validated.incrementAndGet();
        seen.put(key, result);
        return result;
    }

    @Override
    public boolean concurrent() {
        return inner.concurrent();
    }
}
