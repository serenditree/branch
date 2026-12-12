package io.serenditree.fence.model;

import io.serenditree.root.data.generic.model.entities.AbstractEntity;
import jakarta.json.bind.annotation.JsonbTransient;

/**
 * Result of the OIDC authorization code flow that the client ran with the ID provider of a country. The authorization
 * code can only be redeemed with the client secret and the PKCE code verifier, and only once.
 */
public class Verification extends AbstractEntity {

    private String country;
    private String code;
    private String codeVerifier;
    private String redirectUri;
    private String nonce;

    public Verification() {
    }

    public Verification(String country, String code, String codeVerifier, String redirectUri, String nonce) {
        this.country = country;
        this.code = code;
        this.codeVerifier = codeVerifier;
        this.redirectUri = redirectUri;
        this.nonce = nonce;
    }

    public String getCountry() {
        return country;
    }

    public void setCountry(String country) {
        this.country = country;
    }

    @JsonbTransient
    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    @JsonbTransient
    public String getCodeVerifier() {
        return codeVerifier;
    }

    public void setCodeVerifier(String codeVerifier) {
        this.codeVerifier = codeVerifier;
    }

    public String getRedirectUri() {
        return redirectUri;
    }

    public void setRedirectUri(String redirectUri) {
        this.redirectUri = redirectUri;
    }

    @JsonbTransient
    public String getNonce() {
        return nonce;
    }

    public void setNonce(String nonce) {
        this.nonce = nonce;
    }
}
