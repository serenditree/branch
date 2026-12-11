package io.serenditree.branch.seed.repository;

import io.serenditree.branch.seed.model.entities.Garden;
import io.serenditree.branch.seed.repository.api.GardenRepository;
import io.serenditree.root.log.annotation.NotTraced;
import io.serenditree.root.log.annotation.Traced;
import jakarta.enterprise.context.Dependent;
import org.eclipse.microprofile.faulttolerance.Retry;
import org.opensearch.client.opensearch._types.OpenSearchException;

import java.net.SocketTimeoutException;

@Dependent
@Traced
/*
 * No retry after a response timeout: OpenSearch may still be working on the request, so a retry only adds load, and an
 * update such as water could be applied twice. The transport has already tried every node by then. Connection failures
 * are still retried.
 */
@Retry(
    abortOn = {
        OpenSearchException.class,
        SocketTimeoutException.class
    }
)
public class OpenSearchGardenRepository extends OpenSearchAbstractSeedRepository<Garden> implements GardenRepository {

    @Override
    @NotTraced
    public Class<Garden> getEntityType() {
        return Garden.class;
    }
}
