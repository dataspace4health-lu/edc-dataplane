package com.nttdata.dataspace.dataplane.httppull;

import org.eclipse.edc.connector.dataplane.spi.Endpoint;
import org.eclipse.edc.connector.dataplane.spi.edr.EndpointDataReferenceService;
import org.eclipse.edc.connector.dataplane.spi.edr.EndpointDataReferenceServiceRegistry;
import org.eclipse.edc.connector.dataplane.spi.iam.DataPlaneAuthorizationService;
import org.eclipse.edc.connector.dataplane.spi.iam.PublicEndpointGeneratorService;
import org.eclipse.edc.runtime.metamodel.annotation.Configuration;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.runtime.metamodel.annotation.Setting;
import org.eclipse.edc.runtime.metamodel.annotation.Settings;
import org.eclipse.edc.aws.s3.AwsClientProvider;
import com.nttdata.dataspace.dataplane.s3.S3ObjectDownloadService;
import org.eclipse.edc.spi.security.Vault;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;
import org.eclipse.edc.web.spi.configuration.PortMapping;
import org.eclipse.edc.web.spi.configuration.PortMappingRegistry;

import java.net.http.HttpClient;

import static com.nttdata.dataspace.dataplane.httppull.HttpPullExtensionConstants.DEFAULT_PUBLIC_PATH;
import static com.nttdata.dataspace.dataplane.httppull.HttpPullExtensionConstants.DEFAULT_PUBLIC_PORT;
import static com.nttdata.dataspace.dataplane.httppull.HttpPullExtensionConstants.EXTENSION_NAME;
import static com.nttdata.dataspace.dataplane.httppull.HttpPullExtensionConstants.HTTP_DATA_TYPE;
import static com.nttdata.dataspace.dataplane.httppull.HttpPullExtensionConstants.MONITOR_PREFIX;
import static com.nttdata.dataspace.dataplane.httppull.HttpPullExtensionConstants.PROXY_PUBLIC_ENDPOINT_KEY;
import static com.nttdata.dataspace.dataplane.httppull.HttpPullExtensionConstants.S3_DATA_TYPE;
import static com.nttdata.dataspace.dataplane.httppull.HttpPullExtensionConstants.PUBLIC_API_CONTEXT;
import static com.nttdata.dataspace.dataplane.httppull.HttpPullExtensionConstants.PUBLIC_PATH_KEY;
import static com.nttdata.dataspace.dataplane.httppull.HttpPullExtensionConstants.PUBLIC_PORT_KEY;

public class HttpPullDataPlaneExtension implements ServiceExtension {

    @Configuration
    private PublicApiConfiguration apiConfiguration;

    @Setting(description = "Base URL of the public API endpoint without the trailing slash. This should point to the publicly accessible endpoint for data consumers.",
            key = PROXY_PUBLIC_ENDPOINT_KEY,
            required = true)
    private String proxyPublicEndpoint;

    @Inject
    private PortMappingRegistry portMappingRegistry;

    @Inject
    private PublicEndpointGeneratorService generatorService;

        @Inject
        private EndpointDataReferenceServiceRegistry endpointDataReferenceServiceRegistry;

    @Inject
    private WebService webService;

    @Inject
    private DataPlaneAuthorizationService authorizationService;

    @Inject
    private Vault vault;

        @Inject
        private AwsClientProvider awsClientProvider;

    @Override
    public String name() {
        return EXTENSION_NAME;
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        var monitor = context.getMonitor().withPrefix(MONITOR_PREFIX);

        if (proxyPublicEndpoint == null || proxyPublicEndpoint.isBlank()) {
            throw new IllegalStateException("The property '%s' is required but was not provided or is empty. Please configure the public endpoint URL."
                    .formatted(PROXY_PUBLIC_ENDPOINT_KEY));
        }

        var httpClient = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        var authResolver = new BackendAuthResolver(vault, monitor);
                var s3ObjectDownloadService = new S3ObjectDownloadService(awsClientProvider, vault, monitor);

        portMappingRegistry.register(new PortMapping(PUBLIC_API_CONTEXT, apiConfiguration.port(), apiConfiguration.path()));

        generatorService.addGeneratorFunction(HTTP_DATA_TYPE, dataAddress -> Endpoint.url(proxyPublicEndpoint));
                generatorService.addGeneratorFunction(S3_DATA_TYPE, dataAddress -> Endpoint.url(proxyPublicEndpoint));

                if (authorizationService instanceof EndpointDataReferenceService endpointDataReferenceService) {
                        endpointDataReferenceServiceRegistry.register(S3_DATA_TYPE, endpointDataReferenceService);
                } else {
                        throw new IllegalStateException("The injected DataPlaneAuthorizationService does not implement EndpointDataReferenceService.");
                }

                webService.registerResource(PUBLIC_API_CONTEXT, new HttpPullProxyController(authorizationService, authResolver, monitor, httpClient, s3ObjectDownloadService));

        monitor.info("HTTP Pull Data Plane Extension initialized on port %d with path %s"
                .formatted(apiConfiguration.port(), apiConfiguration.path()));
    }

    @Settings
    record PublicApiConfiguration(
            @Setting(key = PUBLIC_PORT_KEY,
                    description = "Port for " + PUBLIC_API_CONTEXT + " api context",
                    defaultValue = DEFAULT_PUBLIC_PORT + "")
            int port,

            @Setting(key = PUBLIC_PATH_KEY,
                    description = "Path for " + PUBLIC_API_CONTEXT + " api context",
                    defaultValue = DEFAULT_PUBLIC_PATH)
            String path
    ) {
    }
}
