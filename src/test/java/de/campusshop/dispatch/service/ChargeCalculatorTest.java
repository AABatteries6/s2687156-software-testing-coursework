package de.campusshop.dispatch.service;

import de.campusshop.dispatch.model.Tariff;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

public class ChargeCalculatorTest {

    private final ChargeCalculator calculator = new ChargeCalculator();

    @Test
    void calculatesChargeCorrectly() {
        Tariff tariff = new Tariff(
                "TRF-1",
                "Standard",
                new BigDecimal("2.00"),
                new BigDecimal("1.00"),
                new BigDecimal("1.00")
        );

        BigDecimal result = calculator.charge(tariff, new BigDecimal("2.00"));

        assertThat(result).isEqualTo(new BigDecimal("8.00"));
    }

    @Test
    void roundsChargeHalfUpToTwoDecimalPlaces() {
        Tariff tariff = new Tariff(
                "TRF-1",
                "Standard",
                new BigDecimal("1.00"),
                new BigDecimal("0.10"),
                new BigDecimal("0.05")
        );

        BigDecimal result = calculator.charge(tariff, new BigDecimal("1.00"));

        assertThat(result).isEqualTo(new BigDecimal("1.16"));
    }

}
