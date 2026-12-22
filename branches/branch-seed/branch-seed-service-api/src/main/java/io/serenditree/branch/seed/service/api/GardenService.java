package io.serenditree.branch.seed.service.api;

import io.serenditree.branch.seed.model.entities.Garden;
import io.serenditree.branch.seed.model.entities.Nutrition;
import io.serenditree.branch.seed.model.filter.SeedFilter;
import io.serenditree.fence.model.FenceResponse;

import java.io.IOException;
import java.util.List;

public interface GardenService {
    Garden create(Garden garden);

    Garden retrieveById(String id);

    List<Garden> retrieveByFilter(SeedFilter filter);

    List<Garden> retrieveByUser(Long userId);

    List<String> retrieveTags(String name);

    Nutrition water(String id) throws IOException;

    Nutrition prune(String id) throws IOException;

    boolean removeNutrition(String id, Nutrition nutrition) throws IOException;

    FenceResponse delete(String id);

    Long deleteByUser(Long userId);
}
