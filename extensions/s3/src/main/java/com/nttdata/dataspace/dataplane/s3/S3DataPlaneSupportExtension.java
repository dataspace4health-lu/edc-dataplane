package com.nttdata.dataspace.dataplane.s3;

import org.eclipse.edc.runtime.metamodel.annotation.Setting;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;

import static com.nttdata.dataspace.dataplane.s3.S3ExtensionConstants.DEFAULT_SINK_CHUNK_SIZE_MB;
import static com.nttdata.dataspace.dataplane.s3.S3ExtensionConstants.EXTENSION_NAME;
import static com.nttdata.dataspace.dataplane.s3.S3ExtensionConstants.MONITOR_PREFIX;
import static com.nttdata.dataspace.dataplane.s3.S3ExtensionConstants.S3_DATA_TYPE;
import static com.nttdata.dataspace.dataplane.s3.S3ExtensionConstants.S3_SINK_CHUNK_SIZE_MB_KEY;
import static com.nttdata.dataspace.dataplane.s3.S3ExtensionConstants.SUPPORTED_DATA_ADDRESS_PROPERTIES;

public class S3DataPlaneSupportExtension implements ServiceExtension {

    @Setting(key = S3_SINK_CHUNK_SIZE_MB_KEY,
            description = "Chunk size in MB used by the upstream Amazon S3 sink implementation.",
            defaultValue = DEFAULT_SINK_CHUNK_SIZE_MB + "")
    private int sinkChunkSizeMb;

    @Override
    public String name() {
        return EXTENSION_NAME;
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        var monitor = context.getMonitor().withPrefix(MONITOR_PREFIX);

        if (sinkChunkSizeMb <= 0) {
            throw new IllegalStateException("The property '%s' must be greater than 0. Current value: %d"
                    .formatted(S3_SINK_CHUNK_SIZE_MB_KEY, sinkChunkSizeMb));
        }

        monitor.info("Amazon S3 dataplane support enabled for type '%s'. Supported DataAddress properties: %s. Configured sink chunk size: %d MB."
                .formatted(S3_DATA_TYPE, String.join(", ", SUPPORTED_DATA_ADDRESS_PROPERTIES), sinkChunkSizeMb));
    }
}