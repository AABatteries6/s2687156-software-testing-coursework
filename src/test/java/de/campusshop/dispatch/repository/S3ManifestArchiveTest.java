package de.campusshop.dispatch.repository;

import de.campusshop.dispatch.config.DispatchProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

public class S3ManifestArchiveTest {

    private S3Client s3;
    private S3ManifestArchive archive;

    @BeforeEach
    void setUp() {
        s3 = mock(S3Client.class);

        DispatchProperties properties = new DispatchProperties(
                new DispatchProperties.Archive("test-bucket"),
                null,
                null
        );

        archive = new S3ManifestArchive(s3, properties);
    }

    @Test
    void archivesManifestToS3() throws Exception {
        byte[] manifest = """
                {
                "manifestNo": "MAN-007",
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

        archive.archive("manifests/CARRIER-001/ref-001.json", manifest);

        var requestCaptor = org.mockito.ArgumentCaptor.forClass(PutObjectRequest.class);
        var bodyCaptor = org.mockito.ArgumentCaptor.forClass(RequestBody.class);

        verify(s3).putObject(requestCaptor.capture(), bodyCaptor.capture());

        PutObjectRequest request = requestCaptor.getValue();
        assertThat(request.bucket()).isEqualTo("test-bucket");
        assertThat(request.key()).isEqualTo("manifests/CARRIER-001/ref-001.json");
        assertThat(request.contentType()).isEqualTo("application/json");

        try (InputStream stream = bodyCaptor.getValue().contentStreamProvider().newStream()) {
            assertThat(stream.readAllBytes()).containsExactly(manifest);
        }
    }

    @Test
    void fetchesArchivedManifestFromS3() {
        byte[] manifest = """
                {
                "manifestNo": "MAN-007",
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

        when(s3.getObjectAsBytes(any(GetObjectRequest.class)))
                .thenReturn(ResponseBytes.fromByteArray(
                        GetObjectResponse.builder().build(),
                        manifest
                ));

        var result = archive.fetch("manifests/CARRIER-001/ref-001.json");
        assertThat(result).isPresent();
        assertThat(result.orElseThrow()).containsExactly(manifest);

        var captor = org.mockito.ArgumentCaptor.forClass(GetObjectRequest.class);
        verify(s3).getObjectAsBytes(captor.capture());

        GetObjectRequest request = captor.getValue();
        assertThat(request.bucket()).isEqualTo("test-bucket");
        assertThat(request.key()).isEqualTo("manifests/CARRIER-001/ref-001.json");
    }

    @Test
    void returnsEmptyWhenManifestDoesNotExist() {
        when(s3.getObjectAsBytes(any(GetObjectRequest.class)))
                .thenThrow(NoSuchKeyException.builder()
                        .message("The specified key does not exist")
                        .build());

        var result = archive.fetch("manifests/CARRIER-001/missing.json");
        assertThat(result).isEmpty();
        verify(s3).getObjectAsBytes(any(GetObjectRequest.class));
    }

    @Test
    void removesArchivedManifestFromS3() {
        archive.remove("manifests/CARRIER-001/ref-001.json");

        var captor = ArgumentCaptor.forClass(DeleteObjectRequest.class);

        verify(s3).deleteObject(captor.capture());

        DeleteObjectRequest request = captor.getValue();

        assertThat(request.bucket()).isEqualTo("test-bucket");
        assertThat(request.key()).isEqualTo("manifests/CARRIER-001/ref-001.json");
    }
}
