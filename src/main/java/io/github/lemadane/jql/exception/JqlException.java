package io.github.lemadane.jql.exception;

/** Jql failure with its original cause retained. */
public class JqlException extends RuntimeException {
    /** Creates a failure with a message. */
    public JqlException(String message) { super(message); }
    /** Creates a failure preserving its cause. */
    public JqlException(String message, Throwable cause) { super(message, cause); }
}
