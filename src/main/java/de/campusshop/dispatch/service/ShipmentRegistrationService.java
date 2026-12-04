package de.campusshop.dispatch.service;

import de.campusshop.dispatch.client.TariffClient;
import de.campusshop.dispatch.dto.DispatchManifest;
import de.campusshop.dispatch.dto.ParcelDto;
import de.campusshop.dispatch.dto.ShipmentRecord;
import de.campusshop.dispatch.exception.DuplicateManifestException;
import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.model.*;
import de.campusshop.dispatch.repository.ManifestArchive;
import de.campusshop.dispatch.repository.ManifestKeys;
import de.campusshop.dispatch.repository.ShipmentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Registers a validated manifest. Dependencies are wired for you through constructor injection.
 *
 */
@Service
public class ShipmentRegistrationService {

    private static final Logger log = LoggerFactory.getLogger(ShipmentRegistrationService.class);

    private final ShipmentRepository shipments;
    private final ManifestArchive archive;
    private final TariffClient tariffClient;
    private final ChargeCalculator calculator;
    private final ManifestMapper mapper;
    private final Clock clock;

    public ShipmentRegistrationService(ShipmentRepository shipments, ManifestArchive archive, TariffClient tariffClient,
                                       ChargeCalculator calculator, ManifestMapper mapper, Clock clock) {
        this.shipments = shipments;
        this.archive = archive;
        this.tariffClient = tariffClient;
        this.calculator = calculator;
        this.mapper = mapper;
        this.clock = clock;
    }

    /**
     * @param manifest    the parsed and validated manifest
     * @param rawManifest the request body exactly as received; this is what goes to S3
     */
    public ShipmentRecord register(DispatchManifest manifest, byte[] rawManifest) {
        if (shipments.manifestExists(manifest.manifestNo())) {
            throw new DuplicateManifestException(manifest.manifestNo());
        }

        String shipmentRef = UUID.randomUUID().toString();
        String manifestKey = ManifestKeys.keyFor(manifest.carrier().carrierId(), shipmentRef);
        archive.archive(manifestKey, rawManifest);

        try {

            List<RatedParcel> ratedParcels = new ArrayList<>();

            for (int i = 0; i<manifest.parcels().size(); i++) {
                ParcelDto parcel = manifest.parcels().get(i);

                Optional<Tariff> tariff = tariffClient.findTariff(parcel.tariffCode());

                if (tariff.isPresent()) {
                    Tariff presentTariff = tariff.get();
                    BigDecimal charge = calculator.charge(presentTariff, parcel.weightKg());
                    RatedParcel ratedParcel = new RatedParcel((i+1), parcel.tariffCode(), parcel.weightKg(), presentTariff, charge);
                    ratedParcels.add(ratedParcel);
                } else {
                    log.warn("This parcel with shipmentRef={}, and tariffCode={}, is UNRATED", shipmentRef, parcel.tariffCode());
                    RatedParcel ratedParcel = new RatedParcel((i+1), parcel.tariffCode(), parcel.weightKg(), null, null);
                    ratedParcels.add(ratedParcel);
                }
            }

            BigDecimal totalCharge = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            for (RatedParcel parcel : ratedParcels) {
                if(parcel.rating().equals(Rating.RATED)) {
                    totalCharge = totalCharge.add(parcel.charge());
                }
            }
            int parcelCount = ratedParcels.size();

            ShipmentItem shipmentItem = new ShipmentItem(shipmentRef,manifest.manifestNo(),manifest.carrier().carrierId(),
                    manifest.dispatchDate(), Instant.now(clock), ShipmentState.REGISTERED, parcelCount, totalCharge, manifestKey);

            shipments.put(shipmentItem);
            log.info("The shipment with shipmentRef={} and manifestNo={} was registered, with parcelCount={}",
                    shipmentRef, manifest.manifestNo(), parcelCount);

            return mapper.toRecord(shipmentItem, ratedParcels);

        } catch (RuntimeException ex) {
            log.warn("Registration failed for shipmentRef={} and manifestKey={}, therefore the archived manifest is being removed",
                    shipmentRef, manifestKey);
            try {
                archive.remove(manifestKey);
            } catch (RuntimeException e) {
                log.error("Failed to remove archived manifest with shipmentRef={} and manifestKey={}", shipmentRef, manifestKey, e);
            }
            throw ex;
        }
    }
}
