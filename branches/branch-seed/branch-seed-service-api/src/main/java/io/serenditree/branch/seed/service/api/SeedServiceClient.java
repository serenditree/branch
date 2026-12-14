package io.serenditree.branch.seed.service.api;

public interface SeedServiceClient {
    String exportSeeds(Long userId);

    String exportGardens(Long userId);
}
