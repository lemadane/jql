package io.github.lemadane.jql.exception;

/** RecordNotFound failure with its original cause retained. */
public class RecordNotFoundException extends JqlException {
    /** Creates a failure with a message. */
    public RecordNotFoundException(String message) { super(message); }
    /** Creates a failure preserving its cause. */
    public RecordNotFoundException(String message, Throwable cause) { super(message, cause); }
}
