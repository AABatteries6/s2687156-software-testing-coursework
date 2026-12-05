package de.campusshop.dispatch.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.campusshop.dispatch.dto.DispatchManifest;
import de.campusshop.dispatch.exception.ManifestValidationException;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ManifestReaderTest {

    private final ObjectMapper objectMapper = new ObjectMapper()
            .findAndRegisterModules()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final Validator validator = Validation
            .buildDefaultValidatorFactory()
            .getValidator();

    private final ManifestReader reader =
            new ManifestReader(objectMapper, validator);

    private byte[] bytes(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private String validManifest() {
        return """
                {
                  "manifestNo": "MANI-TEST-101",
                  "carrier": {
                    "carrierId": "CARRIER-1",
                    "name": "Test Carrier",
                    "contactEmail": "test@example.com"
                  },
                  "dispatchDate": "2026-11-25",
                  "originWarehouse": "Edinburgh",
                  "parcels": [
                    {
                      "tariffCode": "TRF-1",
                      "weightKg": 6.70
                    }
                  ],
                  "carrierInternalNotes": "Preserve this in the raw archive"
                }
                """;
    }

    @Test
    void readsValidManifest() throws IOException {
        DispatchManifest manifest = reader.read(bytes(validManifest()));

        assertThat(manifest.manifestNo()).isEqualTo("MANI-TEST-101");
        assertThat(manifest.carrier().carrierId()).isEqualTo("CARRIER-1");
        assertThat(manifest.parcels()).hasSize(1);
    }

    @Test
    void ignoresUnknownJsonFields() throws IOException {
        DispatchManifest manifest = reader.read(bytes(validManifest()));

        assertThat(manifest.manifestNo()).isEqualTo("MANI-TEST-101");
    }

    @Test
    void rejectsBlankManifestNumber() {
        String json = validManifest().replace(
                "\"MANI-TEST-101\"", "\" \""
        );
        assertThatThrownBy(() -> reader.read(bytes(json)))
                .isInstanceOf(ManifestValidationException.class);
    }

    @Test
    void rejectsMissingCarrier() {
        String json = validManifest().replace(
                """
                "carrier": {
                    "carrierId": "CARRIER-1",
                    "name": "Test Carrier",
                    "contactEmail": "test@example.com"
                  },
                """,
                ""
        );

        assertThatThrownBy(() -> reader.read(bytes(json)))
                .isInstanceOf(ManifestValidationException.class);
    }

    @Test
    void rejectsInvalidCarrierEmail() {
        String json = validManifest().replace(
                "test@example.com", "not-an-email"
        );

        assertThatThrownBy(() -> reader.read(bytes(json)))
                .isInstanceOf(ManifestValidationException.class);
    }

    @Test
    void rejectsEmptyParcelList() {
        String json = """
            {
              "manifestNo": "MANI-TEST-101",
              "carrier": {
                "carrierId": "CARRIER-1",
                "contactEmail": "test@example.com"
              },
              "dispatchDate": "2026-11-25",
              "parcels": []
            }
            """;
        assertThatThrownBy(() -> reader.read(bytes(json)))
                .isInstanceOf(ManifestValidationException.class);
    }

    @Test
    void rejectsZeroParcelWeight() {

        String json = validManifest().replace("6.70", "0");

        assertThatThrownBy(() -> reader.read(bytes(json)))
                .isInstanceOf(ManifestValidationException.class);
    }

    @Test
    void rejectsBlankTariffCode() {

        String json = validManifest().replace(
                "\"TRF-1\"", "\" \""
        );
        assertThatThrownBy(() -> reader.read(bytes(json)))
                .isInstanceOf(ManifestValidationException.class);
    }

    @Test
    void rejectsMalformedJson() {
        String json = """
                { "manifestNo": "MANI-TEST-101",
                  "carrier":
                """;

        assertThatThrownBy(() -> reader.read(bytes(json)))
                .isInstanceOf(IOException.class);
    }

    @Test
    void rejectsInvalidDispatchDateFormat() {
        String json = validManifest().replace(
                "2026-11-25", "not-a-date"
        );

        assertThatThrownBy(() -> reader.read(bytes(json)))
                .isInstanceOf(IOException.class);
    }
}
