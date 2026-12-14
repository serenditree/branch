package io.serenditree.branch.poll.service.api;

import io.serenditree.branch.poll.model.entities.Poll;

import java.util.List;

public interface PollServiceClient {
    List<Poll> create(List<Poll> polls);

    String export(Long userId);
}
