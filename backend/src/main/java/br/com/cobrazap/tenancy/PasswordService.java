package br.com.cobrazap.tenancy;

import de.mkammerer.argon2.Argon2;
import de.mkammerer.argon2.Argon2Factory;
import jakarta.enterprise.context.ApplicationScoped;

/** Hash de senha com argon2id, parâmetros OWASP (doc 08 §3). */
@ApplicationScoped
public class PasswordService {

    private static final int ITERATIONS = 2;
    private static final int MEMORY_KIB = 19_456; // 19 MiB
    private static final int PARALLELISM = 1;

    private final Argon2 argon2 = Argon2Factory.create(Argon2Factory.Argon2Types.ARGON2id);

    public String hash(String rawPassword) {
        char[] chars = rawPassword.toCharArray();
        try {
            return argon2.hash(ITERATIONS, MEMORY_KIB, PARALLELISM, chars);
        } finally {
            argon2.wipeArray(chars);
        }
    }

    public boolean verify(String hash, String rawPassword) {
        if (hash == null) {
            return false;
        }
        char[] chars = rawPassword.toCharArray();
        try {
            return argon2.verify(hash, chars);
        } finally {
            argon2.wipeArray(chars);
        }
    }
}
