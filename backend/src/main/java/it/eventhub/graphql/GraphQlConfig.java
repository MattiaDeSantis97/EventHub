package it.eventhub.graphql;

import graphql.ErrorClassification;
import graphql.GraphqlErrorBuilder;
import graphql.analysis.MaxQueryDepthInstrumentation;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.graphql.execution.DataFetcherExceptionResolver;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.web.server.ResponseStatusException;

import java.util.stream.Collectors;

/**
 * GraphQL protections and error mapping.
 * Errors: GraphQL always answers HTTP 200; the problem goes in "errors" with extensions.classification.
 * - AccessDeniedException / AuthenticationException: Spring's SecurityDataFetcherExceptionResolver (auto-configured)
 *   gives UNAUTHORIZED when anonymous, FORBIDDEN when logged in.
 * - the service exceptions (ResponseStatusException, validation, DB conflict): the resolver below.
 * - anything else: Spring's default, INTERNAL_ERROR with a generic message (details only in the server log).
 */
@Configuration
public class GraphQlConfig {

    /**
     * Rejects queries nested deeper than this, before running them. 15, not less: the introspection query
     * sent by GraphiQL is about 13 levels deep (__schema > types > fields > type > ofType > ...).
     */
    static final int MAX_DEPTH = 15;

    @Bean
    MaxQueryDepthInstrumentation maxQueryDepth() {
        return new MaxQueryDepthInstrumentation(MAX_DEPTH);
    }

    @Bean
    DataFetcherExceptionResolver domainErrors() {
        return DataFetcherExceptionResolver.forSingleError((ex, env) -> {
            if (ex instanceof ResponseStatusException rse) {
                return GraphqlErrorBuilder.newError(env).errorType(classify(rse.getStatusCode().value()))
                        .message(rse.getReason()).build();
            }
            if (ex instanceof ConstraintViolationException cve) { // @Valid on a mutation argument
                String message = cve.getConstraintViolations().stream()
                        .map(GraphQlConfig::describe).sorted().collect(Collectors.joining("; "));
                return GraphqlErrorBuilder.newError(env).errorType(ErrorType.BAD_REQUEST).message(message).build();
            }
            if (ex instanceof DataIntegrityViolationException) { // e.g. two identical reviews at the same instant
                return GraphqlErrorBuilder.newError(env).errorType(conflict()).message("Data conflict").build();
            }
            return null; // not ours: the next resolver (security) or the generic INTERNAL_ERROR
        });
    }

    /** HTTP status of the service exception -> GraphQL classification. GraphQL has no CONFLICT: we add it. */
    private static ErrorClassification classify(int status) {
        return switch (status) {
            case 400 -> ErrorType.BAD_REQUEST;
            case 401 -> ErrorType.UNAUTHORIZED;
            case 403 -> ErrorType.FORBIDDEN;
            case 404 -> ErrorType.NOT_FOUND;
            case 409 -> conflict();
            default -> ErrorType.INTERNAL_ERROR;
        };
    }

    private static ErrorClassification conflict() {
        return ErrorClassification.errorClassification("CONFLICT");
    }

    /** "rating: must be less than or equal to 5" (last part of the path = field name). */
    private static String describe(ConstraintViolation<?> v) {
        String field = null;
        for (var node : v.getPropertyPath()) {
            field = node.getName();
        }
        return field + ": " + v.getMessage();
    }
}
