package com.asifkarim.invoiceagent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.storage")
public record AppStorageProperties(
    String uploadDir,
    int maxUploadMb,
    int maxFilesPerBatch
) {
}
