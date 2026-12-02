package com.asifkarim.invoiceagent.invoice;

public record UploadResultDto(
    String filename,
    boolean accepted,
    String invoiceId,
    String reason
) {
}
