package com.pockide.environment.mcp.transport;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Thread-safe cancellation token shared across MCP handshakes, HTTP/SSE/WebSocket calls,
 * and AI Assistant tool invocations.
 */
public final class McpCancellationToken {
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final List<Runnable> listeners = new ArrayList<Runnable>();

    public boolean isCancelled() {
        return cancelled.get();
    }

    public void cancel() {
        if (cancelled.compareAndSet(false, true)) {
            List<Runnable> copy;
            synchronized (listeners) {
                copy = new ArrayList<Runnable>(listeners);
                listeners.clear();
            }
            for (Runnable r : copy) {
                try {
                    r.run();
                } catch (Throwable ignored) {}
            }
        }
    }

    public void onCancel(Runnable hook) {
        if (hook == null) return;
        if (cancelled.get()) {
            try {
                hook.run();
            } catch (Throwable ignored) {}
            return;
        }
        synchronized (listeners) {
            if (cancelled.get()) {
                hook.run();
            } else {
                listeners.add(hook);
            }
        }
    }
}
