package no.fintlabs.enforcement;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.mockito.Mockito.*;

class ResourceCountRefreshSchedulerTest {
    private final LicenseEnforcementService licenseEnforcementService = mock(LicenseEnforcementService.class);
    private final UpdateAssignedResourcesService updateAssignedResourcesService = mock(UpdateAssignedResourcesService.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<LicenseEnforcementService> licenseProvider = mock(ObjectProvider.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<UpdateAssignedResourcesService> updateProvider = mock(ObjectProvider.class);
    private final ResourceCountRefreshScheduler scheduler =
            new ResourceCountRefreshScheduler(licenseProvider, updateProvider);

    @Test
    void manyChangesToOneResourceCauseOneRecount() {
        when(licenseProvider.getObject()).thenReturn(licenseEnforcementService);
        scheduler.markDirty(48L);
        scheduler.markDirty(48L);
        scheduler.markDirty(48L);

        scheduler.refreshPending();

        verify(licenseEnforcementService).recalculateAssignedResourcesForResource(48L);
        scheduler.refreshPending();
        verifyNoMoreInteractions(licenseEnforcementService);
    }

    @Test
    void waitsForCommit() {
        when(licenseProvider.getObject()).thenReturn(licenseEnforcementService);
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            scheduler.markDirty(48L);
            scheduler.refreshPending();
            verifyNoInteractions(licenseEnforcementService);

            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(TransactionSynchronization::afterCommit);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }

        scheduler.refreshPending();
        verify(licenseEnforcementService).recalculateAssignedResourcesForResource(48L);
    }

    @Test
    void rolledBackChangeDoesNotScheduleARecount() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            scheduler.markDirty(48L);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }

        scheduler.refreshPending();

        verifyNoInteractions(licenseEnforcementService);
    }

    @Test
    void changeArrivingDuringARecountIsProcessedOnTheNextPass() {
        when(licenseProvider.getObject()).thenReturn(licenseEnforcementService);
        when(licenseEnforcementService.recalculateAssignedResourcesForResource(48L))
                .thenAnswer(invocation -> {
                    scheduler.markDirty(48L);
                    return true;
                });
        scheduler.markDirty(48L);

        scheduler.refreshPending();
        scheduler.refreshPending();

        verify(licenseEnforcementService, times(2)).recalculateAssignedResourcesForResource(48L);
    }

    @Test
    void failedRecountIsRetriedOnNextPass() {
        when(licenseProvider.getObject()).thenReturn(licenseEnforcementService);
        when(licenseEnforcementService.recalculateAssignedResourcesForResource(48L))
                .thenThrow(new IllegalStateException("database unavailable"))
                .thenReturn(true);
        scheduler.markDirty(48L);

        scheduler.refreshPending();
        scheduler.refreshPending();

        verify(licenseEnforcementService, times(2)).recalculateAssignedResourcesForResource(48L);
    }

    @Test
    void nightlyRunUsesExistingFullReconciliation() {
        when(updateProvider.getObject()).thenReturn(updateAssignedResourcesService);

        scheduler.reconcileNightly();

        verify(updateAssignedResourcesService).updateAssignedResources();
    }
}
