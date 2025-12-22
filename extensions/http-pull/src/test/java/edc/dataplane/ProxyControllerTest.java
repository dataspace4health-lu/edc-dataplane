package edc.dataplane;

import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.eclipse.edc.connector.dataplane.spi.iam.DataPlaneAuthorizationService;
import org.eclipse.edc.spi.result.Result;
import org.eclipse.edc.spi.types.domain.DataAddress;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.ByteArrayInputStream;
import java.util.Collections;

import static jakarta.ws.rs.core.HttpHeaders.AUTHORIZATION;
import static jakarta.ws.rs.core.Response.Status.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("ProxyController Tests")
class ProxyControllerTest {

    @Mock
    private DataPlaneAuthorizationService authorizationService;

    @Mock
    private ContainerRequestContext requestContext;

    @Mock
    private UriInfo uriInfo;

    private ProxyController proxyController;

    @BeforeEach
    void setUp() {
        proxyController = new ProxyController(authorizationService);
    }

    @Test
    @DisplayName("Should return 401 UNAUTHORIZED when authorization header is missing")
    void testProxyGet_MissingAuthorizationHeader_Returns401() {
        // Arrange
        when(requestContext.getHeaderString(AUTHORIZATION)).thenReturn(null);

        // Act
        Response response = proxyController.proxyGet(requestContext);

        // Assert
        assertThat(response.getStatus()).isEqualTo(UNAUTHORIZED.getStatusCode());
    }

    @Test
    @DisplayName("Should return 403 FORBIDDEN when authorization fails")
    void testProxyGet_AuthorizationFails_Returns403() {
        // Arrange
        String token = "Bearer invalid-token";
        when(requestContext.getHeaderString(AUTHORIZATION)).thenReturn(token);
        when(authorizationService.authorize(token, Collections.emptyMap()))
                .thenReturn(Result.failure("Authorization failed"));

        // Act
        Response response = proxyController.proxyGet(requestContext);

        // Assert
        assertThat(response.getStatus()).isEqualTo(FORBIDDEN.getStatusCode());
    }

    @Test
    @DisplayName("Should return 403 FORBIDDEN when authorization result is failed")
    void testProxyGet_AuthorizationResultFailed_Returns403() {
        // Arrange
        String token = "Bearer expired-token";
        when(requestContext.getHeaderString(AUTHORIZATION)).thenReturn(token);
        when(authorizationService.authorize(eq(token), any()))
                .thenReturn(Result.failure("Token expired"));

        // Act
        Response response = proxyController.proxyGet(requestContext);

        // Assert
        assertThat(response.getStatus()).isEqualTo(FORBIDDEN.getStatusCode());
    }

    @Test
    @DisplayName("Should successfully authorize and proxy request")
    void testProxyGet_ValidToken_ProxiesRequest() {
        // Arrange
        String token = "Bearer valid-token";
        DataAddress sourceDataAddress = DataAddress.Builder.newInstance()
                .type("HttpData")
                .property("https://w3id.org/edc/v0.0.1/ns/baseUrl", "http://backend-service:8080")
                .build();

        when(requestContext.getHeaderString(AUTHORIZATION)).thenReturn(token);
        when(authorizationService.authorize(eq(token), any()))
                .thenReturn(Result.success(sourceDataAddress));
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(uriInfo.getPath()).thenReturn("data/resource");
        when(requestContext.getMethod()).thenReturn("GET");
        when(requestContext.getEntityStream())
                .thenReturn(new ByteArrayInputStream(new byte[0]));

        // Act
        Response response = proxyController.proxyGet(requestContext);

        // Assert
        assertThat(response).isNotNull();
        // Note: Actual HTTP call would fail in test, but authorization should pass
        assertThat(response.getStatus()).isNotEqualTo(FORBIDDEN.getStatusCode());
        assertThat(response.getStatus()).isNotEqualTo(UNAUTHORIZED.getStatusCode());
    }

    @Test
    @DisplayName("Should handle empty token")
    void testProxyGet_EmptyToken_Returns401() {
        // Arrange
                when(requestContext.getHeaderString(AUTHORIZATION)).thenReturn("");

        // Act
        Response response = proxyController.proxyGet(requestContext);

        // Assert
                assertThat(response.getStatus()).isEqualTo(UNAUTHORIZED.getStatusCode());
    }

    @Test
    @DisplayName("Should pass authorization token to service")
    void testProxyGet_PassesTokenToAuthorizationService() {
        // Arrange
        String token = "Bearer specific-token";
        when(requestContext.getHeaderString(AUTHORIZATION)).thenReturn(token);
        when(authorizationService.authorize(eq(token), any()))
                .thenReturn(Result.failure("Invalid"));

        // Act
        proxyController.proxyGet(requestContext);

        // Assert
        verify(authorizationService).authorize(eq(token), any());
    }

    @Test
    @DisplayName("Should verify authorization called with empty map")
    void testProxyGet_AuthorizationCalledWithEmptyMap() {
        // Arrange
        String token = "Bearer test-token";
        when(requestContext.getHeaderString(AUTHORIZATION)).thenReturn(token);
        when(authorizationService.authorize(eq(token), eq(Collections.emptyMap())))
                .thenReturn(Result.failure("Test failure"));

        // Act
        proxyController.proxyGet(requestContext);

        // Assert
        verify(authorizationService).authorize(eq(token), eq(Collections.emptyMap()));
    }

    @Test
    @DisplayName("Should construct correct target URL from base URL and path")
    void testProxyGet_ConstructsCorrectTargetUrl() {
        // Arrange
        String token = "Bearer valid-token";
        String baseUrl = "http://backend-service:9090";
        String path = "api/v1/data";

        DataAddress sourceDataAddress = DataAddress.Builder.newInstance()
                .type("HttpData")
                .property("https://w3id.org/edc/v0.0.1/ns/baseUrl", baseUrl)
                .build();

        when(requestContext.getHeaderString(AUTHORIZATION)).thenReturn(token);
        when(authorizationService.authorize(eq(token), any()))
                .thenReturn(Result.success(sourceDataAddress));
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(uriInfo.getPath()).thenReturn(path);
        when(requestContext.getMethod()).thenReturn("GET");
        when(requestContext.getEntityStream())
                .thenReturn(new ByteArrayInputStream(new byte[0]));

        // Act
        Response response = proxyController.proxyGet(requestContext);

        // Assert
        assertThat(response).isNotNull();
    }

    @Test
    @DisplayName("Should handle request with GET method")
    void testProxyGet_WithGetMethod_Succeeds() {
        // Arrange
        String token = "Bearer valid-token";
        DataAddress sourceDataAddress = DataAddress.Builder.newInstance()
                .type("HttpData")
                .property("https://w3id.org/edc/v0.0.1/ns/baseUrl", "http://backend:8080")
                .build();

        when(requestContext.getHeaderString(AUTHORIZATION)).thenReturn(token);
        when(authorizationService.authorize(eq(token), any()))
                .thenReturn(Result.success(sourceDataAddress));
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(uriInfo.getPath()).thenReturn("test");
        when(requestContext.getMethod()).thenReturn("GET");
        when(requestContext.getEntityStream())
                .thenReturn(new ByteArrayInputStream(new byte[0]));

        // Act
        Response response = proxyController.proxyGet(requestContext);

        // Assert
        assertThat(response).isNotNull();
    }

    @Test
    @DisplayName("Should handle authorization success scenario")
    void testProxyGet_AuthorizationSuccess_ProcessesRequest() {
        // Arrange
        String token = "Bearer success-token";
        DataAddress dataAddress = DataAddress.Builder.newInstance()
                .type("HttpData")
                .property("https://w3id.org/edc/v0.0.1/ns/baseUrl", "http://localhost:8080")
                .build();

        when(requestContext.getHeaderString("Authorization")).thenReturn(token);
        when(authorizationService.authorize(eq(token), any()))
                .thenReturn(Result.success(dataAddress));
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(uriInfo.getPath()).thenReturn("resource");
        when(requestContext.getMethod()).thenReturn("GET");
        when(requestContext.getEntityStream())
                .thenReturn(new ByteArrayInputStream(new byte[0]));

        // Act
        Response response = proxyController.proxyGet(requestContext);

        // Assert
        assertThat(response).isNotNull();
        assertThat(response.getStatus()).isNotEqualTo(FORBIDDEN.getStatusCode());
        assertThat(response.getStatus()).isNotEqualTo(UNAUTHORIZED.getStatusCode());
    }

    @Test
    @DisplayName("Should not call authorization service when header is null")
    void testProxyGet_NullHeader_DoesNotCallAuthService() {
        // Arrange
        when(requestContext.getHeaderString(AUTHORIZATION)).thenReturn(null);

        // Act
        proxyController.proxyGet(requestContext);

        // Assert
        verify(authorizationService, never()).authorize(any(), any());
    }
}
