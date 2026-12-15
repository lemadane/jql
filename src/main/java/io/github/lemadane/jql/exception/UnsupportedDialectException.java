package io.github.lemadane.jql.exception;

/** UnsupportedDialect failure with its original cause retained. */
public class UnsupportedDialectException extends JqlException {
    /** Creates a failure with a message. */
    public UnsupportedDialectException(String message) { super(message); }
    /** Creates a failure preserving its cause. */
    public UnsupportedDialectException(String message, Throwable cause) { super(message, cause); }
}
