package io.serenditree.branch.seed.repository;

import io.quarkus.logging.Log;
import io.serenditree.branch.seed.model.entities.AbstractSeed;
import io.serenditree.branch.seed.model.entities.Nutrition;
import io.serenditree.branch.seed.model.filter.SeedFilter;
import io.serenditree.branch.seed.model.types.NutritionType;
import io.serenditree.branch.seed.model.types.SortingType;
import io.serenditree.branch.seed.repository.api.AbstractSeedRepository;
import io.serenditree.fence.model.FenceResponse;
import io.serenditree.root.data.geo.model.LngLatBounds;
import io.serenditree.root.log.annotation.NotTraced;
import io.serenditree.root.util.conifer.Conifer;
import io.serenditree.root.util.oak.OakQuery;
import jakarta.inject.Inject;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.config.ConfigProvider;
import org.opensearch.client.json.JsonData;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.*;
import org.opensearch.client.opensearch._types.aggregations.StringTermsBucket;
import org.opensearch.client.opensearch._types.query_dsl.*;
import org.opensearch.client.opensearch.core.*;
import org.opensearch.client.opensearch.core.search.Hit;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;


public abstract class OpenSearchAbstractSeedRepository<T extends AbstractSeed> implements AbstractSeedRepository<T> {

    private static final int RETENTION_DAYS = ConfigProvider
        .getConfig()
        .getValue("serenditree.seed.retention", Integer.class);
    private static final String RETENTION = "now-%dd".formatted(RETENTION_DAYS);
    private static final String TAGS_NGRAM = "%s.ngram".formatted(AbstractSeed.FIELD_TAGS);
    private static final String TAGS_UNIQUE_AGGREGATION = "unique_tags";
    private static final int DELETE_BY_USER_ATTEMPTS = 3;
    private static final int RETRIEVE_BY_USER_PAGE_SIZE = 500;
    private static final String REMOVE_NUTRITION_SCRIPT = Conifer.getString("opensearch/remove-nutrition.painless");

    private OpenSearchClient client;

    /**
     * Persists the provided entity.
     *
     * @param seed Entity with ID already set.
     */
    @Override
    public void persist(T seed) throws IOException {
        this.client.index(
            index -> index
                .index(this.getIndex())
                .id(seed.getId())
                .document(seed)
        );
    }

    /**
     * Retrieves an entity by ID.
     *
     * @param id ID of the entity to retrieve.
     * @return {@link AbstractSeed} or null.
     */
    @Override
    public T retrieveById(String id) throws IOException {
        GetResponse<T> response = this.client.get(
            get -> get
                .index(this.getIndex())
                .id(id),
            this.getEntityType()
        );

        T seed = null;
        if (response.found()) {
            seed = response.source();
        }

        return seed;
    }

    /**
     * Retrieves entities by the evaluation of a filter of type {@link SeedFilter}. Filter and sorting information is
     * translated into a search request.
     *
     * @param filter Filter definition.
     * @return Filtered list of entities.
     */
    @Override
    public List<T> retrieveByFilter(final SeedFilter filter) throws IOException {
        // Set filters
        List<Query> filters = new ArrayList<>();
        if (filter.getBounds() != null) {
            filters.add(this.getGeoBoundingBoxQuery(filter.getBounds()));
        }

        this.setTermFilters(filter, filters);
        Query query = QueryBuilders
            .bool()
            .filter(filters)
            .build()
            .toQuery();

        // Set sort
        List<SortOptions> sortOptions = new ArrayList<>();
        if (filter.getSort() != null) {
            switch (filter.getSort()) {
                case BY_WATER -> sortOptions.add(this.getSortByNutrition(NutritionType.WATER));
                case BY_NUBITS -> sortOptions.add(this.getSortByNutrition(NutritionType.NUBITS));
                case BY_DATE -> sortOptions.add(this.getSortByDate());
                case BY_CHANCE -> query = this.getSortByChance(filters); // Replaces a bool query by function score!!
            }
        }

        // TODO OpenSearch >= 3.8 (Lucene 10.5 sort skipping) fails on filtered nested sorts with an
        // unsupported_operation_exception once the hits exceed the total-hits threshold. Tracking all hits disables it.
        final boolean trackTotalHits = filter.getSort() == SortingType.BY_WATER ||
                                       filter.getSort() == SortingType.BY_NUBITS;
        final Query finalQuery = query;
        SearchRequest searchRequest = SearchRequest.of(
            search -> search
                .index(this.getIndex())
                .query(finalQuery)
                .sort(sortOptions)
                .trackTotalHits(track -> track.enabled(trackTotalHits))
                .from(filter.getSkip())
                .size(filter.getLimit())
        );

        Log.debug(searchRequest.toJsonString());

        return client.search(searchRequest, this.getEntityType())
            .hits()
            .hits()
            .stream()
            .map(Hit::source)
            .toList();
    }

    /**
     * Retrieves all entities of a user.
     *
     * @param userId ID of the user.
     * @return All entities of the user, oldest first.
     */
    @Override
    public List<T> retrieveByUser(final Long userId) throws IOException {
        final Query query = this.getTermFilter(AbstractSeed.FIELD_USER_ID, FieldValue.of(userId));
        final List<SortOptions> sortOptions = List.of(
            SortOptions.of(sort -> sort.field(field -> field.field(AbstractSeed.FIELD_CREATED).order(SortOrder.Asc))),
            SortOptions.of(sort -> sort.field(field -> field.field(AbstractSeed.FIELD_ID).order(SortOrder.Asc)))
        );

        final List<T> entities = new ArrayList<>();
        List<FieldValue> searchAfter = List.of();
        boolean more;

        do {
            final List<FieldValue> after = searchAfter;
            final SearchResponse<T> response = this.client.search(
                search -> {
                    search
                        .index(this.getIndex())
                        .query(query)
                        .sort(sortOptions)
                        .size(RETRIEVE_BY_USER_PAGE_SIZE);
                    if (!after.isEmpty()) {
                        search.searchAfter(after);
                    }
                    return search;
                },
                this.getEntityType()
            );

            final List<Hit<T>> hits = response.hits().hits();
            hits.forEach(hit -> entities.add(hit.source()));
            more = hits.size() == RETRIEVE_BY_USER_PAGE_SIZE;

            if (more) {
                searchAfter = hits.getLast().sort();
            }
        } while (more);

        return entities;
    }

    /**
     * Retrieves the top ten existing tags by partial matching sorted by document count.
     *
     * @param ngram Partial name of a tag.
     * @return List of unique tags.
     */
    @Override
    public List<String> retrieveTags(final String ngram) throws IOException {
        SearchRequest searchRequest = SearchRequest.of(
            search -> search
                .index(this.getIndex())
                .query(
                    query -> query.match(
                        match -> match
                            .field(TAGS_NGRAM)
                            .query(FieldValue.of(ngram))
                    )
                )
                .aggregations(
                    TAGS_UNIQUE_AGGREGATION,
                    agg -> agg.terms(
                        terms -> terms
                            .field(AbstractSeed.FIELD_TAGS)
                            .include(include -> include.regexp(".*" + OakQuery.escapeRegexp(ngram) + ".*"))
                            .size(10)
                    )
                )
                .size(0)
        );

        Log.debug(searchRequest.toJsonString());

        return client.search(searchRequest, Void.class)
            .aggregations()
            .get(TAGS_UNIQUE_AGGREGATION)
            .sterms()
            .buckets()
            .array()
            .stream()
            .map(StringTermsBucket::key)
            .toList();
    }

    /**
     * Waters an entity by adding a water entry of +1. Sorting by water sums the entries within the retention period.
     *
     * @param id ID of the entity.
     * @return The added entry, to remove it again with {@link #removeNutrition(String, Nutrition)}.
     * @throws IOException If OpenSearch cannot be reached.
     */
    @Override
    public Nutrition water(final String id) throws IOException {
        return this.addNutrition(NutritionType.WATER, id, 1);
    }

    /**
     * Prunes an entity by adding a water entry of -1.
     *
     * @param id ID of the entity.
     * @return The added entry, to remove it again with {@link #removeNutrition(String, Nutrition)}.
     * @throws IOException If OpenSearch cannot be reached.
     */
    @Override
    public Nutrition prune(final String id) throws IOException {
        return this.addNutrition(NutritionType.WATER, id, -1);
    }

    /**
     * Removes the last water entry with the value and date of the given one. Entries carry nothing else, so whichever
     * matching entry is removed, what remains is the water as it would be without the given one.
     *
     * @param id        ID of the entity.
     * @param nutrition Entry returned by {@link #water(String)} or {@link #prune(String)}.
     * @return Whether a matching entry was removed.
     * @throws IOException If OpenSearch cannot be reached.
     */
    @Override
    public boolean removeNutrition(final String id, final Nutrition nutrition) throws IOException {
        final boolean removed = this.removeNutrition(NutritionType.WATER, id, nutrition);
        if (!removed) {
            Log.warnv("No nutrition entry {0} of {1} to remove.", nutrition, id);
        }

        return removed;
    }

    /**
     * Adds a nubits entry to an entity. Sorting by nubits sums the entries within the retention period.
     *
     * @param id    ID of the entity.
     * @param value Value of the entry.
     * @return ID of the entity.
     * @throws IOException If OpenSearch cannot be reached.
     */
    @Override
    public FenceResponse nubit(final String id, final int value) throws IOException {
        this.addNutrition(NutritionType.NUBITS, id, value);

        return new FenceResponse(id);
    }

    /**
     * Deletes an entity by ID.
     *
     * @param id ID of the entity.
     * @return Whether the entity was deleted, which is false if there was none.
     * @throws IOException If OpenSearch cannot be reached.
     */
    @Override
    public boolean deleteById(final String id) throws IOException {
        DeleteResponse response = this.client.delete(
            delete -> delete
                .index(this.getIndex())
                .id(id)
        );

        return response.result() == Result.Deleted;
    }

    /**
     * Deletes all entities of a user. The query deletes what a search finds, and a document that was deleted or
     * updated since then is a version conflict. By default, a conflict aborts the request with 409. This happens when
     * a user deletes a seed and then the account. Conflicts are therefore skipped, and the query is repeated after a
     * refresh while there are any, because an updated document (e.g. watered) still has to be deleted.
     *
     * @param userId ID of the user.
     * @return Number of deleted entities.
     */
    @Override
    public Long deleteByUser(final Long userId) throws IOException {
        long deleted = 0;
        long conflicts;
        int attempt = 0;
        do {
            // Without a refresh, the search still finds documents deleted a moment ago.
            this.client.indices().refresh(refresh -> refresh.index(this.getIndex()));
            final DeleteByQueryResponse response = this.client.deleteByQuery(
                delete -> delete
                    .index(this.getIndex())
                    .query(
                        query -> query.term(
                            term -> term
                                .field(AbstractSeed.FIELD_USER_ID)
                                .value(FieldValue.of(userId))
                        )
                    )
                    .conflicts(Conflicts.Proceed)
            );
            deleted += Objects.requireNonNullElse(response.deleted(), 0L);
            conflicts = Objects.requireNonNullElse(response.versionConflicts(), 0L);
            attempt++;
        } while (conflicts > 0 && attempt < DELETE_BY_USER_ATTEMPTS);

        if (conflicts > 0) {
            Log.warnv(
                "{0} {1}(s) of user {2} changed during deletion and remain.",
                conflicts,
                this.getIndex(),
                userId
            );
        }

        return deleted;
    }

    /**
     * Returns the name of the index of the entity type, which is its simple class name in lower case (e.g. seed). The
     * name is the alias of the timestamped index created by the config service.
     *
     * @return Name of the index.
     */
    @Override
    @NotTraced
    public String getIndex() {
        return this.getEntityType()
            .getSimpleName()
            .toLowerCase();
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SUB
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private Query getGeoBoundingBoxQuery(final LngLatBounds bounds) {
        return QueryBuilders.geoBoundingBox()
            .field(AbstractSeed.FIELD_GEO_POINT)
            .boundingBox(
                geoBoundingBox -> geoBoundingBox.coords(
                    coords -> coords
                        .top(bounds.getNorth())
                        .right(bounds.getEast())
                        .bottom(bounds.getSouth())
                        .left(bounds.getWest())
                )
            )
            .build()
            .toQuery();
    }

    private SortOptions getSortByNutrition(final NutritionType type) {
        NestedSortValue nestedSort = new NestedSortValue.Builder()
            .path(type.toString())
            .filter(
                QueryBuilders.range()
                    .field(type + "." + Nutrition.FIELD_ADDED)
                    .gte(JsonData.of(RETENTION))
                    .build()
                    .toQuery())
            .build();

        return SortOptionsBuilders
            .field()
            .nested(nestedSort)
            .field(type + "." + Nutrition.FIELD_VALUE)
            .mode(SortMode.Sum)
            .order(SortOrder.Desc)
            .build()
            ._toSortOptions();
    }

    private SortOptions getSortByDate() {
        return SortOptionsBuilders
            .field()
            .field(AbstractSeed.FIELD_CREATED)
            .order(SortOrder.Desc)
            .build()
            ._toSortOptions();
    }

    private Query getSortByChance(final List<Query> filters) {
        return QueryBuilders
            .functionScore()
            .query(
                QueryBuilders
                    .bool()
                    .filter(filters)
                    .build()
                    .toQuery()
            )
            .boostMode(FunctionBoostMode.Replace)
            .functions(
                new FunctionScore
                    .Builder()
                    .randomScore(
                        new RandomScoreFunction
                            .Builder()
                            .build()
                    )
                    .build()
            )
            .build()
            .toQuery();
    }

    protected Query getTermFilter(final String field, final FieldValue value) {
        return QueryBuilders
            .term()
            .field(field)
            .value(value)
            .build()
            .toQuery();
    }

    protected void setTermFilters(final SeedFilter filter, final List<Query> filters) {
        if (filter.getUserId() != null) {
            filters.add(this.getTermFilter(AbstractSeed.FIELD_USER_ID, FieldValue.of(filter.getUserId())));
        }

        if (filter.getParentId() != null) {
            filters.add(this.getTermFilter(AbstractSeed.FIELD_PARENT_ID, FieldValue.of(filter.getParentId())));
        }

        if (filter.getTags() != null && !filter.getTags().isEmpty()) {
            if (filter.getTags().size() == 1) {
                filters.add(
                    this.getTermFilter(AbstractSeed.FIELD_TAGS, FieldValue.of(filter.getTags().iterator().next()))
                );
            } else {
                throw new WebApplicationException("Filter by one tag only!", Response.Status.BAD_REQUEST);
            }
        }
    }

    protected Nutrition addNutrition(final NutritionType type, final String id, final int value) throws IOException {
        final Nutrition nutrition = new Nutrition(value);
        this.client.update(
            update -> update
                .index(this.getIndex())
                .id(id)
                .script(
                    script -> script.inline(
                        function -> function
                            .source("ctx._source." + type + ".add(params.nutrition)")
                            .params("nutrition", JsonData.of(nutrition))
                    )
                ),
            Void.class
        );

        return nutrition;
    }

    protected boolean removeNutrition(
        final NutritionType type,
        final String id,
        final Nutrition nutrition
    ) throws IOException {
        final UpdateResponse<Void> response = this.client.update(
            update -> update
                .index(this.getIndex())
                .id(id)
                .script(
                    script -> script.inline(
                        function -> function
                            .source(REMOVE_NUTRITION_SCRIPT)
                            .params("field", JsonData.of(type.toString()))
                            .params("nutrition", JsonData.of(nutrition))
                    )
                ),
            Void.class
        );

        return response.result() == Result.Updated;
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // CDI
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Inject
    protected void setClient(OpenSearchClient client) {
        this.client = client;
    }
}
