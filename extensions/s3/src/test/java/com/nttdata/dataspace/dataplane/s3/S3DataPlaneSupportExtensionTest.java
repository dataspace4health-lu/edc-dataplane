package com.nttdata.dataspace.dataplane.s3;

import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.lang.reflect.Field;

import static com.nttdata.dataspace.dataplane.s3.S3ExtensionConstants.DEFAULT_SINK_CHUNK_SIZE_MB;
import static com.nttdata.dataspace.dataplane.s3.S3ExtensionConstants.EXTENSION_NAME;
import static com.nttdata.dataspace.dataplane.s3.S3ExtensionConstants.S3_DATA_TYPE;
import static com.nttdata.dataspace.dataplane.s3.S3ExtensionConstants.S3_SINK_CHUNK_SIZE_MB_KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class S3DataPlaneSupportExtensionTest {

    @Mock
    private ServiceExtensionContext context;

    @Mock
    private Monitor monitor;

    private S3DataPlaneSupportExtension extension;

    @BeforeEach
    void setUp() throws Exception {
        extension = new S3DataPlaneSupportExtension();
        injectField("sinkChunkSizeMb", DEFAULT_SINK_CHUNK_SIZE_MB);

        when(context.getMonitor()).thenReturn(monitor);
        when(monitor.withPrefix(anyString())).thenReturn(monitor);
    }

    @Test
    void nameReturnsExtensionName() {
        assertThat(extension.name()).isEqualTo(EXTENSION_NAME);
    }

    @Test
    void initializeLogsConfiguredSupportMessage() throws Exception {
        injectField("sinkChunkSizeMb", 256);
        var messageCaptor = ArgumentCaptor.forClass(String.class);

        extension.initialize(context);

        verify(monitor).info(messageCaptor.capture());
        assertThat(messageCaptor.getValue())
                .contains(S3_DATA_TYPE)
                .contains("bucketName")
                .contains("endpointOverride")
                .contains("keyName")
                .contains("256 MB");
    }

    @Test
    void initializeWithDefaultChunkSizeSucceeds() {
        extension.initialize(context);

        verify(monitor).info(anyString());
    }

    @Test
    void initializeWithZeroChunkSizeThrows() throws Exception {
        injectField("sinkChunkSizeMb", 0);

        assertThatThrownBy(() -> extension.initialize(context))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(S3_SINK_CHUNK_SIZE_MB_KEY)
                .hasMessageContaining("greater than 0");
    }

    @Test
    void initializeWithNegativeChunkSizeThrows() throws Exception {
        injectField("sinkChunkSizeMb", -1);

        assertThatThrownBy(() -> extension.initialize(context))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(S3_SINK_CHUNK_SIZE_MB_KEY)
                .hasMessageContaining("Current value: -1");
    }

    private void injectField(String fieldName, Object value) throws Exception {
        Field field = S3DataPlaneSupportExtension.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(extension, value);
    }
}