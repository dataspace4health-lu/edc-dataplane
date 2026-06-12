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

import org.eclipse.edc.aws.s3.AwsClientProvider;
import org.eclipse.edc.connector.dataplane.spi.Endpoint;
import org.eclipse.edc.connector.dataplane.spi.edr.EndpointDataReferenceService;
import org.eclipse.edc.connector.dataplane.spi.edr.EndpointDataReferenceServiceRegistry;
import org.eclipse.edc.connector.dataplane.spi.iam.DataPlaneAuthorizationService;
import org.eclipse.edc.connector.dataplane.spi.iam.PublicEndpointGeneratorService;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.security.Vault;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.spi.types.domain.DataAddress;
import org.eclipse.edc.web.spi.WebService;
import org.eclipse.edc.web.spi.configuration.PortMapping;
import org.eclipse.edc.web.spi.configuration.PortMappingRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.lang.reflect.Field;
import java.net.http.HttpClient;
import java.util.function.Function;

import static com.nttdata.dataspace.dataplane.httppull.HttpPullExtensionConstants.DEFAULT_PUBLIC_PATH;
import static com.nttdata.dataspace.dataplane.httppull.HttpPullExtensionConstants.DEFAULT_PUBLIC_PORT;
import static com.nttdata.dataspace.dataplane.httppull.HttpPullExtensionConstants.EXTENSION_NAME;
import static com.nttdata.dataspace.dataplane.httppull.HttpPullExtensionConstants.HTTP_DATA_TYPE;
import static com.nttdata.dataspace.dataplane.httppull.HttpPullExtensionConstants.PUBLIC_API_CONTEXT;
import static com.nttdata.dataspace.dataplane.httppull.HttpPullExtensionConstants.S3_DATA_TYPE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class HttpPullDataPlaneExtensionTest {

    private static final String TEST_PUBLIC_ENDPOINT = "https://dataplane.example.com/public";

    @Mock
    private ServiceExtensionContext context;

    @Mock
    private Monitor monitor;

    @Mock
    private PortMappingRegistry portMappingRegistry;

    @Mock
    private PublicEndpointGeneratorService generatorService;

    @Mock
    private EndpointDataReferenceServiceRegistry endpointDataReferenceServiceRegistry;

    @Mock
    private WebService webService;

    @Mock
    private Vault vault;

    @Mock
    private AwsClientProvider awsClientProvider;

    private DataPlaneAuthorizationService authorizationService;

    private HttpPullDataPlaneExtension extension;

    @BeforeEach
    void setUp() throws Exception {
        extension = new HttpPullDataPlaneExtension();
        authorizationService = mock(DataPlaneAuthorizationService.class, withSettings().extraInterfaces(EndpointDataReferenceService.class));

        // Inject mocked dependencies using reflection
        injectField("portMappingRegistry", portMappingRegistry);
        injectField("generatorService", generatorService);
        injectField("endpointDataReferenceServiceRegistry", endpointDataReferenceServiceRegistry);
        injectField("webService", webService);
        injectField("authorizationService", authorizationService);
        injectField("vault", vault);
        injectField("awsClientProvider", awsClientProvider);

        // Configure monitor mock
        when(context.getMonitor()).thenReturn(monitor);
        when(monitor.withPrefix(anyString())).thenReturn(monitor);
    }

    @Test
    void testName() {
        assertThat(extension.name()).isEqualTo(EXTENSION_NAME);
    }

    @Test
    void testInitializeWithValidConfiguration() throws Exception {
        // Given
        injectField("proxyPublicEndpoint", TEST_PUBLIC_ENDPOINT);
        injectConfiguration(DEFAULT_PUBLIC_PORT, DEFAULT_PUBLIC_PATH);

        // When
        extension.initialize(context);

        // Then
        verify(portMappingRegistry).register(any(PortMapping.class));
        verify(generatorService).addGeneratorFunction(eq(HTTP_DATA_TYPE), any());
        verify(generatorService).addGeneratorFunction(eq(S3_DATA_TYPE), any());
        verify(endpointDataReferenceServiceRegistry).register(eq(S3_DATA_TYPE), eq((EndpointDataReferenceService) authorizationService));
        verify(webService).registerResource(eq(PUBLIC_API_CONTEXT), any(HttpPullProxyController.class));
        verify(monitor).info(anyString());
    }

    @Test
    void testInitializeRegistersCorrectPortMapping() throws Exception {
        // Given
        injectField("proxyPublicEndpoint", TEST_PUBLIC_ENDPOINT);
        injectConfiguration(8085, "/custom/path");

        var portMappingCaptor = ArgumentCaptor.forClass(PortMapping.class);

        // When
        extension.initialize(context);

        // Then
        verify(portMappingRegistry).register(portMappingCaptor.capture());
        var portMapping = portMappingCaptor.getValue();
        assertThat(portMapping.name()).isEqualTo(PUBLIC_API_CONTEXT);
        assertThat(portMapping.port()).isEqualTo(8085);
        assertThat(portMapping.path()).isEqualTo("/custom/path");
    }

    @Test
    void testInitializeRegistersGeneratorFunction() throws Exception {
        // Given
        injectField("proxyPublicEndpoint", TEST_PUBLIC_ENDPOINT);
        injectConfiguration(DEFAULT_PUBLIC_PORT, DEFAULT_PUBLIC_PATH);

        var generatorCaptor = ArgumentCaptor.forClass(Function.class);

        // When
        extension.initialize(context);

        // Then
        verify(generatorService).addGeneratorFunction(eq(HTTP_DATA_TYPE), generatorCaptor.capture());

        // Verify the generator function returns the correct endpoint
        @SuppressWarnings("unchecked")
        Function<DataAddress, Endpoint> generatorFunction = generatorCaptor.getValue();
        var endpoint = generatorFunction.apply(mock(DataAddress.class));
        assertThat(endpoint.endpoint()).isEqualTo(TEST_PUBLIC_ENDPOINT);
    }

    @Test
    void testInitializeRegistersS3GeneratorFunction() throws Exception {
        // Given
        injectField("proxyPublicEndpoint", TEST_PUBLIC_ENDPOINT);
        injectConfiguration(DEFAULT_PUBLIC_PORT, DEFAULT_PUBLIC_PATH);

        var generatorCaptor = ArgumentCaptor.forClass(Function.class);

        // When
        extension.initialize(context);

        // Then
        verify(generatorService).addGeneratorFunction(eq(S3_DATA_TYPE), generatorCaptor.capture());

        @SuppressWarnings("unchecked")
        Function<DataAddress, Endpoint> generatorFunction = generatorCaptor.getValue();
        var endpoint = generatorFunction.apply(mock(DataAddress.class));
        assertThat(endpoint.endpoint()).isEqualTo(TEST_PUBLIC_ENDPOINT);
    }

    @Test
    void testInitializeCreatesRedirectFollowingHttpClient() throws Exception {
        // Given
        injectField("proxyPublicEndpoint", TEST_PUBLIC_ENDPOINT);
        injectConfiguration(DEFAULT_PUBLIC_PORT, DEFAULT_PUBLIC_PATH);

        var controllerCaptor = ArgumentCaptor.forClass(HttpPullProxyController.class);

        // When
        extension.initialize(context);

        // Then
        verify(webService).registerResource(eq(PUBLIC_API_CONTEXT), controllerCaptor.capture());
        var controller = controllerCaptor.getValue();
        Field httpClientField = HttpPullProxyController.class.getDeclaredField("httpClient");
        httpClientField.setAccessible(true);
        var httpClient = (HttpClient) httpClientField.get(controller);
        assertThat(httpClient.followRedirects()).isEqualTo(HttpClient.Redirect.NORMAL);
    }

    @Test
    void testInitializeWithNullEndpointShouldThrowException() throws Exception {
        // Given
        injectField("proxyPublicEndpoint", null);
        injectConfiguration(DEFAULT_PUBLIC_PORT, DEFAULT_PUBLIC_PATH);

        // When & Then
        assertThatThrownBy(() -> extension.initialize(context))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("is required but was not provided");
    }

    @Test
    void testInitializeWithBlankEndpointShouldThrowException() throws Exception {
        // Given
        injectField("proxyPublicEndpoint", "   ");
        injectConfiguration(DEFAULT_PUBLIC_PORT, DEFAULT_PUBLIC_PATH);

        // When & Then
        assertThatThrownBy(() -> extension.initialize(context))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("is required but was not provided or is empty");
    }

    @Test
    void testInitializeWithEmptyEndpointShouldThrowException() throws Exception {
        // Given
        injectField("proxyPublicEndpoint", "");
        injectConfiguration(DEFAULT_PUBLIC_PORT, DEFAULT_PUBLIC_PATH);

        // When & Then
        assertThatThrownBy(() -> extension.initialize(context))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("is required but was not provided or is empty");
    }

    @Test
    void testInitializeRegistersWebServiceResource() throws Exception {
        // Given
        injectField("proxyPublicEndpoint", TEST_PUBLIC_ENDPOINT);
        injectConfiguration(DEFAULT_PUBLIC_PORT, DEFAULT_PUBLIC_PATH);

        var controllerCaptor = ArgumentCaptor.forClass(HttpPullProxyController.class);

        // When
        extension.initialize(context);

        // Then
        verify(webService).registerResource(eq(PUBLIC_API_CONTEXT), controllerCaptor.capture());
        assertThat(controllerCaptor.getValue()).isNotNull();
    }

    @Test
    void testInitializeWithNonEndpointDataReferenceServiceThrowsException() throws Exception {
        // Given – authorizationService does NOT implement EndpointDataReferenceService
        injectField("proxyPublicEndpoint", TEST_PUBLIC_ENDPOINT);
        injectConfiguration(DEFAULT_PUBLIC_PORT, DEFAULT_PUBLIC_PATH);
        // Replace with a plain mock that only implements DataPlaneAuthorizationService
        injectField("authorizationService", mock(DataPlaneAuthorizationService.class));

        // When & Then
        assertThatThrownBy(() -> extension.initialize(context))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("EndpointDataReferenceService");
    }

    @Test
    void testInitializeLogsStartupInfo() throws Exception {
        // Given
        injectField("proxyPublicEndpoint", TEST_PUBLIC_ENDPOINT);
        injectConfiguration(8185, "/api/public");

        var messageCaptor = ArgumentCaptor.forClass(String.class);

        // When
        extension.initialize(context);

        // Then
        verify(monitor).info(messageCaptor.capture());
        assertThat(messageCaptor.getValue())
                .contains("8185")
                .contains("/api/public");
    }

    // Helper methods

    private void injectField(String fieldName, Object value) throws Exception {
        Field field = HttpPullDataPlaneExtension.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(extension, value);
    }

    private void injectConfiguration(int port, String path) throws Exception {
        // Create configuration record
        var configClass = Class.forName("com.nttdata.dataspace.dataplane.httppull.HttpPullDataPlaneExtension$PublicApiConfiguration");
        var constructor = configClass.getDeclaredConstructor(int.class, String.class);
        constructor.setAccessible(true);
        var config = constructor.newInstance(port, path);

        injectField("apiConfiguration", config);
    }
}
