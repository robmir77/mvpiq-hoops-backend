package com.mvpiq.service;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

/**
 * Signals that an authentication rate-limit bucket has exceeded its allowance.
 * Carries HTTP 429 while allowing the rate-limit transaction to commit its counter.
 */
public class TooManyRequestsException extends WebApplicationException {
    public TooManyRequestsException(String message) {
        super(message, Response.status(429).entity(message).build());
    }
}
