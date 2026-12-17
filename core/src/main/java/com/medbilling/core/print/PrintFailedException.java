package com.medbilling.core.print;

/** A printer could not be found or refused the job. */
public class PrintFailedException extends RuntimeException {
    public PrintFailedException(String message) {
        super(message);
    }

    public PrintFailedException(String message, Throwable cause) {
        super(message, cause);
    }
}
