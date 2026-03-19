package com.nttdata.dataspace.dataplane.httppull;

import org.eclipse.edc.spi.constants.CoreConstants;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.security.Vault;
import org.eclipse.edc.spi.types.domain.DataAddress;

import java.util.Optional;

/**
 * Resolves the backend authentication header from a {@link DataAddress}.
 *
 * <p>Three modes are supported:
 * <ul>
 *   <li><b>authCode</b> — token value stored directly in the data address</li>
 *   <li><b>secretName</b> — vault key whose value is resolved at runtime</li>
 *   <li>no auth — {@code authKey} absent, returns empty</li>
 * </ul>
 */
public class BackendAuthResolver {

    private final Vault vault;
    private final Monitor monitor;

    public BackendAuthResolver(Vault vault, Monitor monitor) {
        this.vault = vault;
        this.monitor = monitor;
    }

    /**
     * A resolved HTTP header name/value pair to inject on the backend request.
     */
    public record AuthHeader(String name, String value) {
    }

    /**
     * Resolves the auth header for a backend request.
     *
     * @param address the source data address from the transfer
     * @return an {@link AuthHeader} if auth is configured and resolved, or empty if no auth is needed
     */
    public Optional<AuthHeader> resolve(DataAddress address) {
        var authKey = getProperty(address, HttpPullExtensionConstants.AUTH_KEY_PROP);
        if (authKey == null || authKey.isBlank()) {
            return Optional.empty();
        }

        // 1. Direct value takes priority over vault lookup
        var authCode = getProperty(address, HttpPullExtensionConstants.AUTH_CODE_PROP);
        if (authCode != null && !authCode.isBlank()) {
            monitor.debug("BackendAuthResolver: resolved auth header '%s' via authCode".formatted(authKey));
            return Optional.of(new AuthHeader(authKey, authCode));
        }

        // 2. Vault lookup via secretName
        var secretName = getProperty(address, HttpPullExtensionConstants.SECRET_NAME_PROP);
        if (secretName != null && !secretName.isBlank()) {
            var secret = vault.resolveSecret(secretName);
            if (secret == null || secret.isBlank()) {
                monitor.warning("BackendAuthResolver: authKey '%s' is set with secretName '%s' but the secret was not found in vault — no auth header will be sent"
                        .formatted(authKey, secretName));
                return Optional.empty();
            }
            monitor.debug("BackendAuthResolver: resolved auth header '%s' from vault secret '%s'".formatted(authKey, secretName));
            return Optional.of(new AuthHeader(authKey, secret));
        }

        monitor.warning("BackendAuthResolver: authKey '%s' is configured but neither authCode nor secretName is set — no auth header will be sent"
                .formatted(authKey));
        return Optional.empty();
    }

    /**
     * Looks up a property by short key first, then falls back to the EDC-namespaced key.
     */
    private String getProperty(DataAddress address, String key) {
        var value = address.getStringProperty(key);
        if (value == null) {
            value = address.getStringProperty(CoreConstants.EDC_NAMESPACE + key);
        }
        return value;
    }
}
