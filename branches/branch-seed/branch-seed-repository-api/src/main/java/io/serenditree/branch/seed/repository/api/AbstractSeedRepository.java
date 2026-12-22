package io.serenditree.branch.seed.repository.api;

import io.serenditree.branch.seed.model.entities.AbstractSeed;
import io.serenditree.branch.seed.model.entities.Nutrition;
import io.serenditree.branch.seed.model.filter.SeedFilter;
import io.serenditree.fence.model.FenceResponse;

import java.io.IOException;
import java.util.List;

public interface AbstractSeedRepository<E extends AbstractSeed> {

    void persist(E seed) throws IOException;

    E retrieveById(String id) throws IOException;

    List<E> retrieveByFilter(SeedFilter filter) throws IOException;

    List<E> retrieveByUser(Long userId) throws IOException;

    List<String> retrieveTags(String name) throws IOException;

    /**
     * Adds water to an entity.
     *
     * @param id ID of the entity.
     * @return The added entry, to remove it again with {@link #removeNutrition(String, Nutrition)}.
     * @throws IOException If OpenSearch cannot be reached.
     */
    Nutrition water(String id) throws IOException;

    /**
     * Takes water from an entity by adding a negative entry.
     *
     * @param id ID of the entity.
     * @return The added entry, to remove it again with {@link #removeNutrition(String, Nutrition)}.
     * @throws IOException If OpenSearch cannot be reached.
     */
    Nutrition prune(String id) throws IOException;

    /**
     * Removes the last water entry of an entity with the value and date of the given one.
     *
     * @param id        ID of the entity.
     * @param nutrition Entry returned by {@link #water(String)} or {@link #prune(String)}.
     * @return Whether a matching entry was removed.
     * @throws IOException If OpenSearch cannot be reached.
     */
    boolean removeNutrition(String id, Nutrition nutrition) throws IOException;

    FenceResponse nubit(String id, int value) throws IOException;

    boolean deleteById(String id) throws IOException;

    Long deleteByUser(Long userId) throws IOException;

    Class<E> getEntityType();

    String getIndex();
}
