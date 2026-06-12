package com.nttdata.dataspace.dataplane.httppull;

/**
 * Constants used by the HTTP Pull Data Plane Extension.
 */
public final class HttpPullExtensionConstants {

    public static final String EXTENSION_NAME = "HTTP Pull Data Plane Extension";
    public static final String MONITOR_PREFIX = "HTTP-PULL";
    public static final String PUBLIC_API_CONTEXT = "public";

    // Configuration keys
    public static final String PROXY_PUBLIC_ENDPOINT_KEY = "edc.dataplane.proxy.public.endpoint";
    public static final String PUBLIC_PORT_KEY = "web.http." + PUBLIC_API_CONTEXT + ".port";
    public static final String PUBLIC_PATH_KEY = "web.http." + PUBLIC_API_CONTEXT + ".path";

    // Default values
    public static final int DEFAULT_PUBLIC_PORT = 8185;
    public static final String DEFAULT_PUBLIC_PATH = "/api/public";

    // Data type identifier for the HTTP Pull service
    public static final String HTTP_DATA_TYPE = "HttpData";
    public static final String S3_DATA_TYPE = "AmazonS3";

    // Data address auth property keys
    public static final String AUTH_KEY_PROP = "authKey";
    public static final String AUTH_CODE_PROP = "authCode";
    public static final String SECRET_NAME_PROP = "secretName";

    private HttpPullExtensionConstants() {
    }
}

