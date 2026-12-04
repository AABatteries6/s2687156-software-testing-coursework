package de.campusshop.dispatch.client;

import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.model.Tariff;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpStatus.NOT_FOUND;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

public class RestTariffClientTest {

    private MockRestServiceServer server;
    private RestTariffClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder()
                .baseUrl("http://localhost");

        server = MockRestServiceServer.bindTo(builder).build();

        client = new RestTariffClient(
                builder.build(),
                new ManifestMapper()
        );
    }

    @Test
    void returnsTariffWhenServiceRespondsSuccessfully() {
        server.expect(requestTo("http://localhost/tariffs/TRF-1"))
                .andExpect(method(GET))
                .andRespond(withSuccess("""
                        {
                            "tariffCode": "TRF-1",
                            "serviceName": "Standard",
                            "baseFee": 2.00,
                            "pricePerKg": 1.00,
                            "fuelSurchargeRate": 0.10,
                            "transitDays": 3
                        }
                        """, MediaType.APPLICATION_JSON));

        Optional<Tariff> result = client.findTariff("TRF-1");

        assertThat(result).isPresent();
        assertThat(result.get().code()).isEqualTo("TRF-1");
        assertThat(result.get().serviceName()).isEqualTo("Standard");
        assertThat(result.get().baseFee()).isEqualByComparingTo("2.00");
        assertThat(result.get().pricePerKg()).isEqualByComparingTo("1.00");
        assertThat(result.get().fuelSurchargeRate()).isEqualByComparingTo("0.10");

        server.verify();
    }

    @Test
    void returnsEmptyWhenTariffIsNotFound() {
        server.expect(requestTo("http://localhost/tariffs/TRF-777"))
                .andExpect(method(GET))
                .andRespond(withStatus(NOT_FOUND));

        Optional<Tariff> result = client.findTariff("TRF-777");

        assertThat(result).isEmpty();

        server.verify();
    }

    @Test
    void returnsEmptyWhenTariffServiceHasServerError() {
        server.expect(requestTo("http://localhost/tariffs/TRF-1"))
                .andExpect(method(GET))
                .andRespond(withServerError());

        Optional<Tariff> result = client.findTariff("TRF-1");

        assertThat(result).isEmpty();

        server.verify();
    }


}
