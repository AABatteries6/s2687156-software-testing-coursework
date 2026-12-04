package de.campusshop.dispatch.repository;

import de.campusshop.dispatch.config.DispatchProperties;
import de.campusshop.dispatch.model.ShipmentItem;
import de.campusshop.dispatch.model.ShipmentState;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * DynamoDB implementation of {@link ShipmentRepository}. The table and both GSIs are pre-created by
 * the environment; never create them here. Use {@code GetItem} and {@code Query} only — no
 * {@code Scan}.
 *
 * <ul>
 *   <li>partition key {@code shipmentRef};</li>
 *   <li>{@code manifest-index}: partition key {@code manifestNo} (duplicate check);</li>
 *   <li>{@code carrier-dispatch-index}: partition key {@code carrierId}, sort key {@code dispatchDate}.</li>
 * </ul>
 *
 */
@Repository
@Profile("!inmemory")
public class DynamoShipmentRepository implements ShipmentRepository {

    static final String MANIFEST_INDEX = "manifest-index";
    static final String CARRIER_DISPATCH_INDEX = "carrier-dispatch-index";

    private final DynamoDbClient dynamo;
    private final String table;

    public DynamoShipmentRepository(DynamoDbClient dynamo, DispatchProperties properties) {
        this.dynamo = dynamo;
        this.table = properties.shipments().table();
    }

    @Override
    public void put(ShipmentItem item) {
        Map<String, AttributeValue> mappedItem = new HashMap<>();

        mappedItem.put("shipmentRef", AttributeValue.builder()
                .s(item.shipmentRef())
                .build());

        mappedItem.put("manifestNo", AttributeValue.builder()
                .s(item.manifestNo())
                .build());

        mappedItem.put("carrierId", AttributeValue.builder()
                .s(item.carrierId())
                .build());

        mappedItem.put("dispatchDate", AttributeValue.builder()
                .s(item.dispatchDate().toString())
                .build());

        mappedItem.put("registeredAt", AttributeValue.builder()
                .s(item.registeredAt().toString())
                .build());

        mappedItem.put("state", AttributeValue.builder()
                .s(item.state().name())
                .build());

        mappedItem.put("parcelCount", AttributeValue.builder()
                .n(String.valueOf(item.parcelCount()))
                .build());

        mappedItem.put("totalCharge", AttributeValue.builder()
                .n(item.totalCharge().toPlainString())
                .build());

        mappedItem.put("manifestKey", AttributeValue.builder()
                .s(item.manifestKey())
                .build());

        PutItemRequest request =PutItemRequest.builder()
                .tableName(table)
                .item(mappedItem)
                .build();

        dynamo.putItem(request);
    }

    private ShipmentItem toShipment(Map<String, AttributeValue> item) {
        return new ShipmentItem(item.get("shipmentRef").s(),
                item.get("manifestNo").s(),
                item.get("carrierId").s(),
                LocalDate.parse(item.get("dispatchDate").s()),
                Instant.parse(item.get("registeredAt").s()),
                ShipmentState.valueOf(item.get("state").s()),
                Integer.parseInt(item.get("parcelCount").n()),
                new BigDecimal(item.get("totalCharge").n()),
                item.get("manifestKey").s());
    }

    @Override
    public Optional<ShipmentItem> get(String shipmentRef) {

        Map<String, AttributeValue> key = new HashMap<>();

        key.put("shipmentRef", AttributeValue.builder()
                .s(shipmentRef)
                .build());

        GetItemRequest request = GetItemRequest.builder()
                .tableName(table)
                .key(key)
                .build();

        Map<String, AttributeValue> retrievedItem = dynamo.getItem(request).item();

        if (retrievedItem.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(toShipment(retrievedItem));
    }

    @Override
    public boolean manifestExists(String manifestNo) {
        Map<String, AttributeValue> queryParams = new HashMap<>();

        queryParams.put(":m", AttributeValue.builder()
                .s(manifestNo)
                .build());

        QueryRequest request = QueryRequest.builder()
                .tableName(table)
                .indexName(MANIFEST_INDEX)
                .keyConditionExpression("manifestNo = :m")
                .expressionAttributeValues(queryParams)
                .build();

        List<Map<String, AttributeValue>> retrievedItems = dynamo.query(request).items();

        return !retrievedItems.isEmpty();
    }

    @Override
    public List<ShipmentItem> listByCarrier(String carrierId) {
        Map<String, AttributeValue> queryParams = new HashMap<>();

        queryParams.put(":c", AttributeValue.builder()
                .s(carrierId)
                .build());

        QueryRequest request = QueryRequest.builder()
                .tableName(table)
                .indexName(CARRIER_DISPATCH_INDEX)
                .keyConditionExpression("carrierId = :c")
                .expressionAttributeValues(queryParams)
                .scanIndexForward(true)
                .build();

        List<Map<String, AttributeValue>> retrievedItems = dynamo.queryPaginator(request).stream()
                .flatMap(page -> page.items().stream())
                .toList();

        return retrievedItems.stream()
                .map(this::toShipment)
                .toList();
    }

    @Override
    public void remove(String shipmentRef) {
        Map<String, AttributeValue> key = new HashMap<>();

        key.put("shipmentRef", AttributeValue.builder()
                .s(shipmentRef)
                .build());

        DeleteItemRequest request = DeleteItemRequest.builder()
                .tableName(table)
                .key(key)
                .build();

        dynamo.deleteItem(request);
    }
}
