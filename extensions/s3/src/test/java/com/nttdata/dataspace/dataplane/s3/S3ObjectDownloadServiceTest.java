package com.nttdata.dataspace.dataplane.s3;

import org.eclipse.edc.aws.s3.AwsClientProvider;
import org.eclipse.edc.aws.s3.AwsSecretToken;
import org.eclipse.edc.aws.s3.AwsTemporarySecretToken;
import org.eclipse.edc.aws.s3.S3ClientRequest;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.security.Vault;
import org.eclipse.edc.spi.types.domain.DataAddress;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class S3ObjectDownloadServiceTest {

    @Mock private AwsClientProvider awsClientProvider;
    @Mock private Vault vault;
    @Mock private Monitor monitor;
    @Mock private S3Client s3Client;

    private S3ObjectDownloadService service;

    @BeforeEach
    void setUp() {
        service = new S3ObjectDownloadService(awsClientProvider, vault, monitor);
    }

    // --- Happy-path / response-building ---

    @Test
    void download_withSingleObjectAddress_returnsStreamResponse() {
        var address = DataAddress.Builder.newInstance()
                .type("AmazonS3").property("bucketName", "bucket")
                .property("region", "us-east-1").property("objectName", "folder/file.txt").build();
        var objectStream = mock(ResponseInputStream.class);
        when(objectStream.response()).thenReturn(GetObjectResponse.builder()
                .contentType("text/plain").contentLength(4L).build());
        when(awsClientProvider.s3Client(any())).thenReturn(s3Client);
        when(s3Client.getObject(isA(GetObjectRequest.class))).thenReturn(objectStream);

        var response = service.download(address);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeaderString("Content-Type")).isEqualTo("text/plain");
        assertThat(response.getHeaderString("Content-Length")).isEqualTo("4");
        assertThat(response.getHeaderString("Content-Disposition")).contains("file.txt");
        assertThat(response.getEntity()).isSameAs(objectStream);
    }

    @Test
    void download_withObjectNameWithoutSlash_usesObjectNameAsFilename() {
        var address = DataAddress.Builder.newInstance()
                .type("AmazonS3").property("bucketName", "bucket")
                .property("region", "us-east-1").property("objectName", "file.txt").build();
        var objectStream = mock(ResponseInputStream.class);
        when(objectStream.response()).thenReturn(GetObjectResponse.builder().build());
        when(awsClientProvider.s3Client(any())).thenReturn(s3Client);
        when(s3Client.getObject(isA(GetObjectRequest.class))).thenReturn(objectStream);

        var response = service.download(address);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeaderString("Content-Disposition")).isEqualTo("attachment; filename=\"file.txt\"");
    }

    @Test
    void download_withNullContentLength_omitsContentLengthHeader() {
        var address = DataAddress.Builder.newInstance()
                .type("AmazonS3").property("bucketName", "bucket")
                .property("region", "us-east-1").property("objectName", "file.txt").build();
        var objectStream = mock(ResponseInputStream.class);
        when(objectStream.response()).thenReturn(GetObjectResponse.builder().build());
        when(awsClientProvider.s3Client(any())).thenReturn(s3Client);
        when(s3Client.getObject(isA(GetObjectRequest.class))).thenReturn(objectStream);

        var response = service.download(address);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeaderString("Content-Length")).isNull();
    }

    @Test
    void download_withContentDispositionInS3Response_usesProvidedDisposition() {
        var address = DataAddress.Builder.newInstance()
                .type("AmazonS3").property("bucketName", "bucket")
                .property("region", "us-east-1").property("objectName", "folder/file.txt").build();
        var objectStream = mock(ResponseInputStream.class);
        when(objectStream.response()).thenReturn(GetObjectResponse.builder()
                .contentDisposition("attachment; filename=\"custom-name.txt\"").build());
        when(awsClientProvider.s3Client(any())).thenReturn(s3Client);
        when(s3Client.getObject(isA(GetObjectRequest.class))).thenReturn(objectStream);

        var response = service.download(address);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeaderString("Content-Disposition"))
                .isEqualTo("attachment; filename=\"custom-name.txt\"");
    }

    @Test
    void download_withNullContentType_defaultsToOctetStream() {
        var address = DataAddress.Builder.newInstance()
                .type("AmazonS3").property("bucketName", "bucket")
                .property("region", "us-east-1").property("objectName", "file.bin").build();
        var objectStream = mock(ResponseInputStream.class);
        when(objectStream.response()).thenReturn(GetObjectResponse.builder().build());
        when(awsClientProvider.s3Client(any())).thenReturn(s3Client);
        when(s3Client.getObject(isA(GetObjectRequest.class))).thenReturn(objectStream);

        var response = service.download(address);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeaderString("Content-Type")).isEqualTo("application/octet-stream");
    }

    // --- Validation ---

    @Test
    void download_withMissingBucketName_returns400() {
        var address = DataAddress.Builder.newInstance()
                .type("AmazonS3").property("region", "us-east-1").property("objectName", "file.txt").build();
        var response = service.download(address);
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getEntity().toString()).contains("bucketName");
    }

    @Test
    void download_withMissingRegion_returns400() {
        var address = DataAddress.Builder.newInstance()
                .type("AmazonS3").property("bucketName", "bucket").property("objectName", "file.txt").build();
        var response = service.download(address);
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getEntity().toString()).contains("region");
    }

    @Test
    void download_withFolderName_returns400() {
        var address = DataAddress.Builder.newInstance()
                .type("AmazonS3").property("bucketName", "bucket")
                .property("region", "us-east-1").property("folderName", "my-folder/").build();
        var response = service.download(address);
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getEntity().toString()).contains("single-object assets");
    }

    @Test
    void download_withMultipleObjectSelection_returns400() {
        var address = DataAddress.Builder.newInstance()
                .type("AmazonS3").property("bucketName", "bucket")
                .property("region", "us-east-1").property("objectPrefix", "folder/").build();
        var response = service.download(address);
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getEntity().toString()).contains("single-object assets");
    }

    @Test
    void download_withMissingObjectName_returns400() {
        var address = DataAddress.Builder.newInstance()
                .type("AmazonS3").property("bucketName", "bucket").property("region", "us-east-1").build();
        var response = service.download(address);
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getEntity().toString()).contains("objectName");
    }

    // --- S3 exception handling ---

    @Test
    void download_whenObjectNotFound_returns404() {
        when(awsClientProvider.s3Client(any())).thenReturn(s3Client);
        when(s3Client.getObject(isA(GetObjectRequest.class))).thenThrow(mock(NoSuchKeyException.class));

        var response = service.download(singleObjectAddress("folder/file.txt"));

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(response.getEntity().toString()).contains("not found");
        verify(monitor).warning(any(String.class));
    }

    @Test
    void download_whenS3ExceptionWithHttpStatus_returnsCorrespondingStatus() {
        when(awsClientProvider.s3Client(any())).thenReturn(s3Client);
        var details = mock(AwsErrorDetails.class);
        when(details.errorMessage()).thenReturn("Access denied");
        var ex = mock(S3Exception.class);
        when(ex.statusCode()).thenReturn(403);
        when(ex.awsErrorDetails()).thenReturn(details);
        when(s3Client.getObject(isA(GetObjectRequest.class))).thenThrow(ex);

        var response = service.download(singleObjectAddress("file.txt"));

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getEntity().toString()).contains("Failed to download S3 object");
        verify(monitor).warning(any(String.class));
    }

    @Test
    void download_whenS3ExceptionWith404Status_returnsNotFoundMessage() {
        when(awsClientProvider.s3Client(any())).thenReturn(s3Client);
        var details = mock(AwsErrorDetails.class);
        when(details.errorMessage()).thenReturn("Key not found");
        var ex = mock(S3Exception.class);
        when(ex.statusCode()).thenReturn(404);
        when(ex.awsErrorDetails()).thenReturn(details);
        when(s3Client.getObject(isA(GetObjectRequest.class))).thenThrow(ex);

        var response = service.download(singleObjectAddress("file.txt"));

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(response.getEntity().toString()).contains("S3 object not found");
    }

    @Test
    void download_whenS3ExceptionWithStatusOutOfRange_returns502() {
        when(awsClientProvider.s3Client(any())).thenReturn(s3Client);
        var ex = mock(S3Exception.class);
        when(ex.statusCode()).thenReturn(200);
        when(ex.awsErrorDetails()).thenReturn(null);
        when(ex.getMessage()).thenReturn("Unexpected");
        when(s3Client.getObject(isA(GetObjectRequest.class))).thenThrow(ex);

        var response = service.download(singleObjectAddress("file.txt"));

        assertThat(response.getStatus()).isEqualTo(502);
        assertThat(response.getEntity().toString()).contains("Failed to download S3 object");
    }

    @Test
    void download_whenS3ExceptionWithNullErrorDetails_usesGetMessage() {
        when(awsClientProvider.s3Client(any())).thenReturn(s3Client);
        var ex = mock(S3Exception.class);
        when(ex.statusCode()).thenReturn(500);
        when(ex.awsErrorDetails()).thenReturn(null);
        when(ex.getMessage()).thenReturn("Internal S3 error");
        when(s3Client.getObject(isA(GetObjectRequest.class))).thenThrow(ex);

        var response = service.download(singleObjectAddress("file.txt"));

        assertThat(response.getStatus()).isEqualTo(500);
        verify(monitor).warning(any(String.class));
    }

    @Test
    void download_whenGenericException_returns502() {
        when(awsClientProvider.s3Client(any())).thenReturn(s3Client);
        when(s3Client.getObject(isA(GetObjectRequest.class))).thenThrow(new RuntimeException("Unexpected"));

        var response = service.download(singleObjectAddress("file.txt"));

        assertThat(response.getStatus()).isEqualTo(502);
        verify(monitor).severe(any(String.class), any(Exception.class));
    }

    // --- Credential resolution ---

    @Test
    void download_withVaultBackedTemporaryCredentials_deserializesSecretToken() {
        var address = DataAddress.Builder.newInstance()
                .type("AmazonS3").property("bucketName", "bucket")
                .property("region", "us-east-1").property("objectName", "folder/file.txt")
                .keyName("aws-cred").build();
        when(vault.resolveSecret("aws-cred")).thenReturn(
                "{\"edctype\":\"dataspaceconnector:secrettoken\",\"accessKeyId\":\"AKIA\","
                + "\"secretAccessKey\":\"SECRET\",\"sessionToken\":\"TOKEN\",\"expiration\":123456789}");
        when(awsClientProvider.s3Client(any())).thenReturn(s3Client);
        var objectStream = mock(ResponseInputStream.class);
        when(objectStream.response()).thenReturn(GetObjectResponse.builder().build());
        when(s3Client.getObject(isA(GetObjectRequest.class))).thenReturn(objectStream);

        var requestCaptor = ArgumentCaptor.forClass(S3ClientRequest.class);
        var response = service.download(address);

        assertThat(response.getStatus()).isEqualTo(200);
        verify(awsClientProvider).s3Client(requestCaptor.capture());
        assertThat(requestCaptor.getValue().secretToken()).isInstanceOf(AwsTemporarySecretToken.class);
    }

    @Test
    void download_withVaultBackedPermanentCredentials_deserializesAwsSecretToken() {
        var address = DataAddress.Builder.newInstance()
                .type("AmazonS3").property("bucketName", "bucket")
                .property("region", "us-east-1").property("objectName", "file.txt")
                .keyName("aws-cred").build();
        // Use the same JSON format as the temporary token test, but without sessionToken
        // so the code takes the AwsSecretToken branch
        when(vault.resolveSecret("aws-cred")).thenReturn(
                "{\"edctype\":\"dataspaceconnector:secrettoken\",\"accessKeyId\":\"AKIA\",\"secretAccessKey\":\"SECRET\"}");
        when(awsClientProvider.s3Client(any())).thenReturn(s3Client);
        var objectStream = mock(ResponseInputStream.class);
        when(objectStream.response()).thenReturn(GetObjectResponse.builder().build());
        when(s3Client.getObject(isA(GetObjectRequest.class))).thenReturn(objectStream);

        var requestCaptor = ArgumentCaptor.forClass(S3ClientRequest.class);
        var response = service.download(address);

        assertThat(response.getStatus()).isEqualTo(200);
        verify(awsClientProvider).s3Client(requestCaptor.capture());
        assertThat(requestCaptor.getValue().secretToken()).isInstanceOf(AwsSecretToken.class);
    }

    @Test
    void download_withVaultKeyButBlankSecret_fallsBackToAnonymous() {
        var address = DataAddress.Builder.newInstance()
                .type("AmazonS3").property("bucketName", "bucket")
                .property("region", "us-east-1").property("objectName", "file.txt")
                .keyName("aws-cred").build();
        when(vault.resolveSecret("aws-cred")).thenReturn("   ");
        when(awsClientProvider.s3Client(any())).thenReturn(s3Client);
        var objectStream = mock(ResponseInputStream.class);
        when(objectStream.response()).thenReturn(GetObjectResponse.builder().build());
        when(s3Client.getObject(isA(GetObjectRequest.class))).thenReturn(objectStream);

        var response = service.download(address);

        assertThat(response.getStatus()).isEqualTo(200);
        // anonymous client request — no secret token
        var requestCaptor = ArgumentCaptor.forClass(S3ClientRequest.class);
        verify(awsClientProvider).s3Client(requestCaptor.capture());
        assertThat(requestCaptor.getValue().secretToken()).isNull();
    }

    @Test
    void download_withDirectAccessKeyCredentials_usesAwsSecretToken() {
        var address = DataAddress.Builder.newInstance()
                .type("AmazonS3").property("bucketName", "bucket")
                .property("region", "us-east-1").property("objectName", "file.txt")
                .property("accessKeyId", "AKIA").property("secretAccessKey", "SECRET").build();
        when(awsClientProvider.s3Client(any())).thenReturn(s3Client);
        var objectStream = mock(ResponseInputStream.class);
        when(objectStream.response()).thenReturn(GetObjectResponse.builder().build());
        when(s3Client.getObject(isA(GetObjectRequest.class))).thenReturn(objectStream);

        var requestCaptor = ArgumentCaptor.forClass(S3ClientRequest.class);
        var response = service.download(address);

        assertThat(response.getStatus()).isEqualTo(200);
        verify(awsClientProvider).s3Client(requestCaptor.capture());
        assertThat(requestCaptor.getValue().secretToken()).isInstanceOf(AwsSecretToken.class);
    }

    @Test
    void download_withInvalidVaultSecret_returns502() {
        // The IllegalStateException from the inner IOException catch is caught
        // by the outer catch(Exception e) in download(), resulting in 502
        var address = DataAddress.Builder.newInstance()
                .type("AmazonS3").property("bucketName", "bucket")
                .property("region", "us-east-1").property("objectName", "file.txt")
                .keyName("aws-cred").build();
        when(vault.resolveSecret("aws-cred")).thenReturn("{invalid json}");

        var response = service.download(address);

        assertThat(response.getStatus()).isEqualTo(502);
        verify(monitor).severe(any(String.class), any(Exception.class));
    }

    // --- Helper ---

    private DataAddress singleObjectAddress(String objectName) {
        return DataAddress.Builder.newInstance()
                .type("AmazonS3").property("bucketName", "bucket")
                .property("region", "us-east-1").property("objectName", objectName).build();
    }
}
