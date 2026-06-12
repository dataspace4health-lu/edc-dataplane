/*
 *  Copyright (c) 2024 NTTDATA Corporation
 *
 *  This program and the accompanying materials are made available under the
 *  terms of the Apache License, Version 2.0 which is available at
 *  https://www.apache.org/licenses/LICENSE-2.0
 *
 *  SPDX-License-Identifier: Apache-2.0
 */

package com.nttdata.dataspace.dataplane.httppull;

import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.eclipse.edc.connector.dataplane.spi.iam.DataPlaneAuthorizationService;
import org.eclipse.edc.spi.constants.CoreConstants;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.result.Result;
import org.eclipse.edc.spi.types.domain.DataAddress;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Collections;
import java.util.Optional;

import com.nttdata.dataspace.dataplane.s3.S3ObjectDownloadService;

import static com.nttdata.dataspace.dataplane.httppull.HttpPullExtensionConstants.S3_DATA_TYPE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class HttpPullProxyControllerTest {

    private static final String VALID_TOKEN = "Bearer valid-token";
    private static final String BASE_URL = "https://backend.example.com/data";
    private static final String BASE_URL_PROPERTY = CoreConstants.EDC_NAMESPACE + "baseUrl";
    private static final String PATH_PROPERTY = CoreConstants.EDC_NAMESPACE + "path";

    @Mock
    private DataPlaneAuthorizationService authorizationService;

    @Mock
    private BackendAuthResolver authResolver;

    @Mock
    private Monitor monitor;

    @Mock
    private HttpClient httpClient;

    @Mock
    private S3ObjectDownloadService s3ObjectDownloadService;

    @Mock
    private ContainerRequestContext requestContext;

    @Mock
    private UriInfo uriInfo;

    private HttpPullProxyController controller;

    @BeforeEach
    void setUp() {
        controller = new HttpPullProxyController(authorizationService, authResolver, monitor, httpClient, s3ObjectDownloadService);
        // Default: no auth header resolved (public backend)
        when(authResolver.resolve(any())).thenReturn(Optional.empty());
    }

    // --- Authorization ---

    @Test
    void proxyGet_withMissingAuthorizationHeader_shouldReturn401() {
        // Given
        when(requestContext.getHeaderString(HttpHeaders.AUTHORIZATION)).thenReturn(null);

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(Response.Status.UNAUTHORIZED.getStatusCode());
        assertThat(response.getEntity().toString()).contains("Authorization header is required");
        assertThat(response.getMediaType().toString()).isEqualTo(MediaType.APPLICATION_JSON);
        verify(monitor).warning(anyString());
    }

    @Test
    void proxyGet_withFailedAuthorization_shouldReturn403() {
        // Given
        when(requestContext.getHeaderString(HttpHeaders.AUTHORIZATION)).thenReturn(VALID_TOKEN);
        when(authorizationService.authorize(eq(VALID_TOKEN), eq(Collections.emptyMap())))
                .thenReturn(Result.failure("Invalid token"));

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(Response.Status.FORBIDDEN.getStatusCode());
        assertThat(response.getEntity().toString()).contains("Authorization failed");
        verify(monitor).warning(anyString());
    }

    @Test
    void proxyGet_withValidAuthorization_shouldProceedToProxy() throws Exception {
        // Given
        setupSuccessfulAuthorization();
        setupSuccessfulHttpResponse();

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(200);
    }

    // --- Backend Configuration ---

    @Test
    void proxyGet_withMissingBaseUrl_shouldReturn500() {
        // Given
        when(requestContext.getHeaderString(HttpHeaders.AUTHORIZATION)).thenReturn(VALID_TOKEN);

        var dataAddress = DataAddress.Builder.newInstance()
                .type("HttpData")
                .build();
        when(authorizationService.authorize(eq(VALID_TOKEN), eq(Collections.emptyMap())))
                .thenReturn(Result.success(dataAddress));

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode());
        assertThat(response.getEntity().toString()).contains("Backend service not configured");
        verify(monitor).warning(anyString());
    }

        @Test
        void proxyGet_withS3DataAddress_shouldDelegateToS3DownloadService() {
        // Given
        when(requestContext.getHeaderString(HttpHeaders.AUTHORIZATION)).thenReturn(VALID_TOKEN);
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(uriInfo.getPath()).thenReturn("");

        var dataAddress = DataAddress.Builder.newInstance()
            .type(S3_DATA_TYPE)
            .property("bucketName", "bucket")
            .property("region", "us-east-1")
            .property("objectName", "folder/file.txt")
            .build();
        when(authorizationService.authorize(eq(VALID_TOKEN), eq(Collections.emptyMap())))
            .thenReturn(Result.success(dataAddress));
        when(s3ObjectDownloadService.download(dataAddress)).thenReturn(Response.ok().build());

        // When
        var response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(200);
        verify(s3ObjectDownloadService).download(dataAddress);
        }

        @Test
        void proxyGet_withS3DataAddressAndAdditionalPath_shouldReturn400() {
        // Given
        when(requestContext.getHeaderString(HttpHeaders.AUTHORIZATION)).thenReturn(VALID_TOKEN);
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(uriInfo.getPath()).thenReturn("extra/path");

        var dataAddress = DataAddress.Builder.newInstance()
            .type(S3_DATA_TYPE)
            .property("bucketName", "bucket")
            .property("region", "us-east-1")
            .property("objectName", "folder/file.txt")
            .build();
        when(authorizationService.authorize(eq(VALID_TOKEN), eq(Collections.emptyMap())))
            .thenReturn(Result.success(dataAddress));

        // When
        var response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(Response.Status.BAD_REQUEST.getStatusCode());
        assertThat(response.getEntity().toString()).contains("does not support additional path segments");
        }

    @Test
    void proxyGet_withBlankBaseUrl_shouldReturn500() {
        // Given
        when(requestContext.getHeaderString(HttpHeaders.AUTHORIZATION)).thenReturn(VALID_TOKEN);

        var dataAddress = DataAddress.Builder.newInstance()
                .type("HttpData")
                .property(BASE_URL_PROPERTY, "   ")
                .build();
        when(authorizationService.authorize(eq(VALID_TOKEN), eq(Collections.emptyMap())))
                .thenReturn(Result.success(dataAddress));

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode());
        assertThat(response.getEntity().toString()).contains("Backend service not configured");
    }

    // --- Path Security ---

    @ParameterizedTest
    @ValueSource(strings = {"../secret", "..%2fsecret", "foo/../bar", "..%2Fsecret"})
    void proxyGet_withPathTraversalAttempt_shouldThrowSecurityException(String maliciousPath) {
        // Given
        setupAuthorizationWithDataAddress(BASE_URL);
        when(uriInfo.getPath()).thenReturn(maliciousPath);
        when(requestContext.getUriInfo()).thenReturn(uriInfo);

        // When/Then - SecurityException is thrown by sanitizePath and propagates
        assertThatThrownBy(() -> controller.proxyGet(requestContext))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("Path traversal attempt detected");
    }

    @ParameterizedTest
    @ValueSource(strings = {"foo//bar", "foo//"})
    void proxyGet_withDoubleSlashPath_shouldThrowSecurityException(String invalidPath) {
        // Given
        setupAuthorizationWithDataAddress(BASE_URL);
        when(uriInfo.getPath()).thenReturn(invalidPath);
        when(requestContext.getUriInfo()).thenReturn(uriInfo);

        // When/Then - SecurityException is thrown by sanitizePath and propagates
        assertThatThrownBy(() -> controller.proxyGet(requestContext))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("Invalid path format detected");
    }

    @Test
    void proxyGet_withNormalPath_shouldSucceed() throws Exception {
        // Given
        setupSuccessfulAuthorization();
        setupSuccessfulHttpResponse();

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void proxyGet_withEmptyPath_shouldSucceed() throws Exception {
        // Given
        setupAuthorizationWithDataAddress(BASE_URL);
        when(uriInfo.getPath()).thenReturn("");
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(requestContext.getMethod()).thenReturn("GET");
        when(requestContext.getEntityStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
        setupSuccessfulHttpResponse();

        var requestCaptor = ArgumentCaptor.forClass(HttpRequest.class);

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(200);
        verify(httpClient).send(requestCaptor.capture(), any());
        assertThat(requestCaptor.getValue().uri().toString()).isEqualTo(BASE_URL);
    }

    @Test
    void proxyGet_withLeadingSlashes_shouldNormalize() throws Exception {
        // Given
        setupAuthorizationWithDataAddress(BASE_URL);
        when(uriInfo.getPath()).thenReturn("/resource");
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(requestContext.getMethod()).thenReturn("GET");
        when(requestContext.getEntityStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
        setupSuccessfulHttpResponse();

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(200);
    }

    // --- Proxy Request ---

    @Test
    void proxyGet_successful_shouldReturnBackendResponse() throws Exception {
        // Given
        setupSuccessfulAuthorization();
        setupSuccessfulHttpResponse();

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(200);
        verify(httpClient).send(any(HttpRequest.class), any());
    }

    @Test
    void proxyGet_withIOException_shouldReturn502() throws Exception {
        // Given
        setupSuccessfulAuthorization();
        when(httpClient.send(any(), any())).thenThrow(new IOException("Connection refused"));

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(Response.Status.BAD_GATEWAY.getStatusCode());
        assertThat(response.getEntity().toString()).contains("Failed to contact backend service");
        verify(monitor).severe(anyString(), any(IOException.class));
    }

    @Test
    void proxyGet_withInterruptedException_shouldReturn502AndPreserveInterrupt() throws Exception {
        // Given
        setupSuccessfulAuthorization();
        when(httpClient.send(any(), any())).thenThrow(new InterruptedException("Interrupted"));

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(Response.Status.BAD_GATEWAY.getStatusCode());
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        Thread.interrupted(); // Clear the interrupt flag
    }

    @Test
    void proxyGet_shouldPreserveContentType() throws Exception {
        // Given
        setupSuccessfulAuthorization();
        setupHttpResponseWithContentType(200, "data", "application/json");

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeaderString(HttpHeaders.CONTENT_TYPE)).isEqualTo("application/json");
    }

    @Test
    void proxyGet_withMissingContentType_shouldDefaultToOctetStream() throws Exception {
        // Given
        setupSuccessfulAuthorization();
        setupHttpResponseWithContentType(200, "data", null);

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeaderString(HttpHeaders.CONTENT_TYPE))
                .isEqualTo(MediaType.APPLICATION_OCTET_STREAM);
    }

    @Test
    void proxyGet_shouldForwardBackendStatusCode() throws Exception {
        // Given
        setupSuccessfulAuthorization();
        setupHttpResponseWithContentType(404, "Not Found", "text/plain");

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(404);
    }

    // --- URL Construction ---

    @Test
    void proxyGet_withTrailingSlashBaseUrl_shouldConstructCorrectUrl() throws Exception {
        // Given
        setupAuthorizationWithDataAddress("https://backend.example.com/data/");
        when(uriInfo.getPath()).thenReturn("resource");
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(requestContext.getMethod()).thenReturn("GET");
        when(requestContext.getEntityStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
        setupSuccessfulHttpResponse();

        // When
        Response response = controller.proxyGet(requestContext);

        // Then - Should not have double slash
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void proxyGet_withoutTrailingSlashBaseUrl_shouldConstructCorrectUrl() throws Exception {
        // Given
        setupAuthorizationWithDataAddress("https://backend.example.com/data");
        when(uriInfo.getPath()).thenReturn("resource");
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(requestContext.getMethod()).thenReturn("GET");
        when(requestContext.getEntityStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
        setupSuccessfulHttpResponse();

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(200);
    }

    // --- URL Validation ---

    @Test
    void proxyGet_withNullPath_shouldSucceed() throws Exception {
        // Given
        setupAuthorizationWithDataAddress(BASE_URL);
        when(uriInfo.getPath()).thenReturn(null);
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(requestContext.getMethod()).thenReturn("GET");
        when(requestContext.getEntityStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
        setupSuccessfulHttpResponse();

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void proxyGet_withPathEscapeAttempt_shouldThrowSecurityException() {
        // Given - attempting to escape the base path
        setupAuthorizationWithDataAddress("https://backend.example.com/api/v1");
        when(uriInfo.getPath()).thenReturn("../../../../etc/passwd");
        when(requestContext.getUriInfo()).thenReturn(uriInfo);

        // When/Then - Should throw SecurityException due to path traversal
        assertThatThrownBy(() -> controller.proxyGet(requestContext))
                .isInstanceOf(SecurityException.class);
    }

    @Test
    void proxyGet_withValidSubpath_shouldSucceed() throws Exception {
        // Given
        setupAuthorizationWithDataAddress("https://backend.example.com/api");
        when(uriInfo.getPath()).thenReturn("v1/resource");
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(requestContext.getMethod()).thenReturn("GET");
        when(requestContext.getEntityStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
        setupSuccessfulHttpResponse();

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void proxyGet_withEncodedPathTraversal_shouldThrowSecurityException() {
        // Given - URL encoded path traversal attempt
        setupAuthorizationWithDataAddress(BASE_URL);
        when(uriInfo.getPath()).thenReturn("%2e%2e/secret");
        when(requestContext.getUriInfo()).thenReturn(uriInfo);

        // When/Then
        assertThatThrownBy(() -> controller.proxyGet(requestContext))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("Path traversal attempt detected");
    }

    @Test
    void proxyGet_withUppercaseEncodedTraversal_shouldThrowSecurityException() {
        // Given - uppercase URL encoded path traversal attempt
        setupAuthorizationWithDataAddress(BASE_URL);
        when(uriInfo.getPath()).thenReturn("%2E%2E/secret");
        when(requestContext.getUriInfo()).thenReturn(uriInfo);

        // When/Then
        assertThatThrownBy(() -> controller.proxyGet(requestContext))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("Path traversal attempt detected");
    }

    @Test
    void proxyGet_withNestedPath_shouldSucceed() throws Exception {
        // Given
        setupAuthorizationWithDataAddress("https://backend.example.com/api");
        when(uriInfo.getPath()).thenReturn("v1/users/123/orders");
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(requestContext.getMethod()).thenReturn("GET");
        when(requestContext.getEntityStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
        setupSuccessfulHttpResponse();

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void proxyGet_withMalformedBaseUrl_shouldReturn403() {
        // Given - malformed base URL that will cause URISyntaxException in isValidTargetUrl
        setupAuthorizationWithDataAddress("ht tp://invalid url with spaces");
        when(uriInfo.getPath()).thenReturn("resource");
        when(requestContext.getUriInfo()).thenReturn(uriInfo);

        // When
        Response response = controller.proxyGet(requestContext);

        // Then - should return 403 due to URI parsing error
        assertThat(response.getStatus()).isEqualTo(Response.Status.FORBIDDEN.getStatusCode());
        assertThat(response.getEntity().toString()).contains("Invalid request path");
    }

    @Test
    void proxyGet_withInvalidUriCharacters_shouldReturn403() {
        // Given - base URL with invalid URI characters
        setupAuthorizationWithDataAddress("https://backend.example.com/data[invalid]");
        when(uriInfo.getPath()).thenReturn("resource");
        when(requestContext.getUriInfo()).thenReturn(uriInfo);

        // When
        Response response = controller.proxyGet(requestContext);

        // Then - should return 403 due to URI parsing error
        assertThat(response.getStatus()).isEqualTo(Response.Status.FORBIDDEN.getStatusCode());
    }

    // --- DataAddress Path ---

    @Test
    void proxyGet_withDataAddressPath_shouldPrependPathToTargetUrl() throws Exception {
        // Given: DataAddress has path="todos", consumer calls /api with no sub-path
        setupAuthorizationWithDataAddressAndPath("https://backend.example.com", "todos");
        when(uriInfo.getPath()).thenReturn("");
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(requestContext.getMethod()).thenReturn("GET");
        when(requestContext.getEntityStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
        setupSuccessfulHttpResponse();

        var requestCaptor = ArgumentCaptor.forClass(HttpRequest.class);

        // When
        Response response = controller.proxyGet(requestContext);

        // Then: URL should be baseUrl + "/" + path
        assertThat(response.getStatus()).isEqualTo(200);
        verify(httpClient).send(requestCaptor.capture(), any());
        assertThat(requestCaptor.getValue().uri().toString())
                .isEqualTo("https://backend.example.com/todos");
    }

    @Test
    void proxyGet_withDataAddressPathAndLeadingSlash_shouldNormalizePath() throws Exception {
        // Given: DataAddress has path="/todos" (leading slash)
        setupAuthorizationWithDataAddressAndPath("https://backend.example.com", "/todos");
        when(uriInfo.getPath()).thenReturn("");
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(requestContext.getMethod()).thenReturn("GET");
        when(requestContext.getEntityStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
        setupSuccessfulHttpResponse();

        var requestCaptor = ArgumentCaptor.forClass(HttpRequest.class);

        // When
        Response response = controller.proxyGet(requestContext);

        // Then: leading slash in path should be normalized
        assertThat(response.getStatus()).isEqualTo(200);
        verify(httpClient).send(requestCaptor.capture(), any());
        assertThat(requestCaptor.getValue().uri().toString())
                .isEqualTo("https://backend.example.com/todos");
    }

    @Test
    void proxyGet_withDataAddressPathAndConsumerSubpath_shouldCombinePaths() throws Exception {
        // Given: DataAddress has path="todos", consumer calls /api/1
        setupAuthorizationWithDataAddressAndPath("https://backend.example.com", "todos");
        when(uriInfo.getPath()).thenReturn("1");
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(requestContext.getMethod()).thenReturn("GET");
        when(requestContext.getEntityStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
        setupSuccessfulHttpResponse();

        var requestCaptor = ArgumentCaptor.forClass(HttpRequest.class);

        // When
        Response response = controller.proxyGet(requestContext);

        // Then: URL should be baseUrl + "/" + dataAddressPath + "/" + consumerSubPath
        assertThat(response.getStatus()).isEqualTo(200);
        verify(httpClient).send(requestCaptor.capture(), any());
        assertThat(requestCaptor.getValue().uri().toString())
                .isEqualTo("https://backend.example.com/todos/1");
    }

    @Test
    void proxyGet_withDataAddressPathWithTrailingSlash_shouldNormalizePath() throws Exception {
        // Given: DataAddress path has a trailing slash — covers the endsWith("/") branch
        setupAuthorizationWithDataAddressAndPath("https://backend.example.com", "todos/");
        when(uriInfo.getPath()).thenReturn("");
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(requestContext.getMethod()).thenReturn("GET");
        when(requestContext.getEntityStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
        setupSuccessfulHttpResponse();

        var requestCaptor = ArgumentCaptor.forClass(HttpRequest.class);

        // When
        Response response = controller.proxyGet(requestContext);

        // Then: trailing slash stripped, URL should not end with '/'
        assertThat(response.getStatus()).isEqualTo(200);
        verify(httpClient).send(requestCaptor.capture(), any());
        assertThat(requestCaptor.getValue().uri().toString())
                .isEqualTo("https://backend.example.com/todos");
    }

    @Test
    void proxyGet_withNoDataAddressPath_shouldUseRequestPathOnly() throws Exception {
        // Given: DataAddress has no path, consumer calls /api/todos
        setupAuthorizationWithDataAddress("https://backend.example.com");
        when(uriInfo.getPath()).thenReturn("todos");
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(requestContext.getMethod()).thenReturn("GET");
        when(requestContext.getEntityStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
        setupSuccessfulHttpResponse();

        var requestCaptor = ArgumentCaptor.forClass(HttpRequest.class);

        // When
        Response response = controller.proxyGet(requestContext);

        // Then: falls back to old behaviour — request path appended to baseUrl
        assertThat(response.getStatus()).isEqualTo(200);
        verify(httpClient).send(requestCaptor.capture(), any());
        assertThat(requestCaptor.getValue().uri().toString())
                .isEqualTo("https://backend.example.com/todos");
    }

    // --- Backend auth header injection ---

    @Test
    void proxyGet_withAuthHeaderFromResolver_shouldInjectOnBackendRequest() throws Exception {
        // Given
        setupSuccessfulAuthorization();
        when(authResolver.resolve(any())).thenReturn(Optional.of(new BackendAuthResolver.AuthHeader("X-Api-Key", "secret-123")));
        setupSuccessfulHttpResponse();

        var requestCaptor = ArgumentCaptor.forClass(HttpRequest.class);

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(200);
        verify(httpClient).send(requestCaptor.capture(), any());
        assertThat(requestCaptor.getValue().headers().firstValue("X-Api-Key")).hasValue("secret-123");
    }

    @Test
    void proxyGet_withNoAuthHeaderFromResolver_shouldNotInjectAuthOnBackendRequest() throws Exception {
        // Given
        setupSuccessfulAuthorization();
        when(authResolver.resolve(any())).thenReturn(Optional.empty());
        setupSuccessfulHttpResponse();

        var requestCaptor = ArgumentCaptor.forClass(HttpRequest.class);

        // When
        Response response = controller.proxyGet(requestContext);

        // Then
        assertThat(response.getStatus()).isEqualTo(200);
        verify(httpClient).send(requestCaptor.capture(), any());
        assertThat(requestCaptor.getValue().headers().firstValue("Authorization")).isEmpty();
    }

    // --- Helper methods ---

    private void setupSuccessfulAuthorization() {
        when(requestContext.getHeaderString(HttpHeaders.AUTHORIZATION)).thenReturn(VALID_TOKEN);
        setupAuthorizationWithDataAddress(BASE_URL);
        when(uriInfo.getPath()).thenReturn("resource");
        when(requestContext.getUriInfo()).thenReturn(uriInfo);
        when(requestContext.getMethod()).thenReturn("GET");
        when(requestContext.getEntityStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
    }

    private void setupAuthorizationWithDataAddress(String baseUrl) {
        when(requestContext.getHeaderString(HttpHeaders.AUTHORIZATION)).thenReturn(VALID_TOKEN);

        var dataAddress = DataAddress.Builder.newInstance()
                .type("HttpData")
                .property(BASE_URL_PROPERTY, baseUrl)
                .build();
        when(authorizationService.authorize(eq(VALID_TOKEN), eq(Collections.emptyMap())))
                .thenReturn(Result.success(dataAddress));
    }

    private void setupAuthorizationWithDataAddressAndPath(String baseUrl, String path) {
        when(requestContext.getHeaderString(HttpHeaders.AUTHORIZATION)).thenReturn(VALID_TOKEN);
        var dataAddress = DataAddress.Builder.newInstance()
                .type("HttpData")
                .property(BASE_URL_PROPERTY, baseUrl)
                .property(PATH_PROPERTY, path)
                .build();
        when(authorizationService.authorize(eq(VALID_TOKEN), eq(Collections.emptyMap())))
                .thenReturn(Result.success(dataAddress));
    }

    private void setupSuccessfulHttpResponse() throws Exception {
        setupHttpResponseWithContentType(200, "success", MediaType.APPLICATION_JSON);
    }

    private void setupHttpResponseWithContentType(int statusCode, String body, String contentType) throws Exception {
        HttpResponse<InputStream> httpResponse = mock(HttpResponse.class);
        when(httpResponse.statusCode()).thenReturn(statusCode);
        when(httpResponse.body()).thenReturn(new ByteArrayInputStream(body.getBytes()));

        var headers = mock(java.net.http.HttpHeaders.class);
        when(headers.firstValue(HttpHeaders.CONTENT_TYPE))
                .thenReturn(contentType != null ? Optional.of(contentType) : Optional.empty());
        when(httpResponse.headers()).thenReturn(headers);

        doReturn(httpResponse).when(httpClient).send(any(), any());
    }
}
