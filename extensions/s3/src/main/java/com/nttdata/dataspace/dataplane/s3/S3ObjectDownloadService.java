package com.nttdata.dataspace.dataplane.s3;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.edc.aws.s3.AwsClientProvider;
import org.eclipse.edc.aws.s3.AwsSecretToken;
import org.eclipse.edc.aws.s3.AwsTemporarySecretToken;
import org.eclipse.edc.aws.s3.S3ClientRequest;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.security.Vault;
import org.eclipse.edc.spi.types.domain.DataAddress;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.io.IOException;

import static org.eclipse.edc.aws.s3.spi.S3BucketSchema.ACCESS_KEY_ID;
import static org.eclipse.edc.aws.s3.spi.S3BucketSchema.BUCKET_NAME;
import static org.eclipse.edc.aws.s3.spi.S3BucketSchema.ENDPOINT_OVERRIDE;
import static org.eclipse.edc.aws.s3.spi.S3BucketSchema.FOLDER_NAME;
import static org.eclipse.edc.aws.s3.spi.S3BucketSchema.OBJECT_NAME;
import static org.eclipse.edc.aws.s3.spi.S3BucketSchema.OBJECT_PREFIX;
import static org.eclipse.edc.aws.s3.spi.S3BucketSchema.REGION;
import static org.eclipse.edc.aws.s3.spi.S3BucketSchema.SECRET_ACCESS_KEY;

public class S3ObjectDownloadService {

    private final AwsClientProvider awsClientProvider;
    private final Vault vault;
    private final Monitor monitor;
    private final ObjectMapper objectMapper;

    public S3ObjectDownloadService(AwsClientProvider awsClientProvider, Vault vault, Monitor monitor) {
        this.awsClientProvider = awsClientProvider;
        this.vault = vault;
        this.monitor = monitor;
        this.objectMapper = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    public Response download(DataAddress address) {
        var validationFailure = validateSingleObjectDownload(address);
        if (validationFailure != null) {
            return jsonResponse(Response.Status.BAD_REQUEST, validationFailure);
        }

        try {
            var clientRequest = createS3ClientRequest(address);
            var client = awsClientProvider.s3Client(clientRequest);
            var objectRequest = GetObjectRequest.builder()
                    .bucket(address.getStringProperty(BUCKET_NAME))
                    .key(address.getStringProperty(OBJECT_NAME))
                    .build();
            var objectStream = client.getObject(objectRequest);
            var objectResponse = objectStream.response();

            var responseBuilder = Response.ok(objectStream)
                    .header(HttpHeaders.CONTENT_TYPE, valueOrDefault(objectResponse.contentType(), MediaType.APPLICATION_OCTET_STREAM))
                    .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition(objectResponse.contentDisposition(), address.getStringProperty(OBJECT_NAME)));

            if (objectResponse.contentLength() != null) {
                responseBuilder.header("Content-Length", objectResponse.contentLength());
            }

            return responseBuilder.build();
        } catch (NoSuchKeyException e) {
            monitor.warning("S3 download failed: object '%s' not found in bucket '%s'".formatted(address.getStringProperty(OBJECT_NAME), address.getStringProperty(BUCKET_NAME)));
            return jsonResponse(Response.Status.NOT_FOUND, "S3 object not found");
        } catch (S3Exception e) {
            var status = e.statusCode() >= 400 && e.statusCode() < 600 ? e.statusCode() : Response.Status.BAD_GATEWAY.getStatusCode();
            monitor.warning("S3 download failed with status %d: %s".formatted(status, e.awsErrorDetails() != null ? e.awsErrorDetails().errorMessage() : e.getMessage()));
            return jsonResponse(status, status == Response.Status.NOT_FOUND.getStatusCode() ? "S3 object not found" : "Failed to download S3 object");
        } catch (Exception e) {
            monitor.severe("S3 download failed: %s".formatted(e.getMessage()), e);
            return jsonResponse(Response.Status.BAD_GATEWAY, "Failed to download S3 object");
        }
    }

    private String validateSingleObjectDownload(DataAddress address) {
        var bucketName = address.getStringProperty(BUCKET_NAME);
        if (isBlank(bucketName)) {
            return "S3 pull download requires 'bucketName'.";
        }

        var region = address.getStringProperty(REGION);
        if (isBlank(region)) {
            return "S3 pull download requires 'region'.";
        }

        if (!isBlank(address.getStringProperty(FOLDER_NAME)) || !isBlank(address.getStringProperty(OBJECT_PREFIX))) {
            return "S3 pull download supports only single-object assets addressed by 'objectName'.";
        }

        if (isBlank(address.getStringProperty(OBJECT_NAME))) {
            return "S3 pull download requires 'objectName'.";
        }

        return null;
    }

    private S3ClientRequest createS3ClientRequest(DataAddress address) {
        var endpointOverride = address.getStringProperty(ENDPOINT_OVERRIDE);
        var region = address.getStringProperty(REGION);
        var keyName = address.getKeyName();
        if (!isBlank(keyName)) {
            var secret = vault.resolveSecret(keyName);
            if (!isBlank(secret)) {
                try {
                    var tree = objectMapper.readTree(secret);
                    if (tree.has("sessionToken")) {
                        return S3ClientRequest.from(region, endpointOverride, objectMapper.treeToValue(tree, AwsTemporarySecretToken.class));
                    }
                    return S3ClientRequest.from(region, endpointOverride, objectMapper.treeToValue(tree, AwsSecretToken.class));
                } catch (IOException e) {
                    throw new IllegalStateException("Failed to deserialize AWS secret token", e);
                }
            }
        }

        var accessKeyId = address.getStringProperty(ACCESS_KEY_ID);
        var secretAccessKey = address.getStringProperty(SECRET_ACCESS_KEY);
        if (!isBlank(accessKeyId) && !isBlank(secretAccessKey)) {
            return S3ClientRequest.from(region, endpointOverride, new AwsSecretToken(accessKeyId, secretAccessKey));
        }

        return S3ClientRequest.from(region, endpointOverride);
    }

    private Response jsonResponse(Response.Status status, String message) {
        return jsonResponse(status.getStatusCode(), message);
    }

    private Response jsonResponse(int status, String message) {
        return Response.status(status)
                .entity("{\"error\": \"%s\"}".formatted(message))
                .type(MediaType.APPLICATION_JSON)
                .build();
    }

    private String contentDisposition(String contentDisposition, String objectName) {
        if (!isBlank(contentDisposition)) {
            return contentDisposition;
        }

        var lastSeparator = objectName.lastIndexOf('/');
        var filename = lastSeparator >= 0 ? objectName.substring(lastSeparator + 1) : objectName;
        return "attachment; filename=\"%s\"".formatted(filename);
    }

    private String valueOrDefault(String value, String defaultValue) {
        return isBlank(value) ? defaultValue : value;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
