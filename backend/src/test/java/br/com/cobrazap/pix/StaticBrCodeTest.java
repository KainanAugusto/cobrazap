package br.com.cobrazap.pix;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.BigRange;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** BR Code estático (RN-039) — vetores conhecidos + propriedades (doc 09 §4). */
class StaticBrCodeTest {

    @Test
    void crc16MatchesKnownVector() {
        // Vetor canônico do CRC16-CCITT-FALSE (poly 0x1021, init 0xFFFF): "123456789" → 0x29B1
        assertEquals("29B1", StaticBrCode.crc16("123456789"));
    }

    @Test
    void generatesWellFormedPayload() {
        String brcode = StaticBrCode.generate("dono@academia.com.br", new BigDecimal("122.74"),
                "Academia Boa Forma", "Maringá", "CZP123");
        assertTrue(brcode.startsWith("000201"), "payload format indicator");
        assertTrue(brcode.contains("br.gov.bcb.pix"), "GUI Pix");
        assertTrue(brcode.contains("5406122.74"), "valor com 2 casas");
        assertTrue(brcode.contains("5802BR"), "país");
        assertTrue(brcode.contains("Academia Boa Forma"), "nome");
        assertTrue(brcode.contains("Maringa"), "cidade sem acento (EMV)");
        // CRC íntegro: recalcular sobre payload sem os 4 últimos chars bate com eles
        String body = brcode.substring(0, brcode.length() - 4);
        assertEquals(brcode.substring(brcode.length() - 4), StaticBrCode.crc16(body));
    }

    @Property
    void anyAmountProducesValidCrcAndScale(
            @ForAll @BigRange(min = "0.01", max = "99999.99") BigDecimal amount) {
        String brcode = StaticBrCode.generate("+5544999998888",
                amount.setScale(2, java.math.RoundingMode.HALF_EVEN),
                "Escolinha Craque do Futuro", "Curitiba", null);
        String body = brcode.substring(0, brcode.length() - 4);
        assertEquals(brcode.substring(brcode.length() - 4), StaticBrCode.crc16(body));
        assertTrue(brcode.contains("***"), "txid default");
    }

    @Test
    void asciiSanitizesAndTruncates() {
        assertEquals("Joao Acai & Cia", StaticBrCode.ascii("João Açaí & Cia", 25));
        assertEquals("ABCDE", StaticBrCode.ascii("ABCDEFGH", 5));
        assertEquals("N/A", StaticBrCode.ascii("💪🔥", 25));
    }
}
