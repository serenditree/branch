package io.serenditree.fence.model;

/**
 * Public information a client needs to start the OIDC authorization code flow with the ID provider of a country.
 */
public class VerificationProvider {

    private String country;
    private String authorizationEndpoint;
    private String clientId;
    private String scope;

    public VerificationProvider() {
    }

    public VerificationProvider(String country, String authorizationEndpoint, String clientId, String scope) {
        this.country = country;
        this.authorizationEndpoint = authorizationEndpoint;
        this.clientId = clientId;
        this.scope = scope;
    }

    public String getCountry() {
        return country;
    }

    public void setCountry(String country) {
        this.country = country;
    }

    public String getAuthorizationEndpoint() {
        return authorizationEndpoint;
    }

    public void setAuthorizationEndpoint(String authorizationEndpoint) {
        this.authorizationEndpoint = authorizationEndpoint;
    }

    public String getClientId() {
        return clientId;
    }

    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String getScope() {
        return scope;
    }

    public void setScope(String scope) {
        this.scope = scope;
    }
}
