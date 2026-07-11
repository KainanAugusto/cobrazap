package br.com.cobrazap.dunning;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDate;

/** Feriados (doc 05) — usados na janela de envio da régua automática (RN-032). */
@Entity
@Table(name = "holiday")
public class Holiday extends PanacheEntityBase {

    @Id
    public LocalDate day;

    public String name;

    public String scope = "national";

    public static boolean isNational(LocalDate day) {
        return count("day = ?1 and scope = 'national'", day) > 0;
    }
}
