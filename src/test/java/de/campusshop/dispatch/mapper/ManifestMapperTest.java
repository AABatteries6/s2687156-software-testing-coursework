package de.campusshop.dispatch.mapper;

import de.campusshop.dispatch.dto.ShipmentRecord;
import de.campusshop.dispatch.dto.ShipmentSummary;
import de.campusshop.dispatch.dto.TariffResponse;
import de.campusshop.dispatch.model.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

public class ManifestMapperTest {

    private final ManifestMapper mapper = new ManifestMapper();

    @Test
    void mapsTariffResponseToTariff() {
        TariffResponse response = new TariffResponse(
                "TRF-1", "Standard",
                new BigDecimal("2.00"),
                new BigDecimal("1.00"),
                new BigDecimal("0.10"),
                3
        );

        Tariff result = mapper.toTariff(response);

        assertThat(result.code()).isEqualTo("TRF-1");
        assertThat(result.serviceName()).isEqualTo("Standard");
        assertThat(result.baseFee()).isEqualByComparingTo("2.00");
        assertThat(result.pricePerKg()).isEqualByComparingTo("1.00");
        assertThat(result.fuelSurchargeRate()).isEqualByComparingTo("0.10");
    }

    @Test
    void mapsRatedAndUnratedParcels() {
        Tariff tariff = new Tariff(
                "TRF-007", "Standard",
                new BigDecimal("2.00"),
                new BigDecimal("1.00"),
                new BigDecimal("0.10")
        );

        RatedParcel rated = new RatedParcel(
                1, "TRF-007", new BigDecimal("2.00"),
                tariff, new BigDecimal("4.40")
        );

        RatedParcel unrated = new RatedParcel(
                2, "TRF-999", new BigDecimal("1.00"),
                null, null
        );

        var ratedResult = mapper.toParcelCharge(rated);
        var unratedResult = mapper.toParcelCharge(unrated);

        assertThat(ratedResult.rating()).isEqualTo(Rating.RATED);
        assertThat(ratedResult.serviceName()).isEqualTo("Standard");
        assertThat(ratedResult.baseFee()).isEqualByComparingTo("2.00");
        assertThat(ratedResult.pricePerKg()).isEqualByComparingTo("1.00");
        assertThat(ratedResult.fuelSurchargeRate()).isEqualByComparingTo("0.10");
        assertThat(ratedResult.charge()).isEqualByComparingTo("4.40");

        assertThat(unratedResult.rating()).isEqualTo(Rating.UNRATED);
        assertThat(unratedResult.serviceName()).isNull();
        assertThat(unratedResult.baseFee()).isNull();
        assertThat(unratedResult.pricePerKg()).isNull();
        assertThat(unratedResult.fuelSurchargeRate()).isNull();
        assertThat(unratedResult.charge()).isNull();
    }

    @Test
    void mapsShipmentItemToRecordAndSummary() {
        ShipmentItem item = new ShipmentItem(
                "ref-006",
                "manifest-123",
                "carrier-456",
                LocalDate.of(2026, 11, 26),
                Instant.parse("2026-11-26T12:00:00Z"),
                ShipmentState.REGISTERED,
                1,
                new BigDecimal("4.40"),
                "manifests/carrier-456/ref-006.json"
        );

        Tariff tariff = new Tariff(
                "TRF-1", "Standard",
                new BigDecimal("2.00"),
                new BigDecimal("1.00"),
                new BigDecimal("0.10")
        );

        RatedParcel parcel = new RatedParcel(
                1, "TRF-1", new BigDecimal("2.00"),
                tariff, new BigDecimal("4.40")
        );

        ShipmentRecord record = mapper.toRecord(item, List.of(parcel));
        ShipmentSummary summary = mapper.toSummary(item);

        assertThat(record.shipmentRef()).isEqualTo("ref-006");
        assertThat(record.parcelCount()).isEqualTo(1);
        assertThat(record.parcels()).hasSize(1);
        assertThat(record.parcels().getFirst().charge()).isEqualByComparingTo("4.40");

        assertThat(summary.shipmentRef()).isEqualTo("ref-006");
        assertThat(summary.manifestKey()).isEqualTo(item.manifestKey());
        assertThat(summary.totalCharge()).isEqualByComparingTo("4.40");
    }
}
