package com.nttdata.dataspace.dataplane.httppull;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.edc.connector.dataplane.spi.iam.DataPlaneAuthorizationService;
import org.eclipse.edc.spi.constants.CoreConstants;
import org.eclipse.edc.spi.monitor.Monitor;
import com.nttdata.dataspace.dataplane.s3.S3ObjectDownloadService;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Collections;

@Path("{any:.*}")
@Consumes(MediaType.WILDCARD)
@Produces(MediaType.WILDCARD)
public class HttpPullProxyController {

    private final DataPlaneAuthorizationService authorizationService;
    private final BackendAuthResolver authResolver;
    private final Monitor monitor;
    private final HttpClient httpClient;
    private final S3ObjectDownloadService s3ObjectDownloadService;

    public HttpPullProxyController(DataPlaneAuthorizationService authorizationService,
                                   BackendAuthResolver authResolver,
                                   Monitor monitor,
                                   HttpClient httpClient,
                                   S3ObjectDownloadService s3ObjectDownloadService) {
        this.authorizationService = authorizationService;
        this.authResolver = authResolver;
        this.monitor = monitor;
        this.httpClient = httpClient;
        this.s3ObjectDownloadService = s3ObjectDownloadService;
    }

    /**
     * Proxies HTTP GET requests to the backend data source after authorization.
     *
     * @param requestContext the incoming request context containing headers and path info
     * @return the proxied response from the backend or an error response
     */
    @GET
    public Response proxyGet(@Context ContainerRequestContext requestContext) {
        var token = requestContext.getHeaderString(HttpHeaders.AUTHORIZATION);
        if (token == null) {
            monitor.warning("HTTP Pull request rejected: missing Authorization header");
            return Response.status(Response.Status.UNAUTHORIZED)
                    .entity("{\"error\": \"Authorization header is required\"}")
                    .type(MediaType.APPLICATION_JSON)
                    .build();
        }

        var authorization = authorizationService.authorize(token, Collections.emptyMap());
        if (authorization.failed()) {
            monitor.warning("HTTP Pull request rejected: authorization failed - %s".formatted(authorization.getFailureDetail()));
            return Response.status(Response.Status.FORBIDDEN)
                    .entity("{\"error\": \"Authorization failed\"}")
                    .type(MediaType.APPLICATION_JSON)
                    .build();
        }

        var sourceDataAddress = authorization.getContent();
        monitor.debug("HTTP Pull: resolving source data address type=%s".formatted(sourceDataAddress.getType()));
        var rawRequestPath = requestContext.getUriInfo() != null ? requestContext.getUriInfo().getPath() : null;
        var sanitizedRequestPath = sanitizePath(rawRequestPath);

        if (HttpPullExtensionConstants.S3_DATA_TYPE.equals(sourceDataAddress.getType())) {
            if (!sanitizedRequestPath.isEmpty()) {
                monitor.warning("S3 pull request rejected: path suffixes are not supported for single-object downloads");
                return Response.status(Response.Status.BAD_REQUEST)
                        .entity("{\"error\": \"S3 pull download does not support additional path segments\"}")
                        .type(MediaType.APPLICATION_JSON)
                        .build();
            }

            return s3ObjectDownloadService.download(sourceDataAddress);
        }

        var baseUrl = sourceDataAddress.getStringProperty(CoreConstants.EDC_NAMESPACE + "baseUrl");

        if (baseUrl == null || baseUrl.isBlank()) {
            monitor.warning("HTTP Pull request rejected: baseUrl is not configured");
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity("{\"error\": \"Backend service not configured\"}")
                    .type(MediaType.APPLICATION_JSON)
                    .build();
        }

        var dataAddressPath = sourceDataAddress.getStringProperty(CoreConstants.EDC_NAMESPACE + "path");
        var combinedPath = buildCombinedPath(dataAddressPath, sanitizedRequestPath);
        var targetUrl = buildTargetUrl(baseUrl, combinedPath);

        if (!isValidTargetUrl(baseUrl, targetUrl)) {
            monitor.warning("HTTP Pull request rejected: invalid target URL - potential security threat");
            return Response.status(Response.Status.FORBIDDEN)
                    .entity("{\"error\": \"Invalid request path\"}")
                    .type(MediaType.APPLICATION_JSON)
                    .build();
        }

        var authHeader = authResolver.resolve(sourceDataAddress).orElse(null);
        return executeRequest(targetUrl, requestContext, authHeader);
    }

    private String buildCombinedPath(String dataAddressPath, String sanitizedRequestPath) {
        if (dataAddressPath == null || dataAddressPath.isBlank()) {
            return sanitizedRequestPath;
        }
        // Strip leading and trailing slashes without regex to avoid ReDoS
        var normalized = dataAddressPath;
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return sanitizedRequestPath.isEmpty() ? normalized : normalized + "/" + sanitizedRequestPath;
    }

    private String buildTargetUrl(String baseUrl, String combinedPath) {
        if (combinedPath == null || combinedPath.isEmpty()) {
            return baseUrl;
        }
        return baseUrl.endsWith("/") ? baseUrl + combinedPath : baseUrl + "/" + combinedPath;
    }

    private Response executeRequest(String targetUrl, ContainerRequestContext requestContext, BackendAuthResolver.AuthHeader authHeader) {
        try {
            monitor.debug("HTTP Pull: proxying request to %s".formatted(targetUrl));

            var reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(targetUrl))
                    .method(requestContext.getMethod(), HttpRequest.BodyPublishers.ofInputStream(requestContext::getEntityStream));

            if (authHeader != null) {
                reqBuilder.header(authHeader.name(), authHeader.value());
                monitor.debug("HTTP Pull: injecting backend auth header '%s'".formatted(authHeader.name()));
            }

            var request = reqBuilder.build();
            var response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            return Response.status(response.statusCode())
                    .header(HttpHeaders.CONTENT_TYPE,
                            response.headers().firstValue(HttpHeaders.CONTENT_TYPE).orElse(MediaType.APPLICATION_OCTET_STREAM))
                    .entity(response.body())
                    .build();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            monitor.severe("HTTP Pull proxy request interrupted: %s".formatted(e.getMessage()), e);
            return Response.status(Response.Status.BAD_GATEWAY)
                    .entity("{\"error\": \"Failed to contact backend service\"}")
                    .type(MediaType.APPLICATION_JSON)
                    .build();
        } catch (IOException e) {
            monitor.severe("HTTP Pull proxy request failed: %s".formatted(e.getMessage()), e);
            return Response.status(Response.Status.BAD_GATEWAY)
                    .entity("{\"error\": \"Failed to contact backend service\"}")
                    .type(MediaType.APPLICATION_JSON)
                    .build();
        }
    }

    /**
     * Sanitizes the request path to prevent path traversal attacks.
     * Removes leading slashes and rejects paths containing traversal sequences.
     *
     * @param path the raw request path
     * @return sanitized path
     */
    private String sanitizePath(String path) {
        if (path == null || path.isEmpty()) {
            return "";
        }

        // Normalize path by removing leading slashes
        var normalized = path.replaceFirst("^/+", "");

        // Reject path traversal attempts
        if (normalized.contains("..") || normalized.contains("%2e") || normalized.contains("%2E")) {
            throw new SecurityException("Path traversal attempt detected");
        }

        // Reject paths with double slashes (could be used to bypass validation)
        if (normalized.contains("//")) {
            throw new SecurityException("Invalid path format detected");
        }

        return normalized;
    }

    /**
     * Validates that the target URL is within the scope of the base URL.
     * Prevents SSRF attacks by ensuring the constructed URL doesn't escape the intended backend.
     *
     * @param baseUrl the authorized base URL
     * @param targetUrl the constructed target URL
     * @return true if the target URL is valid and safe
     */
    private boolean isValidTargetUrl(String baseUrl, String targetUrl) {
        try {
            var base = new URI(baseUrl).normalize();
            var target = new URI(targetUrl).normalize();

            // Ensure scheme matches (prevent protocol switching)
            if (!base.getScheme().equals(target.getScheme())) {
                monitor.warning("URL validation failed: scheme mismatch (base: %s, target: %s)"
                        .formatted(base.getScheme(), target.getScheme()));
                return false;
            }

            // Ensure host matches (prevent host switching)
            if (!base.getHost().equals(target.getHost())) {
                monitor.warning("URL validation failed: host mismatch (base: %s, target: %s)"
                        .formatted(base.getHost(), target.getHost()));
                return false;
            }

            // Ensure port matches (prevent port switching)
            if (base.getPort() != target.getPort()) {
                monitor.warning("URL validation failed: port mismatch (base: %d, target: %d)"
                        .formatted(base.getPort(), target.getPort()));
                return false;
            }

            // Ensure target path starts with base path (prevent path escape)
            var basePath = base.getPath() != null ? base.getPath() : "/";
            var targetPath = target.getPath() != null ? target.getPath() : "/";
            
            if (!targetPath.startsWith(basePath)) {
                monitor.warning("URL validation failed: target path does not start with base path");
                return false;
            }

            return true;

        } catch (URISyntaxException e) {
            monitor.warning("URL validation failed: invalid URI syntax - %s".formatted(e.getMessage()));
            return false;
        } catch (Exception e) {
            monitor.warning("URL validation failed: %s".formatted(e.getMessage()));
            return false;
        }
    }
}
