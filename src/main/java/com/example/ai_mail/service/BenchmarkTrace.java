package com.example.ai_mail.service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/** Diagnostics for an explicitly requested synchronous benchmark request. */
public final class BenchmarkTrace {
    private static final ThreadLocal<Map<String, Object>> CURRENT = new ThreadLocal<>();

    private BenchmarkTrace() {}

    public static Map<String, Object> capture(Supplier<?> operation) {
        var trace = new LinkedHashMap<String, Object>();
        CURRENT.set(trace);
        try {
            trace.put("result", operation.get());
            return trace;
        } finally {
            CURRENT.remove();
        }
    }

    static boolean active() {
        return CURRENT.get() != null;
    }

    static void first(String key, Object value) {
        var trace = CURRENT.get();
        if (trace != null) trace.putIfAbsent(key, value);
    }
}
