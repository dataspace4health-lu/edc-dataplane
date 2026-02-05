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

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for HttpPullExtensionConstants.
 * Verifies constant values are correctly defined and accessible.
 */
class HttpPullExtensionConstantsTest {

    @Test
    void testExtensionName() {
        assertThat(HttpPullExtensionConstants.EXTENSION_NAME)
                .isEqualTo("HTTP Pull Data Plane Extension");
    }

    @Test
    void testMonitorPrefix() {
        assertThat(HttpPullExtensionConstants.MONITOR_PREFIX)
                .isEqualTo("HTTP-PULL");
    }

    @Test
    void testPublicApiContext() {
        assertThat(HttpPullExtensionConstants.PUBLIC_API_CONTEXT)
                .isEqualTo("public");
    }

    @Test
    void testProxyPublicEndpointKey() {
        assertThat(HttpPullExtensionConstants.PROXY_PUBLIC_ENDPOINT_KEY)
                .isEqualTo("edc.dataplane.proxy.public.endpoint");
    }

    @Test
    void testPublicPortKey() {
        assertThat(HttpPullExtensionConstants.PUBLIC_PORT_KEY)
                .isEqualTo("web.http.public.port");
    }

    @Test
    void testPublicPathKey() {
        assertThat(HttpPullExtensionConstants.PUBLIC_PATH_KEY)
                .isEqualTo("web.http.public.path");
    }

    @Test
    void testDefaultPublicPort() {
        assertThat(HttpPullExtensionConstants.DEFAULT_PUBLIC_PORT)
                .isEqualTo(8185);
    }

    @Test
    void testDefaultPublicPath() {
        assertThat(HttpPullExtensionConstants.DEFAULT_PUBLIC_PATH)
                .isEqualTo("/api/public");
    }

    @Test
    void testHttpDataType() {
        assertThat(HttpPullExtensionConstants.HTTP_DATA_TYPE)
                .isEqualTo("HttpData");
    }

    @Test
    void testConstantsAreNotNull() {
        assertThat(HttpPullExtensionConstants.EXTENSION_NAME).isNotNull();
        assertThat(HttpPullExtensionConstants.MONITOR_PREFIX).isNotNull();
        assertThat(HttpPullExtensionConstants.PUBLIC_API_CONTEXT).isNotNull();
        assertThat(HttpPullExtensionConstants.PROXY_PUBLIC_ENDPOINT_KEY).isNotNull();
        assertThat(HttpPullExtensionConstants.PUBLIC_PORT_KEY).isNotNull();
        assertThat(HttpPullExtensionConstants.PUBLIC_PATH_KEY).isNotNull();
        assertThat(HttpPullExtensionConstants.DEFAULT_PUBLIC_PATH).isNotNull();
        assertThat(HttpPullExtensionConstants.HTTP_DATA_TYPE).isNotNull();
    }

    @Test
    void testPublicPortKeyIncludesContext() {
        assertThat(HttpPullExtensionConstants.PUBLIC_PORT_KEY)
                .contains(HttpPullExtensionConstants.PUBLIC_API_CONTEXT);
    }

    @Test
    void testPublicPathKeyIncludesContext() {
        assertThat(HttpPullExtensionConstants.PUBLIC_PATH_KEY)
                .contains(HttpPullExtensionConstants.PUBLIC_API_CONTEXT);
    }

    @Test
    void testDefaultPortIsValid() {
        assertThat(HttpPullExtensionConstants.DEFAULT_PUBLIC_PORT)
                .isGreaterThan(0)
                .isLessThan(65536);
    }

    @Test
    void testDefaultPathStartsWithSlash() {
        assertThat(HttpPullExtensionConstants.DEFAULT_PUBLIC_PATH)
                .startsWith("/");
    }
}
