package io.github.lemadane.jql.exception;

/** Mapping failure with its original cause retained. */
public class MappingException extends JqlException {
    /** Creates a failure with a message. */
    public MappingException(String message) { super(message); }
    /** Creates a failure preserving its cause. */
    public MappingException(String message, Throwable cause) { super(message, cause); }
}
