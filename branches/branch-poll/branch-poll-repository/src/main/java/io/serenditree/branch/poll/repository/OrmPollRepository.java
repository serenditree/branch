package io.serenditree.branch.poll.repository;


import io.serenditree.branch.poll.model.entities.Poll;
import io.serenditree.branch.poll.repository.api.PollRepository;
import io.serenditree.fence.model.FenceResponse;
import jakarta.enterprise.context.Dependent;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.PersistenceException;
import jakarta.validation.ValidationException;
import org.eclipse.microprofile.faulttolerance.Retry;

import java.util.List;
import java.util.UUID;

/**
 * Poll repository.
 */
@Dependent
@Retry(
    abortOn = {
        PersistenceException.class,
        ValidationException.class
    }
)
public class OrmPollRepository implements PollRepository {

    /**
     * Retrieves a list of polls by seed.
     *
     * @param seedId ID of the seed the poll belongs to.
     * @return Polls associated with the given seed.
     */
    @Override
    public List<Poll> retrieveBySeed(String seedId) {

        return this.getEntityManager().createNamedQuery(Poll.RETRIEVE_BY_SEED, Poll.class)
            .setParameter(Poll.SEED_REFERENCE, seedId)
            .getResultList();
    }

    /**
     * Retrieves all polls of a user.
     *
     * @param userId ID of the user.
     * @return Polls the user created, oldest first.
     */
    @Override
    public List<Poll> retrieveByUser(Long userId) {

        return this.getEntityManager().createNamedQuery(Poll.RETRIEVE_BY_USER, Poll.class)
            .setParameter(Poll.USER_REFERENCE, userId)
            .getResultList();
    }

    /**
     * Increments the vote count for the given option of the given poll. The fence checks the poll ID, so the option
     * must belong to that poll.
     *
     * @param pollId   Poll
     * @param optionId Option to vote for.
     * @return {@link FenceResponse} containing the ID of the poll for {@link io.serenditree.fence.model.FenceRecord}
     * creation.
     * @throws EntityNotFoundException if the poll has no such option.
     */
    @Override
    public FenceResponse vote(UUID pollId, Long optionId) {
        final int result = this.getEntityManager().createNamedStatement(Poll.VOTE)
            .setParameter(Poll.POLL_REFERENCE, pollId)
            .setParameter(Poll.OPTION_REFERENCE, optionId)
            .execute();
        if (result != 1) {
            throw new EntityNotFoundException("Poll " + pollId + " has no option " + optionId + ".");
        }

        return new FenceResponse(pollId);
    }

    /**
     * Deletes all polls associated with the given seed.
     *
     * @param seedId ID of the seed.
     * @return Number of deleted polls.
     */
    @Override
    public Integer deleteBySeed(String seedId) {

        return this.getEntityManager().createNamedStatement(Poll.DELETE_BY_SEED)
            .setParameter(Poll.SEED_REFERENCE, seedId)
            .execute();
    }

    /**
     * Deletes all polls associated with the given user.
     *
     * @param userId ID of the user.
     * @return Number of deleted polls.
     */
    @Override
    public Integer deleteByUser(Long userId) {

        return this.getEntityManager().createNamedStatement(Poll.DELETE_BY_USER)
            .setParameter(Poll.USER_REFERENCE, userId)
            .execute();
    }
}
