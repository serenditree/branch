package io.serenditree.fence.interceptor;

import io.quarkus.logging.Log;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.TransactionSynchronizationRegistry;

import java.io.IOException;

/**
 * Undoes a write to a backend that takes no part in JTA transactions. The {@link FenceRecordInterceptor} creates or
 * deletes the fence records of the written entity after the intercepted method has returned. If that fails, or
 * anything else rolls the transaction back, the registered action restores what the write changed. The endpoint must be
 * {@code @Transactional}, and the service registers the action right after each successful write.
 */
public final class FenceRecordCompensation implements Synchronization {

    private final String description;
    private final FenceRecordCompensationAction action;

    private FenceRecordCompensation(final String description, final FenceRecordCompensationAction action) {
        this.description = description;
        this.action = action;
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // API
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    /**
     * Registers an action that runs if the current transaction rolls back.
     *
     * @param registry    Registry of the current transaction.
     * @param description What the action undoes, for the log.
     * @param action      Undoes the write.
     * @throws IllegalStateException If there is no active transaction.
     */
    public static void onRollback(
        final TransactionSynchronizationRegistry registry,
        final String description,
        final FenceRecordCompensationAction action
    ) {
        registry.registerInterposedSynchronization(new FenceRecordCompensation(description, action));
    }

    @Override
    public void beforeCompletion() {
        Log.debugv("{0} activated for: {1}", FenceRecordCompensation.class.getSimpleName(), this.description);
    }

    @Override
    public void afterCompletion(final int status) {
        if (status == Status.STATUS_ROLLEDBACK) {
            Log.warnv("Transaction rolled back. Undoing: {0}", this.description);
            try {
                this.action.run();
            } catch (IOException | RuntimeException e) {
                Log.errorv(e, "Could not undo: {0}", this.description);
            }
        } else {
            Log.debugv(
                "{0} did not interact with: {1}",
                FenceRecordCompensation.class.getSimpleName(),
                this.description
            );
        }
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // TYPES
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    /**
     * An action that undoes a write.
     */
    @FunctionalInterface
    public interface FenceRecordCompensationAction {
        void run() throws IOException;
    }
}
