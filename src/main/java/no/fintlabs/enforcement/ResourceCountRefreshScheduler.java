package no.fintlabs.enforcement;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
@RequiredArgsConstructor
@Slf4j
public class ResourceCountRefreshScheduler {
    private final Set<Long> pendingResourceIds = ConcurrentHashMap.newKeySet();
    private final ObjectProvider<LicenseEnforcementService> licenseEnforcementService;
    private final ObjectProvider<UpdateAssignedResourcesService> updateAssignedResourcesService;

    public void markDirty(Long resourceId) {
        if (resourceId == null) {
            return;
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    pendingResourceIds.add(resourceId);
                }
            });
        } else {
            pendingResourceIds.add(resourceId);
        }
    }

    @Scheduled(fixedDelayString = "${fint.kontroll.assignment-catalog.resource-count-refresh.delay-ms}")
    public synchronized void refreshPending() {
        List<Long> resourceIds = new ArrayList<>(pendingResourceIds);
        resourceIds.sort(Long::compareTo);
        if (!resourceIds.isEmpty()) {
            log.info("Refreshing assigned resource counts for {} resources", resourceIds.size());
        }
        for (Long resourceId : resourceIds) {
            if (!pendingResourceIds.remove(resourceId)) {
                continue;
            }
            try {
                licenseEnforcementService.getObject().recalculateAssignedResourcesForResource(resourceId);
            } catch (RuntimeException exception) {
                pendingResourceIds.add(resourceId);
                log.error("Could not refresh assigned resource count for {}; will retry", resourceId, exception);
            }
        }
    }

    @Scheduled(cron = "${fint.kontroll.assignment-catalog.resource-count-refresh.nightly-cron}",
            zone = "${fint.kontroll.assignment-catalog.resource-count-refresh.nightly-zone}")
    public synchronized void reconcileNightly() {
        log.info("Starting nightly assigned resource reconciliation");
        try {
            int count = updateAssignedResourcesService.getObject().updateAssignedResources();
            log.info("Nightly assigned resource reconciliation finished for {} resources", count);
        } catch (RuntimeException exception) {
            log.error("Nightly assigned resource reconciliation failed", exception);
        }
    }
}
