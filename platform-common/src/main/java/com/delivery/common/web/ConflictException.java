package com.delivery.common.web;

/** The request is well formed but does not fit the current state of the resource. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
