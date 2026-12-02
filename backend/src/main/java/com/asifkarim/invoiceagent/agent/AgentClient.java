package com.asifkarim.invoiceagent.agent;

import com.asifkarim.invoiceagent.common.RequestIdFilter;
import com.asifkarim.invoiceagent.config.AppAgentProperties;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.PathResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

@Service
public class AgentClient {

    private static final Logger log = LoggerFactory.getLogger(AgentClient.class);
    private static final int MAX_RETRIES = 2;

    private final RestClient restClient;
    private final AppAgentProperties agentProperties;
    private final Validator validator;
    private final LongConsumer sleeper;

    @Autowired
    public AgentClient(AppAgentProperties agentProperties, Validator validator) {
        this(buildRestClient(agentProperties), agentProperties, validator, AgentClient::defaultSleep);
    }

    AgentClient(
        RestClient restClient,
        AppAgentProperties agentProperties,
        Validator validator,
        LongConsumer sleeper
    ) {
        this.restClient = restClient;
        this.agentProperties = agentProperties;
        this.validator = validator;
        this.sleeper = sleeper;
    }

    private static RestClient buildRestClient(AppAgentProperties props) {
        int timeoutSeconds = props.timeoutSeconds() > 0 ? props.timeoutSeconds() : 60;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));

        String baseUrl = (props.baseUrl() == null || props.baseUrl().isBlank())
            ? "http://localhost:8001"
            : props.baseUrl();
        return RestClient.builder()
            .baseUrl(baseUrl)
            .requestFactory(factory)
            .build();
    }

    public AgentExtractResult extract(Path filePath, String originalFilename, String mimeType) {
        return executeWithRetry("extraction", () -> {
            HttpHeaders partHeaders = new HttpHeaders();
            partHeaders.setContentType(MediaType.parseMediaType(mimeType));
            partHeaders.setContentDispositionFormData("file", originalFilename);

            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("file", new HttpEntity<>(new PathResource(filePath), partHeaders));

            return restClient.post()
                .uri("/v1/extract")
                .header("X-Internal-Key", requireInternalKey())
                .header(RequestIdFilter.HEADER_NAME, currentTraceId())
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(body)
                .retrieve()
                .body(AgentExtractResult.class);
        });
    }

    public AgentCategorizeResult categorize(AgentCategorizeRequest request) {
        return executeWithRetry("categorization", () -> restClient.post()
            .uri("/v1/categorize")
            .header("X-Internal-Key", requireInternalKey())
            .header(RequestIdFilter.HEADER_NAME, currentTraceId())
            .contentType(MediaType.APPLICATION_JSON)
            .body(request)
            .retrieve()
            .body(AgentCategorizeResult.class));
    }

    public AgentValidateResult validate(AgentValidateRequest request) {
        return executeWithRetry("validation", () -> restClient.post()
            .uri("/v1/validate")
            .header("X-Internal-Key", requireInternalKey())
            .header(RequestIdFilter.HEADER_NAME, currentTraceId())
            .contentType(MediaType.APPLICATION_JSON)
            .body(request)
            .retrieve()
            .body(AgentValidateResult.class));
    }

    public AgentReportResult generateReport(AgentReportRequest request) {
        return executeWithRetry("report", () -> restClient.post()
            .uri("/v1/report")
            .header("X-Internal-Key", requireInternalKey())
            .header(RequestIdFilter.HEADER_NAME, currentTraceId())
            .contentType(MediaType.APPLICATION_JSON)
            .body(request)
            .retrieve()
            .body(AgentReportResult.class));
    }

    private <T> T executeWithRetry(String operation, Supplier<T> call) {
        String traceId = currentTraceId();
        requireInternalKey();

        for (int attempt = 0; attempt <= MAX_RETRIES; attempt++) {
            try {
                T result = invokeMapped(call);
                validateResult(result);
                return result;
            } catch (AgentClientException ex) {
                if (!ex.isRetryable() || attempt == MAX_RETRIES) {
                    throw ex;
                }
                long backoffMs = 1000L * (1L << attempt);
                log.warn("Retrying agent {} attempt={} errorCode={} traceId={}",
                    operation, attempt + 1, ex.getErrorCode(), traceId);
                sleeper.accept(backoffMs);
            }
        }
        throw new AgentClientException("AGENT_UNAVAILABLE", "Agent request failed.", false);
    }

    private <T> T invokeMapped(Supplier<T> call) {
        try {
            return call.get();
        } catch (HttpClientErrorException ex) {
            int code = ex.getStatusCode().value();
            if (code == 429) {
                throw new AgentClientException("AGENT_RATE_LIMITED", "AI service busy.", true, ex);
            }
            if (code == 400) {
                throw new AgentClientException("DOCUMENT_REJECTED", "Document could not be read.", false, ex);
            }
            throw new AgentClientException("AGENT_CLIENT_ERROR_" + code, "Agent request rejected.", false, ex);
        } catch (HttpServerErrorException ex) {
            throw new AgentClientException("AGENT_SERVER_ERROR_" + ex.getStatusCode().value(),
                "Agent service error.", true, ex);
        } catch (ResourceAccessException ex) {
            throw new AgentClientException("AGENT_UNREACHABLE", "Agent service unreachable.", true, ex);
        } catch (Exception ex) {
            throw new AgentClientException("AGENT_INVALID_RESPONSE", "Invalid response from agent.", false, ex);
        }
    }

    private String requireInternalKey() {
        String internalKey = agentProperties.internalKey();
        if (internalKey == null || internalKey.isBlank()) {
            throw new AgentClientException("AGENT_MISCONFIGURED", "Agent internal key is not configured.", false);
        }
        return internalKey;
    }

    private static String currentTraceId() {
        String traceId = MDC.get(RequestIdFilter.TRACE_ID_KEY);
        return (traceId == null || traceId.isBlank()) ? UUID.randomUUID().toString() : traceId;
    }

    private <T> void validateResult(T result) {
        if (result == null) {
            throw new AgentClientException("AGENT_EMPTY_RESPONSE", "Empty response from agent.", false);
        }
        Set<ConstraintViolation<T>> violations = validator.validate(result);
        if (!violations.isEmpty()) {
            throw new AgentClientException("AGENT_SCHEMA_INVALID", "Agent output failed schema validation.", false);
        }
    }

    private static void defaultSleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AgentClientException("AGENT_INTERRUPTED", "Agent retry interrupted.", false, ex);
        }
    }
}
