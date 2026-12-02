package com.asifkarim.invoiceagent.invoice;

public record ValidationResultDto(
    String ruleCode,
    ValidationSeverity severity,
    boolean passed,
    String message
) {
    public static ValidationResultDto from(ValidationResult result) {
        return new ValidationResultDto(
            result.getRuleCode(),
            result.getSeverity(),
            result.isPassed(),
            result.getMessage()
        );
    }
}
