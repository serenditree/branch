package io.serenditree.branch.poll.service.api;

import io.serenditree.branch.poll.model.entities.Poll;
import io.serenditree.fence.model.FenceResponse;

import java.util.List;
import java.util.UUID;

public interface PollService {
    List<Poll> create(List<Poll> polls);

    List<Poll> retrieveBySeed(String seedId);

    List<Poll> retrieveByUser(Long userId);

    FenceResponse vote(UUID pollId, Long optionId);

    Integer deleteBySeed(String seedId);

    Integer deleteByUser(Long userId);
}
