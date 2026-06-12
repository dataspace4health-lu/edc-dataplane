package com.nttdata.dataspace.dataplane.s3;

import java.util.List;

/**
 * Constants used by the Amazon S3 data plane support extension.
 */
public final class S3ExtensionConstants {

    public static final String EXTENSION_NAME = "Amazon S3 Data Plane Support Extension";
    public static final String MONITOR_PREFIX = "S3-DATAPLANE";
    public static final String S3_DATA_TYPE = "AmazonS3";

    public static final String S3_SINK_CHUNK_SIZE_MB_KEY = "edc.dataplane.aws.sink.chunk.size.mb";
    public static final int DEFAULT_SINK_CHUNK_SIZE_MB = 500;

    public static final List<String> SUPPORTED_DATA_ADDRESS_PROPERTIES = List.of(
            "bucketName",
            "objectName",
            "folderName",
            "objectPrefix",
            "endpointOverride",
            "region",
            "accessKeyId",
            "secretAccessKey",
            "keyName"
    );

    private S3ExtensionConstants() {
    }
}