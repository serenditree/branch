package io.serenditree.fence.interceptor;

import io.serenditree.root.test.extension.LogLevel;
import io.serenditree.root.test.extension.LogLevelExtension;
import io.serenditree.root.test.extension.LogLevels;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.TransactionSynchronizationRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
@ExtendWith(LogLevelExtension.class)
class FenceRecordCompensationTest {

    @Mock
    TransactionSynchronizationRegistry transactionRegistry;
    @Mock
    FenceRecordCompensation.FenceRecordCompensationAction action;

    @Test
    @LogLevel(LogLevels.OFF)
    void rollbackTest() throws IOException {
        this.register().afterCompletion(Status.STATUS_ROLLEDBACK);

        verify(this.action).run();
    }

    @ParameterizedTest
    @ValueSource(ints = {Status.STATUS_COMMITTED, Status.STATUS_UNKNOWN})
    void otherOutcomeTest(final int status) {
        final Synchronization synchronization = this.register();
        synchronization.beforeCompletion();
        synchronization.afterCompletion(status);

        verifyNoInteractions(this.action);
    }

    @Test
    @LogLevel(LogLevels.OFF)
    void actionFailureTest() throws IOException {
        doThrow(new IOException("unavailable")).when(this.action).run();

        assertDoesNotThrow(() -> this.register().afterCompletion(Status.STATUS_ROLLEDBACK));
    }

    @Test
    void withoutTransactionTest() {
        final TransactionSynchronizationRegistry registry = mock(TransactionSynchronizationRegistry.class);
        doThrow(new IllegalStateException("no transaction")).when(registry).registerInterposedSynchronization(any());

        assertThrows(
            IllegalStateException.class,
            () -> FenceRecordCompensation.onRollback(registry, "test", this.action)
        );
        verifyNoInteractions(this.action);
    }

    private Synchronization register() {
        FenceRecordCompensation.onRollback(this.transactionRegistry, "test", this.action);
        final ArgumentCaptor<Synchronization> captor = ArgumentCaptor.forClass(Synchronization.class);
        verify(this.transactionRegistry).registerInterposedSynchronization(captor.capture());

        return captor.getValue();
    }
}
