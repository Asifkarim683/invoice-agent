package com.asifkarim.invoiceagent;

import com.asifkarim.invoiceagent.agent.AgentClient;
import com.asifkarim.invoiceagent.agent.AgentClientException;
import com.asifkarim.invoiceagent.agent.AgentExtractResult;
import com.asifkarim.invoiceagent.common.RequestIdFilter;
import com.asifkarim.invoiceagent.config.AppAgentProperties;
import com.asifkarim.invoiceagent.config.AppStorageProperties;
import com.asifkarim.invoiceagent.invoice.FileStorageService;
import com.asifkarim.invoiceagent.invoice.VendorNormalizer;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.MDC;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class FileStorageAndAgentClientUnitTests {

    @TempDir
    Path tempDir;

    private FileStorageService storageService() {
        return new FileStorageService(new AppStorageProperties(tempDir.toString(), 1, 10));
    }

    @Test
    void storesValidPdfAndSanitizesPathTraversalFilename() throws Exception {
        FileStorageService service = storageService();
        MockMultipartFile file = new MockMultipartFile(
            "files",
            "../../evil/sample.pdf",
            "application/pdf",
            "%PDF-1.7\nhello".getBytes()
        );

        FileStorageService.StoredFile stored = service.store(file);
        assertThat(stored.originalFilename()).isEqualTo("sample.pdf");
        assertThat(stored.storedFilename()).endsWith(".pdf");
        assertThat(stored.mimeType()).isEqualTo("application/pdf");
        assertThat(stored.sha256Hex()).hasSize(64);
        assertThat(Files.exists(tempDir.resolve(stored.storedFilename()))).isTrue();
        assertThatThrownBy(() -> service.resolveSafe("../outside.pdf"))
            .isInstanceOf(SecurityException.class);
    }

    @Test
    void rejectsSpoofedMagicBytesEmptyAndOversizedFiles() {
        FileStorageService service = storageService();

        MockMultipartFile spoofed = new MockMultipartFile(
            "files",
            "malware.pdf",
            "application/pdf",
            "MZ\u0090\u0000not-a-pdf".getBytes()
        );
        assertThatThrownBy(() -> service.store(spoofed))
            .isInstanceOf(FileStorageService.FileValidationException.class);

        MockMultipartFile empty = new MockMultipartFile("files", "empty.pdf", "application/pdf", new byte[0]);
        assertThatThrownBy(() -> service.store(empty))
            .isInstanceOf(FileStorageService.FileValidationException.class);

        byte[] oversizedBytes = new byte[1024 * 1024 + 50];
        oversizedBytes[0] = '%';
        oversizedBytes[1] = 'P';
        oversizedBytes[2] = 'D';
        oversizedBytes[3] = 'F';
        oversizedBytes[4] = '-';
        MockMultipartFile oversized = new MockMultipartFile("files", "big.pdf", "application/pdf", oversizedBytes);
        assertThatThrownBy(() -> service.store(oversized))
            .isInstanceOf(FileStorageService.FileValidationException.class);
    }

    @Test
    void vendorNormalizerRemovesPunctuationAndLegalSuffixes() {
        assertThat(VendorNormalizer.normalize("Northwind Cloud Systems, Inc."))
            .isEqualTo("northwind cloud systems");
        assertThat(VendorNormalizer.normalize("Brightleaf Office Supplies LLC"))
            .isEqualTo("brightleaf office supplies");
    }

    @Test
    void agentClientSendsInternalKeyRetriesTransientErrorsAndValidatesOutput() throws Exception {
        Path sampleFile = tempDir.resolve("sample.pdf");
        Files.writeString(sampleFile, "%PDF-1.7 test");

        RestClient.Builder builder = RestClient.builder().baseUrl("http://agents.local");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        List<Long> sleeps = new ArrayList<>();

        AgentClient client = createTestAgentClient(
            builder.build(),
            new AppAgentProperties("http://agents.local", "internal-secret", 60),
            validator,
            sleeps::add
        );

        String validResponse = """
            {
              "vendor_name": "Northwind Cloud Systems Inc.",
              "invoice_number": "INV-1001",
              "invoice_date": "2026-01-17",
              "due_date": "2026-02-16",
              "currency": "USD",
              "subtotal": 100.00,
              "tax_amount": 10.00,
              "total_amount": 110.00,
              "line_items": [
                {
                  "line_no": 1,
                  "description": "Cloud Hosting",
                  "quantity": 1.0,
                  "unit_price": 100.0,
                  "line_total": 100.0
                }
              ],
              "field_confidence": {"vendor_name": 0.98},
              "overall_confidence": 0.96,
              "extraction_method": "pdf_text",
              "model": "gemini-3.5-flash-lite"
            }
            """;

        server.expect(times(2), requestTo("http://agents.local/v1/extract"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("X-Internal-Key", "internal-secret"))
            .andExpect(header("X-Request-Id", "trace-xyz"))
            .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        server.expect(times(1), requestTo("http://agents.local/v1/extract"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("X-Internal-Key", "internal-secret"))
            .andExpect(header("X-Request-Id", "trace-xyz"))
            .andRespond(withSuccess(validResponse, MediaType.APPLICATION_JSON));

        MDC.put(RequestIdFilter.TRACE_ID_KEY, "trace-xyz");
        try {
            AgentExtractResult result = client.extract(sampleFile, "sample.pdf", "application/pdf");
            assertThat(result.vendorName()).isEqualTo("Northwind Cloud Systems Inc.");
            assertThat(result.lineItems()).hasSize(1);
            assertThat(sleeps).containsExactly(1000L, 2000L);
            server.verify();
        } finally {
            MDC.clear();
        }
    }

    @Test
    void agentClientRejectsInvalidSchemaOutput() throws Exception {
        Path sampleFile = tempDir.resolve("sample2.pdf");
        Files.writeString(sampleFile, "%PDF-1.7 test");

        RestClient.Builder builder = RestClient.builder().baseUrl("http://agents.local");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

        AgentClient client = createTestAgentClient(
            builder.build(),
            new AppAgentProperties("http://agents.local", "internal-secret", 60),
            validator,
            ms -> {}
        );

        String invalidConfidence = """
            {
              "vendor_name": "Acme",
              "overall_confidence": 2.5
            }
            """;
        server.expect(requestTo("http://agents.local/v1/extract"))
            .andRespond(withSuccess(invalidConfidence, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.extract(sampleFile, "sample2.pdf", "application/pdf"))
            .isInstanceOf(AgentClientException.class)
            .hasMessageContaining("schema validation");
    }

    private static AgentClient createTestAgentClient(
        RestClient restClient,
        AppAgentProperties props,
        Validator validator,
        java.util.function.LongConsumer sleeper
    ) throws Exception {
        var ctor = AgentClient.class.getDeclaredConstructor(
            RestClient.class, AppAgentProperties.class, Validator.class, java.util.function.LongConsumer.class
        );
        ctor.setAccessible(true);
        return ctor.newInstance(restClient, props, validator, sleeper);
    }
}
