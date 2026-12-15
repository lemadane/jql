package io.github.lemadane.jql.exception;

/** Query failure with its original cause retained. */
public class QueryException extends JqlException {
    /** Creates a failure with a message. */
    public QueryException(String message) { super(message); }
    /** Creates a failure preserving its cause. */
    public QueryException(String message, Throwable cause) { super(message, cause); }
}
