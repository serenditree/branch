package io.serenditree.fence.authentication.service.api;

import io.serenditree.fence.model.Verification;
import io.serenditree.fence.model.VerificationProvider;

import java.util.List;

public interface OidcService {

    List<VerificationProvider> retrieveProviders();

    String authenticate(Verification verification);
}
