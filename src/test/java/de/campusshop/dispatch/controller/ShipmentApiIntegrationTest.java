package de.campusshop.dispatch.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Drives the whole API in-process with the {@code inmemory} profile (in-memory S3 and DynamoDB
 * replacements) and simulated tariffs, so no Docker is needed.
 */
@SpringBootTest(properties = "tariff-service.mode=simulation")
@ActiveProfiles("inmemory")
@AutoConfigureMockMvc
class ShipmentApiIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void healthIsUp() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void registerReadListAndDelete() {

        String jsonManifest = """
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
                """;

        String response;

        try {
            response = mvc.perform(post("/dispatch/manifests")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(jsonManifest))
                    .andExpect(status().isCreated())
                    .andReturn()
                    .getResponse()
                    .getContentAsString();

            JsonNode jsonResponse = objectMapper.readTree(response);
            String shipmentRef = jsonResponse.get("shipmentRef").asText();

            assertFalse(shipmentRef.isBlank());

            mvc.perform(get("/shipments/" +shipmentRef))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.shipmentRef").value(shipmentRef))
                    .andExpect(jsonPath("$.manifestNo").value("MANI-TEST-007"));

            mvc.perform(get("/shipments/"+shipmentRef+ "/manifest"))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                    .andExpect(content().string(containsString("carrierInternalNotes")))
                    .andExpect(content().string(containsString("must be preserved in the archived manifest")));

            mvc.perform(get("/carriers/CARRIER-1/shipments"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString(shipmentRef)));

            mvc.perform(delete("/shipments/"+shipmentRef))
                    .andExpect(status().isNoContent());

            mvc.perform(get("/shipments/"+ shipmentRef))
                    .andExpect(status().isNotFound());

            mvc.perform(get("/shipments/" + shipmentRef + "/manifest"))
                    .andExpect(status().isNotFound());

        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void invalidManifestsAreRejected() {

        String missingCarrierId = """
                {
                "manifestNo": "MANI-TEST-008",
                "carrier": {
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
                """;

        String invalidEmail = """
                {
                "manifestNo": "MANI-TEST-007",
                "carrier": {
                "carrierId": "CARRIER-INV",
                "name": "Test Carrier",
                "contactEmail": "saruman-the-stinky"
                },
                "dispatchDate": "2026-11-25",
                "originWarehouse": "Timbuktu",
                "parcels": [
                { "tariffCode": "TRF-1", "weightKg": 6.70 },
                { "tariffCode": "TRF-1", "weightKg": 6.70 }
                ],
                "carrierInternalNotes": "must be preserved in the archived manifest"
                }
                """;

        String emptyParcels = """
                {
                "manifestNo": "MANI-TEST-006",
                "carrier": {
                "carrierId": "CARRIER-INV",
                "name": "Test Carrier",
                "contactEmail": "gandalf@gondor.com"
                },
                "dispatchDate": "2026-11-25",
                "originWarehouse": "Timbuktu",
                "parcels": [],
                "carrierInternalNotes": "must be preserved in the archived manifest"
                }
                """;

        String invalidWeight = """
                {
                "manifestNo": "MANI-TEST-005",
                "carrier": {
                "carrierId": "CARRIER-INV",
                "name": "Test Carrier",
                "contactEmail": "gandalf@gondor.com"
                },
                "dispatchDate": "2026-11-25",
                "originWarehouse": "Timbuktu",
                "parcels": [
                { "tariffCode": "TRF-1", "weightKg": 0 },
                { "tariffCode": "TRF-1", "weightKg": 6.70 }
                ],
                "carrierInternalNotes": "must be preserved in the archived manifest"
                }
                """;


        try {
            mvc.perform(post("/dispatch/manifests")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(missingCarrierId))
                            .andExpect(status().isBadRequest());

            mvc.perform(post("/dispatch/manifests")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(invalidEmail))
                            .andExpect(status().isBadRequest());

            mvc.perform(get("/carriers/CARRIER-INV/shipments"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(0)));

            mvc.perform(post("/dispatch/manifests")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(emptyParcels))
                            .andExpect(status().isBadRequest());

            mvc.perform(get("/carriers/CARRIER-INV/shipments"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(0)));

            mvc.perform(post("/dispatch/manifests")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(invalidWeight))
                            .andExpect(status().isBadRequest());

            mvc.perform(get("/carriers/CARRIER-INV/shipments"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(0)));

        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void duplicateManifestIsAConflict() {

        String jsonManifest = """
                {
                "manifestNo": "MANI-TEST-007",
                "carrier": {
                "carrierId": "CARRIER-67",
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
                """;

        try {
            mvc.perform(post("/dispatch/manifests")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(jsonManifest))
                            .andExpect(status().isCreated());

            mvc.perform(post("/dispatch/manifests")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(jsonManifest))
                            .andExpect(status().isConflict())
                            .andExpect(jsonPath("$.errorCode").value("DUPLICATE_MANIFEST"));

            mvc.perform(get("/carriers/CARRIER-67/shipments"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(1)));

        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
