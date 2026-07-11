package br.com.cobrazap.dunning;

import jakarta.enterprise.context.ApplicationScoped;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZonedDateTime;

/**
 * Janela de envio da régua automática (RN-032): apenas horário comercial do tenant
 * (default 08:30–20:00, seg–sáb; nunca domingo nem feriado nacional). Passo fora da janela
 * desliza para a próxima abertura — o {@code MessageSenderJob} apenas não envia; a tarefa
 * permanece `scheduled` e é reavaliada na próxima execução.
 */
@ApplicationScoped
public class SendWindow {

    static final LocalTime OPEN = LocalTime.of(8, 30);
    static final LocalTime CLOSE = LocalTime.of(20, 0);

    public boolean isOpen(ZonedDateTime now) {
        if (now.getDayOfWeek() == DayOfWeek.SUNDAY) {
            return false;
        }
        LocalTime time = now.toLocalTime();
        if (time.isBefore(OPEN) || time.isAfter(CLOSE)) {
            return false;
        }
        return !Holiday.isNational(now.toLocalDate());
    }
}
