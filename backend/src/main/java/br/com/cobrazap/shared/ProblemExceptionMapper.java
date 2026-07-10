package br.com.cobrazap.shared;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

import java.util.Map;

/** Serializa ProblemException como application/problem+json (RFC 7807, doc 06). */
@Provider
public class ProblemExceptionMapper implements ExceptionMapper<ProblemException> {

    @Override
    public Response toResponse(ProblemException e) {
        return Response.status(e.status)
                .type("application/problem+json")
                .entity(Map.of(
                        "type", "https://cobrazap.com.br/problems/" + e.type,
                        "title", e.title,
                        "status", e.status,
                        "detail", e.getMessage() == null ? "" : e.getMessage()))
                .build();
    }
}
