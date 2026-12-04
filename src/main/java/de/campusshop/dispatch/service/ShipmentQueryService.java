package de.campusshop.dispatch.service;

import de.campusshop.dispatch.dto.ShipmentSummary;
import de.campusshop.dispatch.exception.ShipmentNotFoundException;
import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.model.ShipmentItem;
import de.campusshop.dispatch.repository.ManifestArchive;
import de.campusshop.dispatch.repository.ShipmentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * Read and delete operations on registered shipments. Unknown shipments end in
 * {@code ShipmentNotFoundException} (404).
 * <p>
 * Deletion policy: if a shipment is deleted, both the DynamoDB item and its
 * associated S3 manifest archive are removed. Successful deletion returns
 * HTTP 204. If archive removal fails, the exception propagates and the
 * request fails rather than reporting successful deletion.
 *
 */
@Service
public class ShipmentQueryService {

    private static final Logger log = LoggerFactory.getLogger(ShipmentQueryService.class);

    private final ShipmentRepository shipments;
    private final ManifestArchive archive;
    private final ManifestMapper mapper;

    public ShipmentQueryService(ShipmentRepository shipments, ManifestArchive archive, ManifestMapper mapper) {
        this.shipments = shipments;
        this.archive = archive;
        this.mapper = mapper;
    }

    public ShipmentSummary find(String shipmentRef) {
        Optional<ShipmentItem> shipment = shipments.get(shipmentRef);
        ShipmentItem item = shipment.orElseThrow(() -> new ShipmentNotFoundException(shipmentRef));
        return mapper.toSummary(item);
    }

    /** Oldest dispatchDate first. */
    public List<ShipmentSummary> listByCarrier(String carrierId) {
        List<ShipmentItem> items = shipments.listByCarrier(carrierId);

        return items.stream()
                .map(mapper::toSummary)
                .toList();
    }

    /** The archived manifest bytes. */
    public byte[] manifest(String shipmentRef) {
        Optional<ShipmentItem> shipment = shipments.get(shipmentRef);
        ShipmentItem item = shipment.orElseThrow(() -> new ShipmentNotFoundException(shipmentRef));
        String manifestKey = item.manifestKey();
        return archive.fetch(manifestKey).orElseThrow(() -> new ShipmentNotFoundException(shipmentRef));
    }

    public void delete(String shipmentRef) {
        Optional<ShipmentItem> shipment = shipments.get(shipmentRef);
        ShipmentItem item = shipment.orElseThrow(() -> new ShipmentNotFoundException(shipmentRef));
        String manifestKey = item.manifestKey();
        shipments.remove(shipmentRef);
        archive.remove(manifestKey);
        log.info("The shipment with shipmentRef={} and manifestKey={} was deleted", shipmentRef, manifestKey);
    }
}
