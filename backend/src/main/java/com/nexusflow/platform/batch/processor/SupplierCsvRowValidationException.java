package com.nexusflow.platform.batch.processor;

public class SupplierCsvRowValidationException extends RuntimeException {

    private final int lineNumber;
    private final String rawCsvRow;
    private final String errorCode;

    public SupplierCsvRowValidationException(int lineNumber, String rawCsvRow, String errorCode, String message) {
        super(message);
        this.lineNumber = lineNumber;
        this.rawCsvRow = rawCsvRow;
        this.errorCode = errorCode;
    }

    public int getLineNumber() { return lineNumber; }
    public String getRawCsvRow() { return rawCsvRow; }
    public String getErrorCode() { return errorCode; }
}
