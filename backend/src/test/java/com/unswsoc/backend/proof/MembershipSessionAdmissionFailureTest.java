package com.unswsoc.backend.proof;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.unswsoc.backend.config.RequestIdFilter;
import com.unswsoc.backend.exception.GlobalExceptionHandler;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

class MembershipSessionAdmissionFailureTest {
    private static final Instant NOW = CredWorksMembershipProofClientTest.NOW;

    @SuppressWarnings("unchecked")
    @ParameterizedTest(name = "{0}: Redis {1} returns a retryable HTTP 503")
    @CsvSource({
        "reserve, null", "reserve, connection", "reserve, timeout",
        "confirmed, null", "confirmed, connection", "confirmed, timeout",
        "providerCapacity, null", "providerCapacity, connection", "providerCapacity, timeout"
    })
    void redisFailuresPreserveTheSafeHttpContract(String operation, String failure) throws Exception {
        var redis = mock(StringRedisTemplate.class);
        switch (failure) {
            case "null" -> doReturn(null).when(redis).execute(any(RedisScript.class), anyList(), any(Object[].class));
            case "connection" -> doThrow(new RedisConnectionFailureException("private-redis-sentinel"))
                    .when(redis).execute(any(RedisScript.class), anyList(), any(Object[].class));
            case "timeout" -> doThrow(new QueryTimeoutException("private-redis-sentinel"))
                    .when(redis).execute(any(RedisScript.class), anyList(), any(Object[].class));
            default -> throw new IllegalArgumentException("Unknown test failure");
        }
        var gate = new MembershipSessionAdmission(redis, CredWorksMembershipProofClientTest.CONFIG,
                Clock.fixed(NOW, ZoneOffset.UTC), "unswsoc:test:unavailable", 80);
        var mvc = MockMvcBuilders.standaloneSetup(new AdmissionProbe(gate))
                .setControllerAdvice(new GlobalExceptionHandler()).addFilters(new RequestIdFilter()).build();

        var response = mvc.perform(post("/admission-test/" + operation))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "2"))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andReturn().getResponse();
        assertThat(response.getContentAsString()).doesNotContain("private-redis-sentinel");
        verify(redis).execute(any(RedisScript.class), anyList(), any(Object[].class));
    }

    @TestComponent
    @RestController
    static class AdmissionProbe {
        private final MembershipSessionAdmission gate;

        AdmissionProbe(MembershipSessionAdmission gate) {
            this.gate = gate;
        }

        @PostMapping("/admission-test/{operation}")
        void execute(@PathVariable String operation) {
            switch (operation) {
                case "reserve" -> gate.reserve();
                case "confirmed" -> gate.confirmed("test-ticket", NOW.plusSeconds(120));
                case "providerCapacity" -> throw gate.providerCapacity("test-ticket");
                default -> throw new IllegalArgumentException("Unknown test operation");
            }
        }
    }
}
