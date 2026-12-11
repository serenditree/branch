package io.serenditree.branch.seed.repository;

import io.serenditree.branch.seed.model.entities.Seed;
import io.serenditree.branch.seed.model.filter.SeedFilter;
import io.serenditree.branch.seed.repository.api.SeedRepository;
import io.serenditree.root.log.annotation.NotTraced;
import io.serenditree.root.log.annotation.Traced;
import jakarta.enterprise.context.Dependent;
import org.eclipse.microprofile.faulttolerance.Retry;
import org.opensearch.client.opensearch._types.FieldValue;
import org.opensearch.client.opensearch._types.OpenSearchException;
import org.opensearch.client.opensearch._types.query_dsl.Query;

import java.net.SocketTimeoutException;
import java.util.List;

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
public class OpenSearchSeedRepository extends OpenSearchAbstractSeedRepository<Seed> implements SeedRepository {

    @Override
    protected void setTermFilters(SeedFilter filter, List<Query> filters) {
        super.setTermFilters(filter, filters);

        if (filter.getGardenId() != null) {
            filters.add(this.getTermFilter(Seed.FIELD_GARDEN_ID, FieldValue.of(filter.getGardenId())));
        }

        if (filter.getTrailId() != null) {
            filters.add(this.getTermFilter(Seed.FIELD_TRAIL_ID, FieldValue.of(filter.getTrailId())));
        }

        if (filter.isPoll()) {
            filters.add(this.getTermFilter(Seed.FIELD_POLL, FieldValue.of(true)));
        }

        if (filter.isTrail()) {
            filters.add(this.getTermFilter(Seed.FIELD_TRAIL, FieldValue.of(true)));
        }
    }

    @Override
    @NotTraced
    public Class<Seed> getEntityType() {
        return Seed.class;
    }
}
