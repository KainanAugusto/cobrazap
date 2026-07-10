package br.com.cobrazap.shared;

/** Erro de negócio no formato RFC 7807 (doc 06 §8). */
public class ProblemException extends RuntimeException {

    public final int status;
    public final String type;
    public final String title;

    public ProblemException(int status, String type, String title, String detail) {
        super(detail);
        this.status = status;
        this.type = type;
        this.title = title;
    }

    public static ProblemException unauthorized(String detail) {
        return new ProblemException(401, "invalid-credentials", "Credenciais inválidas", detail);
    }

    public static ProblemException conflict(String type, String title, String detail) {
        return new ProblemException(409, type, title, detail);
    }
}
