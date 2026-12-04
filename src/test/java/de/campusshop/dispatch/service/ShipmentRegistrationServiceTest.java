package de.campusshop.dispatch.service;

import de.campusshop.dispatch.client.TariffClient;
import de.campusshop.dispatch.dto.*;
import de.campusshop.dispatch.exception.DuplicateManifestException;
import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.model.Rating;
import de.campusshop.dispatch.model.ShipmentItem;
import de.campusshop.dispatch.model.ShipmentState;
import de.campusshop.dispatch.model.Tariff;
import de.campusshop.dispatch.repository.ManifestArchive;
import de.campusshop.dispatch.repository.ShipmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link ShipmentRegistrationService} with <b>mocked</b> repository, archive and
 * tariff client. Cover the success path, the UNRATED path, the duplicate path and the clean-up when
 * the DynamoDB write fails. The mocks are wired for you below.
 */
@ExtendWith(MockitoExtension.class)
class ShipmentRegistrationServiceTest {

    @Mock
    private ShipmentRepository shipments;
    @Mock
    private ManifestArchive archive;
    @Mock
    private TariffClient tariffClient;

    private ShipmentRegistrationService service;

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-20T09:15:00Z"), ZoneOffset.UTC);

    @BeforeEach
    void setUp() {
        service = new ShipmentRegistrationService(shipments, archive, tariffClient, new ChargeCalculator(),
                new ManifestMapper(), clock);
    }

    @Test
    void registersArchivesAndIndexesAShipment() {

        CarrierDto carrier = new CarrierDto("CARRIER-1", "Test Carrier", "gandalf@gondor.com");
        ParcelDto parcel1 = new ParcelDto("TRF-1", new BigDecimal("6.70"));
        ParcelDto parcel2 = new ParcelDto("TRF-1", new BigDecimal("6.70"));
        DispatchManifest manifest = new DispatchManifest("MANI-TEST-007",carrier, LocalDate.of(2026,11,25),
                "Timbuktu", List.of(parcel1, parcel2));
        Tariff tariff = new Tariff("TRF-1","Standard",new BigDecimal("67.00"), new BigDecimal("6.00"),
                new BigDecimal("0.70"));

        byte[] rawManifest = """
                {
                "manifestNo": "MANI-TEST-007",
                "carrier": {
                "carrierId": "CARRIER-1",
                "name": "Test Carrier",
                "contactEmail": "gandalf@gondor.com"
                },
                "dispatchDate": "2026-11-25",
                "originWarehouse": "Timbuktu",
                "parcels": [
                { "tariffCode": "TRF-1", "weightKg": 6.70 },
                { "tariffCode": "TRF-1", "weightKg": 6.70 }
                ],
                "carrierInternalNotes": "must be preserved in the archived manifest"
                }
                """.getBytes(StandardCharsets.UTF_8);

        when(tariffClient.findTariff("TRF-1")).thenReturn(Optional.of(tariff));

        ShipmentRecord shipRec = service.register(manifest,rawManifest);

        assertEquals("MANI-TEST-007", shipRec.manifestNo());
        assertEquals("CARRIER-1", shipRec.carrierId());
        assertEquals(2, shipRec.parcelCount());
        assertEquals(new BigDecimal("364.48"), shipRec.totalCharge());
        assertEquals(ShipmentState.REGISTERED, shipRec.state());

        ParcelCharge parc1 = shipRec.parcels().getFirst();
        assertEquals(1, parc1.parcelNo());
        assertEquals("TRF-1", parc1.tariffCode());
        assertEquals(Rating.RATED, parc1.rating());
        assertEquals(new BigDecimal("182.24"), parc1.charge());

        ParcelCharge parc2 = shipRec.parcels().get(1);
        assertEquals(2, parc2.parcelNo());
        assertEquals("TRF-1", parc2.tariffCode());
        assertEquals(Rating.RATED, parc2.rating());
        assertEquals(new BigDecimal("182.24"), parc2.charge());

        verify(tariffClient, times(2)).findTariff("TRF-1");
        verify(archive).archive(shipRec.manifestKey(), rawManifest);
        verify(shipments).put(any(ShipmentItem.class));
    }

    @Test
    void unknownTariffLeavesTheParcelUnrated() {

        CarrierDto carrier = new CarrierDto("CARRIER-1", "Test Carrier", "gandalf@gondor.com");
        ParcelDto parcel1 = new ParcelDto("TRF-SOMETHING", new BigDecimal("6.70"));
        ParcelDto parcel2 = new ParcelDto("TRF-9", new BigDecimal("6.70"));
        DispatchManifest manifest = new DispatchManifest("MANI-TEST-067",carrier, LocalDate.of(2026,11,25),
                "Timbuktu", List.of(parcel1, parcel2));
        Tariff tariff = new Tariff("TRF-9","Standard",new BigDecimal("67.00"), new BigDecimal("6.00"),
                new BigDecimal("0.70"));

        byte[] rawManifest = """
                {
                "manifestNo": "MANI-TEST-067",
                "carrier": {
                "carrierId": "CARRIER-1",
                "name": "Test Carrier",
                "contactEmail": "gandalf@gondor.com"
                },
                "dispatchDate": "2026-11-25",
                "originWarehouse": "Timbuktu",
                "parcels": [
                { "tariffCode": "TRF-SOMETHING", "weightKg": 6.70 },
                { "tariffCode": "TRF-9", "weightKg": 6.70 }
                ],
                "carrierInternalNotes": "must be preserved in the archived manifest"
                }
                """.getBytes(StandardCharsets.UTF_8);

        when(tariffClient.findTariff("TRF-SOMETHING")).thenReturn(Optional.empty());
        when(tariffClient.findTariff("TRF-9")).thenReturn(Optional.of(tariff));


        ShipmentRecord shipRec = service.register(manifest,rawManifest);

        assertEquals(2, shipRec.parcelCount());
        assertEquals(new BigDecimal("182.24"), shipRec.totalCharge());
        assertEquals(ShipmentState.REGISTERED, shipRec.state());

        ParcelCharge parc1 = shipRec.parcels().getFirst();

        assertEquals(1, parc1.parcelNo());
        assertEquals("TRF-SOMETHING", parc1.tariffCode());
        assertEquals(Rating.UNRATED, parc1.rating());
        assertNull(parc1.serviceName());
        assertEquals(new BigDecimal("6.70"), parc1.weightKg());
        assertNull(parc1.baseFee());
        assertNull(parc1.pricePerKg());
        assertNull(parc1.fuelSurchargeRate());
        assertNull(parc1.charge());

        ParcelCharge parc2 = shipRec.parcels().get(1);

        assertEquals(2, parc2.parcelNo());
        assertEquals("TRF-9", parc2.tariffCode());
        assertEquals(Rating.RATED, parc2.rating());
        assertEquals(new BigDecimal("182.24"), parc2.charge());

        verify(tariffClient).findTariff("TRF-SOMETHING");
        verify(tariffClient).findTariff("TRF-9");
        verify(archive).archive(shipRec.manifestKey(), rawManifest);
        verify(shipments).put(any(ShipmentItem.class));
    }

    @Test
    void duplicateManifestIsRejectedBeforeAnythingIsWritten() {

        CarrierDto carrier = new CarrierDto("CARRIER-1", "Test Carrier", "gandalf@gondor.com");
        ParcelDto parcel1 = new ParcelDto("TRF-SOMETHING", new BigDecimal("6.70"));
        ParcelDto parcel2 = new ParcelDto("TRF-9", new BigDecimal("6.70"));
        DispatchManifest manifest = new DispatchManifest("MANI-TEST-021",carrier, LocalDate.of(2026,11,25),
                "Timbuktu", List.of(parcel1, parcel2));

        byte[] rawManifest = """
                {
                "manifestNo": "MANI-TEST-021",
                "carrier": {
                "carrierId": "CARRIER-1",
                "name": "Test Carrier",
                "contactEmail": "gandalf@gondor.com"
                },
                "dispatchDate": "2026-11-25",
                "originWarehouse": "Timbuktu",
                "parcels": [
                { "tariffCode": "TRF-SOMETHING", "weightKg": 6.70 },
                { "tariffCode": "TRF-9", "weightKg": 6.70 }
                ],
                "carrierInternalNotes": "must be preserved in the archived manifest"
                }
                """.getBytes(StandardCharsets.UTF_8);

        when(shipments.manifestExists("MANI-TEST-021")).thenReturn(true);

        assertThrows(DuplicateManifestException.class, () -> service.register(manifest, rawManifest));

        verify(tariffClient, never()).findTariff(anyString());
        verify(archive, never()).archive(anyString(), any());
        verify(shipments, never()).put(any(ShipmentItem.class));
        verify(shipments).manifestExists("MANI-TEST-021");
    }

    @Test
    void failedIndexWriteRemovesTheArchivedManifest() {

        CarrierDto carrier = new CarrierDto("CARRIER-1", "Test Carrier", "gandalf@gondor.com");
        ParcelDto parcel1 = new ParcelDto("TRF-1", new BigDecimal("6.70"));
        ParcelDto parcel2 = new ParcelDto("TRF-1", new BigDecimal("6.70"));
        DispatchManifest manifest = new DispatchManifest("MANI-TEST-006",carrier, LocalDate.of(2026,11,25),
                "Timbuktu", List.of(parcel1, parcel2));
        Tariff tariff = new Tariff("TRF-1","Standard",new BigDecimal("67.00"), new BigDecimal("6.00"),
                new BigDecimal("0.70"));

        byte[] rawManifest = """
                {
                "manifestNo": "MANI-TEST-006",
                "carrier": {
                "carrierId": "CARRIER-1",
                "name": "Test Carrier",
                "contactEmail": "gandalf@gondor.com"
                },
                "dispatchDate": "2026-11-25",
                "originWarehouse": "Timbuktu",
                "parcels": [
                { "tariffCode": "TRF-1", "weightKg": 6.70 },
                { "tariffCode": "TRF-1", "weightKg": 6.70 }
                ],
                "carrierInternalNotes": "must be preserved in the archived manifest"
                }
                """.getBytes(StandardCharsets.UTF_8);

        when(shipments.manifestExists("MANI-TEST-006")).thenReturn(false);
        when(tariffClient.findTariff("TRF-1")).thenReturn(Optional.of(tariff));

        RuntimeException databaseErr = new RuntimeException("Write to DynamoDB failed");

        doThrow(databaseErr).when(shipments).put(any(ShipmentItem.class));

        RuntimeException thrown = assertThrows(RuntimeException.class, () -> service.register(manifest, rawManifest));

        assertSame(databaseErr, thrown);

        ArgumentCaptor<String> keyCapt = ArgumentCaptor.forClass(String.class);

        verify(tariffClient, times(2)).findTariff("TRF-1");
        verify(archive).archive(keyCapt.capture(), eq(rawManifest));
        verify(shipments).put(any(ShipmentItem.class));
        verify(archive).remove(keyCapt.getValue());
    }

    @Test
    void failedPricingRemovesArchivedManifest() {
        CarrierDto carrier = new CarrierDto("CARRIER-1", "Test Carrier", "gandalf@gondor.com");
        ParcelDto parcel1 = new ParcelDto("TRF-1", new BigDecimal("6.70"));
        ParcelDto parcel2 = new ParcelDto("TRF-1", new BigDecimal("6.70"));
        DispatchManifest manifest = new DispatchManifest("MANI-TEST-007",carrier, LocalDate.of(2026,11,25),
                "Timbuktu", List.of(parcel1, parcel2));

        byte[] rawManifest = """
                {
                "manifestNo": "MANI-TEST-007",
                "carrier": {
                "carrierId": "CARRIER-1",
                "name": "Test Carrier",
                "contactEmail": "gandalf@gondor.com"
                },
                "dispatchDate": "2026-11-25",
                "originWarehouse": "Timbuktu",
                "parcels": [
                { "tariffCode": "TRF-1", "weightKg": 6.70 },
                { "tariffCode": "TRF-1", "weightKg": 6.70 }
                ],
                "carrierInternalNotes": "must be preserved in the archived manifest"
                }
                """.getBytes(StandardCharsets.UTF_8);

        when(shipments.manifestExists("MANI-TEST-007")).thenReturn(false);
        RuntimeException pricingErr = new RuntimeException("Tariff service failed");

        when(tariffClient.findTariff("TRF-1")).thenThrow(pricingErr);

        RuntimeException thrown = assertThrows(
                RuntimeException.class,
                () -> service.register(manifest, rawManifest)
        );

        assertSame(pricingErr, thrown);

        ArgumentCaptor<String> keyCapt = ArgumentCaptor.forClass(String.class);

        verify(archive).archive(keyCapt.capture(), eq(rawManifest));
        verify(archive).remove(keyCapt.getValue());

        verify(tariffClient).findTariff("TRF-1");
        verify(shipments, never()).put(any(ShipmentItem.class));
    }
}
