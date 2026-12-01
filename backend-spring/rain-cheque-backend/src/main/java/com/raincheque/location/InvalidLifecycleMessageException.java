package com.raincheque.location;

/** Thrown when a lifecycle record cannot be parsed. Never retried; goes straight to the DLT. */
public class InvalidLifecycleMessageException extends RuntimeException {

    public InvalidLifecycleMessageException(String message, Throwable cause) {
        super(message, cause);
    }
}
