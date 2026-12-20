package io.serenditree.fence.authentication.service;

import io.serenditree.fence.authentication.service.api.VerificationService;
import io.serenditree.fence.model.FenceIdRecord;
import jakarta.enterprise.context.Dependent;
import jakarta.transaction.Transactional;

@Dependent
public class OidcVerificationService implements VerificationService {

    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public void createFenceIdRecord(final String subject) {
        // Flushes to detect IDs that have already been used before the account is verified.
        this.persistAndFlush(new FenceIdRecord(subject));
    }

    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public boolean deleteFenceIdRecord(final String subject) {
        return this.delete(FenceIdRecord.SUBJECT_REFERENCE, subject) > 0;
    }
}
