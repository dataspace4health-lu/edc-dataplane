package com.nttdata.dataspace.dataplane.httppull;

import org.eclipse.edc.spi.constants.CoreConstants;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.security.Vault;
import org.eclipse.edc.spi.types.domain.DataAddress;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BackendAuthResolverTest {

    private static final String AUTH_KEY = "Authorization";
    private static final String AUTH_CODE = "Bearer direct-token";
    private static final String SECRET_NAME = "my-vault-secret";
    private static final String VAULT_SECRET_VALUE = "Bearer vault-token";

    @Mock
    private Vault vault;

    @Mock
    private Monitor monitor;

    private BackendAuthResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new BackendAuthResolver(vault, monitor);
    }

    // --- No auth configured ---

    @Test
    void resolve_withNoAuthKey_shouldReturnEmpty() {
        var address = DataAddress.Builder.newInstance().type("HttpData").build();

        var result = resolver.resolve(address);

        assertThat(result).isEmpty();
        verifyNoInteractions(vault);
    }

    @Test
    void resolve_withBlankAuthKey_shouldReturnEmpty() {
        var address = DataAddress.Builder.newInstance()
                .type("HttpData")
                .property("authKey", "   ")
                .build();

        var result = resolver.resolve(address);

        assertThat(result).isEmpty();
        verifyNoInteractions(vault);
    }

    // --- authCode (direct value) ---

    @Test
    void resolve_withAuthCode_shouldReturnHeaderWithoutVaultLookup() {
        var address = DataAddress.Builder.newInstance()
                .type("HttpData")
                .property("authKey", AUTH_KEY)
                .property("authCode", AUTH_CODE)
                .build();

        var result = resolver.resolve(address);

        assertThat(result).isPresent();
        assertThat(result.get().name()).isEqualTo(AUTH_KEY);
        assertThat(result.get().value()).isEqualTo(AUTH_CODE);
        verifyNoInteractions(vault);
    }

    @Test
    void resolve_withNamespacedAuthCode_shouldReturnHeader() {
        var address = DataAddress.Builder.newInstance()
                .type("HttpData")
                .property(CoreConstants.EDC_NAMESPACE + "authKey", AUTH_KEY)
                .property(CoreConstants.EDC_NAMESPACE + "authCode", AUTH_CODE)
                .build();

        var result = resolver.resolve(address);

        assertThat(result).isPresent();
        assertThat(result.get().name()).isEqualTo(AUTH_KEY);
        assertThat(result.get().value()).isEqualTo(AUTH_CODE);
        verifyNoInteractions(vault);
    }

    // --- secretName (vault lookup) ---

    @Test
    void resolve_withSecretName_shouldResolveFromVault() {
        when(vault.resolveSecret(SECRET_NAME)).thenReturn(VAULT_SECRET_VALUE);

        var address = DataAddress.Builder.newInstance()
                .type("HttpData")
                .property("authKey", AUTH_KEY)
                .property("secretName", SECRET_NAME)
                .build();

        var result = resolver.resolve(address);

        assertThat(result).isPresent();
        assertThat(result.get().name()).isEqualTo(AUTH_KEY);
        assertThat(result.get().value()).isEqualTo(VAULT_SECRET_VALUE);
        verify(vault).resolveSecret(SECRET_NAME);
    }

    @Test
    void resolve_withNamespacedSecretName_shouldResolveFromVault() {
        when(vault.resolveSecret(SECRET_NAME)).thenReturn(VAULT_SECRET_VALUE);

        var address = DataAddress.Builder.newInstance()
                .type("HttpData")
                .property(CoreConstants.EDC_NAMESPACE + "authKey", AUTH_KEY)
                .property(CoreConstants.EDC_NAMESPACE + "secretName", SECRET_NAME)
                .build();

        var result = resolver.resolve(address);

        assertThat(result).isPresent();
        assertThat(result.get().name()).isEqualTo(AUTH_KEY);
        assertThat(result.get().value()).isEqualTo(VAULT_SECRET_VALUE);
    }

    @Test
    void resolve_withSecretNameNotInVault_shouldReturnEmptyAndLogWarning() {
        when(vault.resolveSecret(SECRET_NAME)).thenReturn(null);

        var address = DataAddress.Builder.newInstance()
                .type("HttpData")
                .property("authKey", AUTH_KEY)
                .property("secretName", SECRET_NAME)
                .build();

        var result = resolver.resolve(address);

        assertThat(result).isEmpty();
        verify(monitor).warning(org.mockito.ArgumentMatchers.contains(SECRET_NAME));
    }

    @Test
    void resolve_withSecretNameReturningBlank_shouldReturnEmptyAndLogWarning() {
        when(vault.resolveSecret(SECRET_NAME)).thenReturn("   ");

        var address = DataAddress.Builder.newInstance()
                .type("HttpData")
                .property("authKey", AUTH_KEY)
                .property("secretName", SECRET_NAME)
                .build();

        var result = resolver.resolve(address);

        assertThat(result).isEmpty();
        verify(monitor).warning(org.mockito.ArgumentMatchers.contains(SECRET_NAME));
    }

    // --- authCode takes priority over secretName ---

    @Test
    void resolve_withBothAuthCodeAndSecretName_shouldPreferAuthCode() {
        var address = DataAddress.Builder.newInstance()
                .type("HttpData")
                .property("authKey", AUTH_KEY)
                .property("authCode", AUTH_CODE)
                .property("secretName", SECRET_NAME)
                .build();

        var result = resolver.resolve(address);

        assertThat(result).isPresent();
        assertThat(result.get().value()).isEqualTo(AUTH_CODE);
        verifyNoInteractions(vault);
    }

    // --- authKey present but neither authCode nor secretName ---

    @Test
    void resolve_withAuthKeyOnlyNoCredentials_shouldReturnEmptyAndLogWarning() {
        var address = DataAddress.Builder.newInstance()
                .type("HttpData")
                .property("authKey", AUTH_KEY)
                .build();

        var result = resolver.resolve(address);

        assertThat(result).isEmpty();
        verify(monitor).warning(org.mockito.ArgumentMatchers.contains(AUTH_KEY));
        verifyNoInteractions(vault);
    }
}
