package com.raincheque.exception;

/** An event admin assignment request that cannot be applied (HTTP 400). */
public class InvalidAssignmentException extends RuntimeException {

    public InvalidAssignmentException(String message) {
        super(message);
    }
}
