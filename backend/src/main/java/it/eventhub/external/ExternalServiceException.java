package it.eventhub.external;

/**
 * A third-party API did not answer in time, answered with an error, or sent something we cannot read.
 * Endpoints that exist only for the external data turn it into 503 (GlobalExceptionHandler);
 * enrichment code (price conversion, auto-geocoding) catches it and goes on without the data.
 */
public class ExternalServiceException extends RuntimeException {

    public ExternalServiceException(String service, Throwable cause) {
        super(service + " is not available, try again later", cause);
    }

    public ExternalServiceException(String service, String problem) {
        super(service + " is not available, try again later (" + problem + ")");
    }
}
