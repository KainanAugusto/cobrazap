package br.com.cobrazap.shared;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/** Registro de execução de job (doc 04 §4: toda execução registrada, alerta se não rodar). */
@Entity
@Table(name = "job_run")
public class JobRun extends PanacheEntityBase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "job_name")
    public String jobName;

    @Column(name = "started_at")
    public Instant startedAt = Instant.now();

    @Column(name = "finished_at")
    public Instant finishedAt;

    public Boolean ok;

    @JdbcTypeCode(SqlTypes.JSON)
    public String stats = "{}";

    public static JobRun start(String jobName) {
        JobRun run = new JobRun();
        run.jobName = jobName;
        run.persist();
        return run;
    }

    public void finish(boolean success, String statsJson) {
        this.finishedAt = Instant.now();
        this.ok = success;
        this.stats = statsJson;
    }
}
