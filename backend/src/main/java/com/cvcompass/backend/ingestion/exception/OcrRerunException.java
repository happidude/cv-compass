package com.cvcompass.backend.ingestion.exception;

/** Fixed safe code only; the HTTP status is chosen by the service. */
public class OcrRerunException extends RuntimeException {
    private final int status;

    public OcrRerunException(int status, String code) {
        super(code);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
