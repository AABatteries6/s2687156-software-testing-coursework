package de.campusshop.dispatch.repository;

import de.campusshop.dispatch.config.DispatchProperties;
import de.campusshop.dispatch.model.ShipmentItem;
import de.campusshop.dispatch.model.ShipmentState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;
import software.amazon.awssdk.services.dynamodb.paginators.QueryIterable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

public class DynamoShipmentRepositoryTest {

    private DynamoDbClient dynamo;
    private DynamoShipmentRepository repository;

    @BeforeEach
    void setUp() {
        dynamo = mock(DynamoDbClient.class);

        DispatchProperties properties = new DispatchProperties(
                null,
                new DispatchProperties.Shipments("test-shipments"),
                null
        );

        repository = new DynamoShipmentRepository(dynamo, properties);
    }

    @Test
    void savesShipmentToDynamoDb() {
        ShipmentItem item = new ShipmentItem(
                "ref-001",
                "manifest-001",
                "carrier-001",
                LocalDate.of(2026, 11, 26),
                Instant.parse("2026-11-26T12:00:00Z"),
                ShipmentState.REGISTERED,
                2,
                new BigDecimal("8.40"),
                "manifests/carrier-001/ref-001.json"
        );

        repository.put(item);

        var captor = org.mockito.ArgumentCaptor.forClass(PutItemRequest.class);

        verify(dynamo).putItem(captor.capture());

        PutItemRequest request = captor.getValue();

        assertThat(request.tableName()).isEqualTo("test-shipments");

        Map<String, AttributeValue> savedItem = request.item();

        assertThat(savedItem.get("shipmentRef").s()).isEqualTo("ref-001");
        assertThat(savedItem.get("manifestNo").s()).isEqualTo("manifest-001");
        assertThat(savedItem.get("carrierId").s()).isEqualTo("carrier-001");
        assertThat(savedItem.get("dispatchDate").s()).isEqualTo("2026-11-26");
        assertThat(savedItem.get("parcelCount").n()).isEqualTo("2");
        assertThat(savedItem.get("totalCharge").n()).isEqualTo("8.40");
        assertThat(savedItem.get("manifestKey").s())
                .isEqualTo("manifests/carrier-001/ref-001.json");
    }

    @Test
    void retrievesShipmentFromDynamoDb() {
        Map<String, AttributeValue> storedItem = Map.of(
                "shipmentRef", AttributeValue.builder().s("ref-001").build(),
                "manifestNo", AttributeValue.builder().s("manifest-001").build(),
                "carrierId", AttributeValue.builder().s("carrier-001").build(),
                "dispatchDate", AttributeValue.builder().s("2026-11-26").build(),
                "registeredAt", AttributeValue.builder().s("2026-11-26T12:00:00Z").build(),
                "state", AttributeValue.builder().s("REGISTERED").build(),
                "parcelCount", AttributeValue.builder().n("2").build(),
                "totalCharge", AttributeValue.builder().n("8.40").build(),
                "manifestKey", AttributeValue.builder().s("manifests/carrier-001/ref-001.json").build()
        );

        when(dynamo.getItem(any(GetItemRequest.class)))
                .thenReturn(GetItemResponse.builder().item(storedItem).build());

        var result = repository.get("ref-001");

        assertThat(result).isPresent();

        ShipmentItem retrieved = result.orElseThrow();

        assertThat(retrieved.shipmentRef()).isEqualTo("ref-001");
        assertThat(retrieved.manifestNo()).isEqualTo("manifest-001");
        assertThat(retrieved.carrierId()).isEqualTo("carrier-001");
        assertThat(retrieved.dispatchDate()).isEqualTo(LocalDate.of(2026, 11, 26));
        assertThat(retrieved.registeredAt()).isEqualTo(Instant.parse("2026-11-26T12:00:00Z"));
        assertThat(retrieved.state()).isEqualTo(ShipmentState.REGISTERED);
        assertThat(retrieved.parcelCount()).isEqualTo(2);
        assertThat(retrieved.totalCharge()).isEqualByComparingTo("8.40");
        assertThat(retrieved.manifestKey()).isEqualTo("manifests/carrier-001/ref-001.json");
    }

    @Test
    void returnsTrueWhenManifestExists() {
        Map<String, AttributeValue> storedItem = Map.of(
                "manifestNo", AttributeValue.builder().s("manifest-001").build()
        );

        when(dynamo.query(any(QueryRequest.class)))
                .thenReturn(QueryResponse.builder()
                        .items(List.of(storedItem))
                        .build());

        boolean result = repository.manifestExists("manifest-001");

        assertThat(result).isTrue();

        var captor = org.mockito.ArgumentCaptor.forClass(QueryRequest.class);
        verify(dynamo).query(captor.capture());

        QueryRequest request = captor.getValue();

        assertThat(request.tableName()).isEqualTo("test-shipments");
        assertThat(request.indexName()).isEqualTo("manifest-index");
        assertThat(request.keyConditionExpression()).isEqualTo("manifestNo = :m");
        assertThat(request.expressionAttributeValues().get(":m").s()).isEqualTo("manifest-001");
    }

    @Test
    void returnsFalseWhenManifestDoesNotExist() {
        when(dynamo.query(any(QueryRequest.class)))
                .thenReturn(QueryResponse.builder()
                        .items(List.of())
                        .build());

        boolean result = repository.manifestExists("manifest-999");

        assertThat(result).isFalse();

        verify(dynamo).query(any(QueryRequest.class));
    }


    @Test
    void removesShipmentFromDynamoDb() {
        repository.remove("ref-001");

        var captor = org.mockito.ArgumentCaptor.forClass(DeleteItemRequest.class);

        verify(dynamo).deleteItem(captor.capture());

        DeleteItemRequest request = captor.getValue();

        assertThat(request.tableName()).isEqualTo("test-shipments");
        assertThat(request.key().get("shipmentRef").s()).isEqualTo("ref-001");
    }

    @Test
    void listsShipmentsForCarrierInDispatchDateOrder() {
        Map<String, AttributeValue> olderShipment = Map.of(
                "shipmentRef", AttributeValue.builder().s("ref-001").build(),
                "manifestNo", AttributeValue.builder().s("manifest-001").build(),
                "carrierId", AttributeValue.builder().s("carrier-001").build(),
                "dispatchDate", AttributeValue.builder().s("2026-11-24").build(),
                "registeredAt", AttributeValue.builder().s("2026-11-24T12:00:00Z").build(),
                "state", AttributeValue.builder().s("REGISTERED").build(),
                "parcelCount", AttributeValue.builder().n("1").build(),
                "totalCharge", AttributeValue.builder().n("8.40").build(),
                "manifestKey", AttributeValue.builder().s("manifests/carrier-001/ref-001.json").build()
        );

        Map<String, AttributeValue> newerShipment = Map.of(
                "shipmentRef", AttributeValue.builder().s("ref-002").build(),
                "manifestNo", AttributeValue.builder().s("manifest-002").build(),
                "carrierId", AttributeValue.builder().s("carrier-001").build(),
                "dispatchDate", AttributeValue.builder().s("2026-11-26").build(),
                "registeredAt", AttributeValue.builder().s("2026-11-26T12:00:00Z").build(),
                "state", AttributeValue.builder().s("REGISTERED").build(),
                "parcelCount", AttributeValue.builder().n("2").build(),
                "totalCharge", AttributeValue.builder().n("12.50").build(),
                "manifestKey", AttributeValue.builder().s("manifests/carrier-001/ref-002.json").build()
        );

        QueryResponse page = QueryResponse.builder()
                .items(List.of(olderShipment, newerShipment))
                .build();

        QueryIterable pages = mock(QueryIterable.class);
        when(pages.stream()).thenReturn(Stream.of(page));
        when(dynamo.queryPaginator(any(QueryRequest.class))).thenReturn(pages);

        List<ShipmentItem> result = repository.listByCarrier("carrier-001");

        assertThat(result).hasSize(2);
        assertThat(result.get(0).shipmentRef()).isEqualTo("ref-001");
        assertThat(result.get(1).shipmentRef()).isEqualTo("ref-002");

        var captor = org.mockito.ArgumentCaptor.forClass(QueryRequest.class);
        verify(dynamo).queryPaginator(captor.capture());

        QueryRequest request = captor.getValue();

        assertThat(request.tableName()).isEqualTo("test-shipments");
        assertThat(request.indexName()).isEqualTo("carrier-dispatch-index");
        assertThat(request.keyConditionExpression()).isEqualTo("carrierId = :c");
        assertThat(request.expressionAttributeValues().get(":c").s()).isEqualTo("carrier-001");
        assertThat(request.scanIndexForward()).isTrue();
    }
}
